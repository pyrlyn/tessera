"""Fetch and import only the reviewed public shared verifier (no credentials)."""
import argparse
import hashlib
import importlib.util
import os
import pathlib
import re
import subprocess
import sys
import tempfile

from identity import require, strict_json

PIN = pathlib.Path(__file__).with_name("maven-verifier-pin.json")
NAMES = {"__init__.py", "pinned_gpg.py", "maven-signing-key.asc", "gpg_roundtrip.py"}
MODULE = "maven_verifier"


def pin():
    result = strict_json(PIN.read_bytes())
    require(set(result) == {"repository", "commit", "tree", "files"} and
            result["repository"] == "https://github.com/pyrlyn/ci.git" and
            all(re.fullmatch(r"[0-9a-f]{40}", result[k]) for k in ("commit", "tree")) and
            set(result["files"]) == NAMES and
            all(re.fullmatch(r"[0-9a-f]{64}", value) for value in result["files"].values()),
            "invalid reviewed shared verifier pin")
    return result


def destination():
    root = pathlib.Path(os.environ["RUNNER_TEMP"])
    require(root.is_absolute() and root.is_dir() and not root.is_symlink(), "unsafe runner scratch")
    return root.resolve() / "tessera-maven-verifier"


def verified(path):
    require(path.is_dir() and not path.is_symlink() and
            {p.name for p in path.iterdir()} == NAMES, "unexpected shared verifier file set")
    for name, expected in pin()["files"].items():
        item = path / name
        require(item.is_file() and not item.is_symlink() and 0 < item.stat().st_size <= 256 * 1024 and
                hashlib.sha256(item.read_bytes()).hexdigest() == expected,
                "shared verifier file digest/type mismatch")
    return path


def command_env():
    allowed = {"path", "systemroot", "windir", "comspec", "pathext", "systemdrive", "temp", "tmp"}
    env = {k: v for k, v in os.environ.items() if k.lower() in allowed}
    env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull, GIT_TERMINAL_PROMPT="0",
               GIT_ASKPASS="", SSH_ASKPASS="", LANG="C", LC_ALL="C")
    return env


def git(cwd, *args):
    result = subprocess.run(["git", "-c", "credential.helper=", "-c", "protocol.allow=never",
                             "-c", "protocol.https.allow=always", "-c", "http.followRedirects=false", *args],
                            cwd=cwd, env=command_env(), stdout=subprocess.PIPE, stderr=subprocess.PIPE,
                            timeout=90, check=False)
    require(result.returncode == 0, "shared verifier immutable Git fetch failed")
    return result.stdout


def prepare():
    target = destination()
    require(not target.exists() and not target.is_symlink(), "shared verifier directory must be new")
    source = pin()
    with tempfile.TemporaryDirectory(prefix="tessera-verifier-fetch-", dir=target.parent) as directory:
        scratch = pathlib.Path(directory)
        git(scratch, "init", "--bare", "--quiet")
        git(scratch, "fetch", "--no-tags", "--depth=1", source["repository"], source["commit"])
        require(git(scratch, "rev-parse", "FETCH_HEAD").decode().strip() == source["commit"] and
                git(scratch, "rev-parse", "FETCH_HEAD^{tree}").decode().strip() == source["tree"],
                "shared verifier commit/tree mismatch")
        target.mkdir(mode=0o700)
        for name, expected in source["files"].items():
            data = git(scratch, "show", f"FETCH_HEAD:scripts/maven_verifier/{name}")
            require(0 < len(data) <= 256 * 1024 and hashlib.sha256(data).hexdigest() == expected,
                    "shared verifier Git blob digest mismatch")
            with (target / name).open("xb") as output:
                output.write(data)
        verified(target)
    print("Verified immutable shared Maven verifier commit, tree and four file digests.")


def load():
    path = verified(destination())
    require(MODULE not in sys.modules, "unexpected already loaded shared verifier")
    sys.dont_write_bytecode = True
    spec = importlib.util.spec_from_file_location(MODULE, path / "__init__.py",
                                                  submodule_search_locations=[str(path)])
    require(spec is not None and spec.loader is not None, "shared verifier import unavailable")
    module = importlib.util.module_from_spec(spec)
    sys.modules[MODULE] = module
    spec.loader.exec_module(module)
    return module


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=("prepare", "roundtrip"))
    args = parser.parse_args()
    if args.command == "prepare":
        prepare()
    else:
        path = verified(destination())
        # The exact shared test runs on ordinary Linux CI, with disposable keys only.
        subprocess.run([sys.executable, "-B", str(path / "gpg_roundtrip.py")], check=True, env=command_env())


if __name__ == "__main__":
    main()
