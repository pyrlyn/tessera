---
title: Architecture
tags:
  - tessera
  - architecture
---

# Architecture

## Modules

```
tessera-widgets   button, list, table, dialog, … (all built on the public tessera-ui API)
      │
tessera-ui        Node tree, Ui DSL, layout, focus, input routing, runApp, UiTester
      │
tessera-terminal  Terminal interface, POSIX and Windows backends, input decoder, frame renderer, capabilities
      │
tessera-core      Cell buffer, Canvas, Style/Color, text width, glyphs, exporters (text, ANSI, JSON, SVG)
```

`tessera-snapshot` stands beside `tessera-widgets`, on top of `tessera-ui`: snapshot files, their comparison and
`TerminalScreen`, which turns terminal output back into a buffer. Apps use it in their tests only.

Each module depends on the one below it with `api`, so depending on `tessera-widgets` gives you the four above.
You can stop at any level: `tessera-core` alone renders buffers to strings or SVG, and `tessera-core` plus
`tessera-terminal` is enough for a program that draws its own frames (see [below](#using-the-lower-layers)).

Everything is Kotlin/Native for macOS, Linux and Windows (`macosArm64`, `macosX64`, `linuxX64`, `linuxArm64`,
`mingwX64`). The only platform code of an app is the terminal backend. For macOS and Linux it is a small C file
(cinterop `tty.def`) for termios, signals and `poll`, whose bindings use only ints and byte pointers so they
work in the shared `posixMain` source set. For Windows it is a few C files for the console API (cinterop
`win_console.def`). `tessera-snapshot` has platform code of its own for reading and writing files. The rest is
common Kotlin.

## Output: from state to terminal

```
content function ──build──▶ Node tree ──layout──▶ bounds ──render──▶ Buffer ──FrameRenderer──▶ bytes ──▶ terminal
```

1. **Build.** `UiRuntime.update` runs the content function in a fresh `Ui` scope. Each widget call adds a
   node to the current container and runs its child lambda with that node as the container. Every node
   gets a key (its position, or `Modifier.key`); remembered values and timers are looked up by key, and
   those no frame asked for are dropped.
2. **Layout.** The root gets the whole screen. Each container measures its children
   (`measure` → `measureContent`) and places them (`layoutChildren`), honoring the size modifiers; then
   overlays are laid out on top, at their placement.
3. **Focus.** The runtime finds the focused node again by its key, applies `requestFocus`, saves and
   restores focus around modal overlays, scrolls `scroll` areas to show the focused node and sets the
   `isFocused`, `isFocusWithin`, `isHovered` and `isPressed` flags. It also collects the key hints.
4. **Render.** The tree is drawn depth first into a `Buffer`, a grid of cells (a grapheme and a `Style`
   each; a wide character takes a second, continuation cell). Each node gets a `Canvas` clipped to its
   visible area. Overlays are drawn last; a modal one first dims everything under it.
5. **Diff.** `FrameRenderer` compares the buffer with the previous frame and writes only the cells that
   changed, using absolute cursor moves and a complete SGR sequence for each style change, so the output
   is right whatever state the terminal was in. Colors are downsampled to the terminal's `ColorDepth`
   here. The whole update is wrapped in synchronized-output markers (`CSI ?2026h` … `CSI ?2026l`), so
   terminals that support them show it at once, without tearing; others ignore them. After a resize or a
   resume the renderer is invalidated and repaints everything.

The main loop in `runApp`:

```
loop:
    if something changed: update → render → write the diff → flush
    wait for input, at most until the next timer is due
    for each pending event (up to 256): dispatch it, then update again
    run the timers that are due
```

Updating after every event means each event in a burst (pasted keys, a fast scroll) sees the UI as
the previous one left it, while the frame is drawn once per batch.

## Input: from bytes to handlers

```
stdin bytes ──InputDecoder──▶ Event ──quit/suspend keys?──▶ UiRuntime.dispatch ──▶ focused node / node under pointer ──bubble──▶ ancestors
```

- **Decoding.** `InputDecoder` turns raw bytes into `KeyEvent`, `MouseEvent`, `PasteEvent` and
  `FocusEvent` values. It handles UTF-8 (one code point per key), CSI and SS3 sequences with modifier
  parameters (`ESC [1;5A` is Ctrl+Up), legacy control characters, Alt as an ESC prefix, SGR (1006) and X10
  mouse reports and bracketed paste. Overlong or malformed sequences are skipped. A lone ESC is ambiguous
  (the Escape key, or the start of a sequence); the backend waits 30 ms for more bytes and then calls
  `flushTimeout()`, which reports it as Escape.
- **Signals become events.** The terminal size change (SIGWINCH, on Windows a new window size) arrives as a
  `ResizeEvent`.
- **Routing.** `runApp` handles quit keys itself, and the suspend key when the UI leaves it unhandled. Everything else goes to
  `UiRuntime.dispatch`: keys and pastes start at the focused node, mouse events at the deepest node under
  the pointer (overlays first). Each node's handler runs, then the `onKey` bindings of that container, then
  the parent's, up to the root or the top modal overlay. Unhandled Tab and Shift+Tab move focus. The
  details are in [[input|Input]].

## The terminal backend

`systemTerminal()` returns a `PosixTerminal` for the process' terminal on macOS and Linux. Windows has its
own backend, described [[#The Windows backend|below]]. `start(options)` and `stop()` bracket its use:

| On start | Undone on stop |
|----------|----------------|
| Checks that stdin and stdout are a terminal (otherwise it throws with a hint) | |
| Saves the termios settings and enters raw mode: no echo, no line buffering, no signals from Ctrl+C/Ctrl+Z (they arrive as keys), no CR/LF translation, no flow control | termios restored |
| Installs flag-only handlers for SIGWINCH, SIGTERM, SIGHUP, SIGINT, SIGTSTP and SIGCONT, plus a self-pipe that wakes up `poll` | previous handlers restored |
| Alternate screen `?1049h`, cursor hidden `?25l` | `?1049l`, `?25h` |
| Bracketed paste `?2004h` | `?2004l` |
| Mouse `?1000h`/`?1002h`/`?1003h` with SGR `?1006h`, as `MouseMode` asks | turned off |
| Focus events `?1004h` (when `TerminalOptions.focusEvents`) | turned off |

`runApp` also saves the window title, sets it to `AppConfig.title` and puts the old one back at the end.

Restoring the terminal is the backend's main job, so there are several layers of it:

- `runApp` calls `stop()` in a `finally` block, so an exception in your code leaves a working shell
  behind before the stack trace is printed.
- An `atexit` hook restores the terminal when the process calls `exit()`/`exitProcess` without returning
  through `stop()`.
- SIGTERM, SIGHUP and SIGINT only set a flag; the app finishes the current event and shuts down normally.
  If the app is busy or hung and does not poll, a second termination signal at least a second later
  restores the terminal from the signal handler and ends the process with that signal.
- Losing the terminal (end of input, an I/O error after a hangup, a failing write) ends the app as well.

**Suspend and resume.** Ctrl+Z (the `suspendKey`) or `kill -TSTP` leaves the alternate screen, restores
the original terminal settings and stops the process. After `fg` (SIGCONT) the backend enters raw mode and
its modes again and sends a `ResizeEvent`, which makes the app repaint everything. A stop from outside
(SIGSTOP) is detected the same way.

**Capabilities.** `terminal.capabilities` comes from `Capabilities.fromEnvironment()`, with other defaults
on Windows (see
[[theming#Terminal capabilities|Theming]]): the color depth used by the renderer, Unicode support used
by the theme, and whether to send synchronized-output markers.

`HeadlessTerminal(width, height)` implements the same interface in memory: queue events with `send`,
read what the app wrote with `output`. Pass it as `AppConfig(terminal = …)` to run a complete app,
including its main loop, without a terminal.

### The Windows backend

On `mingwX64`, `systemTerminal()` returns a `WindowsTerminal`. It switches the console to virtual-terminal
mode, so the same escape sequences, `InputDecoder` and `FrameRenderer` are used as on the other systems. The
table above holds, with these differences:

| macOS and Linux | Windows |
|-----------------|---------|
| termios raw mode | Console modes: VT input and output on; line input, echo and Ctrl+C processing off. |
| Bytes through `read` and `write` | Key records with `ReadConsoleInputW` and text with `WriteConsoleW`: UTF-16 on both sides, so the console code pages do not matter and are not changed |
| SIGWINCH | The visible window is compared with the last known size whenever the console reports something; without the alternate screen also every 250 ms |
| SIGTERM, SIGHUP, SIGINT | Ctrl+Break, closing the window, logging off and shutting down. After a close, Windows ends the process within about five seconds, finished or not |
| A repeated signal ends a hung app | A repeated Ctrl+Break does |
| Suspend and resume | Not available: Windows has no job control, so the suspend key does nothing |

How the console modes are saved and restored is in [[windows-console-modes|Windows console modes]].

Stdin and stdout must both be a console. The MSYS2 and Cygwin windows (mintty) connect programs through
pipes; there an app has to be started with `winpty`. Ending the process from the Task Manager gives it no
chance to restore anything.

## Using the lower layers

The layers below `tessera-ui` are usable on their own. This program draws a border and echoes input with
only `tessera-core` and `tessera-terminal`:

```kotlin
/** Draws a frame and echoes input using only tessera-core and tessera-terminal. */
fun rawTerminal() {
    val terminal = systemTerminal()
    val renderer = FrameRenderer(terminal.capabilities.colorDepth, terminal.capabilities.synchronizedOutput)
    terminal.start(TerminalOptions(mouse = MouseMode.Buttons))
    try {
        var message = "Press a key or click (q quits)"
        while (!terminal.terminationRequested) {
            val size = terminal.size()
            val buffer = Buffer(size.width, size.height)
            val canvas = Canvas(buffer, Rect.of(size))
            canvas.border(border = BorderStyle.Rounded, style = Style.Bold)
            canvas.text(2, 1, message)
            terminal.write(renderer.render(buffer))
            terminal.flush()

            when (val event = terminal.poll(-1)) {
                is KeyEvent -> if (event.matches("q")) break else message = "Key: $event"
                is MouseEvent -> message = "Mouse: ${event.action} at ${event.x},${event.y}"
                is ResizeEvent -> renderer.invalidate()
                else -> {}
            }
        }
    } finally {
        terminal.stop()
    }
}
```

`poll(timeoutMillis)` returns the next event, or null when the timeout passes (`-1` waits forever, `0`
only checks). Ctrl+C is an ordinary key here; `terminationRequested` reports the termination signals.

## Design choices

- **Immediate mode, retained identity.** Rebuilding the tree each frame keeps the API small (no
  observers, no invalidation, plain Kotlin control flow), and keys give widgets the continuity they need
  (focus, scroll position, remembered state). Terminal screens are small, so a rebuild costs little, and
  the diff keeps the output small.
- **One thread.** Input, timers and rendering share one loop, so app state needs no synchronization. The
  flip side is that a handler that blocks freezes the UI: split long work into steps run by `every`, or do
  it elsewhere (another process, a worker with your own synchronization) and let an `every` timer pick up
  the results.
- **The terminal's colors first.** The default theme uses the user's 16-color palette and reverse video;
  richer colors are downsampled, and `NO_COLOR` and ASCII fallbacks are built in rather than bolted on.
- **Everything is public.** Widgets use only the public `Node` API, so your own widgets can do anything
  the built-in ones do.
