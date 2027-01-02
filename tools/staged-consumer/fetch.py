#!/usr/bin/env python3
"""Read one validated Central deployment into a fresh local Maven repository.

No publishing endpoint, signing key, credential file, redirect, or Gradle execution.
Only the workflow's explicitly approved fixed rc.4 deployment may be read.
"""
import argparse
import base64
import hashlib
import json
import os
import pathlib
import posixpath
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

from identity import VerificationError, current_workflow, require, strict_json, validate_workflow
from proof import DEPLOYMENT, GROUP_PATH, HEAD, MODULES, TREE, VERSION, host_target, stage_manifest

GROUP = "io.github.pyrlyn"
BASE = "https://central.sonatype.com/api/v1/publisher"
TARGETS = ("linuxarm64", "linuxx64", "macosarm64", "macosx64", "mingwx64")
ARTIFACTS = {name for module in MODULES for name in (module, *(f"{module}-{target}" for target in TARGETS))}
PURLS = {f"pkg:maven/{GROUP}/{name}@{VERSION}" for name in ARTIFACTS}
MAX_FILE = 64 * 1024 * 1024
MAX_TOTAL = 512 * 1024 * 1024
DIGESTS = ("sha1", "md5")


def relative(artifact, suffix):
    require(artifact in ARTIFACTS, "unexpected artifact")
    require(re.fullmatch(r"(?:\.[a-z0-9]+|-[a-z0-9-]+\.[a-z0-9]+)(?:\.(?:asc|sha1|md5))?", suffix),
            "invalid artifact suffix")
    return f"{GROUP_PATH.as_posix()}/{artifact}/{VERSION}/{artifact}-{VERSION}{suffix}"


def validate_status(status):
    require(isinstance(status, dict) and status.get("deploymentId") == DEPLOYMENT, "deployment ID mismatch")
    state = status.get("deploymentState")
    if state in {"PENDING", "VALIDATING"}:
        return False
    require(state == "VALIDATED", "deployment is not VALIDATED (publication is not authorized by this proof)")
    purls = status.get("purls")
    require(isinstance(purls, list) and all(isinstance(p, str) for p in purls) and
            len(purls) == len(PURLS) and set(purls) == PURLS, "unexpected deployment component set")
    return True


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        raise VerificationError("redirect refused; Central credentials will not be forwarded")


class CentralReader:
    def __init__(self, username, password):
        require(bool(username and password), "Central reader credentials unavailable")
        self._authorization = "Bearer " + base64.b64encode(f"{username}:{password}".encode()).decode()
        self._opener = urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect())
        self.total = 0

    def _request(self, url, method="GET", limit=MAX_FILE):
        request = urllib.request.Request(url, method=method, headers={"Authorization": self._authorization})
        try:
            with self._opener.open(request, timeout=45) as response:
                require(response.status == 200 and response.geturl() == url, "unexpected Central response")
                body = response.read(limit + 1)
        except urllib.error.HTTPError as exc:
            raise VerificationError(f"Central read failed (HTTP {exc.code})") from None
        except urllib.error.URLError:
            raise VerificationError("Central read transport failed") from None
        require(len(body) <= limit, "Central read exceeds file limit")
        self.total += len(body)
        require(self.total <= MAX_TOTAL, "Central read exceeds total limit")
        return body

    def status(self):
        return strict_json(self._request(f"{BASE}/status?id={DEPLOYMENT}", "POST", 1024 * 1024))

    def file(self, artifact, suffix):
        path = relative(artifact, suffix)
        return self._request(f"{BASE}/deployment/{DEPLOYMENT}/download/{path}")


def validate_pom(data, artifact):
    text = data.decode("utf-8-sig", errors="strict")
    # UTF-16 without a BOM can consist entirely of ASCII and NUL bytes, so a
    # strict UTF-8 decoder alone accepts it. XML forbids U+0000; reject it
    # before lexical checks and force the parser to consume canonical UTF-8.
    canonical = text.encode("utf-8")
    require("\x00" not in text and canonical == data.removeprefix(b"\xef\xbb\xbf"),
            "POM is not canonical UTF-8 XML")
    declaration = re.match(r"\s*<\?xml[^?]*\?>", text, re.IGNORECASE)
    if declaration:
        encoding = re.search(r"encoding\s*=\s*['\"]([^'\"]+)['\"]", declaration.group(), re.IGNORECASE)
        require(not encoding or encoding.group(1).lower() == "utf-8", "POM encoding is not UTF-8")
    require("<!DOCTYPE" not in text.upper() and "<!ENTITY" not in text.upper(), "unexpected XML declaration")
    root = ET.fromstring(canonical, parser=ET.XMLParser(encoding="utf-8"))
    ns = {"m": "http://maven.apache.org/POM/4.0.0"}
    require(root.findtext("m:groupId", namespaces=ns) == GROUP and
            root.findtext("m:artifactId", namespaces=ns) == artifact and
            root.findtext("m:version", namespaces=ns) == VERSION, "POM coordinates mismatch")


def family(artifact):
    return next((m for m in MODULES if artifact == m or artifact in {f"{m}-{t}" for t in TARGETS}), None)


def metadata_link(source, target, url):
    require(target in ARTIFACTS and family(source) == family(target), "unexpected metadata variant module")
    expected = relative(target, ".module")
    require(isinstance(url, str) and url == posixpath.relpath(expected, posixpath.dirname(relative(source, ".module"))),
            "unexpected metadata variant URL")


def validate_module(data, artifact):
    meta = strict_json(data)
    comp = meta.get("component", {})
    require(comp.get("group") == GROUP and comp.get("version") == VERSION, "module coordinates mismatch")
    if comp.get("module") != artifact:
        # Kotlin target metadata may identify its root component via a relative available-at URL.
        require(comp.get("module") == family(artifact) and artifact != family(artifact), "module owner mismatch")
        metadata_link(artifact, comp.get("module"), comp.get("url"))
    elif "url" in comp:
        metadata_link(artifact, artifact, comp["url"])
    files = {}
    file_names = {}
    variants = meta.get("variants")
    require(isinstance(variants, list) and variants, "missing Gradle module variants")
    for variant in variants:
        if "available-at" in variant:
            link = variant["available-at"]
            require(link.get("group") == GROUP and link.get("version") == VERSION, "variant coordinates mismatch")
            metadata_link(artifact, link.get("module"), link.get("url"))
        for file in variant.get("files", []):
            url = file.get("url", "")
            prefix = f"{artifact}-{VERSION}"
            require(isinstance(url, str) and url.startswith(prefix), "invalid variant file URL")
            suffix = url[len(prefix):]
            require(re.fullmatch(r"(?:\.[a-z0-9]+|-[a-z0-9-]+\.[a-z0-9]+)", suffix) and
                    suffix.endswith((".jar", ".klib")), "unexpected variant artifact filename")
            relative(artifact, suffix)
            name = file.get("name")
            require(isinstance(name, str) and re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]{0,254}", name) and
                    ".." not in name and not name.endswith(".") and
                    not re.fullmatch(r"(?i:con|prn|aux|nul|com[1-9]|lpt[1-9])", name.split(".", 1)[0]) and
                    name.endswith((".jar", ".klib")) and name.rsplit(".", 1)[1] == suffix.rsplit(".", 1)[1],
                    "invalid variant artifact name")
            require(name not in file_names or file_names[name] == suffix, "variant artifact name collision")
            file_names[name] = suffix
            expect_hash = file.get("sha256")
            size = file.get("size")
            require(isinstance(expect_hash, str) and re.fullmatch(r"[0-9a-f]{64}", expect_hash) and
                    isinstance(size, int) and 0 <= size <= MAX_FILE, "missing or invalid variant file digest/size")
            require(suffix not in files or files[suffix] == (size, expect_hash), "variant file digest disagreement")
            files[suffix] = (size, expect_hash)
    wanted = ".jar" if artifact == family(artifact) else ".klib"
    require(any(s.endswith(wanted) and not s.startswith("-") for s in files), "primary variant artifact missing")
    return files


def save_signed(reader, repo, artifact, suffix, expected=None):
    data = reader.file(artifact, suffix)
    require(bool(data), "empty staged artifact")
    if expected is not None:
        require((len(data), hashlib.sha256(data).hexdigest()) == expected, "Gradle artifact digest mismatch")
    values = {suffix: data}
    for algorithm in DIGESTS:
        check = reader.file(artifact, suffix + "." + algorithm)
        # Maven checksum sidecars are expected to be hex, optionally followed by a filename.
        token = check.decode("ascii").split()
        require(bool(token) and token[0].lower() == hashlib.new(algorithm, data, usedforsecurity=False).hexdigest(),
                "Central checksum mismatch")
        values[suffix + "." + algorithm] = check
    signature = reader.file(artifact, suffix + ".asc")
    require(signature.startswith(b"-----BEGIN PGP SIGNATURE-----") and
            b"-----END PGP SIGNATURE-----" in signature, "detached signature absent or malformed")
    values[suffix + ".asc"] = signature
    for name, content in values.items():
        path = repo / relative(artifact, name)
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("xb") as stream:
            stream.write(content)
    return data


def fetch_stage(reader, repo, target, workflow, sleeper=time.sleep):
    workflow = validate_workflow(workflow)
    require(target in TARGETS, "unsupported proof host")
    for attempt in range(24):
        if validate_status(reader.status()):
            break
        if attempt < 23:
            sleeper(5)
    else:
        raise VerificationError("Central validation did not complete within the polling bound")
    require(not repo.exists(), "stage path must be new")
    repo.mkdir(parents=True)
    selected = sorted({*MODULES, *(f"{module}-{target}" for module in MODULES)})
    for artifact in selected:
        validate_pom(save_signed(reader, repo, artifact, ".pom"), artifact)
        files = validate_module(save_signed(reader, repo, artifact, ".module"), artifact)
        for suffix, expected in sorted(files.items()):
            save_signed(reader, repo, artifact, suffix, expected)
    require(validate_status(reader.status()), "deployment state changed during download")
    return {
        "kind": "tessera-central-validated-stage", "deployment_id": DEPLOYMENT,
        "state": "VALIDATED", "candidate": HEAD, "tree": TREE, "version": VERSION,
        "target": target, "expected_purls": sorted(PURLS), "workflow": workflow,
        "artifact_sha256": stage_manifest(repo),
        "signature_evidence": "Central VALIDATED plus detached signature presence; no independent trusted-key cryptographic verification",
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--stage", type=pathlib.Path, required=True)
    parser.add_argument("--receipt", type=pathlib.Path, required=True)
    parser.add_argument("--metadata-only-linuxarm64", action="store_true",
                        help="verify Linux ARM64 artifact bytes on supported x64 host; no native runtime claim")
    args = parser.parse_args()
    try:
        reader = CentralReader(os.environ.pop("TESSERA_CENTRAL_USERNAME", ""),
                               os.environ.pop("TESSERA_CENTRAL_PASSWORD", ""))
        require(not args.receipt.exists(), "receipt must be new")
        target = host_target().lower()
        if args.metadata_only_linuxarm64:
            require(target == "linuxx64", "metadata-only Linux ARM64 proof requires Linux x64 host")
            target = "linuxarm64"
        receipt = fetch_stage(reader, args.stage, target, current_workflow())
        args.receipt.write_text(json.dumps(receipt, indent=2, sort_keys=True) + "\n", encoding="utf-8")
        print(f"Central VALIDATED stage receipt for {receipt['target']}: {len(receipt['artifact_sha256'])} files")
    except VerificationError as exc:
        print(f"Stage verification stopped: {exc}", file=sys.stderr)
        return 1
    except (OSError, ValueError, TypeError, KeyError, AttributeError, ET.ParseError):
        # Never expose response bodies, headers, or exceptions containing provider data.
        print("Stage verification stopped: malformed response or local I/O failure", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
