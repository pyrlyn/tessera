"""The real POSIX PTY transport, shared with the existing terminal smoke tests."""
from __future__ import annotations

import contextlib
import errno
import fcntl
import os
import pty
import select
import signal
import struct
import tempfile
import termios
import time

from tessera_test import MAX_OUTPUT, ProcessTimeout, command_args, isolated_env


def set_size(fd, cols, rows):
    if not (1 <= cols <= 32767 and 1 <= rows <= 32767):
        raise ValueError("terminal dimensions must be in 1..32767")
    fcntl.ioctl(fd, termios.TIOCSWINSZ, struct.pack("HHHH", rows, cols, 0, 0))


class PtySession:
    """The executable runs on the PTY slave; output combines stdout and stderr as on a real terminal."""

    def __init__(self, argv, *, cols=80, rows=24, env=None, max_output=MAX_OUTPUT):
        if max_output <= 0 or not (1 <= cols <= 32767 and 1 <= rows <= 32767):
            raise ValueError("invalid terminal dimensions or output limit")
        command = command_args(argv)
        self.root = tempfile.TemporaryDirectory(prefix="tessera-pty-")
        self.output = bytearray()
        self.status = None
        self.fd = None
        self._eof = False
        self.max_output = max_output
        child_env = isolated_env(self.root.name, env)
        try:
            pid, fd = pty.fork()
        except BaseException:
            self.root.cleanup()
            raise
        if pid == 0:
            try:
                os.chdir(self.root.name)
                set_size(0, cols, rows)
                os.execve(command[0], command, child_env)
            except BaseException:
                os._exit(127)
        self.pid, self.fd = pid, fd
        try:
            os.set_blocking(fd, False)
        except BaseException:
            self.close()
            raise

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()

    def _read(self, timeout):
        if self._eof or self.fd is None:
            return False
        try:
            ready, _, _ = select.select([self.fd], [], [], max(0, timeout))
            if not ready:
                return True
            data = os.read(self.fd, 65536)
        except (InterruptedError, BlockingIOError):
            return True
        except OSError as exc:
            if exc.errno != errno.EIO:  # no remaining slave
                raise
            data = b""
        if not data:
            self._eof = True
            return False
        self.output.extend(data)
        if len(self.output) > self.max_output:
            raise RuntimeError("terminal output exceeds the configured limit")
        return True

    def _reap(self):
        if self.status is None:
            pid, status = os.waitpid(self.pid, os.WNOHANG)
            if pid == self.pid:
                self.status = status
        return self.status is not None

    def running(self):
        return not self._reap()

    def wait_for(self, needle, timeout=10.0, *, start=0):
        """Wait for raw bytes from the actual terminal, not inferred/stripped screen text."""
        if not isinstance(needle, bytes) or not needle or timeout <= 0:
            raise ValueError("wait_for needs raw bytes and positive timeout")
        deadline = time.monotonic() + timeout
        while needle not in self.output[start:]:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise ProcessTimeout(f"terminal output did not contain {needle!r}")
            if not self._read(min(0.05, remaining)):
                raise AssertionError(f"terminal ended before {needle!r}: {bytes(self.output[-500:])!r}")

    def settle(self, seconds=0.3):
        """Drain for a bounded interval; never a substitute for a required output assertion."""
        deadline = time.monotonic() + seconds
        while (remaining := deadline - time.monotonic()) > 0:
            if not self._read(min(0.05, remaining)):
                break

    def send(self, data, timeout=5.0):
        """Write complete input or report exit/timeout; handles partial terminal writes."""
        if self.fd is None or timeout <= 0:
            raise ValueError("terminal is closed or timeout is invalid")
        deadline = time.monotonic() + timeout
        view = memoryview(data)
        while view:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise ProcessTimeout("terminal write timed out")
            try:
                _, ready, _ = select.select([], [self.fd], [], min(0.05, remaining))
                if ready:
                    written = os.write(self.fd, view)
                    view = view[written:]
                # Drain concurrently to prevent a child writing output from blocking our input.
                self._read(0)
            except (BlockingIOError, InterruptedError):
                continue
            except OSError as exc:
                if exc.errno == errno.EIO and self._reap():
                    return False
                raise
        return True

    def resize(self, cols, rows):
        if self.fd is None:
            raise ValueError("terminal is closed")
        set_size(self.fd, cols, rows)

    def wait_exit(self, timeout=5.0):
        """Return the actual shell-style exit status (negative for a signal). Drain until EOF."""
        if timeout <= 0:
            raise ValueError("timeout must be positive")
        deadline = time.monotonic() + timeout
        try:
            while not self._reap() or not self._eof:
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    raise ProcessTimeout(f"terminal process exceeded {timeout}s")
                if self._eof:
                    time.sleep(min(0.01, remaining))
                else:
                    self._read(min(0.05, remaining))
            return os.waitstatus_to_exitcode(self.status)
        finally:
            self.close()

    def close(self):
        """Kill/reap our isolated process group, close PTY and remove scratch even on an assertion."""
        if self.fd is None:
            return
        try:
            with contextlib.suppress(ProcessLookupError):
                os.killpg(self.pid, signal.SIGKILL)
            if self.status is None:
                with contextlib.suppress(ProcessLookupError):
                    os.kill(self.pid, signal.SIGKILL)
                _, self.status = os.waitpid(self.pid, 0)
        finally:
            os.close(self.fd)
            self.fd = None
            self.root.cleanup()
