# Staged rc.4 Maven consumer verification

This optional proof checks the existing USER_MANAGED Central deployment
`58e3c432-063b-40c0-bb86-6e2d9201865e` uploaded by run
[53228340799](https://github.com/pyrlyn/tessera/actions/runs/53228340799),
from `v0.1.0-rc.4` at `94945fb5e5f1911e85e6d252b9220224ac84d358`
(tree `6e5adebd7947fd156dc6aac46331066a0dcf689b`). It does not publish,
upload, drop, or modify any deployment or tag. Upload success is not validation.
The [official Portal API](https://central.sonatype.org/publish/publish-portal-api/)
validates USER_MANAGED deployments automatically; publication is a separate choice.

After normal review and merge, an owner can manually run the generated
`verify-staged-central` workflow **on trusted main only**. No inputs, PR trigger,
release trigger, or tag trigger exist. The job verifies the existing release tag
commit, tree and version. It uses existing repository-approved Central token
secret references only in the dependency-free artifact fetch step. This does not
alter repository permissions or establish a new trust boundary against someone
who already has repository write access. A protected environment would require
separate authorization/configuration. Do not expose credential values, private
signing keys, provider response bodies, or staged artifacts in logs or uploads.

The reader polls the documented status endpoint and requires this exact UUID,
`VALIDATED`, and exactly the 42 expected Maven components for seven modules and
five published native targets plus their root metadata. Other terminal states,
missing components, redirect, mismatched metadata, missing checksum/signature,
size limits or unexpected data stop the proof. Each host uses only the endpoint
specific to the deployment, never the mixed-deployment download endpoint. Files
are placed in a fresh local Maven repo; Canonical NUL-free UTF-8 POM coordinates (including explicit UTF-8 parser,
no DTD/entities), duplicate-key-rejecting JSON,
Gradle metadata safe artifact basenames and owners/variant links, manifest SHA-256, file sizes, MD5/SHA-1 sidecars and detached
PGP signature presence are checked. Download/validation alone is not
cryptographic signature verification.

The owner explicitly confirmed the intended Maven signing primary fingerprint
`B461C53B2733E2F53EC8880852A03103496D3264` on 2027-01-02.
The pinned [shared public key snapshot](https://github.com/pyrlyn/ci/blob/3e09eece21d6310f8b5f5e4806716cd47fa08799/scripts/maven_verifier/maven-signing-key.asc)
comes from the owner's official [GitHub public key endpoint](https://github.com/listepo.gpg).
Its exact SHA-256 is
`0b2ff05c922ffbddabf96522098f43731827383ac88370f42edeb1877127766b`.
The [reviewed shared verifier pin](../tools/staged-consumer/maven-verifier-pin.json)
binds the merged `pyrlyn/ci` commit, tree and all four imported files. Each job
fetches those exact immutable Git objects before credentials, checks all file
digests and rejects extra, missing or changed files. No shared crypto source or
public key is copied into Tessera. Ordinary Linux CI runs the pinned shared
disposable-signature roundtrip as well as product-level contract tests.

This is public key material only. Every host first validates the exact bytes,
one nonrevoked/unexpired Ed25519 primary signing key, no unapproved subkey or
secret packet, and availability of GnuPG in an isolated temporary home before
Central credentials are supplied. The verification step uses no ambient keyring,
configuration, keyserver, automatic key retrieval/import or Central credentials.
It requires one valid detached binary-document signature per payload
(POM, Gradle module metadata, JAR/KLIB and declared source artifacts), using
the exact confirmed primary as signer with SHA-256/384/512, valid signature
timestamps and no bad, expired, revoked, missing, extra or unexpected signature
status. Payload and ASC hashes are checked against the exact staged manifest
before/after verification; GnuPG verifies bounded private snapshots of the exact
payload and signature bytes. Later-use checks are not an atomic interlock.
Malformed, missing or orphan signatures fail closed.
The snapshot cannot discover a later revocation or key rotation not present in
it; such a change requires separately reviewed key evidence. Do not substitute
a GitHub web-flow signing key or an unconfirmed key.

The subsequent step has no Central credentials. It performs this cryptographic
verification itself before any Gradle work, then copies the reviewed
standalone Gradle consumer fixture and existing pinned wrapper into fresh
independent Gradle/Konan homes. Pyrlyn coordinates resolve exclusively from the
local staged repository, with Central only for other groups. Both CLI and test
consumers verify exact external KMP variant closure, native KLIB hashes and
actual process behavior (help, invalid option, version, strict snapshot success
and missing/changed failure with no acceptance). An independent unpublished
version must fail with explicit missing-coordinate errors and searched
locations in the exact staged repository; incidental network/authentication
failures do not count. No source composites,
`mavenLocal`, project substitution or source fallback are permitted.

Linux x64, Apple Silicon, Intel macOS (supported by pinned Kotlin 2.4.21), and
Windows x64 use standard public hosted runners and run real native consumers.
Linux ARM64 gets a metadata/byte receipt on Linux x64; the pinned Kotlin/Native
compiler does not support ARM64 Linux as a host. Actual Linux ARM64 execution
needs an independently cross-built consumer and authorized native ARM64 run;
this workflow does not claim that coverage. The final receipt explicitly reports
four native consumers and five target metadata checks. Every stage and consumer
receipt binds the current workflow source SHA (distinct from producer tag SHA),
run ID and run attempt. Artifact names and download selection are attempt-specific;
a retry of only failed jobs cannot reuse old-attempt receipts. A complete new
attempt is required if the original attempt fails. Only metadata hashes,
normalized variant identifiers/attributes and sanitized synthetic process
receipts (expected case, exit status, stream byte counts and hashes; never raw
stdout/stderr) are retained as workflow artifacts. The aggregate checks the
exact regular-file set for each attempt: stage receipt, proof, both resolved
reports and native execution receipt for four native consumers, and only the
stage receipt for the metadata-only target. Report and execution receipt hashes
are bound to the proof, with exact KLIB/component/native variant closure, all
seven behavior cases, unchanged golden and failure artifact hashes. Each target
also supplies the complete signature receipt bound to the exact stage manifest,
payload+ASC SHA-256, pinned key fingerprint/digest, shared verifier commit/tree, version, producer tag
commit/tree and current workflow source/run/attempt; the native proof binds its
receipt hash and the aggregate checks every pair and target. Linux ARM64
metadata-only still verifies every signature without claiming native execution.
Malformed,
duplicate, missing, extra or tampered records fail closed. No unpublished Maven
file or signing material is uploaded.

Normal producer CI runs offline contract regressions, including actual pinned
public-key inspection, and a real isolated GnuPG roundtrip with disposable
synthetic Ed25519 keys (valid signature, wrong signer, changed payload and
multiple armor rejection). That test does not sign or verify actual staged
Maven artifacts and uses no production signing material. The staged
workflow has not run merely because its source exists. Before publication,
review real receipts, actual Central validation, the cryptographically verified
pinned signer and accepted target scope. Upload success, a signed download
receipt, or this source change alone is not publication authorization. After independently authorized publication, the same source fixture can
verify Central-only resolution against a previous same-target staged proof:

```sh
export RUNNER_TEMP="$(mktemp -d)"
python3 -B tools/staged-consumer/shared_verifier.py prepare
python3 -B tools/staged-consumer/proof.py verify central \
  --staged-proof /path/to/proof.json \
  --staged-download-receipt /path/to/stage-receipt.json \
  --staged-signature-receipt /path/to/signature-receipt.json \
  --work /path/to/new-work --evidence /path/to/new-evidence
```

Use the clean checkout of the exact staged-proof workflow source SHA recorded
in the staged receipt, not merely the release tag or a later main.
This also checks that the public KLIB bytes and resolved variant graph equal the
reviewed staged evidence. A tag or matching version alone is not proof of
published artifact identity.
