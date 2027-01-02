"""Offline-only tests: synthetic metadata, statuses and transport, never Central."""
import hashlib
import json
import pathlib
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import fetch

WORKFLOW = {"source_sha": "a" * 40, "run_id": "123", "run_attempt": "2"}


class FakeReader:
    def __init__(self):
        self.states = ["PENDING", "VALIDATED", "VALIDATED"]
        self.calls = []
        self.bad = None

    def status(self):
        state = self.states.pop(0) if self.states else "VALIDATED"
        return {"deploymentId": fetch.DEPLOYMENT, "deploymentState": state, "purls": sorted(fetch.PURLS)}

    def file(self, artifact, suffix):
        self.calls.append((artifact, suffix))
        if self.bad == (artifact, suffix):
            return b"bad"
        if suffix.endswith(".asc"):
            return b"-----BEGIN PGP SIGNATURE-----\nsynthetic only\n-----END PGP SIGNATURE-----\n"
        if suffix.endswith((".sha1", ".md5")):
            base, algorithm = suffix.rsplit(".", 1)
            return hashlib.new(algorithm, self.file(artifact, base), usedforsecurity=False).hexdigest().encode()
        if suffix == ".pom":
            return f'<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>{fetch.GROUP}</groupId><artifactId>{artifact}</artifactId><version>{fetch.VERSION}</version></project>'.encode()
        if suffix == ".module":
            primary = ".jar" if artifact in fetch.MODULES else ".klib"
            payload = self.file(artifact, primary)
            component = {"group": fetch.GROUP, "module": artifact, "version": fetch.VERSION}
            if artifact not in fetch.MODULES:
                module = fetch.family(artifact)
                component["module"] = module
                component["url"] = f"../../{module}/{fetch.VERSION}/{module}-{fetch.VERSION}.module"
            variants = [{"files": [{"name": "fixture" + primary,
                "url": f"{artifact}-{fetch.VERSION}{primary}", "size": len(payload),
                "sha256": hashlib.sha256(payload).hexdigest()}]}]
            if artifact in fetch.MODULES:
                for target in fetch.TARGETS:
                    name = f"{artifact}-{target}"
                    variants.append({"available-at": {"group": fetch.GROUP, "module": name,
                        "version": fetch.VERSION, "url": f"../../{name}/{fetch.VERSION}/{name}-{fetch.VERSION}.module"}})
            return json.dumps({"component": component, "variants": variants}).encode()
        return (artifact + suffix).encode()


class StageTests(unittest.TestCase):
    def test_expected_exact_purls_and_state(self):
        valid = FakeReader().status()
        valid["deploymentState"] = "VALIDATED"
        self.assertEqual(len(fetch.PURLS), 42)
        self.assertTrue(fetch.validate_status(valid))
        for change in ({"deploymentId": "other"}, {"purls": valid["purls"][:-1]},
                       {"purls": valid["purls"] + [valid["purls"][0]]},
                       {"deploymentState": "PUBLISHED"}, {"deploymentState": "FAILED"},
                       {"deploymentState": "PUBLISHING"}):
            with self.subTest(change=change), self.assertRaises(fetch.VerificationError):
                fetch.validate_status({**valid, **change})
        self.assertFalse(fetch.validate_status({**valid, "deploymentState": "VALIDATING"}))

    def test_full_fixture_receipt_and_target_only(self):
        reader = FakeReader()
        sleeps = []
        with tempfile.TemporaryDirectory() as tmp:
            stage = pathlib.Path(tmp) / "new-stage"
            receipt = fetch.fetch_stage(reader, stage, "linuxx64", WORKFLOW, sleeps.append)
            self.assertEqual(receipt["deployment_id"], fetch.DEPLOYMENT)
            self.assertEqual(receipt["state"], "VALIDATED")
            self.assertEqual(receipt["workflow"], WORKFLOW)
            self.assertEqual(sleeps, [5])
            self.assertEqual(len(receipt["artifact_sha256"]), 14 * 3 * 4)
            self.assertEqual(receipt["artifact_sha256"], fetch.stage_manifest(stage))
            self.assertEqual({a for a, _ in reader.calls}, set(fetch.MODULES) | {f"{m}-linuxx64" for m in fetch.MODULES})
            with self.assertRaises(fetch.VerificationError):
                fetch.fetch_stage(FakeReader(), stage, "linuxx64", WORKFLOW, lambda _: None)

    def test_pending_is_bounded_and_published_never_downloaded(self):
        for state in ("PENDING", "FAILED", "PUBLISHED"):
            reader = FakeReader()
            reader.states = [state] * 25
            with tempfile.TemporaryDirectory() as tmp, self.assertRaises(fetch.VerificationError):
                fetch.fetch_stage(reader, pathlib.Path(tmp) / "new", "linuxx64", WORKFLOW, lambda _: None)
            self.assertFalse(reader.calls)

    def test_corrupt_file_and_signature_fail(self):
        for suffix in (".pom.sha1", ".pom.asc", ".klib.md5"):
            reader = FakeReader()
            artifact = "tessera-cli-linuxx64" if suffix.startswith(".klib") else "tessera-cli"
            reader.bad = (artifact, suffix)
            with tempfile.TemporaryDirectory() as tmp, self.assertRaises(fetch.VerificationError):
                fetch.fetch_stage(reader, pathlib.Path(tmp) / "new", "linuxx64", WORKFLOW, lambda _: None)

    def test_wrong_artifact_digest_and_unsafe_path(self):
        data = json.loads(FakeReader().file("tessera-cli", ".module"))
        data["variants"][0]["files"][0]["url"] = "../../outside.jar"
        with self.assertRaises(fetch.VerificationError):
            fetch.validate_module(json.dumps(data).encode(), "tessera-cli")
        data = json.loads(FakeReader().file("tessera-cli", ".module"))
        data["variants"][1]["available-at"]["module"] = "tessera-test-linuxx64"
        with self.assertRaises(fetch.VerificationError):
            fetch.validate_module(json.dumps(data).encode(), "tessera-cli")
        with self.assertRaises(fetch.VerificationError):
            fetch.relative("../other", ".pom")
        with tempfile.TemporaryDirectory() as tmp, self.assertRaises(fetch.VerificationError):
            fetch.save_signed(FakeReader(), pathlib.Path(tmp), "tessera-cli", ".jar", (1, "0" * 64))

    def test_metadata_file_name_must_be_a_safe_basename(self):
        for name in ("../../out.jar", "..\\out.jar", "NUL.jar", "foo..jar", "../fixture.jar", "fixture.klib"):
            with self.subTest(name=name):
                data = json.loads(FakeReader().file("tessera-cli", ".module"))
                data["variants"][0]["files"][0]["name"] = name
                with self.assertRaises(fetch.VerificationError):
                    fetch.validate_module(json.dumps(data).encode(), "tessera-cli")
        # A legal Gradle metadata basename need not equal its versioned URL.
        self.assertIn(".jar", fetch.validate_module(FakeReader().file("tessera-cli", ".module"), "tessera-cli"))

    def test_nested_duplicate_json_keys_rejected(self):
        data = FakeReader().file("tessera-cli", ".module").replace(b'"name": "fixture.jar"',
            b'"name": "../../out.jar", "name": "fixture.jar"')
        with self.assertRaises((fetch.VerificationError, ValueError)):
            fetch.validate_module(data, "tessera-cli")

    def test_utf16_dtd_entity_rejected(self):
        data = ('<?xml version="1.0" encoding="UTF-16"?><!DOCTYPE project [<!ENTITY g "io.github.pyrlyn">]>'
                '<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>&g;</groupId>'
                '<artifactId>tessera-cli</artifactId><version>0.1.0-rc.4</version></project>').encode('utf-16')
        with self.assertRaises((fetch.VerificationError, UnicodeError)):
            fetch.validate_pom(data, "tessera-cli")

    def test_duplicate_status_json_is_rejected(self):
        with patch.object(fetch.CentralReader, "_request", return_value=b'{"deploymentId":"other","deploymentId":"same"}'):
            with self.assertRaises(fetch.VerificationError):
                fetch.CentralReader("synthetic", "fixture").status()

    def test_bomless_utf16_dtd_entity_rejected(self):
        xml = ('<?xml version="1.0"?><!DOCTYPE project [<!ENTITY g "io.github.pyrlyn">]>'
               '<project xmlns="http://maven.apache.org/POM/4.0.0"><groupId>&g;</groupId>'
               '<artifactId>tessera-cli</artifactId><version>0.1.0-rc.4</version></project>')
        for encoding in ("utf-16-le", "utf-16-be"):
            with self.subTest(encoding=encoding), self.assertRaises((fetch.VerificationError, UnicodeError)):
                fetch.validate_pom(xml.encode(encoding), "tessera-cli")

    def test_canonical_utf8_with_optional_utf8_bom(self):
        valid = FakeReader().file("tessera-cli", ".pom")
        fetch.validate_pom(valid, "tessera-cli")
        fetch.validate_pom(b"\xef\xbb\xbf" + valid, "tessera-cli")
        for invalid in (b'<?xml version="1.0" encoding="UTF-16"?>' + valid,
                        valid.replace(b"<groupId>", b"<groupId>\x00")):
            with self.assertRaises(fetch.VerificationError):
                fetch.validate_pom(invalid, "tessera-cli")

    def test_wrong_pom_identity(self):
        with self.assertRaises(fetch.VerificationError):
            fetch.validate_pom(FakeReader().file("tessera-test", ".pom"), "tessera-cli")
        with self.assertRaises(fetch.VerificationError):
            fetch.validate_pom(b'<!DOCTYPE project [<!ENTITY a "bad">]><project/>', "tessera-cli")

    def test_fixed_methods_paths_and_redirect_denied(self):
        with patch.object(fetch.CentralReader, "_request", return_value=b'{}') as request:
            reader = fetch.CentralReader("synthetic", "fixture")
            reader.status()
            request.assert_called_once_with(f"{fetch.BASE}/status?id={fetch.DEPLOYMENT}", "POST", 1024 * 1024)
            request.reset_mock()
            reader.file("tessera-cli", ".pom")
            request.assert_called_once_with(f"{fetch.BASE}/deployment/{fetch.DEPLOYMENT}/download/" +
                                            fetch.relative("tessera-cli", ".pom"))
        with self.assertRaises(fetch.VerificationError):
            fetch.NoRedirect().redirect_request(None, None, 302, "", {}, "https://untrusted.invalid/")


if __name__ == "__main__":
    unittest.main()
