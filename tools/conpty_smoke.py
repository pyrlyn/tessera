#!/usr/bin/env python3
"""End-to-end smoke test of the Windows terminal backend: runs the hello example in a pseudoconsole (ConPTY).

Usage: python tools/conpty_smoke.py [path\\to\\hello.exe]

Build the binary first: gradlew :examples:hello:linkDebugExecutableMingwX64
Windows 10 1809 or later. Only the Python standard library is used. The counterpart for macOS and Linux is
pty_smoke.py.
"""

import os
import sys
import tempfile
import threading
import time

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_BINARY = os.path.join(ROOT, "examples", "hello", "build", "bin", "mingwX64", "debugExecutable", "hello.exe")

sys.path.insert(0, os.path.join(ROOT, "tessera-test", "host"))
from tessera_conpty import ConPtySession, kernel32
from tessera_test import ProcessTimeout, run_cli

_sessions = []


def Session(binary, *arguments, cols=80, rows=24):
    session = ConPtySession([binary, *arguments], cols=cols, rows=rows)
    _sessions.append(session)
    return session


def started(binary):
    s = Session(binary)
    s.wait_for("Hello, Tessera")
    s.wait_for("╭")  # box drawing, so Unicode was detected and survives the code page
    time.sleep(0.3)
    return s


def scenario_q(binary):
    s = started(binary)
    s.send(b"q")
    s.expect_exit("q")


def scenario_keys(binary):
    s = started(binary)
    before = len(s.output)
    s.send(b"\r")  # presses "+1", which has the focus; only the changed digit is drawn
    s.wait_for("1", start=before)
    s.send(b"\x1b[A")  # an arrow key and a lone ESC do nothing here, and "q" is still "q" afterwards
    s.send(b"\x1b")
    time.sleep(0.3)
    assert s.running(), "keys: the app ended early"
    s.send(b"q")
    s.expect_exit("keys")


def scenario_resize_and_ctrl_c(binary):
    s = started(binary)
    before = len(s.output)
    s.resize(100, 30)
    s.wait_for("Hello, Tessera", start=before)
    assert s.running(), "resize: the app ended early"
    s.send(b"\x03")  # ctrl+c is a key in raw mode and a quit key of runApp
    s.expect_exit("resize+ctrl-c")


def find_text(binary, needle, cols, rows):
    """Zero-based cell of [needle] in a headless snapshot of the app at the given size."""
    with tempfile.TemporaryDirectory() as tmp:
        path = os.path.join(tmp, "screen.txt")
        result = run_cli([binary, f"--snapshot={path}", f"--size={cols}x{rows}"])
        assert result.exit_code == 0, f"headless snapshot command failed: {result.stderr!r}"
        with open(path, encoding="utf-8") as f:
            for y, line in enumerate(f):
                if needle in line:
                    return line.index(needle), y
    raise AssertionError(f"{needle!r} not found in the snapshot")


def scenario_mouse_click(binary):
    x, y = find_text(binary, "+1", 80, 24)
    s = started(binary)
    s.send(f"\x1b[<0;{x + 1};{y + 1}M\x1b[<0;{x + 1};{y + 1}m".encode())
    time.sleep(0.5)
    before = len(s.output)
    s.resize(81, 24)  # repaints everything, so the whole sentence is in the output
    s.wait_for("You clicked 1 times", start=before)
    s.send(b"q")
    s.expect_exit("mouse")


def scenario_window_closed(binary):
    s = started(binary)
    closing = threading.Thread(target=s.close_window, daemon=True)
    closing.start()
    # Windows kills the process after about 5 s, so a quick exit shows that the app ended by itself.
    s.expect_exit("window closed", timeout=3.0)


def main():
    if kernel32 is None:
        print("this check needs Windows; use pty_smoke.py on macOS and Linux")
        return 2
    binary = os.path.abspath(sys.argv[1]) if len(sys.argv) > 1 else DEFAULT_BINARY
    if not os.path.isfile(binary):
        print(f"binary not found: {binary}\nbuild it with gradlew :examples:hello:linkDebugExecutableMingwX64")
        return 2
    failed = 0
    for scenario in (scenario_q, scenario_keys, scenario_resize_and_ctrl_c, scenario_mouse_click,
                     scenario_window_closed):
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
