---
title: Testing
tags:
  - tessera
  - guide
---

# Testing

A Tessera UI is a function of its state, and it runs without a terminal just as well as with one. There
are three ways to use that:

- **`UiTester`** runs a UI in a unit test: send keys and clicks, advance a virtual clock, read the screen.
- **Snapshot tests** compare a screen, with its colors and cursor, with one saved in a file and show what changed.
- **Snapshot mode** runs your real app binary headless and writes one frame to a file as text, ANSI, JSON
  or SVG, for docs, screenshots and quick checks from the shell.

## UiTester

`UiTester` lives in `tessera.ui.testing` (part of `tessera-ui`, no extra dependency). Add a test
framework to your module:

```kotlin
kotlin {
    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
```

and run the tests for your platform with `./gradlew :my-app:macosArm64Test` (or `linuxX64Test`, or
`allTests`).

A test builds the UI with the same content lambda you pass to `runApp`, acts on it and checks
`text`, the screen as plain text:

```kotlin
@Test
fun greetsByName() {
    val t = UiTester(40, 10) {
        val name = remember { TextFieldState() }
        var greeting by remember { mutableStateOf("") }
        column {
            textField(name, placeholder = "Your name", onSubmit = { greeting = "Hello, $it!" })
            text(greeting)
        }
    }
    t.type("Ada")
    t.press("enter")
    assertTrue("Hello, Ada!" in t.text, t.text)
}
```

Passing `t.text` as the assertion message prints the whole screen when the test fails, which is usually
all you need to see what went wrong.

To test a real screen, move its content into a function (`fun Ui.mainScreen(model: Model)`) that both
`runApp` and the test call.

### API

| Member | Purpose |
|--------|---------|
| `UiTester(width = 80, height = 24, theme = Theme.Default) { … }` | Creates the UI; the first frame is built right away |
| `text` | The screen as plain text, one line per row, trailing spaces removed |
| `render()` | Builds and draws a frame and returns the `Buffer`, with styles (see exports below) |
| `find(text)` | Position of the first cell showing `text`, or null |
| `cursor` | Where the terminal cursor is (a text field's caret), or null when hidden |
| `focusedKey` | Key of the focused node |
| `quitRequested` | True after `quit()` |
| `press("tab", "ctrl+s", "enter")` | Presses keys, written as in [[input#Key syntax\|key bindings]] |
| `type("hello")` | Types text one character at a time |
| `paste("text")` | Pastes text as one `PasteEvent` |
| `click(x, y, button = MouseButton.Left)` | Presses and releases a button at a cell |
| `click("Save")` | Clicks the first cell showing the text; fails with the screen in the message if it isn't there |
| `scroll(x, y, down = true)` | Turns the mouse wheel at a cell |
| `moveMouse(x, y)` | Moves the pointer (hover) |
| `advance(ms)` | Moves the virtual clock forward, running `every` timers and `ticker`s as they come due |
| `resize(width, height)` | Changes the screen size |
| `send(event)` | Delivers any event (`KeyEvent`, `MouseEvent`, `PasteEvent`, …); returns true if something handled it |
| `now`, `runtime` | The virtual clock in milliseconds, and the underlying `UiRuntime` |

Every input function rebuilds the UI afterwards, as the app would. Mouse input works whatever
`MouseMode` the app uses: that setting only controls what the terminal reports.

### Time

The clock starts at 0 and only moves with `advance`, so timers and animations are deterministic:

```kotlin
@Test
fun timersRunOnTheVirtualClock() {
    val t = UiTester(20, 1) {
        var seconds by remember { mutableStateOf(0) }
        every(1000) { seconds++ }
        text("up ${seconds}s")
    }
    t.advance(3_500)
    assertTrue(t.text.startsWith("up 3s"), t.text)
}
```

### Clicking by label

`click(text)` finds what the user would see, so tests don't depend on coordinates:

```kotlin
@Test
fun clickByLabel() {
    val t = UiTester(30, 3) {
        var count by remember { mutableStateOf(0) }
        column {
            button("Add") { count++ }
            text("count=$count")
        }
    }
    t.click("Add")
    assertTrue("count=1" in t.text, t.text)
}
```

### Themes and fallbacks

Pass a theme to test the no-color and ASCII fallbacks:

```kotlin
val ascii = Theme.forCapabilities(Capabilities(ColorDepth.None, unicode = false))
val t = UiTester(20, 1, ascii) { rating(4) {} }
assertEquals("* * * * o", t.text.lines().first())
```

[[custom-widgets#Testing|Custom widgets]] has the complete test of that widget.

## Snapshot tests

The `tessera-snapshot` module saves what the terminal shows to a text file and compares later runs with it. Add it
to the tests of your module:

```kotlin
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

kotlin {
    sourceSets {
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("io.github.pyrlyn:tessera-snapshot")
        }
    }
}

// Run the tests again when only a snapshot changed.
tasks.withType<KotlinNativeTest>().configureEach {
    inputs.files(fileTree("src/commonTest/snapshots")).withPathSensitivity(PathSensitivity.RELATIVE)
}
```

and compare the screen anywhere in a test:

```kotlin
@Test
fun counting() {
    val t = UiTester(44, 11) { counter() }
    t.assertSnapshot("counter/start")
    t.click("+1")
    t.assertSnapshot("counter/clicked")
}
```

The names become files, here `src/commonTest/snapshots/counter/start.snap`. A test whose snapshot does not exist
fails, so nothing is accepted unseen. Save new and changed screens by running the tests with
`TESSERA_UPDATE_SNAPSHOTS=1`, look at the files and commit them:

```sh
TESSERA_UPDATE_SNAPSHOTS=1 ./gradlew :my-app:linuxX64Test --rerun
```

`examples/hello` has this test and its snapshots.

### The file

```
tessera-snapshot 1
size 12x2
cursor 9,0

screen
|Name: Ada   |
| Save       |

styles
|............|
|abbbba......|

legend
a bg=magenta
b fg=black bg=magenta bold
```

`screen` is the text, `styles` has one letter for each cell of it, and `legend` says what the letters mean; `.` is
the terminal's default style. The `|` marks only show where a row ends. Colors are the 16 names (`red`,
`bright-red`, …), a palette index (`208`) or `#rrggbb`. A wide character takes two columns in both parts, as in the
terminal. When a cell holds something its row can't show on its own, such as a lone combining mark, the row has `�`
there and a `cells` part lists the code points.

The file holds everything that is displayed and nothing else: the color of an empty cell's text, for example, is
left out because nobody can see it. An update keeps the letters of the styles that stay, so the diff of a commit
shows the cells that changed.

### When a screen changed

The failure lists every row that differs, with `-` for the snapshot, `+` for the screen and `^` under the changed
cells, followed by the changes of style:

```
The screen does not match the snapshot 'greeting'.
cells: 9 of 24 differ

row 0
  - |Name: Ada   |
  + |Name: Bob   |
           ^^^

row 1
    | Save       |
    x 0: bg=magenta -> bg=blue
    x 1..4: fg=black bg=magenta bold -> fg=black bg=blue bold
    x 5: bg=magenta -> bg=blue
```

It also leaves two files in `build/snapshots`: `greeting.actual.snap`, the screen as a snapshot, and
`greeting.diff.svg`, a picture with the expected screen, the actual one and a map of the changes (red where the text
differs, yellow where only the style does). `SnapshotStore` sets other directories.

### Output of a real terminal

`TerminalScreen` turns the output of any terminal program into the screen it produces, so you can compare a program
that does not use Tessera, or check the bytes an app really sends:

```kotlin
@Test
fun anyProgram() {
    val screen = TerminalScreen(80, 24)
    screen.feed(recordedOutput)
    assertSnapshot("tool/start", screen.snapshot())
}

@Test
fun wholeApp() {
    val terminal = HeadlessTerminal(40, 10, Capabilities.Standard)
    terminal.send(KeyEvent.char("+"))
    runApp(config = AppConfig(terminal = terminal)) { counter() }
    assertSnapshot("counter/app", terminal.snapshot())
}
```

It fails on a sequence that changes the picture in a way it can't show (scroll regions, blinking text), instead of
comparing a wrong screen. An app that prints lines above an [[architecture#Inline mode|inline region]] uses scroll
regions, so it can't be compared this way. After the app has ended, `HeadlessTerminal.snapshot()` still shows its
last screen, not the shell's. Record a program through a pseudo-terminal, or replace `\n` with `\r\n` first: a terminal
only moves down on `\n`.

## Snapshot CLI

Every app that passes its `args` to `runApp` has a snapshot mode. With `--snapshot=<file>` the binary does
not touch the terminal: it builds the UI in a `UiTester`, applies the given input, writes one frame and
exits.

```sh
./build/bin/macosArm64/debugExecutable/greeter.kexe --snapshot=greeter.txt --size=40x12 --type=Ada --key=enter
```

```

 ╭─ Name ─────────────────────────────╮
 │ Ada                                │
 ╰────────────────────────────────────╯

   Greet

 Hello, Ada!


 ↵ submit · Esc quit
```

| Flag | Effect |
|------|--------|
| `--snapshot=<file>` | Writes the frame to `<file>`; the extension picks the format (below) |
| `--size=WxH` | Screen size in cells (default `100x30`) |
| `--key=a,b,…` | Presses keys, comma separated: `--key=tab,tab,enter`, `--key=ctrl+s` |
| `--type=text` | Types text |
| `--paste=text` | Pastes text |
| `--click=x,y` | Clicks a cell (zero-based) |
| `--click-text=Label` | Clicks the first cell showing the text |
| `--hover=x,y` | Moves the pointer there |
| `--wait=ms` | Advances the virtual clock: lets timers fire and animations move |
| `--mono` | No colors, as with `NO_COLOR` (the theme becomes `Theme.Mono`) |
| `--ascii` | ASCII symbols and borders, as in a non-UTF-8 locale |

Input flags run **in the order given** and can repeat: `--key=tab --type=x --wait=500 --key=enter`. Quit keys
are not handled specially, and a key that is itself a comma can only be sent from a `UiTester`. Without
`--mono`, colors are written in 24-bit form.

### Formats

| Extension | Content |
|-----------|---------|
| `.txt` (or anything else) | Plain text, one line per row |
| `.ans` | Text with ANSI escape sequences: `cat` it in a terminal to see the frame in color |
| `.json` | Text plus styled runs, for scripts and design tools |
| `.svg` | A picture of a terminal window with the frame, titled with `AppConfig.title` |

The JSON has this shape:

```
{"cols":40,"rows":12,"lines":["…", …],"runs":[[y,x,len,fg,bg,flags], …],"cursor":[x,y]|null}
```

`lines` holds the text of every row. `runs` lists the stretches of a row whose style is not the default:
`x` and `len` count cells, a color is `-1` (terminal default), `0`…`255` (palette index) or `"#rrggbb"`,
and `flags` adds up bold 1, dim 2, italic 4, underline 8, reverse 16 and strikethrough 32 (`StyleFlags`).
For the greeter above, `[5,1,9,0,5,1]` is the filled "Greet" button: row 5, column 1, nine cells, black
(0) on magenta (5), bold.

## Exporting a Buffer

The same exporters are available in code, as extension functions on `Buffer` in `tessera.core.export`.
Get a buffer from `UiTester.render()`, or draw one yourself:

| Function | Result |
|----------|--------|
| `toPlainText()` | The text, trailing spaces removed |
| `toAnsi(depth = ColorDepth.TrueColor)` | Text with escape sequences; colors downsampled to `depth` |
| `toJson(cursor = null)` | The JSON above |
| `toSvg(options = SvgOptions())` | An SVG picture |

```kotlin
@Test
fun exports() {
    val t = UiTester(30, 3) { text("Hello") }
    val buffer = t.render()
    assertEquals("Hello", buffer.toPlainText().lines().first())
    assertTrue(buffer.toAnsi().contains("Hello"))
    assertTrue(buffer.toJson(t.cursor).startsWith("{\"cols\":30"))
    assertTrue(buffer.toSvg(SvgOptions(title = "hello")).startsWith("<svg"))
}
```

`SvgOptions` sets the `palette` (`Palette.Tessera`, a calm dark scheme, or `Palette.Xterm`, or your own
16 colors plus foreground and background), `fontFamily`, `fontSize`, `cellWidth` and `cellHeight`,
`windowChrome` (the title bar with three buttons), `title`, `padding` and the `cursor` to draw.

To compare a screen with a saved one in a test, use [snapshot tests](#snapshot-tests) rather than these forms:
they keep the style of every cell readable and report the differences.

The screenshots in `docs/images` come from `tools/snapshots.sh`: after building the examples it writes the
`.svg` and `.txt` of each one, a `.png` when [resvg](https://github.com/linebender/resvg) is installed (or
`RESVG=/path/to/resvg`), and the `.json` form into `JSON_DIR` when that is set.

```sh
./gradlew linkDebugExecutableMacosArm64
tools/snapshots.sh
```

## End-to-end check of the terminal backend

`UiTester` and snapshots skip the real terminal. `tools/pty_smoke.py` covers that part: it starts the
`hello` example in a pseudo-terminal and checks that it enters and leaves the alternate screen, turns its
terminal modes off again, handles SGR and X10 mouse clicks, repaints after a resize, suspends and resumes
with Ctrl+Z, and exits cleanly on `q`, Ctrl+C, SIGTERM, SIGHUP and SIGINT. It needs only Python 3:

```sh
./gradlew :examples:hello:linkDebugExecutableMacosArm64
python3 tools/pty_smoke.py
```

On Windows, `tools/conpty_smoke.py` does the same in a pseudoconsole (ConPTY): keys, a mouse click, a resize,
Ctrl+C, and closing the window. It needs only Python 3 as well:

```sh
gradlew :examples:hello:linkDebugExecutableMingwX64
python tools\conpty_smoke.py
```

The `mingwX64` tests of `tessera-terminal` also run the backend on a real console, which they open for
themselves: a console window appears for a moment.
