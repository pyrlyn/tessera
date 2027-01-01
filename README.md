> [!WARNING]
> **In development.** This project has no stable release yet.

<h1><picture><source media="(prefers-color-scheme: dark)" srcset="assets/logo-dark.svg"><img src="assets/logo.svg" width="32" height="32" align="absmiddle" alt=""></picture> Tessera</h1>

Tessera is a terminal UI library for Kotlin/Native. You describe the screen with a small Kotlin DSL
(rows, columns, boxes, widgets) and Tessera handles layout, focus, keyboard and mouse input, and output
that only redraws what changed.

It is designed to work in any terminal. The default theme uses only the terminal's own 16 colors, so apps
pick up the user's color scheme and stay readable on light and dark backgrounds. Every widget falls back
to ASCII symbols and to bold, underline and reverse video when Unicode or colors are not available.

```kotlin
fun main(args: Array<String>) = runApp(args, AppConfig(title = "Greeter", mouse = MouseMode.Buttons)) {
    val name = remember { TextFieldState() }
    var greeting by remember { mutableStateOf("") }

    column(Modifier.padding(1), gap = 1) {
        textField(name, placeholder = "Your name", label = "Name", onSubmit = { greeting = "Hello, $it!" })
        button("Greet", variant = ButtonVariant.Filled, intent = Intent.Accent) { greeting = "Hello, ${name.text}!" }
        if (greeting.isNotEmpty()) text(greeting, theme.success)
        spacer()
        keyHints()
    }
    onKey("esc", "quit") { quit() }
}
```

```
 ╭─ Name ───────────────────────────────────────╮
 │ Ada                                          │
 ╰──────────────────────────────────────────────╯

   Greet

 Hello, Ada!

 ↵ submit · Esc quit
```

## Features

- **Declarative UI.** The content function runs on every frame and describes the whole screen. State lives
  in `remember { … }` or in your own classes; there is nothing to invalidate.
- **Flexbox-style layout.** `column`, `row`, `box`, `stack`, `center`, `scroll`, `overlay` and `spacer`, with
  fixed, percentage, fill-by-weight and content sizes, gaps, alignment and justification.
- **Keyboard first, mouse too.** A focus chain with Tab/Shift+Tab, scoped key bindings with automatic key-hint
  bars, modal overlays that restore focus, and clicks, drags, the wheel and hover.
- **A complete widget set.** Buttons, text inputs, selects, sliders, virtualized lists, tables and trees, tabs, logs, charts,
  dialogs, menus, toasts and more.
- **Portable by default.** 16 ANSI colors, `NO_COLOR` support, ASCII and monochrome fallbacks, and truecolor
  that is downsampled automatically for 256- and 16-color terminals.
- **Efficient output.** Frames are diffed cell by cell and written with synchronized output, so there is no
  flicker even over SSH.
- **Inline mode.** A live region at the bottom of the terminal, with finished lines printed above it into the
  shell's own scrollback, for chats, logs and REPLs ([Architecture](docs/architecture.md#inline-mode)).
- **Robust terminal handling.** Raw mode, alternate screen, bracketed paste, the kitty keyboard protocol,
  resize, Ctrl+Z suspend and signals. The terminal is restored on exit, on uncaught errors and on termination signals.
- **Testable.** `UiTester` drives a UI headlessly with a virtual clock, `tessera-snapshot` compares screens with
  saved ones and shows what changed, and every app can write its screen as text, ANSI, JSON or SVG from the
  command line.

## Modules

| Module             | Package            | Contents                                                                                    |
|--------------------|--------------------|---------------------------------------------------------------------------------------------|
| `tessera-core`     | `tessera.core`     | `Style`, `Color`, `Line`/`Span` and `line { }`, `Buffer`, `Canvas`, `Glyphs`, `BorderStyle`, text width; exporters in `tessera.core.export` |
| `tessera-terminal` | `tessera.terminal` | Events, `KeyBinding`, `Terminal` and the POSIX backend, `InputDecoder`, `FrameRenderer`, capability detection |
| `tessera-ui`       | `tessera.ui`       | The `Ui` DSL, layout containers, `Modifier`, state, focus and input routing, `Theme`, `runApp`, `testing.UiTester` |
| `tessera-widgets`  | `tessera.widgets`  | All widgets                                                                                 |
| `tessera-snapshot` | `tessera.snapshot` | For tests: `assertSnapshot`, the `.snap` text format, diffs, `TerminalScreen`                |
| `tessera-cli`      | `cli`              | Independent command model, parser, help, completion scripts, manpages |
| `tessera-test`     | `tessera.test`     | Reusable test harness, terminal interaction and snapshot checks |

The first four UI modules form an `api` chain. `tessera-snapshot` builds on `tessera-ui`, and `tessera-test` builds on snapshot for tests. `tessera-cli` is independent of UI and terminal modules.
The library targets `macosArm64`, `macosX64`, `linuxX64`, `linuxArm64` and `mingwX64` (Windows 10 1809 or later).

## Quick start

Tessera releases go to Maven Central (see [Using from Maven Central](#using-from-maven-central)); you can also build it
from source. You need JDK 21; the Gradle wrapper in this repository downloads Gradle.

### Inside this repository

Every directory under `examples/` that has a `build.gradle.kts` is an example app. Create one:

```kotlin
// examples/greeter/build.gradle.kts
plugins { id("tessera.example") }
```

Put the code above in `examples/greeter/src/commonMain/kotlin/Main.kt` and build it:

```sh
./gradlew :examples:greeter:linkDebugExecutableMacosArm64
./examples/greeter/build/bin/macosArm64/debugExecutable/greeter.kexe
```

### In your own project

To build from source, check out Tessera next to your project and include it as a composite build. Gradle then
resolves `io.github.pyrlyn:<module>` to the projects of the included build:

```kotlin
// settings.gradle.kts
rootProject.name = "my-app"

dependencyResolutionManagement {
    repositories { mavenCentral() }
}

includeBuild("../tessera")
```

```kotlin
// build.gradle.kts
plugins {
    kotlin("multiplatform") version "2.4.21"
}

kotlin {
    listOf(macosArm64(), macosX64(), linuxX64(), linuxArm64(), mingwX64()).forEach { target ->
        target.binaries.executable { entryPoint = "main" }
    }

    sourceSets {
        commonMain.dependencies {
            implementation("io.github.pyrlyn:tessera-widgets")
        }
    }
}
```

### Using from Maven Central

Releases go to Maven Central under the group `io.github.pyrlyn`, one artifact per module (`tessera-core`,
`tessera-terminal`, `tessera-ui`, `tessera-widgets`, `tessera-snapshot`, `tessera-cli`, `tessera-test`). Version `0.1.0-rc.4` is the next release candidate; these coordinates are usable from Maven Central only after publication has completed.
Depending on `tessera-widgets` brings in the four UI modules:

```kotlin
// build.gradle.kts of a Kotlin Multiplatform project
repositories { mavenCentral() }

kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("io.github.pyrlyn:tessera-widgets:0.1.0-rc.4")
        }
    }
}
```

See [Getting started](docs/getting-started.md) for the imports and a walkthrough.

## Screenshots

| | |
|---|---|
| ![Dashboard](docs/images/dashboard.png) | ![Widget gallery](docs/images/gallery.png) |
| `examples/dashboard` | `examples/gallery` |
| ![Deploy](docs/images/deploy.png) | ![Files](docs/images/files.png) |
| `examples/deploy` | `examples/files` |
| ![Hello](docs/images/hello.png) | |
| `examples/hello` | |

## Widgets

| Group       | Widgets |
|-------------|---------|
| Inputs      | `button`, `checkbox`, `switch`, `radioGroup`, `textField`, `textArea`, `select`, `multiSelect`, `autocomplete`, `numberField`, `segmented`, `tagInput`, `datePicker`, `slider` |
| Collections | `list`, `table`, `tree`, `tabs`, `logView` |
| Navigation  | `breadcrumbs`, `pagination`, `collapsible`, `link` |
| Display     | `text`, `progressBar`, `gauge`, `sparkline`, `barChart`, `spinner`, `badge`, `divider`, `stepper`, `kbd`, `statusBar`, `keyHints` |
| Cards and panels | `railCard`, `statusLine`, `notice`, `banner`, `checklist`, `keyChoices`, `picker`, `diffBlock` |
| Overlays    | `dialog`, `confirmDialog`, `menu`, `menuBar`, `commandPalette`, `toasts` |

The [widget catalog](docs/widgets.md) shows the signature, keys, mouse support and an example for each.

`examples/uikit` shows every widget in each of its states. Run it to browse them live, or export them for the
Figma UI kit:

```bash
./examples/uikit/build/bin/macosArm64/debugExecutable/uikit.kexe --kit-export=build/kit
node tools/uikit-figma.js build/kit build/kit/figma
```

The second command writes Figma plugin scripts (`00-setup.js`, then one per batch of components, the state guide
and a Light preview). Run them in order, for example with the Figma plugin API or the Figma MCP `use_figma` tool:
they build the "TUI UIkit" page in the structure of the Pyrlyn TUI Kit, with the "TUI · Color" palette (Dark and
Light modes), the "TUI · Themes" `ui/` roles, the "TUI · Grid" metrics and one component set per widget, placed
in the kit's Foundations, Atoms, Molecules, Organisms and Examples sections. See
[Theming](docs/theming.md#design-kit-roles) for how the kit's roles map to `Theme`.

`uikit --flow` runs the kit's "Keyboard · Terminal" page: the services table, its file menu and the command
palette, in a 60, 80 or 140 column viewport (keys `1`, `2`, `3`). Arrows select rows, `M` opens the menu, `P` the
palette, `Esc` goes back.

The uikit tests (`./gradlew :examples:uikit:macosArm64Test`) check the kit against the Figma file: the same 41
component sets and 213 variants, every disabled state drawn with `Theme.disabled` and no accent, every focused
state with the accent or the cursor, error states and tones in their colours, every state readable under
`Theme.Mono` (`NO_COLOR`) and drawn in ASCII under `Glyphs.Ascii`, and the keyboard flow in all three widths.

## Documentation

- [Home](docs/Home.md): the map of all notes; `docs/` is an Obsidian vault
- [Getting started](docs/getting-started.md): toolchain, your first app, running it, snapshot mode
- [Concepts](docs/concepts.md): the frame cycle, state, identity, timers, quitting
- [Layout](docs/layout.md): containers, `Modifier`, sizing rules, worked examples
- [Input](docs/input.md): focus, key bindings, modal overlays, mouse, paste
- [Widgets](docs/widgets.md): the catalog
- [Theming](docs/theming.md): portable colors, `Theme`, `Intent`, fallbacks, environment variables
- [Custom widgets](docs/custom-widgets.md): writing your own `Node`
- [Testing](docs/testing.md): `UiTester`, snapshot tests, buffer export
- [Architecture](docs/architecture.md): modules, the rendering and input pipelines, the terminal backend

## Running the examples

Link an example, then start the binary in a terminal:

```sh
./gradlew :examples:dashboard:linkDebugExecutableMacosArm64
./examples/dashboard/build/bin/macosArm64/debugExecutable/dashboard.kexe
```

Replace `MacosArm64` with `MacosX64`, `LinuxX64` or `LinuxArm64` (and the `bin/` directory accordingly) on
other machines. `./gradlew :examples:<name>:runDebugExecutableMacosArm64` builds and starts the app too, but
Gradle does not connect the app to your terminal, so a full-screen app only works when you run the binary
directly.

Ctrl+C always quits. Ctrl+Z suspends to the shell (`fg` resumes); Windows has no suspend.

## Snapshot mode

Every app that passes its `args` to `runApp` can render a single frame without a terminal. This is useful
for documentation, bug reports and CI:

```sh
./examples/hello/build/bin/macosArm64/debugExecutable/hello.kexe \
    --snapshot=hello.svg --size=60x12 --key=tab,enter --wait=500
```

The extension selects the format: `.txt` (plain text), `.ans` (ANSI escape codes, `cat` it), `.json` or
`.svg`. Input flags such as `--key`, `--type`, `--paste`, `--click`, `--click-text`, `--hover` and `--wait`
are applied in the order given; `--ascii` and `--mono` simulate a limited terminal. See
[Testing](docs/testing.md#snapshot-cli) for all flags.

## Building and testing the library

```sh
./gradlew check                          # all tests that can run on this machine
./gradlew :tessera-widgets:macosArm64Test  # one module, one target
```
