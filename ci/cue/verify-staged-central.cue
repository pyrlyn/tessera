package ci

import shared "github.com/pyrlyn/ci/steps"

// This exact, already-uploaded rc.4 deployment is never published by this workflow.
// No user-controlled inputs, PR/tag trigger, or signing credentials.
_stageGuard: "${{ github.event_name == 'workflow_dispatch' && github.repository == 'pyrlyn/tessera' && github.ref == 'refs/heads/main' }}"
_stageTagCheck: {
	name:  "Verify reviewed source and existing release tag"
	shell: "bash"
	run: """
		set -euo pipefail
		test "$GITHUB_REPOSITORY" = pyrlyn/tessera
		test "$GITHUB_EVENT_NAME" = workflow_dispatch
		test "$GITHUB_REF" = refs/heads/main
		test "$(git rev-parse HEAD)" = "$GITHUB_SHA"
		git fetch --no-tags --depth=1 https://github.com/pyrlyn/tessera.git refs/tags/v0.1.0-rc.4
		test "$(git rev-parse 'FETCH_HEAD^{commit}')" = 94945fb5e5f1911e85e6d252b9220224ac84d358
		test "$(git rev-parse 'FETCH_HEAD^{tree}')" = 6e5adebd7947fd156dc6aac46331066a0dcf689b
		test "$(git show 'FETCH_HEAD^{commit}:gradle.properties' | grep '^VERSION_NAME=')" = VERSION_NAME=0.1.0-rc.4
		test -z "$(git status --porcelain)"
		"""
}
_stageCheckout: {
	uses: shared.#Actions.checkout.ref
	with: "persist-credentials": false
}
_stageJava: {
	uses: shared.#Actions.setupJava.ref
	with: {
		distribution:   "temurin"
		"java-version": "21"
	}
}
_stageCredentials: {
	TESSERA_CENTRAL_USERNAME: "${{ secrets.SONA_USERNAME }}"
	TESSERA_CENTRAL_PASSWORD: "${{ secrets.SONA_PASSWORD }}"
}
_stageHosts: [
	{id: "linux-x64", runner: "ubuntu-24.04", python: "python3"},
	{id: "macos-arm64", runner: "macos-15", python: "python3"},
	{id: "macos-x64", runner: "macos-15-intel", python: "python3"},
	{id: "windows-x64", runner: "windows-2025", python: "python"},
]

workflows: "verify-staged-central": {
	name: "verify staged tessera rc.4 consumers"
	on: workflow_dispatch: null
	permissions: contents: "read"
	concurrency: {
		group:                "verify-tessera-staged-rc4"
		"cancel-in-progress": false
	}
	jobs: {
		for host in _stageHosts {
			"\(host.id)": {
				if:                _stageGuard
				"runs-on":         host.runner
				"timeout-minutes": 60
				steps: [_stageCheckout, _stageTagCheck, _stageJava, {
					name: "Verify pinned public Maven signing key before credentials"
					shell: "bash"
					run: "\(host.python) -B tools/staged-consumer/shared_verifier.py prepare\n\(host.python) -B tools/staged-consumer/signatures.py check-key"
				}, {
					name:  "Download only the exact validated deployment"
					shell: "bash"
					env:   _stageCredentials
					run: """
						set -euo pipefail
						\(host.python) -B tools/staged-consumer/fetch.py --stage "$RUNNER_TEMP/tessera-stage" --receipt "$RUNNER_TEMP/stage-receipt.json"
						"""
				}, {
					name:  "Verify pinned detached signatures and run native Maven consumers without credentials"
					shell: "bash"
					run: """
						set -euo pipefail
						test -z "${TESSERA_CENTRAL_USERNAME:-}${TESSERA_CENTRAL_PASSWORD:-}"
						\(host.python) -B tools/staged-consumer/proof.py verify staged --stage "$RUNNER_TEMP/tessera-stage" --stage-receipt "$RUNNER_TEMP/stage-receipt.json" --work "$RUNNER_TEMP/tessera-consumer-work" --evidence "$RUNNER_TEMP/tessera-consumer-proof"
						cp "$RUNNER_TEMP/stage-receipt.json" "$RUNNER_TEMP/tessera-consumer-proof/stage-receipt.json"
						"""
				}, {
					name: "Upload sanitized digests and behavior receipts only"
					uses: shared.#Actions.uploadArtifact.ref
					with: {
						name: "tessera-stage-${{ github.run_id }}-${{ github.run_attempt }}-\(host.id)"
						path: """
							${{ runner.temp }}/tessera-consumer-proof/stage-receipt.json
							${{ runner.temp }}/tessera-consumer-proof/signature-receipt.json
							${{ runner.temp }}/tessera-consumer-proof/proof.json
							${{ runner.temp }}/tessera-consumer-proof/cli-consumer-resolved.txt
							${{ runner.temp }}/tessera-consumer-proof/test-consumer-resolved.txt
							${{ runner.temp }}/tessera-consumer-proof/native-execution.json
							"""
						"if-no-files-found": "error"
						"retention-days":    7
					}
				}]
			}
		}
		"linux-arm64-metadata": {
			if:                _stageGuard
			"runs-on":         "ubuntu-24.04"
			"timeout-minutes": 30
			steps: [_stageCheckout, _stageTagCheck, {
				name: "Verify pinned public Maven signing key before credentials"
				shell: "bash"
				run: "python3 -B tools/staged-consumer/shared_verifier.py prepare\npython3 -B tools/staged-consumer/signatures.py check-key"
			}, {
				name:  "Validate Linux ARM64 package bytes only (not native execution)"
				shell: "bash"
				env:   _stageCredentials
				run: """
					set -euo pipefail
					python3 -B tools/staged-consumer/fetch.py --metadata-only-linuxarm64 --stage "$RUNNER_TEMP/tessera-stage" --receipt "$RUNNER_TEMP/stage-receipt.json"
					"""
			}, {
				name: "Verify every Linux ARM64 detached signature without credentials"
				shell: "bash"
				run: """
					set -euo pipefail
					test -z "${TESSERA_CENTRAL_USERNAME:-}${TESSERA_CENTRAL_PASSWORD:-}"
					python3 -B tools/staged-consumer/signatures.py verify-metadata-only --stage "$RUNNER_TEMP/tessera-stage" --stage-receipt "$RUNNER_TEMP/stage-receipt.json" --signature-receipt "$RUNNER_TEMP/signature-receipt.json"
					"""
			}, {
				name: "Upload digest and signature receipts only"
				uses: shared.#Actions.uploadArtifact.ref
				with: {
					name:                "tessera-stage-${{ github.run_id }}-${{ github.run_attempt }}-linux-arm64-metadata"
					path: """
						${{ runner.temp }}/stage-receipt.json
						${{ runner.temp }}/signature-receipt.json
						"""
					"if-no-files-found": "error"
					"retention-days":    7
				}
			}]
		}
		receipts: {
			if:                _stageGuard
			needs:             ["linux-x64", "macos-arm64", "macos-x64", "windows-x64", "linux-arm64-metadata"]
			"runs-on":         "ubuntu-24.04"
			"timeout-minutes": 5
			steps: [_stageCheckout, {
				uses: shared.#Actions.downloadArtifact.ref
				with: {pattern: "tessera-stage-${{ github.run_id }}-${{ github.run_attempt }}-*", path: "${{ runner.temp }}/receipts"}
			}, {
				name:  "Check exact shared artifact identities and report coverage"
				shell: "bash"
				run: """
					set -euo pipefail
					python3 -B tools/staged-consumer/shared_verifier.py prepare
					python3 -B tools/staged-consumer/aggregate.py "$RUNNER_TEMP/receipts"
					"""
			}]
		}
	}
}
