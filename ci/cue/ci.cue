package ci

import (
	"github.com/pyrlyn/ci/pipeline"
	shared "github.com/pyrlyn/ci/steps"
)

// Order: the Linux tests, then Windows; a failed job stops the rest. The repository has no linter.
// A pull request starts CI once, when it is opened or marked ready for review; drafts and later
// pushes start nothing. Comment `/ci` or `run ci` on the pull request to run it for the last commit
// (ci-command.yml). `manual-result` copies the result of such a run to the commit.
workflows: ci: {
	name: "CI"
	on: {
		pull_request: {
			branches: ["main"]
			types:    pipeline.#PullRequestTypes
		}
		push: branches: ["main"]
		workflow_dispatch: null
	}
	permissions: contents: "read"

	// A pull request and the manual runs on its branch share a group, so a new run replaces the old one.
	concurrency: pipeline.#Concurrency & {#push: "ref", "cancel-in-progress": "${{ github.event_name != 'push' }}"}
	jobs: {
		workflows: pipeline.#Generated
		check: {
			// Common metadata and the linuxX64 test executable can be built on Linux.
			// macosArm64/macosX64 targets are skipped (kotlin.native.ignoreDisabledTargets=true).
			// The mingwX64 tests run in the windows job.
			if:                pipeline.#NotDraft
			"runs-on":         "ubuntu-latest"
			"timeout-minutes": 30
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				uses: shared.#Actions.setupJava.ref
				with: {
					distribution:   "temurin"
					"java-version": "21"
				}
			}, {
				// compileCommonMainKotlinMetadata is what failed for v0.1.0-rc.2 (@JvmName on a Native-only module).
				// linuxX64Test runs the Table string-row overload test and the rest of the library tests; the uikit
				// tests check the kit against the Pyrlyn TUI Kit in Figma and the keyboard flow; the hello tests compare
				// its screens with the saved snapshots.
				name: "Compile common metadata and run linuxX64 tests"
				run: """
					./gradlew --no-daemon :tessera-core:compileCommonMainKotlinMetadata :tessera-terminal:compileCommonMainKotlinMetadata :tessera-ui:compileCommonMainKotlinMetadata :tessera-widgets:compileCommonMainKotlinMetadata :tessera-snapshot:compileCommonMainKotlinMetadata :tessera-core:linuxX64Test :tessera-terminal:linuxX64Test :tessera-ui:linuxX64Test :tessera-widgets:linuxX64Test :tessera-snapshot:linuxX64Test :examples:hello:linuxX64Test :examples:uikit:linuxX64Test

					"""
			}, {

				// The parts of the Windows console layer that need no Windows.
				name:                "C tests of the Windows console layer"
				"working-directory": "tessera-terminal/src"
				run: """
					for test in win_console_mode_guard_test win_console_text_test; do
					  cc -std=c17 -Wall -Wextra -Werror -pedantic -InativeInterop/windows \\
					    "nativeTest/c/$test.c" -o "$RUNNER_TEMP/$test"
					  "$RUNNER_TEMP/$test"
					done

					"""
			}]
		}
		windows: {
			needs:             ["workflows", "check"]
			"runs-on":         "windows-latest"
			"timeout-minutes": 45
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				uses: shared.#Actions.setupJava.ref
				with: {
					distribution:   "temurin"
					"java-version": "21"
				}
			}, {
				// Start-Process gives the probe a console window of its own, which the job itself does not have.
				name:                "Console mode probe on a real console"
				shell:               "pwsh"
				"working-directory": "tessera-terminal/src"
				run: """
					$probe = Join-Path $env:RUNNER_TEMP 'win-console-modes-probe.exe'
					gcc -std=c17 -Wall -Wextra -Werror -pedantic -InativeInterop/windows `
					  nativeInterop/windows/win_console_modes.c nativeTest/c/win_console_modes_probe.c -o $probe
					if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
					$run = Start-Process -FilePath $probe -Wait -PassThru
					if ($run.ExitCode -ne 0) { throw "The probe failed with exit code $($run.ExitCode)" }

					"""
			}, {

				// WindowsTerminalTest opens a console for itself and drives the backend through it.
				name:  "Run mingwX64 tests and build the hello example"
				shell: "pwsh"
				run: """
					./gradlew.bat --no-daemon :tessera-core:mingwX64Test :tessera-terminal:mingwX64Test :tessera-ui:mingwX64Test :tessera-widgets:mingwX64Test :tessera-snapshot:mingwX64Test :examples:hello:mingwX64Test :examples:uikit:mingwX64Test :examples:hello:linkDebugExecutableMingwX64

					"""
			}, {
				name:  "Run the hello example in a pseudoconsole"
				shell: "pwsh"
				run:   "python tools/conpty_smoke.py"
			}]
		}
		"manual-result": pipeline.#ManualResult & {needs: ["workflows", "check", "windows"]}
	}
}
