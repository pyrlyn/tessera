#!/usr/bin/env python3
"""Run the actual Kotlin/Native CLI and terminal demo. Requires the linked native binaries."""
import os
import pathlib
import sys
import tempfile

from tessera_test import open_terminal, run_cli, sgr_click

ROOT = pathlib.Path(__file__).resolve().parents[2]
GOLDENS = ROOT / "examples/hello/src/commonTest/snapshots"
FRAME_END = b"\x1b[?2026l"


def compare(fixture, data, size, name, directory, failures):
    result = run_cli([fixture, "screen", *size, name, directory, failures],
                     stdin=data.hex().encode() + b"\n")
    if result.exit_code != 0 or result.stdout.splitlines() != [b"snapshot matched"]:
        raise AssertionError(f"native snapshot comparison failed: {result.stdout!r} {result.stderr!r}")


def validate_cli(fixture):
    result = run_cli([fixture, "cli", "two words"], stdin=b"sample\n",
                     env={"TESSERA_TEST_MARKER": "isolated"})
    assert result.exit_code == 7, result
    assert result.stdout.splitlines() == [b"input=sample; marker=isolated; arg=two words"], result
    assert result.stderr.splitlines() == [b"fixture diagnostic"], result
    print("PASS actual native CLI stdin/stdout/stderr/exit/argv/env")


def check_strict_snapshot(fixture):
    # This is a reviewed, tiny explicit expected file, not a generated baseline.
    directory = ROOT / "tessera-test/host/snapshots"
    with tempfile.TemporaryDirectory(prefix="tessera-native-diff-") as failures:
        compare(fixture, b"\x1b[31mOK\x1b[0m", ("8", "2"), "red-ok", directory, failures)
        for name, data in (("missing", b"\x1b[31mOK\x1b[0m"), ("red-ok", b"\x1b[32mOK\x1b[0m")):
            result = run_cli([fixture, "screen", "8", "2", name, directory, failures],
                             stdin=data.hex().encode() + b"\n", env={"TESSERA_UPDATE_SNAPSHOTS": "1"})
            assert result.exit_code != 0, f"{name}: unexpected acceptance"
            assert (pathlib.Path(failures) / f"{name}.actual.snap").is_file(), result
    print("PASS actual native strict snapshot, missing and changed golden fail even with update env")


def validate_posix_hello(fixture, hello):
    with tempfile.TemporaryDirectory(prefix="tessera-real-screen-") as failures:
        with open_terminal([hello], cols=44, rows=11) as session:
            session.wait_for(b"Hello, Tessera")
            session.wait_for(FRAME_END)
            initial = bytes(session.output)
            compare(fixture, initial, ("44", "11"), "counter/start", GOLDENS, failures)
            before = len(session.output)
            session.send(b"\r")
            session.wait_for(FRAME_END, start=before)
            compare(fixture, bytes(session.output), ("44", "11"), "counter/clicked", GOLDENS, failures)
            # A real click on the +1 button followed by a real resize must cause a full repaint.
            row = next(row for row in (GOLDENS / "counter/start.snap").read_text(encoding="utf-8").splitlines()
                       if "+1" in row)
            x = row.index("+1") - 1  # snapshot row starts with a separator
            before = len(session.output)
            session.send(sgr_click(x, 4))
            session.wait_for(FRAME_END, start=before)
            before = len(session.output)
            session.resize(46, 11)
            session.wait_for(b"\x1b[2J", start=before)
            session.wait_for(FRAME_END, start=before)
            assert b"You clicked 2 times" in session.output[before:]
            session.send(b"q")
            assert session.wait_exit() == 0
            out = bytes(session.output)
            assert out.endswith(b"\x1b[?1049l"), out[-100:]
            for mode in (b"1000", b"1006", b"2004"):
                assert b"\x1b[?" + mode + b"l" in out[out.rindex(FRAME_END):]
            assert b"\x1b[?25h" in out[out.rindex(FRAME_END):]
    print("PASS actual hello PTY: keyboard/mouse/resize, two existing styled snapshots, restored terminal")


def main():
    if len(sys.argv) != 3:
        raise SystemExit("usage: native_e2e.py <test-harness executable> <hello executable>")
    fixture, hello = map(lambda value: pathlib.Path(value).resolve(strict=True), sys.argv[1:])
    validate_cli(fixture)
    check_strict_snapshot(fixture)
    if os.name == "posix":
        validate_posix_hello(fixture, hello)
    elif os.name == "nt":
        # ConPTY translates emitted controls and may omit the synchronized frame delimiter.
        # Existing real ConPTY smoke covers input/resize/close. Run it explicitly, do not substitute pipes.
        import subprocess
        subprocess.run([sys.executable, str(ROOT / "tools/conpty_smoke.py"), str(hello)], check=True)
        print("PASS actual hello ConPTY smoke; styled live-screen comparison awaits renderer proof")
    else:
        raise NotImplementedError("no real terminal adapter")


if __name__ == "__main__":
    main()
