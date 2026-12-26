# AGENTS.md

If an AGENTS.md or CLAUDE.md exists higher in the tree, follow it too; on conflict, ask the creator.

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
| `build-logic` | Convention plugins `tessera.library` and `tessera.example` |
| `examples` | Example apps; `examples/uikit` also holds the UI kit tests, `examples/hello` the snapshot tests |
| `tools` | Snapshot, PTY and ConPTY smoke-test and Figma export scripts |
| `docs` | Documentation vault |

## Documentation

Docs and specs are kept in Obsidian format. The repository root is the vault (`.obsidian/`);
notes live in `docs/` and start from `docs/Home.md`.

- Every note starts with YAML frontmatter: `title` and `tags` (the repository name plus the note
  type: `moc`, `overview`, `architecture`, `module`, `guide`, `reference`, `spec`, `research` or
  `adr`).
- Link notes with wiki-links (`[[Note]]`, `[[Note#Heading]]`, `[[Note|text]]`) and embed with
  `![[file]]`. Use Markdown links only for URLs and for source files and folders.
- Every new note is linked from `docs/Home.md` or from a note it links to. No orphan notes and no
  broken wiki-links.
- `README.md`, `AGENTS.md`, `CONTRIBUTING.md`, the changelog and the plan files stay plain GitHub
  Markdown.
- A change that alters behavior a note describes updates that note in the same pull request.

## CI workflows

`.github/workflows/*.yml` are generated from the CUE package in `ci/cue`, which takes the shared
rules from [pyrlyn/ci](https://github.com/pyrlyn/ci). Edit the CUE, never the YAML:

```bash
bash ci/cue/gen.sh         # write the workflows
bash ci/cue/gen.sh check   # fail when they differ
bash ci/cue/gen.sh update  # take the newest pyrlyn/ci, then write them
```
