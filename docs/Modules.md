---
title: Modules
tags:
  - tessera
  - module
---

# Modules

The build has seven library modules, a set of example apps, the build conventions and a few scripts. Four of
the library modules form a chain: each one exposes the one below it with `api`, so a dependency on
`tessera-widgets` brings in all four. The fifth, `tessera-snapshot`, builds on `tessera-ui` and is meant for
tests. `tessera-test` depends on snapshot; `tessera-cli` is an independent parser.

```mermaid
graph TD
    examples[examples/*] --> widgets[tessera-widgets]
    widgets --> ui[tessera-ui]
    test[tessera-test] --> snapshot[tessera-snapshot]
    snapshot --> ui
    cli[tessera-cli]
    ui --> terminal[tessera-terminal]
    terminal --> core[tessera-core]
```

[[architecture|Architecture]] describes how the modules work together at run time.

## tessera-cli

The independent command-tree parser, help, completion and manpage generation. See [[cli|Command-line interfaces]].

## tessera-test

Reusable terminal and snapshot testing. See [module guide](../tessera-test/readme.md).

## tessera-core

Package `tessera.core`. Styles, colors, text and the cell buffer; nothing here touches a terminal.

- [Buffer.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Buffer.kt): `Cell` and `Buffer`, the grid
  of cells a frame is drawn into.
- [Canvas.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Canvas.kt): `Canvas`, clipped drawing
  into a buffer.
- [Style.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Style.kt),
  [Color.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Color.kt) and
  [Sgr.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Sgr.kt): `Style`, `Color`, `ColorDepth`,
  `Color.downsample` and the SGR escape sequences.
- [Text.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Text.kt) and
  [TextWidth.kt](../tessera-core/src/commonMain/kotlin/tessera/core/TextWidth.kt): `Span`, `Line`,
  `line { }`, grapheme splitting, display width, truncation and wrapping.
- [Geometry.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Geometry.kt) and
  [Glyphs.kt](../tessera-core/src/commonMain/kotlin/tessera/core/Glyphs.kt): `Position`, `Size`, `Insets`,
  `Rect`, `Glyphs` and `BorderStyle`.
- [export/Exporters.kt](../tessera-core/src/commonMain/kotlin/tessera/core/export/Exporters.kt): package
  `tessera.core.export`, with `Buffer.toPlainText`, `toAnsi`, `toJson` and `toSvg`.

Depends on: the Kotlin standard library only. Tests:
[CoreTest.kt](../tessera-core/src/commonTest/kotlin/tessera/core/CoreTest.kt) and
[ToFixedLargeTest.kt](../tessera-core/src/commonTest/kotlin/tessera/core/ToFixedLargeTest.kt).

## tessera-terminal

Package `tessera.terminal`. Events, the terminal interface and its backends, input decoding and frame
output.

- [Events.kt](../tessera-terminal/src/commonMain/kotlin/tessera/terminal/Events.kt): `Event` and its
  types (`KeyEvent`, `MouseEvent`, `PasteEvent`, `ResizeEvent`, `FocusEvent`) and `KeyBinding`.
- [Terminal.kt](../tessera-terminal/src/commonMain/kotlin/tessera/terminal/Terminal.kt): the `Terminal`
  interface, `TerminalOptions`, `KittyKeyboard`, `TerminalModes` (the sequences that apply the options and undo
  them), `MouseMode` and `Capabilities`.
- [InputDecoder.kt](../tessera-terminal/src/commonMain/kotlin/tessera/terminal/InputDecoder.kt):
  `InputDecoder`, from input bytes to events.
- [FrameRenderer.kt](../tessera-terminal/src/commonMain/kotlin/tessera/terminal/FrameRenderer.kt):
  `FrameRenderer`, which diffs a buffer against the previous frame and produces the bytes to write, and
  `Hyperlinks`.
- [InlineScreen.kt](../tessera-terminal/src/commonMain/kotlin/tessera/terminal/InlineScreen.kt):
  `InlineScreen`, a live region on the main screen with finished lines printed above it. See
  [[architecture#Inline mode|Inline mode]].
- [HeadlessTerminal.kt](../tessera-terminal/src/commonMain/kotlin/tessera/terminal/HeadlessTerminal.kt):
  `HeadlessTerminal`, an in-memory `Terminal`.
- [Platform.kt](../tessera-terminal/src/commonMain/kotlin/tessera/terminal/Platform.kt): the `expect`
  functions `systemTerminal()`, `getEnv` and `writeTextFile`; their `actual` side is in
  [Platform.posix.kt](../tessera-terminal/src/posixMain/kotlin/tessera/terminal/Platform.posix.kt) and
  [Platform.windows.kt](../tessera-terminal/src/mingwX64Main/kotlin/tessera/terminal/Platform.windows.kt).
- [PosixTerminal.kt](../tessera-terminal/src/posixMain/kotlin/tessera/terminal/PosixTerminal.kt):
  `PosixTerminal`, the backend `systemTerminal()` returns on macOS and Linux.
- [WindowsTerminal.kt](../tessera-terminal/src/mingwX64Main/kotlin/tessera/terminal/WindowsTerminal.kt):
  `WindowsTerminal`, the backend `systemTerminal()` returns on Windows, and the Windows capability defaults.
- [tty.def](../tessera-terminal/src/nativeInterop/cinterop/tty.def): the cinterop definition with the C
  helpers for termios, signals and `poll`, bound as package `tessera.terminal.tty`.
- [win_console.def](../tessera-terminal/src/nativeInterop/cinterop/win_console.def): the cinterop definition
  for the C sources in [nativeInterop/windows](../tessera-terminal/src/nativeInterop/windows), bound as package
  `tessera.terminal.win`: `win_console_modes` saves and restores the console modes, `win_console_terminal`
  reads, writes and waits, `win_console_text` turns key records into UTF-8.

Depends on: `tessera-core`. Tests:
[InputDecoderTest.kt](../tessera-terminal/src/commonTest/kotlin/tessera/terminal/InputDecoderTest.kt),
[KeyBindingTest.kt](../tessera-terminal/src/commonTest/kotlin/tessera/terminal/KeyBindingTest.kt),
[KittyKeyboardTest.kt](../tessera-terminal/src/commonTest/kotlin/tessera/terminal/KittyKeyboardTest.kt),
[TerminalModesTest.kt](../tessera-terminal/src/commonTest/kotlin/tessera/terminal/TerminalModesTest.kt),
[InlineScreenTest.kt](../tessera-terminal/src/commonTest/kotlin/tessera/terminal/InlineScreenTest.kt),
[PosixPlatformTest.kt](../tessera-terminal/src/posixTest/kotlin/tessera/terminal/PosixPlatformTest.kt),
[WindowsPlatformTest.kt](../tessera-terminal/src/mingwX64Test/kotlin/tessera/terminal/WindowsPlatformTest.kt),
[WindowsTerminalTest.kt](../tessera-terminal/src/mingwX64Test/kotlin/tessera/terminal/WindowsTerminalTest.kt) and
the C tests in [nativeTest/c](../tessera-terminal/src/nativeTest/c).

## tessera-ui

Package `tessera.ui`. The DSL, the node tree, layout, state, focus and input routing, and the app loop.

- [App.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/App.kt): `runApp` and `AppConfig`, the entry
  point of every app.
- [Ui.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/Ui.kt): `Ui`, the scope the content function
  runs in.
- [UiRuntime.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/UiRuntime.kt): `UiRuntime`, which builds,
  lays out and renders the tree and dispatches events.
- [Node.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/Node.kt): `Node`, the base class of every
  element, with `UiContext` and `KeyHint`. See [[custom-widgets|Custom widgets]].
- [Layout.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/Layout.kt) and
  [Modifier.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/Modifier.kt): the container nodes
  (`FlexNode`, `BoxNode`, `StackNode`, `ScrollNode`, `OverlayNode` and others), `Modifier`, `Dimension`,
  `Alignment` and `Justify`. See [[layout|Layout]].
- [State.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/State.kt): `MutableState`, `mutableStateOf`
  and `ScrollState`.
- [Theme.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/Theme.kt): `Theme` and `Intent`. See
  [[theming|Theming]].
- [testing/UiTester.kt](../tessera-ui/src/commonMain/kotlin/tessera/ui/testing/UiTester.kt): package
  `tessera.ui.testing`, with `UiTester`. It is part of the main source set, so apps can use it in their own
  tests. See [[testing|Testing]].

Depends on: `tessera-terminal`. Tests:
[UiRuntimeTest.kt](../tessera-ui/src/commonTest/kotlin/tessera/ui/UiRuntimeTest.kt) and
[InlineAppTest.kt](../tessera-ui/src/commonTest/kotlin/tessera/ui/InlineAppTest.kt).

## tessera-widgets

Package `tessera.widgets`. All widgets, one file per widget or widget family under
[tessera-widgets/src/commonMain/kotlin/tessera/widgets](../tessera-widgets/src/commonMain/kotlin/tessera/widgets).
Widgets are extension functions on `Ui`, built on the public `tessera-ui` API. The catalog with signatures,
keys and examples is [[widgets|Widgets]].

Depends on: `tessera-ui`. Tests: the files under
[tessera-widgets/src/commonTest/kotlin/tessera/widgets](../tessera-widgets/src/commonTest/kotlin/tessera/widgets),
grouped by widget family.

## tessera-snapshot

Package `tessera.snapshot`. Snapshot tests for terminal screens; apps depend on it from their test source sets
only. [[testing#Snapshot tests|Testing]] shows how to use it and describes the file format.

- [Snapshot.kt](../tessera-snapshot/src/commonMain/kotlin/tessera/snapshot/Snapshot.kt): `Snapshot`, a screen with its styles and cursor, and
  the `snapshot()` functions that take one from a `Buffer`, a `UiTester` or a `HeadlessTerminal`.
- [SnapshotStore.kt](../tessera-snapshot/src/commonMain/kotlin/tessera/snapshot/SnapshotStore.kt): `assertSnapshot` and
  `SnapshotStore`, which finds, compares and updates the `.snap` files.
- [SnapshotFormat.kt](../tessera-snapshot/src/commonMain/kotlin/tessera/snapshot/SnapshotFormat.kt): the `.snap` text format,
  written and read.
- [SnapshotDiff.kt](../tessera-snapshot/src/commonMain/kotlin/tessera/snapshot/SnapshotDiff.kt): `SnapshotDiff`, the differences as text
  or as an SVG picture.
- [TerminalScreen.kt](../tessera-snapshot/src/commonMain/kotlin/tessera/snapshot/TerminalScreen.kt): `TerminalScreen`, which turns
  terminal output back into a buffer.

Depends on: `tessera-ui`. File access is in
[Files.posix.kt](../tessera-snapshot/src/posixMain/kotlin/tessera/snapshot/Files.posix.kt) and
[Files.windows.kt](../tessera-snapshot/src/mingwX64Main/kotlin/tessera/snapshot/Files.windows.kt). Tests: the files under
[tessera-snapshot/src/commonTest/kotlin/tessera/snapshot](../tessera-snapshot/src/commonTest/kotlin/tessera/snapshot).

## examples

Each directory under [examples](../examples) with a `build.gradle.kts` is an app built with the
`tessera.example` convention. The entry point of each is `src/commonMain/kotlin/Main.kt`.

| Example | What it is |
|---------|------------|
| `hello` | The smallest app: a counter with two buttons |
| `dashboard` | An ops dashboard: sessions and tools, a scrollback with a prompt, a system monitor |
| `gallery` | A tour of every widget, one tab per topic |
| `deploy` | A deployment wizard: a form, a live summary, a confirmation and a rollout view |
| `files` | A file manager over an in-memory project: a folder tree, a sortable table and a preview |
| `uikit` | Every widget in each of its states, a keyboard flow (`--flow`) and a headless export (`--kit-export=DIR`) |

Two examples have tests, and CI runs both. Those of `uikit`
([examples/uikit/src/commonTest/kotlin](../examples/uikit/src/commonTest/kotlin)) check the kit against the
Figma file, the panels, which that file does not have yet, and the keyboard flow. Those of `hello`
([examples/hello/src/commonTest](../examples/hello/src/commonTest)) compare its screens with saved snapshots.

## build-logic

An included build with the two convention plugins,
[tessera.library.gradle.kts](../build-logic/src/main/kotlin/tessera.library.gradle.kts) and
[tessera.example.gradle.kts](../build-logic/src/main/kotlin/tessera.example.gradle.kts). See
[[Build#Build layout|Build]].

## tools

- [snapshots.sh](../tools/snapshots.sh): regenerates `docs/images` from the example apps.
- [pty_smoke.py](../tools/pty_smoke.py): runs the `hello` example in a pseudo-terminal to check the real
  terminal backend.
- [uikit-figma.js](../tools/uikit-figma.js): turns the `uikit --kit-export` output into Figma plugin
  scripts; the [README](../README.md#widgets) shows the commands.
