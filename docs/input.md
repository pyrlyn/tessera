---
title: Input
tags:
  - tessera
  - guide
---

# Input

Tessera routes keys to the focused widget and bubbles them up through its containers, routes mouse
events to the widget under the pointer, and delivers pasted text in one piece. This page shows the
example below piece by piece.

```kotlin
fun main(args: Array<String>) = runApp(args, AppConfig(title = "Notes", mouse = MouseMode.Drag)) {
    val notes = remember { mutableListOf("Groceries", "Meeting notes", "Ideas") }
    val listState = remember { ListState() }
    val search = remember { TextFieldState() }
    val body = remember { TextAreaState("Milk, eggs, coffee") }
    var saved by remember { mutableStateOf(0) }

    column {
        textField(search, placeholder = "Search", compact = true, modifier = Modifier.key("search"))
        row(Modifier.fillHeight(), gap = 1) {
            box("Notes", Modifier.width(20)) {
                onKey("n", "new note") { notes.add("Untitled ${notes.size + 1}") }
                list(listState, notes)
            }
            column(Modifier.fillWidth()) {
                onKey("ctrl+s", "save") { saved++ }   // only while focus is inside this column
                textArea(body, label = "Editor", modifier = Modifier.fillHeight())
            }
        }
        text(if (saved > 0) "Saved (version $saved)" else "Not saved yet", theme.muted, modifier = Modifier.onClick { saved = 0 })
        keyHints()
    }
    onKey("/", "search") { requestFocus("search") } // everywhere, except inside modal overlays
    onKey("ctrl+q", "quit") { quit() }
}
```

## Focus

One node at a time has keyboard focus. The **focus chain** lists the focusable nodes in tree order
(depth first, as built). Nodes are left out when they are disabled, have no room on screen, or sit inside a
container with `Modifier.focusable(false)`.

- On the first frame, and whenever the focused node disappears, focus goes to the first node in the chain.
- **Tab** and **Shift+Tab** move along the chain and wrap around. They only do so when no widget or binding
  handled the key first.
- A left click focuses the clicked node, or its nearest focusable ancestor.
- `requestFocus(key)` moves focus to the node with that key before the next frame. Give the target a
  `Modifier.key("…")` so the key is known and stable.
- `focusedKey` and `isFocused(key)` tell you what has focus, for example to change a title.

Focus is tracked by key, so it survives rebuilds as long as the focused node keeps its key (see
[[concepts#Keys and identity|keys and identity]]). When focus moves into a `scroll` area, the area
scrolls to show the node. Containers know when focus is inside them: a `box` then draws its border in
the focus color.

## Key bindings

`onKey(key, description) { … }` binds a key in the **current container**. It is active while focus is on
that container or anything inside it:

- Top-level bindings (made directly in the content function) work everywhere, except inside modal
  overlays.
- A binding inside `box("Notes") { … }` works only while focus is in that box. In the example, `n` adds a
  note only while the list has focus, and Ctrl+S saves only from the editor.

With a `description`, the binding is listed by `keyHints()` while it is active, next to the hints of the
focused widget. The bar in the example reads `↵ new line · ^S save · / search · ^Q quit` while the editor
has focus. Bindings without a description work the same but are not listed.

### Key syntax

| Form                         | Examples                                                         |
|------------------------------|------------------------------------------------------------------|
| A single character           | `q`, `?`, `/`, `+`, `Q` (case matters: `q` is not `Q`)            |
| Modifiers joined by `+` or `-` | `ctrl+s`, `alt+enter`, `shift+tab`, `ctrl+shift+up`, `C-x`, `M-t` |
| Caret notation               | `^C` (Ctrl+C)                                                     |
| Named keys                   | `enter`/`return`, `tab`, `backspace`, `esc`/`escape`, `space`, `up`, `down`, `left`, `right`, `home`, `end`, `pgup`/`pageup`, `pgdn`/`pagedown`, `insert`/`ins`, `delete`/`del`, `f1` … `f12` |

Modifier names are `ctrl`/`control`/`c`, `alt`/`meta`/`option`/`opt`/`m` and `shift`/`s`. Ctrl with a letter
ignores case; `shift+a` is the same as `A`. An unknown name throws `IllegalArgumentException` on the frame
that registers it, so a typo shows up immediately.

The same syntax is used by `AppConfig.quitKeys`, `KeyEvent.matches("ctrl+s")`, `UiTester.press(…)` and
`--key=` in snapshot mode. In key hints a binding is shown in short form: `^S`, `Enter`, `Esc`, `F5`.

Terminals cannot report every combination. Ctrl+letter, Alt+key, function keys, arrows with modifiers and
Shift+Tab work in all common terminals; Ctrl+Shift+letter, Ctrl+digit and Ctrl+Enter mostly don't. Ctrl+H,
Ctrl+I, Ctrl+J and Ctrl+M arrive as Backspace, Tab, Enter and Enter, so bind those names instead.

### Bubbling order

A key press goes through these steps until something handles it:

1. **Quit keys** (`AppConfig.quitKeys`, default Ctrl+C) are handled before the UI sees the key. The
   **suspend key** (`suspendKey`, default Ctrl+Z) goes through the steps below first and suspends the app
   only when nothing handles it, so text fields keep Ctrl+Z for undo.
2. The **focused node**: first its own key handling (a text field inserts characters, a list moves its
   cursor), then the `onKey` bindings made inside it.
3. Its **parent**, the same way, and so on up to the root. If several bindings in one container match, the
   one made last wins.
4. A **modal overlay** stops the climb: keys never leave it.
5. If nothing handled **Tab** or **Shift+Tab**, focus moves.

Widgets come first, so a binding never steals a key a widget needs. In the example, typing `/` or `n` in
the search field or the editor inserts the character; with the list focused, `n` adds a note and `/`
jumps to the search field. For app-wide actions in screens with text input, prefer keys that text fields
don't use: Ctrl or Alt combinations, function keys, Esc.

## Modal overlays

A modal `overlay` (and everything built on it: `dialog`, `confirmDialog`, `menu`, the `select` dropdown)
takes over input while it exists:

- When it appears, the focused key is saved and focus moves into the overlay. When it is gone, focus
  returns to the saved node.
- The focus chain, Tab, key bubbling and key hints stay inside the overlay; bindings outside it are not
  active.
- Escape calls `onDismiss`, and so does a click outside the overlay. That click goes nowhere else.
- The rest of the UI is dimmed (`dimBackground`) and its cursor hidden.

A non-modal overlay (`modal = false`, as used by `toasts`) is only a drawing layer: input keeps flowing
normally, and a click outside it calls its `onDismiss` without being swallowed.

Build an overlay only while it should be shown and close it by changing your state:

```kotlin
var showAbout by remember { mutableStateOf(false) }
button("About") { showAbout = true }
if (showAbout) {
    dialog(
        title = "About",
        onDismiss = { showAbout = false },
        buttons = listOf(DialogButton("Close", Intent.Accent) { showAbout = false }),
    ) {
        text("Tessera: terminal UIs that work everywhere.")
    }
}
```

## Mouse

Mouse reporting is off by default, so the terminal's own text selection keeps working. Turn it on with
`AppConfig(mouse = …)` (or `runApp(args, title, mouse)`):

| `MouseMode` | Reported                                                             |
|-------------|----------------------------------------------------------------------|
| `Off`       | Nothing (the default)                                                |
| `Buttons`   | Presses, releases and the wheel                                      |
| `Drag`      | `Buttons`, plus movement while a button is held (sliders, text selection by dragging) |
| `Motion`    | Every movement, also without a button (hover effects)                |

Most terminals still select text with Shift held down while an app uses the mouse.

### Clicks and capture

A **press** goes to the deepest node under the pointer, overlays first, and bubbles up through its
ancestors until one handles it. The node that handles a press **captures** the pointer: the following
drag and release events go to it even when the pointer leaves it. This is how a slider keeps following
a drag.

- `Modifier.onClick { … }` makes any node clickable. It runs on release, when the release is still
  inside the node, like a button in a GUI. In the example the status text resets the counter when
  clicked.
- Widgets handle clicks themselves: buttons, checkboxes, list rows, table headers, tabs, menu items and
  so on. A click also focuses the widget.
- Coordinates in `MouseEvent` are absolute screen cells, zero-based; custom nodes convert them with
  `node.local(event)` or by subtracting `bounds`.

### Wheel

Wheel events go to the node under the pointer and bubble like presses. `scroll`, `list`, `table`, `tree`,
`logView`, `textArea` and `menu` scroll with it, so the area under the pointer scrolls, not necessarily the
focused one.

### Hover

With `MouseMode.Motion`, the node under the pointer and its ancestors have `isHovered` set. Buttons, list
rows, menu items and other widgets highlight on hover; custom nodes can read `isHovered` in `render`.
Hover is decoration only: everything must stay usable with the keyboard. In snapshot mode `--hover=x,y`
moves the pointer.

## Kitty keyboard protocol

The legacy key encoding cannot tell Ctrl+Enter, Shift+Enter or Alt+Enter from Enter on most terminals, and a lone
Escape from the start of a sequence. Terminals that speak the
[kitty keyboard protocol](https://sw.kovidgoyal.net/kitty/keyboard-protocol/) (kitty, Ghostty, WezTerm, foot,
recent iTerm2, Windows Terminal from 1.25 and others) report such keys unambiguously once asked to:

```kotlin
runApp(args, AppConfig(kittyKeyboardFlags = KittyKeyboard.DISAMBIGUATE_ESCAPE_CODES)) { … }
```

The flags are pushed when the app starts and popped when it ends, crashes or is killed; terminals without the
protocol ignore both. With `KittyKeyboard.REPORT_EVENT_TYPES` repeats and releases are reported too, as
`KeyEvent.kind`; the UI routes presses and repeats only, so bindings do not fire twice. Keys a `KeyEvent` cannot
express (Super or Hyper held, F13 and up, media keys) are dropped.

## Paste

Bracketed paste is always on: text pasted into the terminal arrives as one `PasteEvent` instead of a burst
of key presses, so pasted newlines do not trigger Enter handlers. The event goes to the focused node and
bubbles like a key. `textField` inserts it with line breaks turned into spaces; `textArea` keeps the line
breaks and turns tabs into spaces. Custom nodes handle it in `onPaste` (see
[[custom-widgets|Custom widgets]]). In tests use `UiTester.paste("…")`, in snapshots `--paste=…`.
