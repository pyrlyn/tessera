---
title: Overview
tags:
  - tessera
  - overview
---

# Overview

Tessera is a terminal UI library for Kotlin/Native. An app describes its screen with a Kotlin DSL (rows,
columns, boxes, widgets) in a content function that runs on every frame; Tessera does the layout, keeps
focus and state between frames, routes keyboard and mouse input and writes only the cells that changed to
the terminal. [[concepts|Concepts]] explains the model and [[architecture|Architecture]] the pipelines.

## Who it is for

Developers who write full-screen terminal apps in Kotlin and want them compiled to native macOS, Linux
or Windows binaries. The library targets `macosArm64`, `macosX64`, `linuxX64`, `linuxArm64` and `mingwX64`;
there is no JVM target.

## What is in the repository

- Five library modules: `tessera-core`, `tessera-terminal`, `tessera-ui` and `tessera-widgets`, each
  building on the previous one, and `tessera-snapshot` for snapshot tests, on top of `tessera-ui`. See
  [[Modules]].
- Six example apps under [examples](../examples): `hello`, `dashboard`, `gallery`, `deploy`, `files` and
  `uikit`.
- Scripts under [tools](../tools) that regenerate the screenshots, smoke-test the real terminal backend in a
  pseudo-terminal and turn the UI kit export into Figma plugin scripts.
- The guides in this vault, listed in [[Home]].

## Current state

- The version in [gradle.properties](../gradle.properties) is `0.1.0-rc.4` (next release candidate), intended for Maven group
  `io.github.pyrlyn` with one artifact per module. The [README](../README.md#using-from-maven-central) states
  that this first release is not on Maven Central yet; until it is, use Tessera from source as a composite
  build (see the README and [[getting-started|Getting started]]).
- The widget set listed in [[widgets|Widgets]] is implemented, with tests in `tessera-widgets` and in
  `examples/uikit`.
- Apps run in a real terminal through the POSIX or the Windows backend, or headlessly: `UiTester` and snapshot tests, and the
  snapshot flags of every app that passes its arguments to `runApp`. See [[testing|Testing]].

## Dependencies and related projects

The library modules depend only on each other and on the Kotlin standard library; `kotlin.test` is the
only test dependency. The terminal backends call POSIX and Win32 functions through small cinterop
definitions and need no third-party native library.

`examples/uikit` renders every widget in each of its states and exports them for the Pyrlyn TUI Kit, a
Figma file. Its tests check the widgets against that kit, and [[theming#Design kit roles|Theming]] maps the
kit's roles to `Theme`. No other Pyrlyn project is a build dependency.
