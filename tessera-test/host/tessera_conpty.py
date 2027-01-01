"""Win32 ConPTY transport extracted from the real Tessera backend smoke test.

No pipe-only fallback. Windows 10 1809+ is required.
"""
import ctypes
import os
import re
import subprocess
import sys
import tempfile
import threading
import time
from ctypes import wintypes

from tessera_test import MAX_OUTPUT, ProcessTimeout, command_args, isolated_env

EXTENDED_STARTUPINFO_PRESENT = 0x00080000
CREATE_UNICODE_ENVIRONMENT = 0x00000400
STARTF_USESTDHANDLES = 0x00000100
PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE = 0x00020016
INVALID_HANDLE_VALUE = ctypes.c_void_p(-1).value
WAIT_TIMEOUT = 0x102


class StartupInfo(ctypes.Structure):
    _fields_ = [
        ("cb", wintypes.DWORD), ("lpReserved", wintypes.LPWSTR), ("lpDesktop", wintypes.LPWSTR),
        ("lpTitle", wintypes.LPWSTR), ("dwX", wintypes.DWORD), ("dwY", wintypes.DWORD),
        ("dwXSize", wintypes.DWORD), ("dwYSize", wintypes.DWORD), ("dwXCountChars", wintypes.DWORD),
        ("dwYCountChars", wintypes.DWORD), ("dwFillAttribute", wintypes.DWORD), ("dwFlags", wintypes.DWORD),
        ("wShowWindow", wintypes.WORD), ("cbReserved2", wintypes.WORD), ("lpReserved2", ctypes.c_void_p),
        ("hStdInput", wintypes.HANDLE), ("hStdOutput", wintypes.HANDLE), ("hStdError", wintypes.HANDLE),
    ]


class StartupInfoEx(ctypes.Structure):
    _fields_ = [("StartupInfo", StartupInfo), ("lpAttributeList", ctypes.c_void_p)]


class ProcessInformation(ctypes.Structure):
    _fields_ = [
        ("hProcess", wintypes.HANDLE), ("hThread", wintypes.HANDLE),
        ("dwProcessId", wintypes.DWORD), ("dwThreadId", wintypes.DWORD),
    ]


def bind_kernel32():
    k = ctypes.WinDLL("kernel32", use_last_error=True)
    handle_ptr = ctypes.POINTER(wintypes.HANDLE)
    dword_ptr = ctypes.POINTER(wintypes.DWORD)
    size_ptr = ctypes.POINTER(ctypes.c_size_t)
    k.CreatePipe.argtypes = [handle_ptr, handle_ptr, ctypes.c_void_p, wintypes.DWORD]
    k.CreatePseudoConsole.argtypes = [
        wintypes._COORD, wintypes.HANDLE, wintypes.HANDLE, wintypes.DWORD, ctypes.POINTER(ctypes.c_void_p)]
    k.CreatePseudoConsole.restype = ctypes.c_long
    k.ResizePseudoConsole.argtypes = [ctypes.c_void_p, wintypes._COORD]
    k.ResizePseudoConsole.restype = ctypes.c_long
    k.ClosePseudoConsole.argtypes = [ctypes.c_void_p]
    k.ClosePseudoConsole.restype = None
    k.InitializeProcThreadAttributeList.argtypes = [ctypes.c_void_p, wintypes.DWORD, wintypes.DWORD, size_ptr]
    k.UpdateProcThreadAttribute.argtypes = [
        ctypes.c_void_p, wintypes.DWORD, ctypes.c_size_t, ctypes.c_void_p, ctypes.c_size_t, ctypes.c_void_p, size_ptr]
    k.DeleteProcThreadAttributeList.argtypes = [ctypes.c_void_p]
    k.DeleteProcThreadAttributeList.restype = None
    k.CreateProcessW.argtypes = [
        wintypes.LPCWSTR, wintypes.LPWSTR, ctypes.c_void_p, ctypes.c_void_p, wintypes.BOOL, wintypes.DWORD,
        ctypes.c_void_p, wintypes.LPCWSTR, ctypes.POINTER(StartupInfoEx), ctypes.POINTER(ProcessInformation)]
    k.ReadFile.argtypes = [wintypes.HANDLE, ctypes.c_void_p, wintypes.DWORD, dword_ptr, ctypes.c_void_p]
    k.WriteFile.argtypes = [wintypes.HANDLE, ctypes.c_char_p, wintypes.DWORD, dword_ptr, ctypes.c_void_p]
    k.WaitForSingleObject.argtypes = [wintypes.HANDLE, wintypes.DWORD]
    k.WaitForSingleObject.restype = wintypes.DWORD
    k.GetExitCodeProcess.argtypes = [wintypes.HANDLE, dword_ptr]
    k.TerminateProcess.argtypes = [wintypes.HANDLE, wintypes.UINT]
    k.CloseHandle.argtypes = [wintypes.HANDLE]
    return k


kernel32 = bind_kernel32() if sys.platform == "win32" else None


def check(ok):
    if not ok:
        raise ctypes.WinError(ctypes.get_last_error())


def pipe():
    read, write = wintypes.HANDLE(), wintypes.HANDLE()
    check(kernel32.CreatePipe(ctypes.byref(read), ctypes.byref(write), None, 0))
    return read, write


class ConPtySession:
    """A child running on a real Windows pseudoconsole, with merged terminal output."""

    def __init__(self, argv, *, cols=80, rows=24, env=None, max_output=MAX_OUTPUT):
        if kernel32 is None:
            raise NotImplementedError("ConPTY requires Windows 10 1809 or newer")
        if max_output <= 0 or not (1 <= cols <= 32767 and 1 <= rows <= 32767):
            raise ValueError("invalid terminal dimensions or output limit")
        command = command_args(argv)
        self.root = tempfile.TemporaryDirectory(prefix="tessera-conpty-")
        self.console = ctypes.c_void_p()
        self.input = self.output_pipe = None
        self.process = ProcessInformation()
        self.attributes = None
        self._attributes_initialized = False
        self.output = bytearray()
        self.max_output = max_output
        self._overflow = False
        self._read_failure = None
        self._closed = False
        self._close_lock = threading.Lock()
        self.reader = None
        self._console_closer = None
        console_in = console_out = None
        try:
            console_in, self.input = pipe()
            self.output_pipe, console_out = pipe()
            result = kernel32.CreatePseudoConsole(
                wintypes._COORD(cols, rows), console_in, console_out, 0, ctypes.byref(self.console))
            if result != 0:
                raise OSError(f"CreatePseudoConsole failed: {result & 0xFFFFFFFF:#x}")
            kernel32.CloseHandle(console_in)
            kernel32.CloseHandle(console_out)
            console_in = console_out = None

            size = ctypes.c_size_t()
            kernel32.InitializeProcThreadAttributeList(None, 1, 0, ctypes.byref(size))
            self.attributes = ctypes.create_string_buffer(size.value)
            check(kernel32.InitializeProcThreadAttributeList(self.attributes, 1, 0, ctypes.byref(size)))
            self._attributes_initialized = True
            check(kernel32.UpdateProcThreadAttribute(
                self.attributes, 0, PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE, self.console, ctypes.sizeof(ctypes.c_void_p),
                None, None))
            startup = StartupInfoEx()
            startup.StartupInfo.cb = ctypes.sizeof(StartupInfoEx)
            # In CI stdout is redirected; the child must have the pseudoconsole handles instead.
            startup.StartupInfo.dwFlags = STARTF_USESTDHANDLES
            startup.StartupInfo.hStdInput = INVALID_HANDLE_VALUE
            startup.StartupInfo.hStdOutput = INVALID_HANDLE_VALUE
            startup.StartupInfo.hStdError = INVALID_HANDLE_VALUE
            startup.lpAttributeList = ctypes.cast(self.attributes, ctypes.c_void_p)
            cmd = ctypes.create_unicode_buffer(subprocess.list2cmdline(command))
            environment = isolated_env(self.root.name, env)
            block = ctypes.create_unicode_buffer("\0".join(
                f"{key}={value}" for key, value in sorted(environment.items(), key=lambda i: i[0].upper())) + "\0\0")
            self.reader = threading.Thread(target=self._read, daemon=True)
            self.reader.start()
            check(kernel32.CreateProcessW(
                command[0], cmd, None, None, False, EXTENDED_STARTUPINFO_PRESENT | CREATE_UNICODE_ENVIRONMENT,
                ctypes.cast(block, ctypes.c_void_p), self.root.name, ctypes.byref(startup), ctypes.byref(self.process)))
        except BaseException:
            for handle in (console_in, console_out):
                if handle:
                    kernel32.CloseHandle(handle)
            self.close()
            raise

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()

    def _read(self):
        buffer = ctypes.create_string_buffer(65536)
        count = wintypes.DWORD()
        while True:
            count.value = 0
            if not kernel32.ReadFile(self.output_pipe, buffer, len(buffer), ctypes.byref(count), None):
                error = ctypes.get_last_error()
                if error not in (109, 232):  # ERROR_BROKEN_PIPE, ERROR_NO_DATA
                    self._read_failure = ctypes.WinError(error)
                return
            if not count.value:
                return
            if len(self.output) + count.value > self.max_output:
                self._overflow = True
            elif not self._overflow:
                self.output.extend(buffer.raw[:count.value])
            # Continue draining on overflow, so ClosePseudoConsole cannot block on its output.

    def _check_output(self):
        if self._overflow:
            raise RuntimeError("terminal output exceeds the configured limit")
        if self._read_failure:
            raise self._read_failure

    def text(self, start=0):
        """Legacy text readiness probe, not a snapshot parser. Snapshots use Kotlin TerminalScreen."""
        raw = bytes(self.output[start:]).decode("utf-8", "replace")
        return re.sub(r"\x1b(\[[0-?]*[ -/]*[@-~]|\][^\x07\x1b]*(\x07|\x1b\\)|[@-Z\\^_=>78])", "", raw)

    def wait_for(self, needle, timeout=10.0, *, start=0):
        if not needle or timeout <= 0:
            raise ValueError("wait_for needs nonempty output and a positive timeout")
        deadline = time.monotonic() + timeout
        while needle not in (self.output[start:] if isinstance(needle, bytes) else self.text(start)):
            self._check_output()
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise ProcessTimeout(f"terminal output did not contain {needle!r}")
            if not self.running() and self.reader and not self.reader.is_alive():
                raise AssertionError(f"terminal ended before {needle!r}")
            time.sleep(min(0.05, remaining))
        self._check_output()

    def settle(self, seconds=0.3):
        time.sleep(seconds)
        self._check_output()

    def send(self, data, timeout=5.0):
        if self._closed or timeout <= 0:
            raise ValueError("terminal is closed or timeout is invalid")
        failure = []
        def write():
            try:
                offset = 0
                while offset < len(data):
                    written = wintypes.DWORD()
                    chunk = data[offset:offset + 4096]
                    check(kernel32.WriteFile(self.input, chunk, len(chunk), ctypes.byref(written), None))
                    if not written.value:
                        raise OSError("zero-byte ConPTY write")
                    offset += written.value
            except BaseException as exc:
                failure.append(exc)
        writer = threading.Thread(target=write, daemon=True)
        writer.start()
        writer.join(timeout)
        if writer.is_alive():
            self.close()
            writer.join(5)
            raise ProcessTimeout("ConPTY input write timed out")
        if failure:
            raise failure[0]
        return True

    def resize(self, cols, rows):
        if self._closed or not self.console or not (1 <= cols <= 32767 and 1 <= rows <= 32767):
            raise ValueError("invalid terminal size or closed console")
        result = kernel32.ResizePseudoConsole(self.console, wintypes._COORD(cols, rows))
        if result != 0:
            raise OSError(f"ResizePseudoConsole failed: {result & 0xFFFFFFFF:#x}")

    def running(self):
        if not self.process.hProcess:
            return False
        result = kernel32.WaitForSingleObject(self.process.hProcess, 0)
        if result not in (0, WAIT_TIMEOUT):
            raise ctypes.WinError(ctypes.get_last_error())
        return result == WAIT_TIMEOUT

    def wait_exit(self, timeout=5.0):
        if timeout <= 0:
            raise ValueError("timeout must be positive")
        try:
            result = kernel32.WaitForSingleObject(self.process.hProcess, int(timeout * 1000))
            if result == WAIT_TIMEOUT:
                raise ProcessTimeout(f"ConPTY process exceeded {timeout}s")
            if result != 0:
                raise ctypes.WinError(ctypes.get_last_error())
            code = wintypes.DWORD()
            check(kernel32.GetExitCodeProcess(self.process.hProcess, ctypes.byref(code)))
        finally:
            self.close()
        self._check_output()
        return code.value

    def expect_exit(self, name, timeout=5.0):
        code = self.wait_exit(timeout)
        assert code == 0, f"{name}: exit code {code:#x}"

    def close_window(self):
        """Deliver a real terminal-window close; the concurrent reader continues draining output."""
        with self._close_lock:
            console, self.console = self.console, None
            if console:
                self._console_closer = threading.Thread(
                    target=kernel32.ClosePseudoConsole, args=(console,), daemon=True)
                self._console_closer.start()
            closer = self._console_closer
        if closer:
            closer.join(5)
            if closer.is_alive():
                raise ProcessTimeout("ClosePseudoConsole did not finish")

    def close(self):
        if self._closed:
            return
        self._closed = True
        try:
            if self.running():
                check(kernel32.TerminateProcess(self.process.hProcess, 99))
                if kernel32.WaitForSingleObject(self.process.hProcess, 5000) != 0:
                    raise ProcessTimeout("could not reap the ConPTY process")
        finally:
            try:
                self.close_window()
                if self.reader:
                    self.reader.join(5)
                    if self.reader.is_alive():
                        raise ProcessTimeout("ConPTY output reader did not finish")
            finally:
                for handle in (self.input, self.output_pipe, self.process.hProcess, self.process.hThread):
                    if handle:
                        kernel32.CloseHandle(handle)
                if self._attributes_initialized:
                    kernel32.DeleteProcThreadAttributeList(self.attributes)
                self.root.cleanup()
