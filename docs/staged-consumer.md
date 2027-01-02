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
PGP signature presence are checked. This proves Central validation and signature
presence, **not independent cryptographic verification against a trusted public
signing key**. That would require a separately verified public fingerprint/key.

The subsequent step has no Central credentials. It copies the reviewed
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
seven behavior cases, unchanged golden and failure artifact hashes. Malformed,
duplicate, missing, extra or tampered records fail closed. No unpublished Maven
file or signing material is uploaded.

Normal producer CI runs the pure offline contract regressions only. The staged
workflow has not run merely because its source exists. Before publication,
review real receipts, actual Central validation, the signer and accepted target
scope. After independently authorized publication, the same source fixture can
verify Central-only resolution against a previous same-target staged proof:

```sh
python3 -B tools/staged-consumer/proof.py verify central \
  --staged-proof /path/to/proof.json \
  --work /path/to/new-work --evidence /path/to/new-evidence
```

Use the clean checkout of the exact staged-proof workflow source SHA recorded
in the staged receipt, not merely the release tag or a later main.
This also checks that the public KLIB bytes and resolved variant graph equal the
reviewed staged evidence. A tag or matching version alone is not proof of
published artifact identity.
