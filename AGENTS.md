# AGENTS.md

If an AGENTS.md or CLAUDE.md exists higher in the tree, follow it too; on conflict, ask the creator.

Before changing this repository, read the [organization-wide policy](https://github.com/pyrlyn/.github/blob/main/docs/Home.md),
including Markdown filenames, toolchains, verification and accepted pull request rules.
Follow the applicable [Kotlin/Gradle profile](https://github.com/pyrlyn/.github/blob/main/docs/profiles/kotlin.md)
and [CUE-generated CI profile](https://github.com/pyrlyn/.github/blob/main/docs/profiles/ci-cue.md).
Follow more-specific local and nested agent instructions as well. Do not silently override mandatory
organization safety or owner rules; ask the maintainer if instructions conflict.

## What this repo is

Tessera is a terminal UI library for Kotlin/Native (`macosArm64`, `macosX64`, `linuxX64`, `linuxArm64`,
`mingwX64`).
Apps describe the screen with a Kotlin DSL; the library handles layout, focus, keyboard and mouse input and
diffed terminal output. It is built with Gradle (JDK 21) and published to Maven Central under the group
`io.github.pyrlyn`.

| Path | Role |
|------|------|
| `tessera-core`, `tessera-terminal`, `tessera-ui`, `tessera-widgets` | The main library modules, each depending on the previous one |
| `tessera-snapshot` | Snapshot tests for terminal screens, on top of `tessera-ui` |
| `tessera-cli` | Independent CLI parser, command model and help/completion/manual generation |
| `tessera-test` | Reusable test harness, native fixtures and host-process checks |
| `build-logic` | Convention plugins `tessera.library` and `tessera.example` |
| `examples` | Example apps; `examples/uikit` also holds the UI kit tests, `examples/hello` the snapshot tests |
| `tools` | Snapshot, PTY and ConPTY smoke-test and Figma export scripts |
| `docs` | Documentation vault |

## Dependency boundaries

Use Tessera-owned interfaces and value types in public APIs. External runtime libraries must be hidden behind owned adapters and must not leak third-party implementation types. Keep the CLI independent of the UI/terminal stack and test tools in test/host layers.

## Documentation

The repository root is the Obsidian vault (`.obsidian/`); notes live in `docs/` and start from
`docs/Home.md`. Follow the [organization Markdown vault rules](https://github.com/pyrlyn/.github/blob/main/docs/markdown-vault.md).
Use wiki-links and embeds for internal vault notes; use Markdown links only for external URLs and
source files and folders. Preserve these repository-specific paths and conventions.

## CI workflows

`.github/workflows/*.yml` are generated from the CUE package in `ci/cue`, using
[pyrlyn/ci](https://github.com/pyrlyn/ci). Follow the [organization CI rules](https://github.com/pyrlyn/.github/blob/main/docs/ci-and-infra.md)
and use these exact repository commands:

```bash
bash ci/cue/gen.sh         # write the workflows
bash ci/cue/gen.sh check   # fail when they differ
bash ci/cue/gen.sh update  # take the newest pyrlyn/ci, then write them
```
