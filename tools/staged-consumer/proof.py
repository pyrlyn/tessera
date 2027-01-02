#!/usr/bin/env python3
"""Standalone staged/Central publication proof; never uploads or publishes remotely."""
import argparse
import hashlib
import json
import os
import pathlib
import platform
import re
import shutil
import signal
import subprocess
import sys
import tempfile
from urllib.parse import unquote, urlsplit

from identity import current_workflow, require, strict_json, validate_workflow

if not __debug__:
    raise RuntimeError("proof assertions must be enabled; do not run with python -O")

ROOT = pathlib.Path(__file__).resolve().parent
REPO = ROOT.parents[1]
DEPLOYMENT = "58e3c432-063b-40c0-bb86-6e2d9201865e"
WRAPPER_SHA256 = "621008afc4f5d59357fcf06ffa644dd5aade5e091bdc363742710445f73cdaf8"
HEAD = "94945fb5e5f1911e85e6d252b9220224ac84d358"
TREE = "6e5adebd7947fd156dc6aac46331066a0dcf689b"
VERSION = "0.1.0-rc.4"
MISSING = "0.0.0-unpublished-proof-" + HEAD
GROUP_PATH = pathlib.Path("io/github/pyrlyn")
GRADLE_VERSION = "9.9.4"
KOTLIN_VERSION = "2.4.21"
MODULES = ["tessera-core", "tessera-terminal", "tessera-ui", "tessera-widgets",
           "tessera-snapshot", "tessera-cli", "tessera-test"]
PROJECTS = ("cli-consumer", "test-consumer")
TARGETS = {("linux", "x86_64"): "linuxX64", ("linux", "aarch64"): "linuxArm64",
           ("darwin", "arm64"): "macosArm64", ("darwin", "x86_64"): "macosX64",
           ("windows", "amd64"): "mingwX64", ("windows", "x86_64"): "mingwX64"}


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def receipt(path, data):
    path.write_text(json.dumps(data, indent=2, sort_keys=True) + "\n", encoding="utf-8")


def clean_env(path):
    # No inherited Gradle properties, init directories, Maven settings, credentials or proxy overrides.
    keep = {"PATH", "JAVA_HOME", "SystemRoot", "WINDIR", "ComSpec", "PATHEXT", "USER", "USERNAME",
            "ProgramFiles", "ProgramFiles(x86)", "ProgramData", "SystemDrive", "PROCESSOR_ARCHITECTURE"}
    env = {k: v for k, v in os.environ.items() if k.lower() in {x.lower() for x in keep}}
    home = path / "home"
    tmp = path / "tmp"
    home.mkdir(parents=True, exist_ok=True)
    tmp.mkdir(parents=True, exist_ok=True)
    env.update(HOME=str(home), USERPROFILE=str(home), TMPDIR=str(tmp), TEMP=str(tmp), TMP=str(tmp),
               GRADLE_USER_HOME=str(path / "gradle-home"), KONAN_DATA_DIR=str(path / "konan-home"),
               LANG="C.UTF-8", LC_ALL="C.UTF-8", TZ="UTC", NO_COLOR="1")
    return env


def gradle(project, env, args, log, timeout=3600):
    wrapper = project / ("gradlew.bat" if os.name == "nt" else "gradlew")
    argv = [str(wrapper), "--no-daemon", "--no-build-cache", "--no-configuration-cache",
            "--no-parallel", "--max-workers=2", "--console=plain", *args]
    with log.open("wb") as out:
        process = subprocess.Popen(argv, cwd=project, env=env, stdout=out, stderr=subprocess.STDOUT,
                                   start_new_session=os.name == "posix")
        try:
            return process.wait(timeout=timeout)
        except subprocess.TimeoutExpired:
            if os.name == "posix":
                try:
                    os.killpg(process.pid, signal.SIGKILL)
                except ProcessLookupError:
                    pass
            else:
                # Only this launched wrapper's own Windows process tree.
                subprocess.run(["taskkill", "/T", "/F", "/PID", str(process.pid)],
                               stdout=out, stderr=subprocess.STDOUT, timeout=30, check=False)
            if process.poll() is None:
                process.kill()
            process.wait(timeout=30)
            raise


def assert_pin(project, env, log):
    version_log = log / "gradle-version.log"
    assert gradle(project, env, ["--version"], version_log) == 0
    text = version_log.read_text(encoding="utf-8", errors="replace")
    assert re.search(r"(?m)^Gradle 9\.9\.4\s*$", text), "Gradle version is not 9.9.4"
    # Java output may say Launcher JVM or JVM; the pinned major is 21.
    assert re.search(r"(?m)^(?:Launcher JVM|JVM):\s*21(?:\.|\s|$)", text), "JDK 21 required"


def require_empty(path):
    path.mkdir(parents=True, exist_ok=True)
    if any(path.iterdir()):
        raise ValueError(f"must use a new empty directory: {path}")


def separate(*paths):
    paths = [p.resolve() for p in paths]
    for i, first in enumerate(paths):
        for second in paths[i + 1:]:
            if first == second or first in second.parents or second in first.parents:
                raise ValueError(f"proof locations must be independent: {first}, {second}")


def copy_project(dest):
    # Fresh project state; source fixture has no candidate checkout, build cache or library artifacts.
    shutil.copytree(ROOT, dest, ignore=shutil.ignore_patterns(
        "build", ".gradle", ".kotlin", "__pycache__", ".git", "evidence", "*.log", "*.zip", "*.tar.gz"))
    assert digest(REPO / "gradle/wrapper/gradle-wrapper.jar") == WRAPPER_SHA256
    for name in ("gradlew", "gradlew.bat"):
        shutil.copy2(REPO / name, dest / name)
    shutil.copytree(REPO / "gradle/wrapper", dest / "gradle/wrapper")
    assert not (dest / "build-logic").exists()
    assert not any(dest.rglob("*.klib"))


def stage_manifest(repo):
    group = repo
    if not group.is_dir() or group.is_symlink():
        raise ValueError("invalid staged Maven root")
    for component in GROUP_PATH.parts:
        group = group / component
        if not group.is_dir() or group.is_symlink():
            raise ValueError("missing or invalid staged Maven group")
    items = {}
    for path in sorted(group.rglob("*")):
        if path.is_symlink():
            raise ValueError(f"staged artifact is a symlink: {path}")
        if path.is_file():
            items[path.relative_to(repo).as_posix()] = digest(path)
        elif not path.is_dir():
            raise ValueError("unexpected staged filesystem entry")
    for name in MODULES:
        base = group / name / VERSION
        for extension in ("module", "pom"):
            file = base / f"{name}-{VERSION}.{extension}"
            if not file.is_file():
                raise ValueError(f"missing root Maven metadata: {file}")
    return items


def host_target():
    key = (platform.system().lower(), platform.machine().lower())
    if key not in TARGETS:
        raise ValueError(f"unsupported native host: {key}")
    return TARGETS[key]


def binary(project, name, target):
    ending = ".exe" if target == "mingwX64" else ".kexe"
    path = project / name / "build" / "bin" / target / "debugExecutable" / (name + ending)
    if not path.is_file():
        raise ValueError(f"linked native executable missing: {path}")
    return path.resolve()


def run_binary(executable, args, env, cwd):
    return subprocess.run([str(executable), *map(str, args)], cwd=cwd, env=env,
                          capture_output=True, timeout=15, check=False)


MAX_OUTPUT = 1024 * 1024
RESULT_CASES = {
    "cli-success": "hello-line", "cli-help": "usage-marker", "cli-invalid": "error-marker",
    "cli-version": "exact-version-marker", "snapshot-positive": "strict-success-marker",
    "snapshot-missing": "strict-missing-rejected", "snapshot-changed": "strict-changed-rejected",
}


def stream_receipt(data):
    require(len(data) <= MAX_OUTPUT, "native proof stream exceeds limit")
    return {"bytes": len(data), "sha256": hashlib.sha256(data).hexdigest()}


def behavior(case, result):
    return {"case": case, "condition": RESULT_CASES[case], "exit": result.returncode,
            "stdout": stream_receipt(result.stdout), "stderr": stream_receipt(result.stderr)}


def validate_native_receipt(data, target, workflow):
    require(isinstance(data, dict) and set(data) == {"kind", "candidate", "tree", "version", "deployment_id",
            "workflow", "target", "executables", "results", "golden_sha256", "golden_unchanged",
            "missing_golden_created", "failure_artifacts"}, "invalid native execution receipt fields")
    require(data["kind"] == "tessera-native-execution" and data["candidate"] == HEAD and data["tree"] == TREE and
            data["version"] == VERSION and data["deployment_id"] == DEPLOYMENT and data["target"] == target and
            validate_workflow(data["workflow"]) == workflow, "native execution receipt identity mismatch")
    suffix = ".exe" if target == "mingwX64" else ".kexe"
    executables = data["executables"]
    require(isinstance(executables, dict) and set(executables) == {name + suffix for name in PROJECTS} and
            all(isinstance(h, str) and HEX.fullmatch(h) for h in executables.values()), "native executables receipt missing")
    require(data["golden_sha256"] == digest(ROOT / "test-consumer/snapshots/red-ok.snap") and
            data["golden_unchanged"] is True and data["missing_golden_created"] is False,
            "reviewed golden was not preserved")
    failures = data["failure_artifacts"]
    require(isinstance(failures, dict) and set(failures) == {"missing.actual.snap", "red-ok.actual.snap"} and
            all(isinstance(h, str) and HEX.fullmatch(h) for h in failures.values()), "snapshot failure evidence missing")
    results = data["results"]
    require(isinstance(results, list) and len(results) == len(RESULT_CASES), "missing native behavior cases")
    empty = stream_receipt(b"")
    for expected, row in zip(RESULT_CASES, results):
        require(isinstance(row, dict) and set(row) == {"case", "condition", "exit", "stdout", "stderr"} and
                row["case"] == expected and row["condition"] == RESULT_CASES[expected] and type(row["exit"]) is int,
                "invalid native behavior case")
        for stream in (row["stdout"], row["stderr"]):
            require(isinstance(stream, dict) and set(stream) == {"bytes", "sha256"} and
                    type(stream["bytes"]) is int and 0 <= stream["bytes"] <= MAX_OUTPUT and
                    isinstance(stream["sha256"], str) and HEX.fullmatch(stream["sha256"]) and
                    ((stream["bytes"] == 0) == (stream["sha256"] == empty["sha256"])), "malformed stream digest")
        if expected in {"cli-success", "snapshot-positive"}:
            wanted = b"hello:Ada" if expected == "cli-success" else b"TESSERA_TEST_CONSUMER_OK"
            require(row["exit"] == 0 and row["stdout"] in [stream_receipt(wanted + e) for e in (b"", b"\n", b"\r\n")],
                    "expected native output line mismatch")
            if expected == "cli-success":
                require(row["stderr"] == empty, "unexpected CLI error stream")
        elif expected in {"cli-help", "cli-version"}:
            require(row["exit"] == 0 and row["stderr"] == empty and row["stdout"]["bytes"] >= len("Usage:" if expected == "cli-help" else VERSION),
                    "CLI help/version behavior evidence missing")
        elif expected == "cli-invalid":
            require(row["exit"] == 2 and row["stdout"] == empty and row["stderr"]["bytes"] >= len("error:"),
                    "CLI invalid-option behavior evidence missing")
        else:
            require(row["exit"] != 0 and row["stdout"] not in [stream_receipt(b"TESSERA_TEST_CONSUMER_OK" + e) for e in (b"", b"\n", b"\r\n")],
                    "strict snapshot failure evidence missing")


def check_native(project, target, env, evidence, workflow):
    cli, test = (binary(project, name, target) for name in PROJECTS)
    golden = project / "test-consumer" / "snapshots"
    original = digest(golden / "red-ok.snap")
    failures = evidence / "snapshot-failures"
    with tempfile.TemporaryDirectory(dir=evidence) as scratch:
        logs = []
        for case, args, predicate in [
            ("cli-success", ["--name", "Ada"], lambda r: r.returncode == 0 and r.stdout.splitlines() == [b"hello:Ada"] and not r.stderr),
            ("cli-help", ["--help"], lambda r: r.returncode == 0 and b"Usage:" in r.stdout and not r.stderr),
            ("cli-invalid", ["--not-an-option"], lambda r: r.returncode == 2 and b"error:" in r.stderr.lower() and not r.stdout),
            ("cli-version", ["--version"], lambda r: r.returncode == 0 and VERSION.encode() in r.stdout and not r.stderr),
        ]:
            result = run_binary(cli, args, env, scratch)
            require(predicate(result), "native CLI behavior failed: " + case)
            logs.append(behavior(case, result))
        failure_hashes = {}
        for case in ("positive", "missing", "changed"):
            # Even explicit legacy update mode must not turn strict failure into an acceptance.
            result = run_binary(test, [golden, failures, case], {**env, "TESSERA_UPDATE_SNAPSHOTS": "1"}, scratch)
            if case == "positive":
                require(result.returncode == 0 and result.stdout.splitlines() == [b"TESSERA_TEST_CONSUMER_OK"],
                        "strict positive snapshot failed")
            else:
                require(result.returncode != 0 and b"TESSERA_TEST_CONSUMER_OK" not in result.stdout,
                        "strict snapshot failure was accepted")
                filename = "missing.actual.snap" if case == "missing" else "red-ok.actual.snap"
                failure = failures / filename
                require(failure.is_file() and not failure.is_symlink(), "missing strict failure artifact")
                failure_hashes[filename] = digest(failure)
            logs.append(behavior("snapshot-" + case, result))
        require(digest(golden / "red-ok.snap") == original and not (golden / "missing.snap").exists(),
                "strict snapshot proof changed the reviewed golden")
        result = {"kind": "tessera-native-execution", "candidate": HEAD, "tree": TREE,
                  "version": VERSION, "deployment_id": DEPLOYMENT, "workflow": workflow, "target": target,
                  "executables": {p.name: digest(p) for p in (cli, test)}, "results": logs,
                  "golden_sha256": original, "golden_unchanged": True, "missing_golden_created": False,
                  "failure_artifacts": failure_hashes}
        validate_native_receipt(result, target, workflow)
        receipt(evidence / "native-execution.json", result)


EXPECTED_FAMILIES = {
    "cli-consumer": {"tessera-cli"},
    "test-consumer": {"tessera-test", "tessera-snapshot", "tessera-ui", "tessera-terminal", "tessera-core"},
}
NATIVE_NAMES = {"linuxX64": "linux_x64", "linuxArm64": "linux_arm64", "macosArm64": "macos_arm64",
                "macosX64": "macos_x64", "mingwX64": "mingw_x64"}
HEX = re.compile(r"[0-9a-f]{64}")
COMPONENT = r"io\.github\.pyrlyn:[a-z0-9-]+:" + re.escape(VERSION)
ARTIFACT_ROW = re.compile(r"artifact (" + COMPONENT + r") ([A-Za-z0-9][A-Za-z0-9_.-]{0,254}\.klib) sha256=([0-9a-f]{64})")
VARIANT_ROW = re.compile(r"variant (" + COMPONENT + r") platform=([A-Za-z0-9_.-]{1,100}) target=([A-Za-z0-9_.-]{1,100}) usage=([A-Za-z0-9_.-]{1,100}) attributes_sha256=([0-9a-f]{64})")
SELECTED_ROW = re.compile(r"selected (" + COMPONENT + r") -> (" + COMPONENT + r")")
CONFIG_ROW = re.compile(r"configuration=[A-Za-z0-9_-]{1,100} target=([a-z0-9_]+) version=" + re.escape(VERSION))


def artifact_map(report):
    artifacts = {}
    for line in report.splitlines():
        if line.startswith("artifact "):
            match = ARTIFACT_ROW.fullmatch(line)
            require(match is not None, "malformed resolved KLIB record")
            component, filename, sha256 = match.groups()
            require(".." not in filename, "unsafe resolved KLIB filename")
            key = component + " " + filename
            require(key not in artifacts, "duplicate resolved KLIB record")
            artifacts[key] = sha256
    require(bool(artifacts), "missing resolved KLIB records")
    return artifacts


def validate_resolved_report(report, project, target, staged_hashes=None):
    require(project in EXPECTED_FAMILIES and target in NATIVE_NAMES, "unexpected consumer or native target")
    require(report.endswith("\n") and len(report) <= 1024 * 1024 and
            all(c == "\n" or 32 <= ord(c) <= 126 for c in report), "unsafe resolved report bytes")
    lines = report.splitlines()
    require(lines and len(set(lines)) == len(lines) and lines == sorted(lines), "duplicate or noncanonical resolved report")
    expected = EXPECTED_FAMILIES[project]
    native = NATIVE_NAMES[target]

    def family(component):
        match = re.fullmatch(COMPONENT, component)
        require(match is not None, "unexpected external component")
        artifact = component.split(":")[1]
        found = [module for module in expected if artifact in {module, f"{module}-{target.lower()}"}]
        require(len(found) == 1, "unexpected external module family")
        return found[0], artifact

    configs, selected, native_variants, artifacts = 0, set(), set(), set()
    for line in lines:
        if match := CONFIG_ROW.fullmatch(line):
            require(match.group(1) == native, "wrong resolved configuration target")
            configs += 1
        elif match := SELECTED_ROW.fullmatch(line):
            requested, _ = family(match.group(1))
            actual, _ = family(match.group(2))
            require(requested == actual, "external module substitution")
            selected.add(actual)
        elif match := VARIANT_ROW.fullmatch(line):
            owner, _ = family(match.group(1))
            if match.group(2) == "native":
                require(match.group(3) == native, "wrong selected native variant")
                native_variants.add(owner)
        elif match := ARTIFACT_ROW.fullmatch(line):
            owner, artifact = family(match.group(1))
            require(owner not in artifacts, "duplicate native KLIB family")
            artifacts.add(owner)
            if staged_hashes is not None:
                prefix = f"{GROUP_PATH.as_posix()}/{artifact}/{VERSION}/"
                matches = [value for name, value in staged_hashes.items() if name.startswith(prefix) and name.endswith(".klib")]
                require(len(matches) == 1 and matches[0] == match.group(3), "KLIB bytes do not match staged component")
        else:
            require(False, "malformed resolved report record")
    require(configs == 1 and selected == expected and native_variants == expected and artifacts == expected,
            "incomplete external component, native variant or KLIB closure")
    return artifact_map(report)


def negative_resolution(text, mode, stage):
    """Require explicit misses at the exclusive, intended repository; report sanitized locations."""
    require(not re.search(r"(?i)(could not (?:GET|HEAD|get resource|download)|received status code (?!404\b)\d+|\b(?:unauthorized|forbidden|authentication failed|authorization failed|PKIX|SSLHandshakeException|ConnectException|UnknownHostException|timed out|connection refused)\b)", text),
            "negative result contains an incidental network/authentication failure")
    require("EXTERNAL_TESSERA_OK" not in text, "negative dependency unexpectedly resolved")
    locations = {}
    for module in ("tessera-cli", "tessera-test"):
        marker = f"Could not find io.github.pyrlyn:{module}:{MISSING}"
        expected = f"{GROUP_PATH.as_posix()}/{module}/{MISSING}/{module}-{MISSING}"
        found = []
        rows = text.splitlines()
        for index, line in enumerate(rows):
            if marker not in line:
                continue
            # Gradle emits a searched-locations sublist directly after the missing component.
            for offset in range(index + 1, min(index + 8, len(rows))):
                next_line = rows[offset].strip()
                if not next_line:
                    continue
                if next_line == "Searched in the following locations:":
                    while offset + 1 < len(rows) and rows[offset + 1].strip().startswith("- "):
                        offset += 1
                        url = urlsplit(rows[offset].strip()[2:])
                        require(not url.query and not url.fragment and not url.username and not url.password,
                                "unexpected searched location parameters")
                        if mode == "staged":
                            require(stage is not None, "missing staged repo")
                            expected_base = urlsplit(stage.resolve().as_uri())
                            require(url.scheme == "file" and url.netloc == expected_base.netloc,
                                    "negative lookup escaped the staged file repository")
                            base = unquote(expected_base.path).rstrip("/") + "/"
                            path = unquote(url.path)
                            require(path.startswith(base), "negative lookup escaped the staged file repository")
                            relative = path[len(base):]
                            location = "staged-file:" + relative
                        else:
                            require(url.scheme == "https" and url.netloc in {"repo.maven.apache.org", "repo1.maven.org"}
                                    and url.path.startswith("/maven2/"), "negative lookup escaped Maven Central")
                            relative = unquote(url.path[len("/maven2/"):])
                            location = "https://" + url.netloc + "/maven2/" + relative
                        require(relative in {expected + ".pom", expected + ".module"}, "wrong searched negative coordinate")
                        found.append(location)
                    break
                # Other failure/stack trace text cannot be used to attach a search list to this marker.
                break
        require(bool(found), "negative result lacks explicit searched locations for " + module)
        locations[module] = sorted(set(found))
    return locations


def proof_source_sha():
    sha = subprocess.check_output(["git", "-C", str(REPO), "rev-parse", "HEAD"], text=True).strip()
    require(bool(re.fullmatch(r"[0-9a-f]{40}", sha)), "invalid proof source commit")
    require(not subprocess.check_output(["git", "-C", str(REPO), "status", "--porcelain", "--untracked-files=all"],
                                        text=True).strip(), "proof source checkout is not clean")
    return sha

def verify(args):
    from signatures import FINGERPRINT, KEY_SHA256, validate_signature_receipt, verify_stage
    mode, target = args.mode, host_target()
    evidence, work = args.evidence.resolve(), args.work.resolve()
    if args.stage and args.stage.is_symlink():
        raise ValueError("staged Maven root must not be a symlink")
    stage = args.stage.resolve() if args.stage else None
    separate(ROOT, evidence, work, *([stage] if stage else []))
    for path in (evidence, work):
        require_empty(path)
    props = [f"-PproofMode={mode}", f"-PproofTarget={target}"]
    staged_receipt = None
    if mode == "staged":
        if not stage or not args.stage_receipt or args.staged_proof or args.staged_download_receipt or args.staged_signature_receipt:
            raise ValueError("staged needs --stage and --stage-receipt only")
        staged_receipt = strict_json(args.stage_receipt.read_bytes())
        workflow = current_workflow()
        require(validate_workflow(staged_receipt.get("workflow")) == workflow, "stage receipt is from a different workflow run/attempt/source")
        require(proof_source_sha() == workflow["source_sha"], "proof source checkout differs from current workflow SHA")
        assert staged_receipt["kind"] == "tessera-central-validated-stage"
        assert staged_receipt["deployment_id"] == DEPLOYMENT and staged_receipt["state"] == "VALIDATED"
        assert staged_receipt["candidate"] == HEAD and staged_receipt["tree"] == TREE
        assert staged_receipt["version"] == VERSION
        assert staged_receipt["target"] == target.lower()
        assert staged_receipt["artifact_sha256"] == stage_manifest(stage)
        # The credential-free proof performs actual cryptographic verification
        # itself, before any Gradle project is copied/resolved or executed.
        signature_data = verify_stage(stage, staged_receipt, workflow)
        signature_file = evidence / "signature-receipt.json"
        receipt(signature_file, signature_data)
        signature_hash = digest(signature_file)
        props += [f"-PstageRepository={stage}"]
    else:
        if stage or args.stage_receipt or not all((args.staged_proof, args.staged_download_receipt, args.staged_signature_receipt)):
            raise ValueError("central needs prior same-target staged proof, download and signature receipts; no staging repository")
        staged_receipt = strict_json(args.staged_proof.read_bytes())
        workflow = validate_workflow(staged_receipt.get("workflow"))
        require(proof_source_sha() == workflow["source_sha"], "Central-only proof must use the exact reviewed staged-consumer source SHA")
        assert staged_receipt["kind"] == "tessera-maven-consumer-proof"
        assert staged_receipt["mode"] == "staged" and staged_receipt["status"] == "passed"
        assert staged_receipt["candidate"] == HEAD and staged_receipt["tree"] == TREE
        assert staged_receipt["version"] == VERSION and staged_receipt["target"] == target
        assert staged_receipt["deployment_id"] == DEPLOYMENT
        download_receipt = strict_json(args.staged_download_receipt.read_bytes())
        signature_data = strict_json(args.staged_signature_receipt.read_bytes())
        validate_signature_receipt(signature_data, download_receipt, workflow)
        signature_hash = digest(args.staged_signature_receipt)
        require(download_receipt["target"] == target.lower() and
                staged_receipt.get("signature_receipt_sha256") == signature_hash and
                staged_receipt.get("signature_key_fingerprint") == FINGERPRINT and
                staged_receipt.get("signature_key_sha256") == KEY_SHA256 and
                signature_data["stage_manifest_sha256"] == staged_receipt.get("stage_manifest_sha256"),
                "Central-only proof requires prior pinned-signer staged evidence")

    # Independent Gradle dependency caches and project state for the positive and negative.
    positive = work / "positive-project"
    copy_project(positive)
    positive_env = clean_env(work / "positive-env")
    assert_pin(positive, positive_env, evidence)
    verify_tasks = [f":{name}:verifyResolvedTessera" for name in PROJECTS]
    suffix = target[0].upper() + target[1:]
    link_tasks = [f":{name}:linkDebugExecutable{suffix}" for name in PROJECTS]
    positive_log = evidence / "positive.log"
    code = gradle(positive, positive_env, ["--refresh-dependencies", "--info", *props,
                                          f"-PtesseraVersion={VERSION}", *verify_tasks, *link_tasks], positive_log)
    if code:
        raise RuntimeError("exact-coordinate resolve/link failed; see positive.log")
    reports = {}
    graph_hashes = {}
    for name in PROJECTS:
        report = positive / name / "build" / "proof" / "resolved.txt"
        text = report.read_bytes().decode("utf-8", errors="strict")
        (evidence / f"{name}-resolved.txt").write_bytes(text.encode("utf-8"))
        reports[name] = validate_resolved_report(text, name, target,
            staged_receipt["artifact_sha256"] if mode == "staged" else None)
        graph_hashes[name] = digest(evidence / f"{name}-resolved.txt")
    check_native(positive, target, positive_env, evidence, workflow)

    negative = work / "negative-project"
    copy_project(negative)
    negative_env = clean_env(work / "negative-env")
    negative_log = evidence / "negative.log"
    code = gradle(negative, negative_env, ["--refresh-dependencies", "--continue", *props,
                                          f"-PtesseraVersion={MISSING}", *verify_tasks], negative_log)
    text = negative_log.read_text(encoding="utf-8", errors="replace")
    assert code != 0, "unpublished coordinate unexpectedly resolved"
    searched_locations = negative_resolution(text, mode, stage)
    same_bytes = mode == "staged" or reports == staged_receipt["resolved_klib_sha256"]
    same_graph = mode == "staged" or graph_hashes == staged_receipt["resolved_graph_sha256"]
    if mode == "staged":
        require(staged_receipt["artifact_sha256"] == stage_manifest(stage),
                "signed stage bytes changed during external consumer proof")
    data = {
        "kind": "tessera-maven-consumer-proof", "candidate": HEAD, "tree": TREE,
        "version": VERSION, "gradle": GRADLE_VERSION, "kotlin": KOTLIN_VERSION,
        "mode": mode, "target": target, "deployment_id": DEPLOYMENT, "workflow": workflow,
        "stage_manifest_sha256": hashlib.sha256(json.dumps(staged_receipt["artifact_sha256"], sort_keys=True).encode()).hexdigest() if mode == "staged" else staged_receipt["stage_manifest_sha256"],
        "signature_receipt_sha256": signature_hash,
        "signature_key_fingerprint": FINGERPRINT, "signature_key_sha256": KEY_SHA256,
        "resolved_klib_sha256": reports,
        "resolved_graph_sha256": graph_hashes,
        "native_execution_sha256": digest(evidence / "native-execution.json"),
        "negative": {"version": MISSING, "exit": code, "verified_missing": True,
                     "searched_locations": searched_locations},
        "same_klib_bytes_as_stage": same_bytes, "same_variant_graph_as_stage": same_graph,
        "status": "passed" if same_bytes and same_graph else "blocked-artifact-identity",
    }
    receipt(evidence / "proof.json", data)
    if not same_bytes or not same_graph:
        raise RuntimeError("Central consumer passed but KLIB bytes or variant graph differ from reviewed staged proof")
    print(f"PASS {mode} native external Maven consumer proof: {target} {VERSION}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    verify_cmd = commands.add_parser("verify", help="resolve only staged Maven or Central, link and run on the actual host")
    verify_cmd.add_argument("mode", choices=("staged", "central"))
    verify_cmd.add_argument("--stage", type=pathlib.Path)
    verify_cmd.add_argument("--stage-receipt", type=pathlib.Path)
    verify_cmd.add_argument("--staged-proof", type=pathlib.Path)
    verify_cmd.add_argument("--staged-download-receipt", type=pathlib.Path)
    verify_cmd.add_argument("--staged-signature-receipt", type=pathlib.Path)
    verify_cmd.add_argument("--work", type=pathlib.Path, required=True, help="new empty isolated work/cache directory")
    verify_cmd.add_argument("--evidence", type=pathlib.Path, required=True, help="new empty evidence directory")
    verify(parser.parse_args())


if __name__ == "__main__":
    main()
