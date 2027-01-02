"""Offline parser/identity negatives and actual pinned public-key inspection.

Synthetic status/receipt data exercises rejection only; it does not prove
a cryptographic signature. Real ephemeral GPG roundtrip is a separate CI test.
"""
import pathlib
import sys
import tempfile
import unittest

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[1]))
import signatures

NOW = signatures.KEY_CREATED + 100


def status(fingerprint=signatures.FINGERPRINT, primary=signatures.FINGERPRINT,
           hash_algorithm="8", sigclass="00", created=signatures.KEY_CREATED, expires=0):
    return ("[GNUPG:] NEWSIG\n"
            f"[GNUPG:] KEY_CONSIDERED {fingerprint} 0\n"
            f"[GNUPG:] GOODSIG {fingerprint[-16:]} fixture\n"
            f"[GNUPG:] VALIDSIG {fingerprint} 2026-12-16 {created} {expires} 4 0 22 {hash_algorithm} {sigclass} {primary}\n")


class SignatureTests(unittest.TestCase):
    def test_actual_confirmed_public_key_inspection(self):
        with tempfile.TemporaryDirectory(prefix="tessera-pgp-test-") as home:
            signatures.PinnedGpg(pathlib.Path(home))

    def test_status_exact_pinned_signer(self):
        result = signatures.parse_status(status(), NOW)
        self.assertEqual(result["signer_fingerprint"], signatures.FINGERPRINT)
        self.assertEqual(result["primary_fingerprint"], signatures.FINGERPRINT)

    def test_wrong_signer_primary_algorithm_time_class(self):
        for kwargs in ({"fingerprint": "0" * 40}, {"primary": "0" * 40},
                       {"hash_algorithm": "2"}, {"sigclass": "01"},
                       {"created": signatures.KEY_CREATED - 1}, {"created": NOW + 1},
                       {"expires": NOW}):
            with self.subTest(kwargs=kwargs), self.assertRaises(signatures.VerificationError):
                signatures.parse_status(status(**kwargs), NOW)

    def test_nonvalid_duplicate_or_extra_status(self):
        for value in (status() + status(), status() + "[GNUPG:] BADSIG wrong\n",
                      status() + "[GNUPG:] EXPKEYSIG wrong\n", status() + "[GNUPG:] REVKEYSIG wrong\n",
                      status() + "[GNUPG:] ERRSIG wrong\n", status() + "[GNUPG:] NO_PUBKEY wrong\n",
                      status() + "[GNUPG:] EXPSIG wrong\n", status() + "raw output\n",
                      status().replace("[GNUPG:] NEWSIG\n", "")):
            with self.assertRaises(signatures.VerificationError):
                signatures.parse_status(value, NOW)

    def test_strict_single_detached_armor(self):
        sample = b"-----BEGIN PGP SIGNATURE-----\n\nZml4dHVyZQ==\n-----END PGP SIGNATURE-----\n"
        signatures.check_signature_armor(sample)
        for data in (sample * 2, b"prefix\n" + sample, sample + b"trailing\n",
                     sample + b"\n", sample.replace(b"Zml4", b"\x00Zml4")):
            with self.assertRaises(signatures.VerificationError):
                signatures.check_signature_armor(data)


if __name__ == "__main__":
    unittest.main()
