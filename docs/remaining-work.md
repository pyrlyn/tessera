---
title: Remaining work
tags:
  - tessera
  - reference
---

# Remaining work

As of 2026-12-31, the library, its widgets, the POSIX and Windows terminal backends and the snapshot test package
are on `main` and tested. Nothing is on Maven Central yet, so projects build Tessera from source. See [[Overview]]
for the current state.

## P1: next

- [ ] **Publish a release with `tessera-snapshot` and Windows support.** A project can depend on Tessera from Maven
  Central. The `v0.1.0-rc.3` tag is older than both, so a new version is needed. Done when all five modules resolve
  in a clean project and the README names that version.
  Source: [gradle.properties](../gradle.properties), [[Build#Publishing|Publishing]].
- [ ] **Merge the inline screen, the kitty keyboard and the panel widgets.** They live on a branch that
  [cox](https://github.com/pyrlyn/cox) already builds against. Done when the work is rebased on `main`, runs on the
  Windows backend too, and is tested and merged.
  Source: [branch cox-k6](https://github.com/pyrlyn/tessera/tree/cox-k6).

## P2: planned

- [ ] **Build and test the macOS targets in CI.** Today the first build of them in CI is the release itself. Done when
  a pull request runs the `macosArm64` tests. Source: [[Build]].

## P3: polish

- [ ] **Add a lint and format check.** Done when CI enforces one code style. Source: [[Build]].
- [ ] **Hyperlinks in cells.** Done when a cell can carry an OSC 8 link and other terminals show plain text.
  Source: [cox K6 design note](https://github.com/pyrlyn/cox/blob/main/docs/design/k6-tui.md).

## Used by other projects

- [rtok](https://github.com/pyrlyn/rtok) runs its whole terminal UI on Tessera since 0.21.0. Its screen tests do not use
  `tessera-snapshot` yet; that work is planned in rtok. [[testing|Testing]] describes the package.
- [cox](https://github.com/pyrlyn/cox) needs the branch above on `main` before its terminal UI can run on Windows.

## In progress

- [#18](https://github.com/pyrlyn/tessera/pull/18): an automatic backup of a SonarCloud CI change; to be finished or
  closed.
