"""Synthetic Gradle diagnostics: a missing coordinate is not a transport failure."""
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
from identity import VerificationError
from proof import MISSING, VERSION, GROUP_PATH, artifact_map, negative_resolution, validate_resolved_report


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

    def test_duplicate_artifact_record_is_rejected(self):
        row = "artifact io.github.pyrlyn:tessera-cli-linuxx64:0.1.0-rc.4 tessera-cli.klib sha256="
        with self.assertRaises((VerificationError, AssertionError)):
            artifact_map(row + "a" * 64 + "\n" + row + "b" * 64 + "\n")

    def test_resolved_report_exact_map_and_no_control_records(self):
        component = f"io.github.pyrlyn:tessera-cli-linuxx64:{VERSION}"
        root = f"io.github.pyrlyn:tessera-cli:{VERSION}"
        stage = {f"{GROUP_PATH.as_posix()}/tessera-cli-linuxx64/{VERSION}/tessera-cli-linuxx64-{VERSION}.klib": "b" * 64}
        config = f"configuration=fixture target=linux_x64 version={VERSION}"
        selected = f"selected {root} -> {root}"
        variant = f"variant {component} platform=native target=linux_x64 usage=kotlin-api attributes_sha256=" + "a" * 64
        artifact = f"artifact {component} tessera-cli.klib sha256=" + "b" * 64
        rows = [config, selected, variant, artifact]
        report = "\n".join(sorted(rows)) + "\n"
        self.assertEqual(len(validate_resolved_report(report, "cli-consumer", "linuxX64", stage)), 1)
        for changed in (rows + [artifact], [config, selected, artifact],
                        [config, selected, variant.replace("target=linux_x64", "target=linux_arm64"), artifact],
                        [config, selected, variant, artifact.replace("tessera-cli.klib", "tessera-\x1bcli.klib")],
                        [config, selected, variant, artifact + " extra"],
                        [config, selected, variant, artifact.replace("b" * 64, "c" * 64)]):
            with self.subTest(rows=changed), self.assertRaises(VerificationError):
                validate_resolved_report("\n".join(sorted(changed)) + "\n", "cli-consumer", "linuxX64", stage)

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
