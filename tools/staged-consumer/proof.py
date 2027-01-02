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
    group = repo / GROUP_PATH
    if not group.is_dir():
        raise ValueError("missing staged Maven group")
    items = {}
    for path in sorted(group.rglob("*")):
        if path.is_symlink():
            raise ValueError(f"staged artifact is a symlink: {path}")
        if path.is_file():
            items[path.relative_to(repo).as_posix()] = digest(path)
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


def check_native(project, target, env, evidence):
    cli, test = (binary(project, name, target) for name in PROJECTS)
    golden = project / "test-consumer" / "snapshots"
    original = digest(golden / "red-ok.snap")
    failures = evidence / "snapshot-failures"
    with tempfile.TemporaryDirectory(dir=evidence) as scratch:
        logs = []
        for args, predicate in [
            (["--name", "Ada"], lambda r: r.returncode == 0 and r.stdout.splitlines() == [b"hello:Ada"] and not r.stderr),
            (["--help"], lambda r: r.returncode == 0 and b"Usage:" in r.stdout and not r.stderr),
            (["--not-an-option"], lambda r: r.returncode == 2 and b"error:" in r.stderr.lower() and not r.stdout),
            (["--version"], lambda r: r.returncode == 0 and VERSION.encode() in r.stdout and not r.stderr),
        ]:
            result = run_binary(cli, args, env, scratch)
            logs.append({"args": args, "exit": result.returncode,
                         "stdout": result.stdout.decode("utf-8", "replace"),
                         "stderr": result.stderr.decode("utf-8", "replace")})
            assert predicate(result), f"CLI execution failed: {logs[-1]}"
        for case in ("positive", "missing", "changed"):
            # Even explicit legacy update mode must not turn strict failure into an acceptance.
            result = run_binary(test, [golden, failures, case], {**env, "TESSERA_UPDATE_SNAPSHOTS": "1"}, scratch)
            logs.append({"case": case, "exit": result.returncode,
                         "stdout": result.stdout.decode("utf-8", "replace"),
                         "stderr": result.stderr.decode("utf-8", "replace")})
            if case == "positive":
                assert result.returncode == 0 and result.stdout.splitlines() == [b"TESSERA_TEST_CONSUMER_OK"]
            else:
                assert result.returncode != 0 and b"TESSERA_TEST_CONSUMER_OK" not in result.stdout
                assert (failures / ("missing.actual.snap" if case == "missing" else "red-ok.actual.snap")).is_file()
        assert digest(golden / "red-ok.snap") == original
        assert not (golden / "missing.snap").exists()
        receipt(evidence / "native-execution.json", {
            "executables": {p.name: digest(p) for p in (cli, test)}, "results": logs,
            "golden_sha256": original,
        })


def artifact_map(report):
    artifacts = {}
    for line in report.splitlines():
        if line.startswith("artifact "):
            fields = line.split()
            key = " ".join(fields[1:-1])
            artifacts[key] = fields[-1].removeprefix("sha256=")
    assert artifacts and all(re.fullmatch(r"[0-9a-f]{64}", v) for v in artifacts.values())
    return artifacts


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
    mode, target = args.mode, host_target()
    evidence, work = args.evidence.resolve(), args.work.resolve()
    stage = args.stage.resolve() if args.stage else None
    separate(ROOT, evidence, work, *([stage] if stage else []))
    for path in (evidence, work):
        require_empty(path)
    props = [f"-PproofMode={mode}", f"-PproofTarget={target}"]
    staged_receipt = None
    if mode == "staged":
        if not stage or not args.stage_receipt or args.staged_proof:
            raise ValueError("staged needs --stage and --stage-receipt, not --staged-proof")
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
        props += [f"-PstageRepository={stage}"]
    else:
        if stage or args.stage_receipt or not args.staged_proof:
            raise ValueError("central needs prior same-target --staged-proof and no staging repository")
        staged_receipt = strict_json(args.staged_proof.read_bytes())
        workflow = validate_workflow(staged_receipt.get("workflow"))
        require(proof_source_sha() == workflow["source_sha"], "Central-only proof must use the exact reviewed staged-consumer source SHA")
        assert staged_receipt["kind"] == "tessera-maven-consumer-proof"
        assert staged_receipt["mode"] == "staged" and staged_receipt["status"] == "passed"
        assert staged_receipt["candidate"] == HEAD and staged_receipt["tree"] == TREE
        assert staged_receipt["version"] == VERSION and staged_receipt["target"] == target
        assert staged_receipt["deployment_id"] == DEPLOYMENT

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
        text = report.read_text(encoding="utf-8")
        (evidence / f"{name}-resolved.txt").write_text(text, encoding="utf-8")
        reports[name] = artifact_map(text)
        graph_hashes[name] = digest(report)
    if mode == "staged":
        staged_hashes = staged_receipt["artifact_sha256"]
        for items in reports.values():
            for key, value in items.items():
                component, _filename = key.split(" ", 1)
                group, artifact, version = component.split(":")
                assert group == "io.github.pyrlyn" and version == VERSION
                prefix = f"{GROUP_PATH.as_posix()}/{artifact}/{VERSION}/"
                matches = [digest for name, digest in staged_hashes.items()
                           if name.startswith(prefix) and name.endswith(".klib")]
                assert len(matches) == 1 and matches[0] == value, "KLIB bytes do not match staged component"
    check_native(positive, target, positive_env, evidence)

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
    data = {
        "kind": "tessera-maven-consumer-proof", "candidate": HEAD, "tree": TREE,
        "version": VERSION, "gradle": GRADLE_VERSION, "kotlin": KOTLIN_VERSION,
        "mode": mode, "target": target, "deployment_id": DEPLOYMENT, "workflow": workflow,
        "stage_manifest_sha256": hashlib.sha256(json.dumps(staged_receipt["artifact_sha256"], sort_keys=True).encode()).hexdigest() if mode == "staged" else staged_receipt["stage_manifest_sha256"],
        "resolved_klib_sha256": reports,
        "resolved_graph_sha256": graph_hashes,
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
    verify_cmd.add_argument("--work", type=pathlib.Path, required=True, help="new empty isolated work/cache directory")
    verify_cmd.add_argument("--evidence", type=pathlib.Path, required=True, help="new empty evidence directory")
    verify(parser.parse_args())


if __name__ == "__main__":
    main()
