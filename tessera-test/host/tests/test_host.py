import os
import pathlib
import tempfile
import sys
import time
import unittest
import signal
import subprocess
from unittest import mock

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from tessera_test import run_cli, open_terminal, ProcessTimeout, sgr_click
from tessera_test import _kill, _child_exited


class CliTests(unittest.TestCase):
    def test_streams_environment_workdir_and_exit(self):
        code = ("import os,sys; "
                "print(os.getcwd()); print(os.environ['HOME']); print(os.environ['TEST_MARKER']); "
                "print(sys.argv[1]); sys.stdout.buffer.flush(); "
                "sys.stdout.buffer.write(sys.stdin.buffer.read()); "
                "sys.stderr.buffer.write(b'error'); sys.exit(7)")
        result = run_cli([sys.executable, "-u", "-c", code, "with space"],
                         stdin=b"input\x00", env={"TEST_MARKER": "passed"})
        cwd, home, marker, arg, data = result.stdout.splitlines()
        self.assertEqual(pathlib.Path(os.fsdecode(cwd)).resolve(), pathlib.Path(os.fsdecode(home)).resolve())
        self.assertFalse(pathlib.Path(os.fsdecode(cwd)).exists())
        self.assertEqual((marker, arg, data), (b"passed", b"with space", b"input\x00"))
        self.assertEqual(result.stderr, b"error")
        self.assertEqual(result.exit_code, 7)

    def test_timeout_is_not_an_exit_code(self):
        before = time.monotonic()
        with self.assertRaises(ProcessTimeout):
            run_cli([sys.executable, "-c", "import time; time.sleep(20)"], timeout=0.15)
        self.assertLess(time.monotonic() - before, 5)

    def test_large_streams_do_not_deadlock_and_limit_fails(self):
        code = "import sys; sys.stdout.buffer.write(b'x'*100000); sys.stderr.buffer.write(b'y'*100000)"
        result = run_cli([sys.executable, "-c", code])
        self.assertEqual(len(result.stdout), 100000)
        self.assertEqual(len(result.stderr), 100000)
        with self.assertRaises(RuntimeError):
            run_cli([sys.executable, "-c", code], max_output=1024)

    def test_environment_is_allowlisted(self):
        old = os.environ.get("TESSERA_TEST_PARENT_SENTINEL")
        os.environ["TESSERA_TEST_PARENT_SENTINEL"] = "must-not-leak"
        try:
            result = run_cli([sys.executable, "-c",
                              "import os; print(os.getenv('TESSERA_TEST_PARENT_SENTINEL'))"])
            self.assertEqual(result.stdout.splitlines(), [b"None"])
        finally:
            if old is None:
                os.environ.pop("TESSERA_TEST_PARENT_SENTINEL", None)
            else:
                os.environ["TESSERA_TEST_PARENT_SENTINEL"] = old

    @unittest.skipUnless(os.name == "posix", "only POSIX process-group cleanup is supported")
    def test_descendant_cannot_keep_running_after_exit(self):
        with tempfile.TemporaryDirectory() as directory:
            sentinel = pathlib.Path(directory) / "late-write"
            child = "import pathlib,sys,time; time.sleep(0.4); pathlib.Path(sys.argv[1]).write_text('leaked')"
            parent = "import subprocess,sys; subprocess.Popen([sys.executable,'-c',sys.argv[1],sys.argv[2]])"
            result = run_cli([sys.executable, "-c", parent, child, sentinel])
            self.assertEqual(result.exit_code, 0)
            time.sleep(0.6)
            self.assertFalse(sentinel.exists())

    def test_missing_executable_is_a_spawn_error(self):
        with self.assertRaises(FileNotFoundError):
            run_cli([str(pathlib.Path.cwd() / "definitely-not-an-executable")])


@unittest.skipUnless(os.name == "posix" and callable(getattr(os, "waitid", None)),
                     "process-group identity regression needs POSIX waitid(WNOWAIT)")
class GroupCleanupTests(unittest.TestCase):
    def assert_waitable(self, pid, *, exited=False):
        status = os.waitid(os.P_PID, pid, os.WEXITED | os.WNOHANG | os.WNOWAIT)
        if exited:
            self.assertIsNotNone(status)
        return status

    def test_output_limit_preserved_after_zombie_only_group_denial(self):
        calls = []
        children = []
        real_killpg = os.killpg
        real_popen = subprocess.Popen

        def remember_child(*args, **kwargs):
            child = real_popen(*args, **kwargs)
            children.append(child)
            return child

        def zombie_group(pid, sig):
            calls.append((pid, sig))
            if sig == signal.SIGKILL:
                # Model Darwin's denial only after our real child exits. Do not
                # consume its wait status; the leader must remain reserved.
                deadline = time.monotonic() + 5
                while self.assert_waitable(pid) is None:
                    if time.monotonic() >= deadline:
                        self.fail("fixture child did not exit")
                    time.sleep(0.01)
                raise PermissionError("zombie-only process group")
            self.assertEqual(sig, 0)
            with self.assertRaises(ChildProcessError):
                self.assert_waitable(pid)
            # Real absence check after the direct child is reaped.
            return real_killpg(pid, sig)

        try:
            with (
                mock.patch("tessera_test.os.killpg", side_effect=zombie_group),
                mock.patch("tessera_test.subprocess.Popen", side_effect=remember_child),
            ):
                with self.assertRaisesRegex(RuntimeError, "CLI output exceeds the configured limit"):
                    run_cli([sys.executable, "-c", "import sys; sys.stdout.buffer.write(b'x'*100000)"],
                            max_output=1024)
            self.assertEqual(len(children), 1)
            self.assertIsNotNone(children[0].returncode)
        finally:
            # Even the red implementation must not leave our fixture unreaped.
            for child in children:
                child.wait(timeout=5)
        self.assertEqual([sig for _, sig in calls], [signal.SIGKILL, signal.SIGKILL, 0])

    def test_retry_kills_real_descendant_before_reaping_leader(self):
        calls = []
        real_killpg = os.killpg
        with tempfile.TemporaryDirectory() as directory:
            sentinel = pathlib.Path(directory) / "late-write"
            release = pathlib.Path(directory) / "release"
            child = (
                "import pathlib,sys,time\n"
                "gate=pathlib.Path(sys.argv[1]); deadline=time.monotonic()+10\n"
                "while not gate.exists() and time.monotonic()<deadline: time.sleep(0.01)\n"
                "if gate.exists(): pathlib.Path(sys.argv[2]).write_text('leaked')\n"
            )
            parent = "import subprocess,sys; subprocess.Popen([sys.executable,'-c',*sys.argv[1:]])"

            def first_denied(pid, sig):
                calls.append(sig)
                self.assertEqual(sig, signal.SIGKILL)
                self.assert_waitable(pid, exited=True)
                if len(calls) == 1:
                    raise PermissionError("initial group signal denied")
                return real_killpg(pid, sig)

            try:
                with mock.patch("tessera_test.os.killpg", side_effect=first_denied):
                    result = run_cli([sys.executable, "-c", parent, child, release, sentinel])
                self.assertEqual(result.exit_code, 0)
                self.assertEqual(calls, [signal.SIGKILL, signal.SIGKILL])
            finally:
                # A surviving descendant must be able to exit even on failure.
                release.touch()
                time.sleep(0.6)
            self.assertFalse(sentinel.exists())

    def test_timeout_still_kills_live_direct_child_after_group_denial(self):
        calls = []
        real_killpg = os.killpg

        def first_denied(pid, sig):
            calls.append(sig)
            if sig == 0:
                # On Darwin the second group kill may also be denied once
                # the direct child has exited. Only a post-reap probe is safe.
                with self.assertRaises(ChildProcessError):
                    self.assert_waitable(pid)
                return real_killpg(pid, sig)
            self.assertEqual(sig, signal.SIGKILL)
            status = self.assert_waitable(pid)
            if len(calls) == 1:
                self.assertIsNone(status)
                raise PermissionError("initial group signal denied")
            return real_killpg(pid, sig)

        with mock.patch("tessera_test.os.killpg", side_effect=first_denied):
            with self.assertRaises(ProcessTimeout):
                run_cli([sys.executable, "-c", "import time; time.sleep(20)"], timeout=0.15)
        self.assertIn(calls, ([signal.SIGKILL, signal.SIGKILL], [signal.SIGKILL, signal.SIGKILL, 0]))

    def test_persistent_denial_or_recycled_group_is_not_killed_or_accepted(self):
        for probe_denied in (False, True):
            with self.subTest(probe_denied=probe_denied):
                process = subprocess.Popen([sys.executable, "-c", "pass"], start_new_session=True)
                os.waitid(os.P_PID, process.pid, os.WEXITED | os.WNOWAIT)
                calls = []

                def denied(pid, sig):
                    self.assertEqual(pid, process.pid)
                    calls.append(sig)
                    if sig == signal.SIGKILL:
                        self.assert_waitable(pid, exited=True)
                        raise PermissionError("group signal denied")
                    self.assertEqual(sig, 0)
                    with self.assertRaises(ChildProcessError):
                        self.assert_waitable(pid)
                    if probe_denied:
                        raise PermissionError("group still inaccessible")
                    # Model an extant/recycled group. No destructive signal
                    # may follow reaping, even if this probe succeeds.
                    return None

                try:
                    with mock.patch("tessera_test.os.killpg", side_effect=denied):
                        with self.assertRaises(PermissionError):
                            _kill(process)
                    self.assertEqual(process.returncode, 0)
                    self.assertEqual(calls, [signal.SIGKILL, signal.SIGKILL, 0])
                finally:
                    process.wait(timeout=5)

    def test_already_reaped_child_cannot_trigger_group_signal(self):
        process = subprocess.Popen([sys.executable, "-c", "pass"], start_new_session=True)
        self.assertEqual(process.wait(timeout=5), 0)
        with mock.patch("tessera_test.os.killpg") as group_signal:
            with self.assertRaisesRegex(RuntimeError, "reaped before"):
                _kill(process)
        group_signal.assert_not_called()

    def test_legacy_posix_exit_probe_does_not_reap(self):
        process = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(20)"], start_new_session=True)
        try:
            with mock.patch("tessera_test.os.waitid", None):
                self.assertFalse(_child_exited(process))
            os.kill(process.pid, signal.SIGKILL)
            os.waitid(os.P_PID, process.pid, os.WEXITED | os.WNOWAIT)
            with mock.patch("tessera_test.os.waitid", None):
                self.assertTrue(_child_exited(process))
            self.assert_waitable(process.pid, exited=True)
        finally:
            # Direct-child teardown only, after the ownership assertion.
            if process.poll() is None:
                process.kill()
            process.wait(timeout=5)


@unittest.skipUnless(os.name == "posix", "this fixture checks POSIX TTY-specific termios; Windows has actual ConPTY smoke")
class PtyTests(unittest.TestCase):
    def test_terminal_is_real_and_resize_keyboard_mouse_exit(self):
        code = """
import os, sys, tty
assert all(os.isatty(i) for i in (0,1,2))
assert os.path.realpath(os.getcwd()) == os.path.realpath(os.environ['HOME'])
tty.setraw(0)
os.write(1, b'READY')
data = os.read(0, 1)
os.write(2, b'KEY:' + data)
data = b''
while len(data) < len(b'\\x1b[<0;3;4M\\x1b[<0;3;4m'):
    data += os.read(0, 128)
os.write(1, b'MOUSE:' + data.hex().encode())
assert os.read(0,1) == b'r'
size = os.get_terminal_size(0)
os.write(1, f'SIZE:{size.columns}x{size.lines}'.encode())
sys.exit(9)
"""
        with open_terminal([sys.executable, "-u", "-c", code], cols=20, rows=5) as session:
            cwd = pathlib.Path(session.root.name)
            session.wait_for(b"READY")
            self.assertTrue(session.send(b"k"))
            session.wait_for(b"KEY:k")  # stderr is merged into the physical terminal
            mouse = sgr_click(2, 3)
            session.send(mouse)
            session.wait_for(b"MOUSE:" + mouse.hex().encode())
            session.resize(30, 10)
            session.send(b"r")
            session.wait_for(b"SIZE:30x10")
            self.assertEqual(session.wait_exit(), 9)
            self.assertIsNone(session.fd)
            self.assertFalse(cwd.exists())

    def test_timeout_and_context_manager_reap_and_cleanup(self):
        with self.assertRaises(ProcessTimeout):
            with open_terminal([sys.executable, "-u", "-c", "import time; print('READY'); time.sleep(20)"]) as session:
                pid = session.pid
                path = pathlib.Path(session.root.name)
                session.wait_for(b"READY")
                session.wait_for(b"NEVER", timeout=0.1)
        self.assertFalse(path.exists())
        self.assertIsNone(session.fd)
        with self.assertRaises(ProcessLookupError):
            os.kill(pid, 0)

    def test_early_exit_does_not_masquerade_as_success(self):
        with open_terminal([sys.executable, "-u", "-c", "print('early exit')"]) as session:
            with self.assertRaises(AssertionError):
                session.wait_for(b"NEVER", timeout=2)
            self.assertEqual(session.wait_exit(), 0)

    def test_terminal_output_limit_fails_and_cleans_up(self):
        with self.assertRaises(RuntimeError):
            with open_terminal([sys.executable, "-u", "-c", "print('x'*100000)"], max_output=1024) as session:
                session.wait_for(b"NEVER")
        self.assertIsNone(session.fd)

    def test_wait_exit_timeout_cleans_up(self):
        with open_terminal([sys.executable, "-u", "-c", "import time; print('READY'); time.sleep(20)"]) as session:
            session.wait_for(b"READY")
            with self.assertRaises(ProcessTimeout):
                session.wait_exit(timeout=0.1)
            self.assertIsNone(session.fd)


if __name__ == "__main__":
    unittest.main()
