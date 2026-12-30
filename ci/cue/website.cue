// Keep existing website deployment triggers and reusable workflow behavior.
package ci

workflows: website: {
	name:   "Website"
	_paths: ["website/**", "docs/**", "README.md", ".github/workflows/website.yml"]
	on: {
		push: {branches: ["main"], paths: _paths}
		pull_request: paths: _paths
		workflow_dispatch: {}
	}
	permissions: contents: "read"
	jobs: website: {
		permissions: {
			contents:        "read"
			actions:         "read" // Verify exact uploaded Pages artifact.
			pages:           "write"
			"id-token":      "write"
			"pull-requests": "write"
		}
		uses:    "pyrlyn/ci/.github/workflows/website.yml@cc00b38f204943e2aaff146b58edff2a9ddea223"
		secrets: "inherit"
	}
}
