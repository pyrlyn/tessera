---
title: Concepts
tags:
  - tessera
  - guide
---

# Concepts

## The frame cycle

A Tessera app is one function, the **content function**, that describes the whole screen:

```kotlin
fun main(args: Array<String>) = runApp(args) {
    var count by remember { mutableStateOf(0) } // kept between frames
    val label = "Clicked $count times"          // recomputed on every frame

    column(gap = 1) {
        text(label)
        button("+1") { count++ }                // changes state; the next frame shows it
    }
}
```

`runApp` calls it again whenever something may have changed, and each call is a **frame**:

1. **Build.** The content function runs and builds a fresh tree of nodes.
2. **Layout.** Every node is measured and given a rectangle on screen.
3. **Focus.** The focused node is found again by its key, and scroll areas reveal it.
4. **Render.** The tree is drawn into a `Buffer`; only the cells that differ from the previous frame are
   written to the terminal.
5. **Wait** for a key, a mouse event, a paste, a resize or a timer. Its handler changes your state, and the
   cycle starts again.

There is no invalidation step. A handler only changes data; the next frame reads it. When several events
arrive at once, the tree is rebuilt after each one, so every event sees the UI that the previous one
produced.

Everything runs on one thread: handlers, timers and the content function never run concurrently, so state
needs no locking.

## Nodes and state

The tree is rebuilt on every frame, so **nodes are short-lived descriptions**. `button("Save") { … }`
creates a new `ButtonNode` each time; do not keep nodes around.

Anything that must outlive a frame is **state**:

- `remember { … }` keeps a value at a position in the tree. It is created the first time and returned
  unchanged afterwards.
- `mutableStateOf(x)` wraps a plain value in a `MutableState` so you can write
  `var x by remember { mutableStateOf(0) }`. This needs `import tessera.ui.getValue` and
  `import tessera.ui.setValue`.
- Widget **state classes** (`TextFieldState`, `ListState`, `TableState`, `TreeState`, `ScrollState`,
  `LogState`, `ToastState`, `MenuState`, …) hold what a widget needs between frames, such as text, cursor,
  selection and scroll offset. Create one with `remember { ListState() }` and pass it in.
- Values the user changes but the widget does not own (a checkbox's `checked`, a select's index) stay with
  you: the widget gets the value and reports changes through `onChange`/`onSelect`.

### Hoisting state

You don't have to put everything in `remember`. Since the UI is rebuilt from scratch every frame, a plain
object works just as well:

```kotlin
/** The app's data and operations in a plain class: no framework types needed. */
class TodoModel {
    val items = mutableListOf("Write the release notes", "Review pull request #128", "Book the venue")
    val done = mutableSetOf<Int>()

    fun toggle(index: Int) {
        if (!done.add(index)) done.remove(index)
    }
}

fun main(args: Array<String>) = runApp(args, AppConfig(title = "Todo", mouse = MouseMode.Buttons)) {
    val model = remember { TodoModel() }

    column(Modifier.padding(1), gap = 1) {
        text("${model.done.size} of ${model.items.size} done", theme.muted)
        for ((i, item) in model.items.withIndex()) {
            checkbox(i in model.done, item) { model.toggle(i) }
        }
        spacer()
        keyHints()
    }
    onKey("q", "quit") { quit() }
}
```

The model could equally be created before `runApp` and captured by the lambda. Hoisting is also how state
survives parts of the UI that come and go: a value remembered inside a hidden tab or a closed dialog is
dropped (see below), one held by a parent is not.

### Remember with keys

`remember(key) { … }` starts over when `key` changes, which is handy for derived data:

```kotlin
fun Ui.preview(path: String) {
    // Starts over (and re-reads) whenever `path` changes.
    val lines = remember(path) { loadPreview(path) }
    text(lines.joinToString("\n"))
}
```

There is also `remember(key1, key2) { … }`, and `rememberKeyed("name") { … }`, which is identified by the
name alone, independent of where it is called.

## Keys and identity

Tessera recognizes "the same" node or value across frames by **keys**:

- A node's key is its position: the parent's key, its index among its siblings and its type
  (`root/0:FlexNode/2:ButtonNode`). `Modifier.key("…")` replaces it with a name of your choice.
- A remembered value or timer is identified by the key of the container it is called in plus a counter of
  `remember`/`every` calls in that container.

Focus, scroll reveal, pressed state and remembered values all hang on these keys. As long as the tree has
the same shape every frame, everything just works. Two cases need care:

- **Nodes that appear before others.** If a banner is inserted at the top of a column, every later
  sibling gets a new index, so a focused field further down loses focus and the state remembered inside
  it starts over. Give such nodes stable names with `Modifier.key("…")`, or put the optional part in its
  own container so the siblings keep their positions.
- **Conditional `remember`.** `if (x) remember { … }` followed by another `remember` in the same container
  shifts the counter when `x` changes: the conditional value takes over the second one's slot and gets its
  value, and the second one starts over. Remember
  unconditionally (and ignore the value when you don't need it), hoist the state, or move the conditional
  part into its own container.

Keys from `Modifier.key` are global: use each name once per screen. Remembered values that no frame asks
for are dropped at the end of that frame, so state inside a section that is not built (a hidden tab, a
closed dialog) is lost unless it is hoisted.

## Timers and animation

```kotlin
fun main(args: Array<String>) = runApp(args) {
    var seconds by remember { mutableStateOf(0) }
    every(1000) { seconds++ }      // runs while frames keep reaching this call
    val blink = ticker(500)        // 0, 1, 2, … every 500 ms; keeps frames coming

    center {
        text("Up for ${seconds}s " + if (blink % 2 == 0L) theme.glyphs.bullet else " ")
    }
}
```

- `every(ms) { … }` runs the action every `ms` milliseconds for as long as the content function keeps
  calling `every` from that spot. Stop calling it and the timer stops. The UI is rebuilt after each run.
- `ticker(ms)` returns a counter that grows by one every `ms` and schedules the next frame. Use it to drive
  animations; spinners and indeterminate progress bars use it internally.
- `time` is the UI clock: milliseconds since start, frozen for the duration of a frame.
- `requestFrame(delayMillis)` asks for another frame later without running anything.

All of these use the UI clock. In tests and in snapshot mode the clock is virtual and only moves with
`advance(ms)` or `--wait=ms`, so derive "live" data from a counter driven by `every` or from `ticker`
instead of the wall clock or random numbers, and snapshots stay reproducible.

## The `Ui` scope

Inside the content function and any `fun Ui.something()` you can use:

| Member                                     | Purpose                                                       |
|--------------------------------------------|---------------------------------------------------------------|
| `column`, `row`, `box`, `stack`, `center`, `spacer`, `scroll`, `overlay` | Containers, see [[layout\|Layout]] |
| `text`, `draw`                             | Styled text and free-form drawing                              |
| `add(node, modifier) { … }`                | Adds a custom node, see [[custom-widgets\|Custom widgets]]     |
| `remember`, `rememberKeyed`                | State between frames                                           |
| `onKey(key, description) { … }`            | Key bindings, see [[input\|Input]]                             |
| `every`, `ticker`, `requestFrame`, `time`  | Timers and the UI clock                                        |
| `theme`                                    | Styles and glyphs, see [[theming\|Theming]]                    |
| `screen`                                   | The screen size                                                |
| `focusedKey`, `isFocused(key)`, `requestFocus(key)` | Focus                                                 |
| `hints`                                    | Key hints of the focused node (as of the last frame)            |
| `quit()`                                   | Ends the app                                                   |

Split big screens into `fun Ui.sidebar(model: Model) { … }` functions. They compose like any other
widget.

## Quitting

`quit()` ends the app after the current event. Ctrl+C always quits (configurable with
`AppConfig.quitKeys`), Ctrl+Z suspends to the shell unless the focused widget uses it (`AppConfig.suspendKey`), and SIGTERM, SIGHUP and SIGINT
end the app cleanly. On Windows the suspend key does nothing, and Ctrl+Break or closing the window end the
app cleanly.

To ask before quitting, open a dialog from a binding and call `quit()` from its confirm button:

```kotlin
fun main(args: Array<String>) = runApp(args, AppConfig(quitKeys = listOf("ctrl+c", "ctrl+q"))) {
    var confirmQuit by remember { mutableStateOf(false) }

    column {
        text("notes.txt (modified)")
        spacer()
        keyHints()
    }
    onKey("q", "quit") { confirmQuit = true }

    if (confirmQuit) {
        confirmDialog(
            title = "Quit?",
            message = "notes.txt has unsaved changes.",
            confirmLabel = "Quit",
            intent = Intent.Danger,
            onConfirm = { quit() },
            onDismiss = { confirmQuit = false },
        )
    }
}
```

Quit keys end the app before the UI sees them, so Ctrl+C never reaches a widget.
