"""Standard-library host adapter for Tessera executable tests.

CLI uses independent binary stdin/stdout/stderr. Real terminal sessions use a PTY,
where stdout/stderr share a physical terminal stream. No shell, no snapshot parser.
"""
from __future__ import annotations

import contextlib
import dataclasses
import os
import pathlib
import signal
import subprocess
import tempfile
import time

MAX_OUTPUT = 4 * 1024 * 1024


@dataclasses.dataclass(frozen=True)
class CliResult:
    stdout: bytes
    stderr: bytes
    exit_code: int


class ProcessTimeout(TimeoutError):
    """A process or terminal operation exceeded its deadline."""


def isolated_env(root, overrides=None):
    root = str(root)
    inherited = ("PATH", "SystemRoot", "WINDIR", "COMSPEC", "PATHEXT")
    env = {key: os.environ[key] for key in inherited if key in os.environ}
    env.update(HOME=root, USERPROFILE=root, TMPDIR=root, TEMP=root, TMP=root,
               TERM="xterm-256color", COLORTERM="truecolor", LANG="C.UTF-8",
               LC_ALL="C.UTF-8", TZ="UTC")
    env.update(overrides or {})
    return env


def command_args(argv):
    if not argv:
        raise ValueError("an executable is required")
    # Make the path absolute without changing argv[0] across a symlink.
    binary = pathlib.Path(os.path.abspath(os.fspath(argv[0])))
    binary.stat()  # Preserve FileNotFoundError for a missing executable.
    if not binary.is_file():
        raise ValueError(f"not an executable file: {binary}")
    return [str(binary), *map(str, argv[1:])]


def _kill(process):
    if os.name == "posix":
        # Own session only; never signal the caller's terminal/process group.
        with contextlib.suppress(ProcessLookupError):
            os.killpg(process.pid, signal.SIGKILL)
    elif process.poll() is None:
        process.kill()
    process.wait(timeout=5)


def run_cli(argv, *, stdin=b"", env=None, timeout=10.0, max_output=MAX_OUTPUT):
    """Run one isolated executable, preserving bytes and actual exit status.

    The child sees an isolated working directory, HOME and temporary paths.
    Input and both output streams are files, avoiding pipe-buffer deadlocks.
    A timed-out child (and its POSIX session group) is killed and reaped.
    Windows cleanup covers the direct CLI child, not arbitrary detached descendants.
    """
    if timeout <= 0 or max_output <= 0:
        raise ValueError("timeout and output limit must be positive")
    command = command_args(argv)
    with tempfile.TemporaryDirectory(prefix="tessera-cli-") as root:
        with tempfile.TemporaryFile() as inp, tempfile.TemporaryFile() as out, tempfile.TemporaryFile() as err:
            inp.write(stdin)
            inp.seek(0)
            process = subprocess.Popen(command, stdin=inp, stdout=out, stderr=err,
                                       cwd=root, env=isolated_env(root, env),
                                       start_new_session=os.name == "posix")
            try:
                deadline = time.monotonic() + timeout
                while True:
                    if any(os.fstat(stream.fileno()).st_size > max_output for stream in (out, err)):
                        raise RuntimeError("CLI output exceeds the configured limit")
                    status = process.poll()
                    if status is not None:
                        break
                    remaining = deadline - time.monotonic()
                    if remaining <= 0:
                        raise ProcessTimeout(f"CLI process exceeded {timeout}s")
                    time.sleep(min(remaining, 0.01))
                out.seek(0)
                err.seek(0)
                stdout, stderr = out.read(max_output + 1), err.read(max_output + 1)
                if len(stdout) > max_output or len(stderr) > max_output:
                    raise RuntimeError("CLI output exceeds the configured limit")
                return CliResult(stdout, stderr, status)
            finally:
                # Also terminate leftover children in our POSIX group after a normal parent exit.
                _kill(process)


def open_terminal(argv, **options):
    """Open a real PTY on POSIX or real ConPTY on supported Windows; never use pipes as a fallback."""
    if os.name == "posix":
        from tessera_posix import PtySession
        return PtySession(argv, **options)
    if os.name == "nt":
        from tessera_conpty import ConPtySession
        return ConPtySession(argv, **options)
    raise NotImplementedError(f"no real terminal adapter for {os.name}")


def sgr_click(x, y):
    """Send a left click at a zero-based terminal cell."""
    if x < 0 or y < 0:
        raise ValueError("terminal coordinates are zero-based and nonnegative")
    return f"\x1b[<0;{x + 1};{y + 1}M\x1b[<0;{x + 1};{y + 1}m".encode("ascii")
