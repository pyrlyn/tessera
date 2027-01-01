# tessera-test

A Kotlin/Native test module for CLI and terminal applications. It depends on
`tessera-snapshot` (and therefore on the existing Tessera UI, terminal and core).
It does not duplicate the UI runtime, ANSI parser or snapshot format.

## Kotlin headless and transcript API

Use `implementation("io.github.pyrlyn:tessera-test:<version>")` in a common test
source set, or `implementation(project(":tessera-test"))` inside this repository.

```kotlin
val ui = testUi(44, 11) { counter() }
ui.press("enter")
ui.click("+1")
ui.resize(48, 12)
ui.advance(100)
ui.assertReviewedSnapshot("counter/changed")
```

These operations drive the existing deterministic `UiTester`; the clock is
virtual. `TerminalTester` instead receives a complete real terminal transcript
before the app returns to the shell. It uses `TerminalScreen` and exposes the
existing `Snapshot` value. Feed either decoded strings or complete UTF-8 byte
sequences. It is intentionally not a second terminal emulator or process launcher.

```kotlin
val screen = TerminalTester(44, 11)
screen.feedUtf8(capturedTerminalBytes)
screen.assertReviewedSnapshot("counter/start")
```

Both strict comparison methods use `SnapshotStore(update = false)`: absent,
invalid or changed goldens fail even if the legacy snapshot-update environment
variable is set. The normal explicit authoring/update flow stays in
`tessera-snapshot`; review and commit the changes separately. After a physical
resize, the current terminal renderer must produce a complete redraw; the
transcript model is fixed-size and does not claim arbitrary resize/reflow or
scrollback emulation. Capture a new self-contained frame when the protocol
guarantees it. Never compare half a frame or compare after leaving the alternate
screen.

## Actual executable tests

The repository companion host tools under `host/` use only Python's standard
library and the operating system. They work with executables from any language;
they are not a Kotlin/Native process-launcher API or a separate Maven dependency.
For an external repository use these source tools at the same immutable Tessera
revision; invoke the Kotlin comparator through a linked test fixture. No package
download happens at runtime. Keep the launcher behind this adapter boundary:
Tessera's public Kotlin API exposes its own types only; no external framework,
process implementation or native platform type belongs in it.

```python
from tessera_test import open_terminal, run_cli, sgr_click

result = run_cli(["/absolute/path/to/program", "--flag"],
                 stdin=b"input\n", env={"APP_MODE": "test"}, timeout=5)
assert result.exit_code == 0
assert result.stdout == b"output\n"
assert result.stderr == b""

with open_terminal(["/absolute/path/to/hello"], cols=44, rows=11) as tty:
    tty.wait_for(b"Hello, Tessera")
    tty.send(b"\r")                # Enter
    tty.send(sgr_click(11, 4))      # zero-based mouse coordinate
    tty.resize(46, 11)
    tty.send(b"q")
    assert tty.wait_exit() == 0
```

Add `tessera-test/host` to the Python import path. Native executable paths
are resolved before the isolated temporary working directory is created.
`run_cli` captures independent binary stdout/stderr, returns the actual exit
code (negative for a POSIX signal), takes explicit stdin and env overrides,
enforces a deadline and per-stream output limit, and cleans up the temporary
directory and direct child. POSIX process groups are also killed on failure/exit,
with the direct child reaped only after destructive group signals. Exit is
observed without reaping via `waitid(WNOWAIT)` or, on older macOS Python where
that API is absent, the system's `/bin/ps` verifies the direct child and its
zombie state. A denied group signal is retried while the leader PID is still
reserved; after reaping only a non-destructive absence check is allowed.
Persistent or ambiguous cleanup failure is reported, never treated as success.
Windows CLI cleanup does not promise to reap detached descendants.
Host adapters are **not a security sandbox** for arbitrary untrusted binaries:
run only your own test executables in an isolated runner.

`open_terminal` uses the existing real PTY (`forkpty`) for macOS/Linux or
the existing real ConPTY API (Windows 10 1809+) rather than piping bytes and
calling that a terminal. Both stdout and stderr are physically merged on a
terminal, unlike CLI testing. Exits, timeouts, resize, raw input and mouse reports
are explicit. A context manager closes the real terminal on assertion failure.
POSIX and ConPTY are separate rendering backends; readiness probes are not a
screen parser. Windows currently exercises the real ConPTY keyboard/mouse/resize
and close-window smoke; a styled Windows live snapshot needs its own verified
renderer capture. No synthetic Linux bytes substitute for Windows proof.

## Verification

Run the fast host suite without a Native build:

```sh
python3 -B -m unittest discover -s tessera-test/host/tests -v
```

Linux example (use the equivalent macOS or mingw target where appropriate):

```sh
./gradlew :tessera-test:linuxX64Test \
  :examples:test-harness:linkDebugExecutableLinuxX64 \
  :examples:hello:linkDebugExecutableLinuxX64
python3 -B tessera-test/host/native_e2e.py \
  examples/test-harness/build/bin/linuxX64/debugExecutable/test-harness.kexe \
  examples/hello/build/bin/linuxX64/debugExecutable/hello.kexe
```

The Native fixture checks real stream separation, nonzero exit and isolation;
strict native snapshot comparison verifies a small explicitly authored golden
and must reject missing or changed goldens. On a real POSIX PTY, the hello app
compares its initial and incremented frames to the existing reviewed counter
snapshots before exercising mouse/resize and clean terminal restoration.
Windows uses the equivalent `.exe` paths and real ConPTY smoke. The fixed
POSIX termios test fixture is not applicable on Windows; its skip is explicit
and the separate real ConPTY suite is required there.

The fixture, host suite and Native test suite must pass on each supported
runner before announcing acceptance. A source-only or Python-only result does
not establish Kotlin/Native or Windows acceptance.
