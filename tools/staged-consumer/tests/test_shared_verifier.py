"""Consumer pin integrity; cryptography belongs to pyrlyn/ci."""
import pathlib
import shutil
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import shared_verifier
import signatures
from identity import VerificationError


class SharedVerifierTests(unittest.TestCase):
    def test_actual_public_key(self):
        with tempfile.TemporaryDirectory() as home:
            signatures.shared.PinnedGpg(pathlib.Path(home), signatures.shared.MAVEN_OWNER_KEY)

    def test_prepare_exact_git_identity_and_blob_rejections(self):
        original = shared_verifier.verified(shared_verifier.destination())
        source = shared_verifier.pin()
        for case in ("valid", "wrong-commit", "wrong-tree", "wrong-blob"):
            with self.subTest(case=case), tempfile.TemporaryDirectory() as work:
                root = pathlib.Path(work) / "verifier"
                calls = []

                def git(cwd, *args):
                    calls.append(args)
                    if args[0] in ("init", "fetch"):
                        return b""
                    if args == ("rev-parse", "FETCH_HEAD"):
                        return (("0" * 40 if case == "wrong-commit" else source["commit"]) + "\n").encode()
                    if args == ("rev-parse", "FETCH_HEAD^{tree}"):
                        return (("0" * 40 if case == "wrong-tree" else source["tree"]) + "\n").encode()
                    if args[0] == "show":
                        name = args[1].split("/")[-1]
                        return b"tampered" if case == "wrong-blob" else (original / name).read_bytes()
                    self.fail("unexpected Git operation")

                with patch.object(shared_verifier, "destination", return_value=root), \
                        patch.object(shared_verifier, "git", side_effect=git):
                    if case == "valid":
                        shared_verifier.prepare()
                        self.assertEqual(shared_verifier.verified(root), root)
                    else:
                        with self.assertRaises(VerificationError):
                            shared_verifier.prepare()
                    self.assertIn(("fetch", "--no-tags", "--depth=1", source["repository"], source["commit"]), calls)
                    if case in ("wrong-commit", "wrong-tree"):
                        self.assertFalse(any(call[0] == "show" for call in calls))

    def test_reject_changed_missing_extra_and_symlink_files(self):
        original = shared_verifier.verified(shared_verifier.destination())
        for case in ("changed", "missing", "extra", "symlink"):
            with self.subTest(case=case), tempfile.TemporaryDirectory() as work:
                root = pathlib.Path(work) / "verifier"
                shutil.copytree(original, root)
                item = root / "pinned_gpg.py"
                if case == "changed":
                    item.write_bytes(b"tampered")
                elif case == "missing":
                    item.unlink()
                elif case == "extra":
                    (root / "unexpected.py").write_bytes(b"extra")
                else:
                    item.unlink()
                    item.symlink_to(original / "pinned_gpg.py")
                with self.assertRaises(VerificationError):
                    shared_verifier.verified(root)


if __name__ == "__main__":
    unittest.main()
