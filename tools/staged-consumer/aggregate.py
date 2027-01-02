"""Aggregate only public hash/behavior receipts; no Central requests or artifacts."""
import argparse
import hashlib
import json
import pathlib
import re

from fetch import DEPLOYMENT, GROUP_PATH, HEAD, MODULES, PURLS, TARGETS, TREE, VERSION, relative
from identity import current_workflow, require, strict_json, validate_workflow
from proof import MISSING

ARTIFACT_NAMES = {"linuxx64": "linux-x64", "macosarm64": "macos-arm64", "macosx64": "macos-x64",
                  "mingwx64": "windows-x64", "linuxarm64": "linux-arm64-metadata"}
RUNTIME = {"linuxx64": "linuxX64", "macosarm64": "macosArm64", "macosx64": "macosX64", "mingwx64": "mingwX64"}


def aggregate(directory, workflow):
    workflow = validate_workflow(workflow)
    receipts = {}
    roots = None
    for file in sorted(directory.glob("*/stage-receipt.json")):
        require(file.is_file() and not file.is_symlink(), "invalid stage receipt")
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
        if target in RUNTIME:
            require(paired.is_file() and not paired.is_symlink(), "native consumer proof missing")
            proof = strict_json(paired.read_bytes())
            require(proof.get("kind") == "tessera-maven-consumer-proof" and proof.get("mode") == "staged" and
                    proof.get("candidate") == HEAD and proof.get("tree") == TREE and
                    proof.get("version") == VERSION and proof.get("deployment_id") == DEPLOYMENT and
                    proof.get("target") == RUNTIME[target] and proof.get("status") == "passed" and
                    validate_workflow(proof.get("workflow")) == workflow and
                    proof.get("same_klib_bytes_as_stage") is True and proof.get("negative", {}).get("verified_missing") is True and
                    proof.get("stage_manifest_sha256") == hashlib.sha256(json.dumps(manifest, sort_keys=True).encode()).hexdigest(),
                    "native proof identity or result mismatch")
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
        receipts[target] = {"file_count": len(manifest), "native_consumer": target in RUNTIME}
    require(set(receipts) == set(TARGETS), "missing target receipt")
    return {"deployment_id": DEPLOYMENT, "candidate": HEAD, "tree": TREE, "version": VERSION,
            "status": "four-native-consumers-and-five-target-metadata", "workflow": workflow,
            "targets": receipts, "linuxarm64_runtime": "not run: Linux ARM64 is not a supported Kotlin/Native compiler host",
            "publication": "not authorized by this proof", "trusted_public_key_verification": "not performed"}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory", type=pathlib.Path)
    print(json.dumps(aggregate(parser.parse_args().directory, current_workflow()), indent=2, sort_keys=True))
