"""Verify staged Maven detached signatures against the confirmed public key.

No keyserver, key import from artifacts, signing key, credential or publisher.
The key snapshot is the owner's explicitly confirmed GitHub public profile key.
"""
import argparse
import hashlib
import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile
import time

from identity import VerificationError, current_workflow, require, strict_json, validate_workflow
from proof import DEPLOYMENT, GROUP_PATH, HEAD, MODULES, TREE, VERSION, digest, host_target, stage_manifest, proof_source_sha

KEY = pathlib.Path(__file__).with_name("maven-signing-key.asc")
FINGERPRINT = "B461C53B2733E2F53EC8880852A03103496D3264"
KEY_SHA256 = "0b2ff05c922ffbddabf96522098f43731827383ac88370f42edeb1877127766b"
KEY_CREATED = 1797448475
HASH_ALGORITHMS = {"8", "9", "10"}  # SHA-256, SHA-384 and SHA-512
ALLOWED_STATUS = {"NEWSIG", "KEY_CONSIDERED", "SIG_ID", "GOODSIG", "VALIDSIG",
                  "TRUST_UNDEFINED", "TRUST_MARGINAL", "TRUST_FULLY", "TRUST_ULTIMATE"}
MAX_SIGNATURE = 64 * 1024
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


def check_signature_armor(data):
    require(0 < len(data) <= MAX_SIGNATURE, "detached signature size invalid")
    text = data.decode("ascii", errors="strict").replace("\r\n", "\n")
    require("\r" not in text and "\x00" not in text, "detached signature encoding invalid")
    lines = text.removesuffix("\n").split("\n")
    begin, end = "-----BEGIN PGP SIGNATURE-----", "-----END PGP SIGNATURE-----"
    require(lines[0] == begin and lines[-1] == end and lines.count(begin) == 1 and lines.count(end) == 1,
            "expected exactly one detached signature armor block")


def parse_key_listing(data, now):
    records = [line.split(":") for line in data.splitlines()]
    primaries = [r for r in records if r[0] == "pub"]
    require(len(primaries) == 1 and not any(r[0] in {"sub", "sec", "ssb"} for r in records),
            "expected exactly one public primary and no unapproved subkeys")
    pub = primaries[0]
    fps = [r[9] for r in records if r[0] == "fpr" and len(r) > 9]
    require(fps == [FINGERPRINT] and len(pub) > 11 and pub[1] not in {"r", "e", "d", "i"} and
            pub[3] == "22" and "s" in pub[11] and int(pub[5]) == KEY_CREATED and KEY_CREATED <= now and
            (not pub[6] or int(pub[6]) > now), "pinned signing key identity/validity mismatch")


def parse_status(data, now):
    records = []
    for line in data.splitlines():
        require(line.startswith("[GNUPG:] "), "unexpected GPG status output")
        parts = line[len("[GNUPG:] "):].split()
        require(parts and parts[0] in ALLOWED_STATUS, "GPG emitted non-allowlisted signature status")
        records.append(parts)
    def only(kind):
        return [r for r in records if r[0] == kind]

    require(len(only("NEWSIG")) == len(only("GOODSIG")) == len(only("VALIDSIG")) == 1,
            "expected exactly one valid detached signature")
    good = only("GOODSIG")[0]
    valid = only("VALIDSIG")[0]
    require(len(good) >= 2 and good[1] in {FINGERPRINT, FINGERPRINT[-16:]} and len(valid) == 11 and
            valid[1] == FINGERPRINT and valid[10] == FINGERPRINT and
            valid[5] == "4" and valid[6] == "0" and valid[7] == "22" and
            valid[8] in HASH_ALGORITHMS and valid[9] == "00",
            "signature is not the confirmed primary signer with allowed algorithm/class")
    created, expires = int(valid[3]), int(valid[4])
    require(KEY_CREATED <= created <= now and (expires == 0 or expires > now),
            "signature timestamps invalid or expired")
    return {"signer_fingerprint": valid[1], "primary_fingerprint": valid[10],
            "hash_algorithm": valid[8], "signature_class": valid[9], "created": created, "expires": expires}


def gpg_env(home):
    # Use only executable/system path data, never ambient GNUPGHOME, agents,
    # GPG options, secret-related variables or provider credentials.
    keep = {"PATH", "SystemRoot", "WINDIR", "ComSpec", "PATHEXT", "SystemDrive"}
    env = {k: v for k, v in os.environ.items() if k.lower() in {x.lower() for x in keep}}
    env.update(GNUPGHOME=str(home), HOME=str(home), USERPROFILE=str(home), LANG="C", LC_ALL="C")
    return env


class PinnedGpg:
    def __init__(self, home, now=None):
        self.home = home
        self.now = int(time.time()) if now is None else now
        require(home.is_dir() and not home.is_symlink() and not any(home.iterdir()), "GPG home must be fresh")
        if os.name == "posix":
            home.chmod(0o700)
        executable = shutil.which("gpg")
        require(executable is not None, "GnuPG unavailable on this host")
        self.command = [executable, "--no-options", "--batch", "--no-tty", "--no-autostart",
                        "--homedir", str(home), "--no-default-keyring", "--no-auto-key-retrieve",
                        "--no-auto-key-import", "--auto-key-locate", "clear"]
        self.env = gpg_env(home)
        self.keyring = home / "pinned-public.gpg"
        require(KEY.is_file() and not KEY.is_symlink() and digest(KEY) == KEY_SHA256, "pinned public key digest mismatch")
        version = self.run("--version").splitlines()[0]
        require(version.startswith("gpg (GnuPG) "), "unsupported GnuPG executable")
        packets = self.packet_types(KEY)
        require(packets == ["public key packet", "user ID packet", "signature packet"], "unexpected public key packets")
        key_listing = self.run("--with-colons", "--with-fingerprint", "--with-subkey-fingerprint", "--show-keys", str(KEY))
        parse_key_listing(key_listing, self.now)
        self.run("--dearmor", "--output", str(self.keyring), str(KEY))
        require(self.keyring.is_file(), "public keyring unavailable")

    def run(self, *args):
        result = subprocess.run([*self.command, *args], env=self.env, stdout=subprocess.PIPE,
                                stderr=subprocess.PIPE, timeout=30, check=False)
        require(result.returncode == 0 and len(result.stdout) <= 256 * 1024,
                "GnuPG command failed (no provider data or GPG output logged)")
        return result.stdout.decode("utf-8", errors="strict")

    def packet_types(self, file):
        return re.findall(r"(?m)^:([^:\n]+):", self.run("--list-packets", str(file)))

    def verify(self, payload, signature):
        require(signature.stat().st_size <= MAX_SIGNATURE, "detached signature size invalid")
        check_signature_armor(signature.read_bytes())
        require(self.packet_types(signature) == ["signature packet"], "detached signature packet count/type mismatch")
        status = self.run("--keyring", str(self.keyring), "--trust-model", "always", "--status-fd", "1",
                          "--verify", str(signature), str(payload))
        return parse_status(status, self.now)


def signature_receipt(stage_receipt, workflow, signatures):
    return {"kind": "tessera-stage-signatures", "deployment_id": DEPLOYMENT, "candidate": HEAD,
            "tree": TREE, "version": VERSION, "target": stage_receipt["target"], "workflow": validate_workflow(workflow),
            "public_key_fingerprint": FINGERPRINT, "public_key_sha256": KEY_SHA256,
            "stage_manifest_sha256": canonical_sha(stage_receipt["artifact_sha256"]), "signatures": signatures}


def validate_signature_receipt(data, stage_receipt, workflow):
    payloads = validate_stage_identity(stage_receipt, workflow)
    require(isinstance(data, dict) and data == signature_receipt(stage_receipt, workflow, data.get("signatures")),
            "signature receipt identity mismatch")
    signatures = data.get("signatures")
    require(isinstance(signatures, dict) and set(signatures) == set(payloads), "incomplete signature verification receipt")
    manifest = stage_receipt["artifact_sha256"]
    for name, result in signatures.items():
        require(isinstance(result, dict) and set(result) == {
            "payload_sha256", "signature_sha256", "signer_fingerprint", "primary_fingerprint",
            "hash_algorithm", "signature_class", "created", "expires"} and
            result["payload_sha256"] == manifest[name] and result["signature_sha256"] == manifest[name + ".asc"] and
            result["signer_fingerprint"] == FINGERPRINT and result["primary_fingerprint"] == FINGERPRINT and
            result["hash_algorithm"] in HASH_ALGORITHMS and result["signature_class"] == "00" and
            type(result["created"]) is int and type(result["expires"]) is int and
            KEY_CREATED <= result["created"] <= int(time.time()) and
            (result["expires"] == 0 or result["expires"] > int(time.time())), "invalid signature evidence")


def verify_stage(stage, stage_receipt, workflow):
    payloads = validate_stage_identity(stage_receipt, workflow)
    require(stage_receipt["artifact_sha256"] == stage_manifest(stage), "stage bytes differ before signature verification")
    manifest = stage_receipt["artifact_sha256"]
    signatures = {}
    with tempfile.TemporaryDirectory(prefix="tessera-pgp-") as scratch:
        gpg = PinnedGpg(pathlib.Path(scratch))
        for name in sorted(payloads):
            payload, asc = stage / name, stage / (name + ".asc")
            result = gpg.verify(payload, asc)
            require(digest(payload) == manifest[name] and digest(asc) == manifest[name + ".asc"],
                    "signed bytes changed during verification")
            signatures[name] = {"payload_sha256": manifest[name], "signature_sha256": manifest[name + ".asc"], **result}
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
                PinnedGpg(pathlib.Path(scratch))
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
    except (VerificationError, ValueError, TypeError, KeyError, AttributeError, OSError, subprocess.TimeoutExpired):
        print("Pinned signature verification stopped; no signature/provider output logged.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
