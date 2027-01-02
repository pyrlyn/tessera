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
import signatures
from proof import MISSING, EXPECTED_FAMILIES, NATIVE_NAMES, PROJECTS, VERSION, behavior, digest, validate_resolved_report, ROOT
from types import SimpleNamespace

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
            # Synthetic receipt shape only; not a cryptographic verification.
            signed = {name: {"payload_sha256": root[name], "signature_sha256": root[name + ".asc"],
                             "signer_fingerprint": signatures.FINGERPRINT, "primary_fingerprint": signatures.FINGERPRINT,
                             "hash_algorithm": "8", "signature_class": "00", "created": signatures.KEY_CREATED, "expires": 0}
                      for name in signatures.signature_pairs(root, target)}
            sig_file = path / "signature-receipt.json"
            sig_file.write_text(json.dumps(signatures.signature_receipt(stage, WORKFLOW, signed)))
            if target in aggregate.RUNTIME:
                reports, graphs = {}, {}
                native_target = aggregate.RUNTIME[target]
                for project in PROJECTS:
                    lines = [f"configuration=fixture target={NATIVE_NAMES[native_target]} version={VERSION}"]
                    for module in sorted(EXPECTED_FAMILIES[project]):
                        root_id = f"io.github.pyrlyn:{module}:{VERSION}"
                        target_id = f"io.github.pyrlyn:{module}-{target}:{VERSION}"
                        lines += [f"selected {root_id} -> {root_id}",
                                  f"variant {target_id} platform=native target={NATIVE_NAMES[native_target]} usage=kotlin-api attributes_sha256=" + "a" * 64,
                                  f"artifact {target_id} {module}.klib sha256=" + "b" * 64]
                    text = "\n".join(sorted(lines)) + "\n"
                    report = path / f"{project}-resolved.txt"
                    report.write_bytes(text.encode())
                    graphs[project] = digest(report)
                    reports[project] = validate_resolved_report(text, project, native_target, root)
                results = []
                for case, exit_code, stdout, stderr in (
                    ("cli-success", 0, b"hello:Ada\n", b""),
                    ("cli-help", 0, b"Usage: fixture\n", b""),
                    ("cli-invalid", 2, b"", b"error: fixture\n"),
                    ("cli-version", 0, VERSION.encode() + b"\n", b""),
                    ("snapshot-positive", 0, b"TESSERA_TEST_CONSUMER_OK\n", b""),
                    ("snapshot-missing", 1, b"", b"missing\n"),
                    ("snapshot-changed", 1, b"", b"changed\n"),
                ):
                    results.append(behavior(case, SimpleNamespace(returncode=exit_code, stdout=stdout, stderr=stderr)))
                executable_suffix = ".exe" if target == "mingwx64" else ".kexe"
                native = {"kind": "tessera-native-execution", "candidate": fetch.HEAD, "tree": fetch.TREE,
                          "version": VERSION, "deployment_id": fetch.DEPLOYMENT, "target": native_target,
                          "workflow": WORKFLOW, "executables": {name + executable_suffix: "d" * 64 for name in PROJECTS},
                          "results": results, "golden_sha256": digest(ROOT / "test-consumer/snapshots/red-ok.snap"),
                          "golden_unchanged": True, "missing_golden_created": False,
                          "failure_artifacts": {"missing.actual.snap": "e" * 64, "red-ok.actual.snap": "f" * 64}}
                native_file = path / "native-execution.json"
                native_file.write_text(json.dumps(native))
                proof = {"kind": "tessera-maven-consumer-proof", "mode": "staged", "candidate": fetch.HEAD,
                         "tree": fetch.TREE, "version": fetch.VERSION, "deployment_id": fetch.DEPLOYMENT,
                         "target": aggregate.RUNTIME[target], "status": "passed", "workflow": WORKFLOW,
                         "same_klib_bytes_as_stage": True, "resolved_graph_sha256": graphs, "resolved_klib_sha256": reports,
                         "signature_receipt_sha256": digest(sig_file),
                         "signature_key_fingerprint": signatures.FINGERPRINT, "signature_key_sha256": signatures.KEY_SHA256,
                         "native_execution_sha256": digest(native_file), "negative": {"verified_missing": True, "version": MISSING, "exit": 1,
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

    def test_signature_receipt_missing_wrong_or_tampered_rejected(self):
        for change in ("missing", "wrong-signer", "wrong-primary", "payload", "asc", "extra", "attempt", "verifier-commit", "verifier-tree", "proof-hash"):
            with self.subTest(change=change), tempfile.TemporaryDirectory() as tmp:
                directory = pathlib.Path(tmp)
                self.fixture(directory)
                folder = self.artifact_path(directory, "linuxx64")
                sig_file = folder / "signature-receipt.json"
                if change == "missing":
                    sig_file.unlink()
                elif change == "proof-hash":
                    proof = folder / "proof.json"
                    data = json.loads(proof.read_text()); data["signature_receipt_sha256"] = "0" * 64
                    proof.write_text(json.dumps(data))
                else:
                    data = json.loads(sig_file.read_text())
                    key = next(iter(data["signatures"]))
                    if change == "wrong-signer":
                        data["signatures"][key]["signer_fingerprint"] = "0" * 40
                    elif change == "wrong-primary":
                        data["signatures"][key]["primary_fingerprint"] = "0" * 40
                    elif change == "payload":
                        data["signatures"][key]["payload_sha256"] = "0" * 64
                    elif change == "asc":
                        data["signatures"][key]["signature_sha256"] = "0" * 64
                    elif change == "extra":
                        data["signatures"]["extra"] = data["signatures"][key]
                    elif change == "verifier-commit":
                        data["verifier_commit"] = "0" * 40
                    elif change == "verifier-tree":
                        data["verifier_tree"] = "0" * 40
                    else:
                        data["workflow"]["run_attempt"] = "1"
                    sig_file.write_text(json.dumps(data))
                    # Even a self-consistent proof hash cannot make false signature claims pass.
                    proof = folder / "proof.json"
                    value = json.loads(proof.read_text()); value["signature_receipt_sha256"] = digest(sig_file)
                    proof.write_text(json.dumps(value))
                with self.assertRaises(fetch.VerificationError):
                    aggregate.aggregate(directory, WORKFLOW)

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

    def test_missing_native_execution_receipt_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = pathlib.Path(tmp)
            self.fixture(directory)
            (self.artifact_path(directory, "linuxx64") / "native-execution.json").unlink()
            with self.assertRaises(fetch.VerificationError):
                aggregate.aggregate(directory, WORKFLOW)

    def test_tampered_native_execution_receipt_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            directory = pathlib.Path(tmp)
            self.fixture(directory)
            (self.artifact_path(directory, "linuxx64") / "native-execution.json").write_text("{}")
            with self.assertRaises(fetch.VerificationError):
                aggregate.aggregate(directory, WORKFLOW)

    def test_missing_or_tampered_resolved_report_and_extra_artifact_rejected(self):
        for change in ("missing-report", "tampered-report", "empty-klibs", "wrong-case", "raw-output", "extra-file", "metadata-extra", "symlink"):
            with self.subTest(change=change), tempfile.TemporaryDirectory() as tmp:
                directory = pathlib.Path(tmp)
                self.fixture(directory)
                folder = self.artifact_path(directory, "linuxx64")
                if change == "missing-report":
                    (folder / "cli-consumer-resolved.txt").unlink()
                elif change == "tampered-report":
                    (folder / "cli-consumer-resolved.txt").write_text("tampered")
                elif change == "empty-klibs":
                    proof = folder / "proof.json"
                    data = json.loads(proof.read_text()); data["resolved_klib_sha256"]["cli-consumer"] = {}
                    proof.write_text(json.dumps(data))
                elif change == "wrong-case":
                    native = folder / "native-execution.json"
                    data = json.loads(native.read_text()); data["results"].pop()
                    native.write_text(json.dumps(data))
                    proof = folder / "proof.json"
                    data = json.loads(proof.read_text()); data["native_execution_sha256"] = digest(native)
                    proof.write_text(json.dumps(data))
                elif change == "raw-output":
                    native = folder / "native-execution.json"
                    data = json.loads(native.read_text()); data["results"][0]["stdout"]["raw"] = "not allowed"
                    native.write_text(json.dumps(data))
                    proof = folder / "proof.json"
                    data = json.loads(proof.read_text()); data["native_execution_sha256"] = digest(native)
                    proof.write_text(json.dumps(data))
                elif change == "extra-file":
                    (folder / "unexpected.txt").write_text("extra")
                elif change == "metadata-extra":
                    (self.artifact_path(directory, "linuxarm64") / "unexpected.txt").write_text("extra")
                else:
                    original = folder / "native-execution.json"
                    original.unlink()
                    original.symlink_to(folder / "proof.json")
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
