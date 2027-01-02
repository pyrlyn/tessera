"""Receipt identity checks with synthetic artifacts only."""
import hashlib
import json
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import aggregate
import fetch
from proof import MISSING

WORKFLOW = {"source_sha": "a" * 40, "run_id": "123", "run_attempt": "2"}


class AggregateTests(unittest.TestCase):
    def artifact_path(self, directory, target):
        return directory / f"tessera-stage-{WORKFLOW['run_id']}-{WORKFLOW['run_attempt']}-{aggregate.ARTIFACT_NAMES[target]}"

    def fixture(self, directory):
        for target in fetch.TARGETS:
            path = self.artifact_path(directory, target)
            path.mkdir()
            root = {}
            for artifact in (*fetch.MODULES, *(f"{m}-{target}" for m in fetch.MODULES)):
                primary = ".jar" if artifact in fetch.MODULES else ".klib"
                for suffix in (".pom", ".module", primary):
                    for trailer in ("", ".asc", ".sha1", ".md5"):
                        root[fetch.relative(artifact, suffix + trailer)] = "a" * 64 if artifact in fetch.MODULES else "b" * 64
            stage = {"kind": "tessera-central-validated-stage", "deployment_id": fetch.DEPLOYMENT,
                     "state": "VALIDATED", "candidate": fetch.HEAD, "tree": fetch.TREE,
                     "version": fetch.VERSION, "target": target, "expected_purls": sorted(fetch.PURLS), "workflow": WORKFLOW,
                     "artifact_sha256": root}
            (path / "stage-receipt.json").write_text(json.dumps(stage))
            if target in aggregate.RUNTIME:
                proof = {"kind": "tessera-maven-consumer-proof", "mode": "staged", "candidate": fetch.HEAD,
                         "tree": fetch.TREE, "version": fetch.VERSION, "deployment_id": fetch.DEPLOYMENT,
                         "target": aggregate.RUNTIME[target], "status": "passed", "workflow": WORKFLOW,
                         "same_klib_bytes_as_stage": True, "negative": {"verified_missing": True, "version": MISSING, "exit": 1,
                             "searched_locations": {m: [f"staged-file:io/github/pyrlyn/{m}/{MISSING}/{m}-{MISSING}.pom"] for m in ("tessera-cli", "tessera-test")}},
                         "stage_manifest_sha256": hashlib.sha256(json.dumps(root, sort_keys=True).encode()).hexdigest()}
                (path / "proof.json").write_text(json.dumps(proof))

    def test_four_native_and_one_metadata_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = pathlib.Path(tmp)
            self.fixture(directory)
            result = aggregate.aggregate(directory, WORKFLOW)
            self.assertEqual(result["status"], "four-native-consumers-and-five-target-metadata")
            self.assertFalse(result["targets"]["linuxarm64"]["native_consumer"])

    def test_stale_attempt_receipt_is_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = pathlib.Path(tmp)
            self.fixture(directory)
            for receipt in directory.glob("*/*.json"):
                value = json.loads(receipt.read_text())
                value["workflow"] = {"source_sha": "a" * 40, "run_id": "123", "run_attempt": "2"}
                if receipt.parent == self.artifact_path(directory, "macosarm64"):
                    value["workflow"]["run_attempt"] = "1"
                receipt.write_text(json.dumps(value))
            with self.assertRaises(fetch.VerificationError):
                aggregate.aggregate(directory, WORKFLOW)

    def test_duplicate_receipt_and_wrong_artifact_name_rejected(self):
        for change in ("duplicate", "old-name"):
            with tempfile.TemporaryDirectory() as tmp:
                directory = pathlib.Path(tmp)
                self.fixture(directory)
                folder = self.artifact_path(directory, "linuxx64")
                if change == "duplicate":
                    receipt = folder / "stage-receipt.json"
                    receipt.write_text(receipt.read_text().replace('"state": "VALIDATED"', '"state": "PUBLISHED", "state": "VALIDATED"'))
                else:
                    folder.rename(directory / "tessera-stage-123-1-linux-x64")
                with self.assertRaises(fetch.VerificationError):
                    aggregate.aggregate(directory, WORKFLOW)

    def test_mismatched_root_missing_proof_wrong_deployment_fail(self):
        for change in ("root", "missing", "deployment", "fake-arm64-proof", "partial"):
            with self.subTest(change=change), tempfile.TemporaryDirectory() as tmp:
                directory = pathlib.Path(tmp)
                self.fixture(directory)
                receipt = self.artifact_path(directory, "linuxx64") / "stage-receipt.json"
                stage = json.loads(receipt.read_text())
                if change == "root":
                    stage["artifact_sha256"][fetch.relative("tessera-cli", ".pom")] = "c" * 64
                    receipt.write_text(json.dumps(stage))
                elif change == "missing":
                    (self.artifact_path(directory, "linuxx64") / "proof.json").unlink()
                elif change == "deployment":
                    stage["deployment_id"] = "other"
                    receipt.write_text(json.dumps(stage))
                elif change == "partial":
                    del stage["artifact_sha256"][fetch.relative("tessera-cli-linuxx64", ".klib.asc")]
                    receipt.write_text(json.dumps(stage))
                else:
                    (self.artifact_path(directory, "linuxarm64") / "proof.json").write_text("{}")
                with self.assertRaises(fetch.VerificationError):
                    aggregate.aggregate(directory, WORKFLOW)


if __name__ == "__main__":
    unittest.main()
