"""Synthetic Gradle diagnostics: a missing coordinate is not a transport failure."""
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from identity import VerificationError
from proof import MISSING, negative_resolution


def missing_lines(base):
    return "\n".join(f"Could not find io.github.pyrlyn:{module}:{MISSING}.\nSearched in the following locations:\n  - {base}/io/github/pyrlyn/{module}/{MISSING}/{module}-{MISSING}.pom"
                     for module in ("tessera-cli", "tessera-test"))


class NegativeTests(unittest.TestCase):
    def test_staged_exact_locations_and_file_uri_normalization(self):
        with tempfile.TemporaryDirectory() as directory:
            stage = pathlib.Path(directory) / "stage with spaces"
            text = missing_lines(stage.as_uri().replace("file:///", "file:/"))
            result = negative_resolution(text, "staged", stage)
            self.assertEqual(set(result), {"tessera-cli", "tessera-test"})
            self.assertTrue(all(v[0].startswith("staged-file:io/github/pyrlyn/") for v in result.values()))

    def test_central_exact_locations(self):
        result = negative_resolution(missing_lines("https://repo.maven.apache.org/maven2"), "central", None)
        self.assertTrue(all(v[0].startswith("https://repo.maven.apache.org/maven2/") for v in result.values()))

    def test_missing_without_search_and_wrong_repo_rejected(self):
        with tempfile.TemporaryDirectory() as directory:
            stage = pathlib.Path(directory) / "stage"
            misses = "\n".join(f"Could not find io.github.pyrlyn:{module}:{MISSING}." for module in ("tessera-cli", "tessera-test"))
            for text in (misses, missing_lines("https://repo.maven.apache.org/maven2"),
                         missing_lines((stage.parent / "other").as_uri()),
                         missing_lines(stage.as_uri()).replace(".pom", ".jar")):
                with self.subTest(text=text), self.assertRaises(VerificationError):
                    negative_resolution(text, "staged", stage)
        with self.assertRaises(VerificationError):
            negative_resolution(missing_lines("https://untrusted.invalid/maven2"), "central", None)

    def test_network_and_auth_failure_not_missing_proof(self):
        good = missing_lines("https://repo.maven.apache.org/maven2")
        for tail in ("Could not GET https://example.invalid", "Received status code 403", "PKIX path building failed", "connect timed out", "EXTERNAL_TESSERA_OK"):
            with self.subTest(tail=tail), self.assertRaises(VerificationError):
                negative_resolution(good + "\n" + tail, "central", None)


if __name__ == "__main__":
    unittest.main()
