#!/usr/bin/env python3
"""End-to-end smoke test of the Windows terminal backend: runs the hello example in a pseudoconsole (ConPTY).

Usage: python tools/conpty_smoke.py [path\\to\\hello.exe]

Build the binary first: gradlew :examples:hello:linkDebugExecutableMingwX64
Windows 10 1809 or later. Only the Python standard library is used. The counterpart for macOS and Linux is
pty_smoke.py.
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

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_BINARY = os.path.join(ROOT, "examples", "hello", "build", "bin", "mingwX64", "debugExecutable", "hello.exe")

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


class Session:
    """The binary running in a pseudoconsole; the test plays the terminal window."""

    def __init__(self, binary, *arguments, cols=80, rows=24):
        console_in, self.input = pipe()
        self.output_pipe, console_out = pipe()
        self.console = ctypes.c_void_p()
        result = kernel32.CreatePseudoConsole(
            wintypes._COORD(cols, rows), console_in, console_out, 0, ctypes.byref(self.console))
        if result != 0:
            raise OSError(f"CreatePseudoConsole failed: {result & 0xFFFFFFFF:#x}")
        kernel32.CloseHandle(console_in)
        kernel32.CloseHandle(console_out)

        size = ctypes.c_size_t()
        kernel32.InitializeProcThreadAttributeList(None, 1, 0, ctypes.byref(size))
        self.attributes = ctypes.create_string_buffer(size.value)
        check(kernel32.InitializeProcThreadAttributeList(self.attributes, 1, 0, ctypes.byref(size)))
        check(kernel32.UpdateProcThreadAttribute(
            self.attributes, 0, PROC_THREAD_ATTRIBUTE_PSEUDOCONSOLE, self.console, ctypes.sizeof(ctypes.c_void_p),
            None, None))
        startup = StartupInfoEx()
        startup.StartupInfo.cb = ctypes.sizeof(StartupInfoEx)
        # Without this the child gets this script's own standard handles when they are redirected, as in CI.
        startup.StartupInfo.dwFlags = STARTF_USESTDHANDLES
        startup.StartupInfo.hStdInput = INVALID_HANDLE_VALUE
        startup.StartupInfo.hStdOutput = INVALID_HANDLE_VALUE
        startup.StartupInfo.hStdError = INVALID_HANDLE_VALUE
        startup.lpAttributeList = ctypes.cast(self.attributes, ctypes.c_void_p)
        self.process = ProcessInformation()
        command = ctypes.create_unicode_buffer(subprocess.list2cmdline([binary, *arguments]))
        check(kernel32.CreateProcessW(
            None, command, None, None, False, EXTENDED_STARTUPINFO_PRESENT | CREATE_UNICODE_ENVIRONMENT,
            None, None, ctypes.byref(startup), ctypes.byref(self.process)))

        self.output = bytearray()
        self.reader = threading.Thread(target=self._read, daemon=True)
        self.reader.start()

    def _read(self):
        buffer = ctypes.create_string_buffer(65536)
        count = wintypes.DWORD()
        while kernel32.ReadFile(self.output_pipe, buffer, len(buffer), ctypes.byref(count), None) and count.value:
            self.output.extend(buffer.raw[:count.value])

    def text(self, start=0):
        """The output from [start] on without escape sequences."""
        raw = bytes(self.output[start:]).decode("utf-8", "replace")
        return re.sub(r"\x1b(\[[0-?]*[ -/]*[@-~]|\][^\x07\x1b]*(\x07|\x1b\\)|[@-Z\\^_=>78])", "", raw)

    def wait_for(self, needle, start=0, timeout=10.0):
        deadline = time.monotonic() + timeout
        while needle not in self.text(start):
            if time.monotonic() > deadline:
                raise AssertionError(f"timed out waiting for {needle!r}; output: {bytes(self.output[start:][-600:])!r}")
            time.sleep(0.05)

    def send(self, data):
        written = wintypes.DWORD()
        check(kernel32.WriteFile(self.input, data, len(data), ctypes.byref(written), None))

    def resize(self, cols, rows):
        result = kernel32.ResizePseudoConsole(self.console, wintypes._COORD(cols, rows))
        assert result == 0, f"ResizePseudoConsole failed: {result & 0xFFFFFFFF:#x}"

    def running(self):
        return kernel32.WaitForSingleObject(self.process.hProcess, 0) == WAIT_TIMEOUT

    def expect_exit(self, name, timeout=5.0):
        try:
            if kernel32.WaitForSingleObject(self.process.hProcess, int(timeout * 1000)) == WAIT_TIMEOUT:
                kernel32.TerminateProcess(self.process.hProcess, 99)
                raise AssertionError(f"{name}: still running after {timeout}s; output: {bytes(self.output[-300:])!r}")
            code = wintypes.DWORD()
            check(kernel32.GetExitCodeProcess(self.process.hProcess, ctypes.byref(code)))
            assert code.value == 0, f"{name}: exit code {code.value:#x}; output: {bytes(self.output[-300:])!r}"
        finally:
            self.close_window()
            self.reader.join(5)
            for handle in (self.input, self.output_pipe, self.process.hProcess, self.process.hThread):
                kernel32.CloseHandle(handle)

    def close_window(self):
        """Like the X of a terminal window: every process on the console gets CTRL_CLOSE_EVENT."""
        console, self.console = self.console, None
        if console:
            kernel32.ClosePseudoConsole(console)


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
        subprocess.run([binary, f"--snapshot={path}", f"--size={cols}x{rows}"], check=True)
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
        except (AssertionError, OSError) as e:
            failed += 1
            print(f"FAIL {scenario.__name__}: {e}")
    print("all passed" if failed == 0 else f"{failed} failed")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
