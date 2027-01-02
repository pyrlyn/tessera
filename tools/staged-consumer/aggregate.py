"""Aggregate only public hash/behavior receipts; no Central requests or artifacts."""
import argparse
import hashlib
import json
import pathlib
import re

from fetch import DEPLOYMENT, GROUP_PATH, HEAD, MODULES, PURLS, TARGETS, TREE, VERSION, relative
from identity import current_workflow, require, strict_json, validate_workflow
from proof import MISSING, PROJECTS, digest, validate_native_receipt, validate_resolved_report
from signatures import FINGERPRINT, KEY_SHA256, validate_signature_receipt

ARTIFACT_NAMES = {"linuxx64": "linux-x64", "macosarm64": "macos-arm64", "macosx64": "macos-x64",
                  "mingwx64": "windows-x64", "linuxarm64": "linux-arm64-metadata"}
RUNTIME = {"linuxx64": "linuxX64", "macosarm64": "macosArm64", "macosx64": "macosX64", "mingwx64": "mingwX64"}


def aggregate(directory, workflow):
    workflow = validate_workflow(workflow)
    receipts = {}
    roots = None
    expected_folders = {f"tessera-stage-{workflow['run_id']}-{workflow['run_attempt']}-{name}"
                        for name in ARTIFACT_NAMES.values()}
    require(directory.is_dir() and not directory.is_symlink(), "invalid receipt directory")
    folders = list(directory.iterdir())
    require({folder.name for folder in folders} == expected_folders and
            all(folder.is_dir() and not folder.is_symlink() for folder in folders), "unexpected receipt folders")
    for folder in sorted(folders):
        file = folder / "stage-receipt.json"
        require(file.is_file() and not file.is_symlink() and file.stat().st_size <= 4 * 1024 * 1024, "invalid stage receipt")
        data = strict_json(file.read_bytes())
        target = data.get("target")
        require(target in TARGETS and target not in receipts, "unexpected or duplicate stage target")
        require(file.parent.name == f"tessera-stage-{workflow['run_id']}-{workflow['run_attempt']}-{ARTIFACT_NAMES[target]}",
                "artifact name does not match current run attempt")
        require(data.get("kind") == "tessera-central-validated-stage" and
                data.get("deployment_id") == DEPLOYMENT and data.get("state") == "VALIDATED" and
                data.get("candidate") == HEAD and data.get("tree") == TREE and
                data.get("version") == VERSION and data.get("expected_purls") == sorted(PURLS) and
                validate_workflow(data.get("workflow")) == workflow,
                "stage receipt identity mismatch")
        manifest = data.get("artifact_sha256")
        require(isinstance(manifest, dict) and manifest and all(re.fullmatch(r"[0-9a-f]{64}", h) for h in manifest.values()),
                "invalid stage manifest")
        allowed = {*MODULES, *(f"{module}-{target}" for module in MODULES)}
        for name in manifest:
            matches = [a for a in allowed if name.startswith(f"{GROUP_PATH.as_posix()}/{a}/{VERSION}/{a}-{VERSION}")]
            require(len(matches) == 1, "unexpected stage manifest path")
            artifact = matches[0]
            prefix = f"{GROUP_PATH.as_posix()}/{artifact}/{VERSION}/{artifact}-{VERSION}"
            require(name == relative(artifact, name[len(prefix):]), "invalid stage manifest suffix")
        for artifact in allowed:
            primary = ".jar" if artifact in MODULES else ".klib"
            for suffix in (".pom", ".module", primary):
                for trailer in ("", ".asc", ".sha1", ".md5"):
                    require(relative(artifact, suffix + trailer) in manifest, "incomplete component manifest")
        root_paths = {k: v for k, v in manifest.items() if any(k.startswith(f"{GROUP_PATH.as_posix()}/{m}/{VERSION}/") for m in MODULES)}
        require(root_paths and (roots is None or roots == root_paths), "shared root staged artifacts differ")
        roots = root_paths
        paired = file.parent / "proof.json"
        expected_files = {"stage-receipt.json", "signature-receipt.json"}
        if target in RUNTIME:
            expected_files |= {"proof.json", "native-execution.json", *(f"{name}-resolved.txt" for name in PROJECTS)}
        actual_files = list(folder.iterdir())
        require({p.name for p in actual_files} == expected_files and all(p.is_file() and not p.is_symlink() and
                p.stat().st_size <= 4 * 1024 * 1024 for p in actual_files), "missing, extra or invalid proof artifact files")
        signature_file = folder / "signature-receipt.json"
        signature_data = strict_json(signature_file.read_bytes())
        validate_signature_receipt(signature_data, data, workflow)
        if target in RUNTIME:
            require(paired.is_file() and not paired.is_symlink(), "native consumer proof missing")
            proof = strict_json(paired.read_bytes())
            require(proof.get("kind") == "tessera-maven-consumer-proof" and proof.get("mode") == "staged" and
                    proof.get("candidate") == HEAD and proof.get("tree") == TREE and
                    proof.get("version") == VERSION and proof.get("deployment_id") == DEPLOYMENT and
                    proof.get("target") == RUNTIME[target] and proof.get("status") == "passed" and
                    validate_workflow(proof.get("workflow")) == workflow and
                    proof.get("signature_receipt_sha256") == digest(signature_file) and
                    proof.get("signature_key_fingerprint") == FINGERPRINT and proof.get("signature_key_sha256") == KEY_SHA256 and
                    proof.get("same_klib_bytes_as_stage") is True and proof.get("negative", {}).get("verified_missing") is True and
                    proof.get("stage_manifest_sha256") == hashlib.sha256(json.dumps(manifest, sort_keys=True).encode()).hexdigest(),
                    "native proof identity or result mismatch")
            expected_graphs = proof.get("resolved_graph_sha256")
            expected_klibs = proof.get("resolved_klib_sha256")
            require(isinstance(expected_graphs, dict) and set(expected_graphs) == set(PROJECTS) and
                    isinstance(expected_klibs, dict) and set(expected_klibs) == set(PROJECTS), "missing resolved proof maps")
            for project in PROJECTS:
                report = folder / f"{project}-resolved.txt"
                require(digest(report) == expected_graphs[project], "resolved graph receipt hash mismatch")
                actual_klibs = validate_resolved_report(report.read_bytes().decode("utf-8", errors="strict"),
                                                        project, RUNTIME[target], manifest)
                require(actual_klibs == expected_klibs[project], "resolved KLIB proof map mismatch")
            native = folder / "native-execution.json"
            require(digest(native) == proof.get("native_execution_sha256"), "native execution receipt hash mismatch")
            validate_native_receipt(strict_json(native.read_bytes()), RUNTIME[target], workflow)
            negative = proof.get("negative", {})
            searched = negative.get("searched_locations", {})
            require(negative.get("version") == MISSING and isinstance(negative.get("exit"), int) and
                    negative["exit"] != 0 and isinstance(searched, dict) and
                    set(searched) == {"tessera-cli", "tessera-test"}, "missing negative coordinate/location evidence")
            for module, locations in searched.items():
                prefix = f"staged-file:{GROUP_PATH.as_posix()}/{module}/{MISSING}/{module}-{MISSING}"
                require(isinstance(locations, list) and locations and
                        all(location in {prefix + ".pom", prefix + ".module"} for location in locations),
                        "invalid negative lookup receipt")
        else:
            require(not paired.exists(), "metadata-only Linux ARM64 must not claim native consumer proof")
        receipts[target] = {"file_count": len(manifest), "native_consumer": target in RUNTIME,
                            "verified_signatures": len(signature_data["signatures"]),
                            "signature_receipt_sha256": digest(signature_file)}
    require(set(receipts) == set(TARGETS), "missing target receipt")
    return {"deployment_id": DEPLOYMENT, "candidate": HEAD, "tree": TREE, "version": VERSION,
            "status": "four-native-consumers-and-five-target-metadata", "workflow": workflow,
            "targets": receipts, "linuxarm64_runtime": "not run: Linux ARM64 is not a supported Kotlin/Native compiler host",
            "publication": "not authorized by this proof", "trusted_public_key_verification": "verified pinned signer",
            "signing_key_fingerprint": FINGERPRINT, "signing_key_sha256": KEY_SHA256}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=pathlib.Path)
    print(json.dumps(aggregate(parser.parse_args().directory, current_workflow()), indent=2, sort_keys=True))
