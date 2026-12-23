---
title: Getting started
tags:
  - tessera
  - guide
---

# Getting started

This page takes you from an empty machine to a running Tessera app.

## Toolchain

You need:

- **JDK 21** to run Gradle. Any distribution works; with [mise](https://mise.jdx.dev) the repository's
  `mise.toml` installs it (`mise install`).
- **The Gradle wrapper** that comes with the repository (`./gradlew`). It downloads the right Gradle version
  on first use, and the Kotlin plugin downloads the Kotlin/Native compiler into `~/.konan`.
- **macOS, Linux or Windows** (10 1809 or later) to build and run native binaries. Tessera targets
  `macosArm64`, `macosX64`, `linuxX64`, `linuxArm64` and `mingwX64`.

Check the setup by building the smallest example:

```sh
./gradlew :examples:hello:linkDebugExecutableMacosArm64
./examples/hello/build/bin/macosArm64/debugExecutable/hello.kexe
```

On Windows the task is `:examples:hello:linkDebugExecutableMingwX64` and the binary
`examples\hello\build\bin\mingwX64\debugExecutable\hello.exe`.

The first build takes a few minutes while the compiler is downloaded; later builds are incremental.

## Your first app

Create a new example in this repository. The `tessera.example` convention plugin sets up the native
targets, the `main` entry point and the dependency on `tessera-widgets`:

```kotlin
// examples/greeter/build.gradle.kts
plugins { id("tessera.example") }
```

Every directory under `examples/` with a build file is picked up by `settings.gradle.kts` automatically.
(To use Tessera from a project outside this repository, see the composite-build setup in the
[README](../README.md#in-your-own-project).)

Now the code, in `examples/greeter/src/commonMain/kotlin/Main.kt`:

```kotlin
import tessera.terminal.MouseMode
import tessera.ui.AppConfig
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.runApp
import tessera.ui.setValue
import tessera.widgets.ButtonVariant
import tessera.widgets.TextFieldState
import tessera.widgets.button
import tessera.widgets.keyHints
import tessera.widgets.textField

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

What happens here:

- `runApp` starts the app. Passing `args` lets the same binary render [snapshots](#snapshot-mode).
  `AppConfig` sets the window title and turns on mouse reporting; `MouseMode.Buttons` reports clicks and the
  wheel.
- The lambda is the **content function**. It runs again after every key press, click and timer and
  describes the whole screen. See [[concepts|Concepts]].
- `remember { … }` keeps a value between frames. `TextFieldState` holds the text and cursor of the field;
  `mutableStateOf` wraps a plain value so you can use it with `by`. Delegation needs the two imports
  `tessera.ui.getValue` and `tessera.ui.setValue`.
- `column` stacks its children vertically. `spacer()` takes the free space, pushing `keyHints()` to the
  bottom row.
- `keyHints()` lists the keys of the focused widget and of the bindings around it. Here it shows the text
  field's `↵ submit` and the `Esc quit` binding.
- Widgets are extension functions on `Ui`, so each one needs an import from `tessera.widgets`. Containers
  (`column`, `row`, `box`, …), `text` and `onKey` are members of `Ui` and need no import.

## Run it

```sh
./gradlew :examples:greeter:linkDebugExecutableMacosArm64
./examples/greeter/build/bin/macosArm64/debugExecutable/greeter.kexe
```

On Intel Macs use `MacosX64`, on Linux `LinuxX64` or `LinuxArm64`, and the matching directory under
`build/bin/`. Use `linkReleaseExecutable…` for an optimized build in `releaseExecutable/`.

Run the binary directly in a terminal. Tessera needs stdin and stdout to be a TTY, so it refuses to start
when its input or output is piped, and `./gradlew …:runDebugExecutable…` cannot host it because Gradle
does not hand the terminal to the app.

Type a name, press Enter, or Tab to the button and press Enter or Space. With mouse reporting on, click
the field or the button.

## Quitting

- `quit()` from any handler ends the app after the current event.
- **Ctrl+C** always quits. Change the list with `AppConfig(quitKeys = listOf("ctrl+c", "ctrl+q"))`.
- **Ctrl+Z** suspends the app to the shell; `fg` brings it back. While a text field has focus it undoes
  instead. Change it with `AppConfig(suspendKey = …)` or turn it off with `suspendKey = null`.
- SIGTERM, SIGHUP and SIGINT end the app cleanly too. The terminal is always put back the way it was.
- On Windows, Ctrl+Break and closing the window end the app cleanly. There is no suspend: Ctrl+Z does nothing
  unless a text field uses it.

## Snapshot mode

Because `main` passes `args` to `runApp`, the binary can render one frame to a file instead of starting
the terminal UI:

```sh
greeter.kexe --snapshot=greeter.txt --size=50x12 --type=Ada --key=enter
cat greeter.txt
```

```

 ╭─ Name ───────────────────────────────────────╮
 │ Ada                                          │
 ╰──────────────────────────────────────────────╯

   Greet

 Hello, Ada!


 ↵ submit · Esc quit
```

The extension picks the format: `.txt`, `.ans` (with colors, for `cat`), `.json` or `.svg`. Input flags run
in the order given. Add `--ascii` or `--mono` to see how the app looks in a terminal without Unicode or
without colors. [[testing#Snapshot CLI|Testing]] lists every flag.

Snapshots are the quickest way to check a layout while you work: build, snapshot to `.txt`, read the
file.

## Next steps

- [[concepts|Concepts]] explains how frames, state and identity work.
- [[layout|Layout]] covers sizing and alignment.
- [[widgets|Widgets]] is the catalog.
