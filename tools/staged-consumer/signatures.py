"""Verify staged Maven detached signatures against the confirmed public key.

No keyserver, key import from artifacts, signing key, credential or publisher.
The key snapshot is the owner's explicitly confirmed GitHub public profile key.
"""
import argparse
import hashlib
import json
import pathlib
import re
import subprocess
import sys
import tempfile

from identity import VerificationError, current_workflow, require, strict_json, validate_workflow
from proof import DEPLOYMENT, GROUP_PATH, HEAD, MODULES, TREE, VERSION, host_target, stage_manifest, proof_source_sha

from shared_verifier import load, pin

shared = load()
FINGERPRINT = shared.MAVEN_OWNER_KEY.fingerprint
KEY_SHA256 = shared.MAVEN_OWNER_KEY.sha256
KEY_CREATED = shared.MAVEN_OWNER_KEY.created
HEX_SHA256 = re.compile(r"[0-9a-f]{64}")
TARGETS = {"linuxarm64", "linuxx64", "macosarm64", "macosx64", "mingwx64"}


def canonical_sha(data):
    return hashlib.sha256(json.dumps(data, sort_keys=True).encode()).hexdigest()


def signature_pairs(manifest, target):
    require(target in TARGETS and isinstance(manifest, dict) and manifest, "invalid signature manifest")
    artifacts = {*MODULES, *(f"{module}-{target}" for module in MODULES)}
    prefix = GROUP_PATH.as_posix() + "/"
    payloads = {}
    for name, hash_value in manifest.items():
        require(isinstance(name, str) and isinstance(hash_value, str) and HEX_SHA256.fullmatch(hash_value),
                "invalid staged digest")
        parts = name.removeprefix(prefix).split("/")
        require(name.startswith(prefix) and len(parts) == 3 and parts[0] in artifacts and parts[1] == VERSION,
                "invalid signature artifact path")
        base = f"{parts[0]}-{VERSION}"
        require(parts[2].startswith(base), "invalid signature artifact filename")
        suffix = parts[2][len(base):]
        require(re.fullmatch(r"(?:\.[a-z0-9]+|-[a-z0-9-]+\.[a-z0-9]+)(?:\.(?:asc|sha1|md5))?", suffix)
                and "\\" not in name, "invalid signature artifact suffix")
        if not name.endswith((".asc", ".sha1", ".md5")):
            payloads[name] = hash_value
    expected = {name + trailer for name in payloads for trailer in ("", ".asc", ".sha1", ".md5")}
    require(payloads and set(manifest) == expected, "missing or orphan signed payload or checksum sidecar")
    for artifact in artifacts:
        base = f"{prefix}{artifact}/{VERSION}/{artifact}-{VERSION}"
        primary = ".jar" if artifact in MODULES else ".klib"
        require(all(base + suffix in payloads for suffix in (".pom", ".module", primary)),
                "missing required signed component")
    return payloads


def validate_stage_identity(stage_receipt, workflow):
    require(isinstance(stage_receipt, dict) and
            stage_receipt.get("kind") == "tessera-central-validated-stage" and
            stage_receipt.get("deployment_id") == DEPLOYMENT and stage_receipt.get("state") == "VALIDATED" and
            stage_receipt.get("candidate") == HEAD and stage_receipt.get("tree") == TREE and
            stage_receipt.get("version") == VERSION and
            validate_workflow(stage_receipt.get("workflow")) == validate_workflow(workflow),
            "signature stage receipt identity mismatch")
    return signature_pairs(stage_receipt.get("artifact_sha256"), stage_receipt.get("target"))


def signature_receipt(stage_receipt, workflow, signatures):
    return {"kind": "tessera-stage-signatures", "deployment_id": DEPLOYMENT, "candidate": HEAD,
            "tree": TREE, "version": VERSION, "target": stage_receipt["target"], "workflow": validate_workflow(workflow),
            "public_key_fingerprint": FINGERPRINT, "public_key_sha256": KEY_SHA256,
            "verifier_commit": pin()["commit"], "verifier_tree": pin()["tree"],
            "stage_manifest_sha256": canonical_sha(stage_receipt["artifact_sha256"]), "signatures": signatures}


def validate_signature_receipt(data, stage_receipt, workflow):
    payloads = validate_stage_identity(stage_receipt, workflow)
    require(isinstance(data, dict) and data == signature_receipt(stage_receipt, workflow, data.get("signatures")),
            "signature receipt identity mismatch")
    signatures = data.get("signatures")
    require(isinstance(signatures, dict) and set(signatures) == set(payloads), "incomplete signature verification receipt")
    manifest = stage_receipt["artifact_sha256"]
    for name, result in signatures.items():
        try:
            shared.validate_evidence(result, shared.MAVEN_OWNER_KEY,
                                     expected_payload_sha256=manifest[name],
                                     expected_signature_sha256=manifest[name + ".asc"])
        except shared.VerificationError:
            raise VerificationError("invalid shared signature evidence") from None


def verify_stage(stage, stage_receipt, workflow):
    payloads = validate_stage_identity(stage_receipt, workflow)
    require(stage_receipt["artifact_sha256"] == stage_manifest(stage), "stage bytes differ before signature verification")
    manifest = stage_receipt["artifact_sha256"]
    signatures = {}
    with tempfile.TemporaryDirectory(prefix="tessera-pgp-") as scratch:
        gpg = shared.PinnedGpg(pathlib.Path(scratch), shared.MAVEN_OWNER_KEY)
        for name in sorted(payloads):
            payload, asc = stage / name, stage / (name + ".asc")
            try:
                signatures[name] = gpg.verify(payload, asc,
                                              expected_payload_sha256=manifest[name],
                                              expected_signature_sha256=manifest[name + ".asc"])
            except shared.VerificationError:
                raise VerificationError("shared detached signature verification failed") from None

    require(manifest == stage_manifest(stage), "stage manifest changed during signature verification")
    result = signature_receipt(stage_receipt, workflow, signatures)
    validate_signature_receipt(result, stage_receipt, workflow)
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("check-key", help="validate pinned public key and GnuPG before obtaining credentials")
    verify = sub.add_parser("verify-metadata-only", help="verify Linux ARM64 staged signatures without executing the native artifact")
    verify.add_argument("--stage", required=True, type=pathlib.Path)
    verify.add_argument("--stage-receipt", required=True, type=pathlib.Path)
    verify.add_argument("--signature-receipt", required=True, type=pathlib.Path)
    args = parser.parse_args()
    try:
        if args.command == "check-key":
            with tempfile.TemporaryDirectory(prefix="tessera-pgp-") as scratch:
                shared.PinnedGpg(pathlib.Path(scratch), shared.MAVEN_OWNER_KEY)
            print("Pinned Maven public key and isolated GnuPG verified.")
        else:
            workflow = current_workflow()
            require(proof_source_sha() == workflow["source_sha"] and host_target() == "linuxX64",
                    "metadata-only verification host or reviewed source mismatch")
            data = strict_json(args.stage_receipt.read_bytes())
            require(data.get("target") == "linuxarm64" and not args.signature_receipt.exists(),
                    "metadata-only target or signature receipt path mismatch")
            result = verify_stage(args.stage, data, workflow)
            with args.signature_receipt.open("x", encoding="utf-8") as output:
                output.write(json.dumps(result, indent=2, sort_keys=True) + "\n")
            print(f"Verified {len(result['signatures'])} detached signatures against pinned public key.")
    except (shared.VerificationError, VerificationError, ValueError, TypeError, KeyError, AttributeError, OSError, subprocess.TimeoutExpired):
        print("Pinned signature verification stopped; no signature/provider output logged.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
