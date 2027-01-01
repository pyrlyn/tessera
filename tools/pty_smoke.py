#!/usr/bin/env python3
"""End-to-end smoke test of the real terminal backend: runs the hello example in a pseudo-terminal.

Usage: python3 tools/pty_smoke.py [path/to/hello.kexe]

Build the binary first: ./gradlew :examples:hello:linkDebugExecutableMacosArm64
Only the Python standard library is used.
"""

import os
import signal
import sys
import tempfile
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_BINARY = os.path.join(ROOT, "examples/hello/build/bin/macosArm64/debugExecutable/hello.kexe")

ALT_ON = b"\x1b[?1049h"
ALT_OFF = b"\x1b[?1049l"


# Use the same real PTY adapter exposed to executable tests.
sys.path.insert(0, os.path.join(ROOT, "tessera-test", "host"))
from tessera_posix import PtySession, set_size
from tessera_test import ProcessTimeout, run_cli

_sessions = []


def Session(binary, cols=80, rows=24):
    session = PtySession([binary], cols=cols, rows=rows)
    _sessions.append(session)
    return session


def check_clean_exit(name, session, status):
    out = bytes(session.output)
    code = status
    assert code == 0, f"{name}: exit status {code}; output tail: {out[-300:]!r}"
    assert ALT_ON in out, f"{name}: alternate screen was never entered"
    assert out.endswith(ALT_OFF), f"{name}: output does not end with leaving the alternate screen: {out[-120:]!r}"
    assert out.index(ALT_ON) < out.rindex(ALT_OFF)
    # Every mode turned on was turned off again after the last frame.
    tail = out[out.rindex(b"\x1b[?2026l") if b"\x1b[?2026l" in out else 0:]
    for mode in (b"1000", b"1006", b"2004"):
        assert b"\x1b[?" + mode + b"h" in out, f"{name}: mode {mode.decode()} was not enabled"
        assert b"\x1b[?" + mode + b"l" in tail, f"{name}: mode {mode.decode()} was not disabled at exit"
    assert b"\x1b[?25h" in tail, f"{name}: cursor was not shown again at exit"


def scenario_keys(binary):
    s = Session(binary)
    s.wait_for(b"Hello, Tessera")
    s.send(b"\t")  # focus moves from "+1" to the next enabled button
    s.settle()
    s.send(b"\r")  # presses it; with "Reset" disabled that is "Quit", which ends the app by itself
    s.settle()
    s.send(b"q")  # quits otherwise
    check_clean_exit("keys", s, s.wait_exit())


def scenario_signals(binary):
    """SIGTERM, SIGHUP and SIGINT all end the app through its normal shutdown (exit status 0, terminal restored)."""
    for sig in (signal.SIGTERM, signal.SIGHUP, signal.SIGINT):
        s = Session(binary)
        s.wait_for(b"Hello, Tessera")
        s.settle(0.2)
        os.kill(s.pid, sig)
        check_clean_exit(sig.name, s, s.wait_exit())


def scenario_escape_then_q(binary):
    """A lone ESC is resolved as the Escape key after the timeout, so a later 'q' is not taken as alt+q."""
    s = Session(binary)
    s.wait_for(b"Hello, Tessera")
    s.settle(0.2)
    s.send(b"\x1b")
    s.settle(0.2)
    s.send(b"q")
    check_clean_exit("escape+q", s, s.wait_exit())


def find_text(binary, needle, cols=80, rows=24):
    """Zero-based cell of [needle] in a headless snapshot of the app at the given size."""
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "screen.txt")
        result = run_cli([binary, f"--snapshot={path}", f"--size={cols}x{rows}"])
        assert result.exit_code == 0, f"headless snapshot command failed: {result.stderr!r}"
        with open(path, encoding="utf-8") as f:
            lines = f.read().split("\n")
    for y, line in enumerate(lines):
        x = line.find(needle)
        if x >= 0:
            return x, y  # the lines before the button are box-drawing and spaces: one cell per character
    raise AssertionError(f"{needle!r} not found in the snapshot")


def repaint(s):
    """Forces two full repaints by resizing back and forth; returns the output of the second one."""
    set_size(s.fd, 81, 24)
    s.settle(0.3)
    before = len(s.output)
    set_size(s.fd, 80, 24)
    s.settle(0.3)
    return bytes(s.output[before:])


def scenario_mouse_clicks(binary):
    """Clicks on "+1" with an SGR report and with a legacy X10 report (1-based on the wire)."""
    x, y = find_text(binary, "+1")
    s = Session(binary)
    s.wait_for(b"Hello, Tessera")
    s.settle(0.2)
    s.send(f"\x1b[<0;{x + 1};{y + 1}M\x1b[<0;{x + 1};{y + 1}m".encode())
    s.settle(0.2)
    shown = repaint(s)
    assert b"You clicked 1 times" in shown, f"mouse: SGR click on +1 was not delivered: {shown[:300]!r}"
    s.send(b"\x1b[M" + bytes([32, x + 33, y + 33]) + b"\x1b[M" + bytes([35, x + 33, y + 33]))
    s.settle(0.2)
    shown = repaint(s)
    assert b"You clicked 2 times" in shown, f"mouse: X10 click on +1 was not delivered: {shown[:300]!r}"
    s.send(b"q")
    check_clean_exit("mouse", s, s.wait_exit())


def scenario_external_sigtstp(binary):
    """kill -TSTP suspends like Ctrl+Z: the screen is left first and set up again after SIGCONT."""
    s = Session(binary)
    s.wait_for(b"Hello, Tessera")
    s.settle(0.2)
    before = len(s.output)
    os.kill(s.pid, signal.SIGTSTP)
    s.settle(0.3)
    os.kill(s.pid, signal.SIGCONT)
    s.settle(0.5)
    after = bytes(s.output[before:])
    assert ALT_OFF in after and after.index(ALT_OFF) < after.rindex(ALT_ON), \
        f"sigtstp: screen was not left and re-entered: {after[:200]!r}"
    s.send(b"q")
    check_clean_exit("sigtstp", s, s.wait_exit())


def scenario_resize_and_ctrl_c(binary):
    s = Session(binary)
    s.wait_for(b"Hello, Tessera")
    s.settle(0.2)
    before = len(s.output)
    set_size(s.fd, 100, 30)  # the kernel sends SIGWINCH to the app
    s.settle(0.5)
    repaint = bytes(s.output[before:])
    assert b"\x1b[2J" in repaint, f"resize: no full repaint after SIGWINCH: {repaint[:200]!r}"
    # Mouse click on nothing in particular must not disturb anything (SGR report, 1-based).
    s.send(b"\x1b[<0;1;1M\x1b[<0;1;1m")
    s.settle(0.2)
    s.send(b"\x03")  # ctrl+c is a key in raw mode and a quit key of runApp
    check_clean_exit("resize+ctrl-c", s, s.wait_exit())


def scenario_q(binary):
    s = Session(binary)
    s.wait_for(b"Hello, Tessera")
    s.settle(0.2)
    s.send(b"q")
    check_clean_exit("q", s, s.wait_exit())


def scenario_suspend_resume(binary):
    s = Session(binary)
    s.wait_for(b"Hello, Tessera")
    s.settle(0.2)
    before = len(s.output)
    s.send(b"\x1a")  # ctrl+z: suspendProcess() leaves the screen and raises SIGTSTP
    s.settle(0.3)
    # Without a job-control shell the stop may be discarded (orphaned process group); continue it either way.
    os.kill(s.pid, signal.SIGCONT)
    s.settle(0.5)
    after = bytes(s.output[before:])
    assert ALT_OFF in after and after.index(ALT_OFF) < after.rindex(ALT_ON), \
        f"suspend: screen was not left and re-entered: {after[:200]!r}"
    assert b"\x1b[2J" in after[after.rindex(ALT_ON):], "suspend: no full repaint after resuming"
    s.send(b"q")
    check_clean_exit("suspend", s, s.wait_exit())


def main():
    binary = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_BINARY
    if not os.access(binary, os.X_OK):
        print(f"binary not found: {binary}\nbuild it with ./gradlew :examples:hello:linkDebugExecutableMacosArm64")
        return 2
    failed = 0
    scenarios = (
        scenario_keys, scenario_q, scenario_signals, scenario_escape_then_q, scenario_resize_and_ctrl_c,
        scenario_mouse_clicks, scenario_suspend_resume, scenario_external_sigtstp,
    )
    for scenario in scenarios:
        try:
            scenario(binary)
            print(f"PASS {scenario.__name__}")
        except (AssertionError, OSError, ProcessTimeout) as e:
            failed += 1
            print(f"FAIL {scenario.__name__}: {e}")
        finally:
            for session in _sessions:
                session.close()
            _sessions.clear()
    print("all passed" if failed == 0 else f"{failed} failed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
