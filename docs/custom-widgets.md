---
title: Custom widgets
tags:
  - tessera
  - guide
---

# Custom widgets

There are three ways to make something new, from least to most work:

1. **Compose** existing widgets in a function: `fun Ui.searchBar(state: TextFieldState) { row { … } }`. This
   covers most needs and is how screens should be split up anyway.
2. **Draw** with `draw(width, height) { canvas, ctx -> … }` for output that needs no input: a chart, a
   logo, a custom separator (see [[layout#Free-form drawing|Layout]]).
3. **Subclass `Node`** for a widget that takes focus, keys or mouse input. That is what this page is about.
   Every built-in widget is written this way, with the same public API.

## A rating widget

This widget shows `● ● ● ○ ○`, changes with the arrow keys and picks a value on click:

```kotlin
/** A 1-to-[max] rating drawn as `● ● ● ○ ○`. */
class RatingNode(
    val value: Int,
    val max: Int,
    private val onChange: (Int) -> Unit,
) : Node() {
    // Takes part in Tab order and receives keys while focused.
    override val focusable: Boolean get() = true

    // One symbol per point with a space between them, on one row.
    override fun measureContent(available: Size, ctx: UiContext): Size = Size(max * 2 - 1, 1)

    override fun render(canvas: Canvas, ctx: UiContext) {
        val t = ctx.theme
        // The canvas covers `bounds`; the content area starts after the padding.
        val ox = contentBounds.x - bounds.x
        val oy = contentBounds.y - bounds.y
        for (i in 0 until max) {
            val filled = i < value
            val style = when {
                !filled -> t.muted
                isFocused -> t.accentStrong
                isHovered -> t.accent + t.strong
                else -> t.accent
            }
            canvas.text(ox + i * 2, oy, if (filled) t.glyphs.bullet else t.glyphs.bulletEmpty, style)
        }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        val next = when {
            event.matches("left") || event.matches("h") -> value - 1
            event.matches("right") || event.matches("l") -> value + 1
            event.matches("home") -> 1
            event.matches("end") -> max
            else -> return false // not ours: let the parent (and its onKey bindings) see it
        }
        onChange(next.coerceIn(1, max))
        return true
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        if (event.action != MouseAction.Press || event.button != MouseButton.Left) return false
        val x = event.x - contentBounds.x // events carry absolute screen coordinates
        onChange((x / 2 + 1).coerceIn(1, max))
        return true
    }

    // Shown by keyHints() while the rating has focus; arrows come from the theme, so ASCII works too.
    override fun hints(ctx: UiContext): List<KeyHint> =
        listOf(KeyHint(ctx.theme.glyphs.arrowLeft + ctx.theme.glyphs.arrowRight, "rate"))
}

/** A rating the caller keeps: `rating(stars) { stars = it }`. */
fun Ui.rating(value: Int, max: Int = 5, modifier: Modifier = Modifier, onChange: (Int) -> Unit): RatingNode =
    add(RatingNode(value, max, onChange), modifier)
```

Used like any built-in widget:

```kotlin
fun Ui.ratingDemo() {
    var stars by remember { mutableStateOf(3) }
    column(Modifier.padding(1), gap = 1) {
        row(gap = 2) {
            text("Coffee")
            rating(stars) { stars = it }
            text("$stars/5", theme.muted)
        }
        keyHints()
    }
}
```

```

 Coffee  ● ● ● ○ ○  3/5

 ←→ rate
```

The imports are `tessera.core.Canvas` and `Size`, `tessera.terminal.KeyEvent`, `MouseAction`, `MouseButton`
and `MouseEvent`, and `tessera.ui.KeyHint`, `Modifier`, `Node`, `Ui` and `UiContext`.

## The parts of a node

A node is created on every frame and thrown away after it, so it holds **the values for this frame** (here
`value` and `onChange`), never state of its own. Anything that must last goes into a state object (see
below).

### Size

- `measureContent(available, ctx)` returns the size the content wants, at most `available`, **without**
  padding and border. `Size(max * 2 - 1, 1)` asks for exactly one row.
- `defaultWidth` / `defaultHeight` (`Dimension.Auto`, `Fixed(n)`, `Fill(weight)`, `Percent(p)`) apply
  when the caller's modifier doesn't set a size. Return `Dimension.Fill()` for widgets that should take all
  the space they get, like lists and charts.
- `chromeInsets` reserves room for decorations such as a border between padding and content.

The parent decides the final rectangle, which may be larger or smaller than asked. Read it from `bounds`
(the whole node, in absolute screen coordinates) and `contentBounds` (minus padding and chrome).

### Drawing

`render(canvas, ctx)` draws the node, before its children; `renderOver` draws after them (scrollbars,
markers). The canvas covers `bounds` with **local coordinates**: (0, 0) is the node's top-left corner, and
drawing outside is clipped. Its main functions:

| Function | Draws |
|----------|-------|
| `text(x, y, string, style)` | A string; wide characters and emoji take two cells. Returns the x after the text |
| `line(x, y, line, base)` | A styled `Line`, its spans layered over `base` |
| `put(x, y, symbol, style)` | One cell |
| `fill(rect, symbol, style)` / `paint(rect, style)` | Fills an area, or restyles it keeping the text |
| `hline(x, y, length, symbol, style)` / `vline(…)` | Lines |
| `border(rect, border, style)` | A box border (`BorderStyle`) |
| `sub(rect)` | A canvas for part of this one, clipped to it |

Take every style from `ctx.theme` and every symbol from `ctx.theme.glyphs`. Then the widget follows custom
themes and works with `NO_COLOR` and in ASCII terminals without extra code.

### State flags

The runtime sets these before `render`, so they reflect the current frame:

| Flag | True when |
|------|-----------|
| `isFocused` | The node has keyboard focus |
| `isFocusWithin` | The node or a descendant has focus (containers use it for the border color) |
| `isHovered` | The pointer is over the node (needs `MouseMode.Motion`) |
| `isPressed` | The left button went down on the node and is still held |

### Focus and keys

- `focusable = true` puts the node in the Tab order. `enabled = false` takes it out again and blocks
  input; built-in widgets expose this as an `enabled` parameter.
- `onKey(event, ctx)` gets keys while the node has focus. Return `true` when the key was used, `false` to
  let it bubble to the parents and their `onKey` bindings. Return `false` for Tab, and for anything with
  modifiers you don't handle, so focus moves and app shortcuts keep working.
- `event.matches("ctrl+s")` compares against the [[input#Key syntax|key syntax]]. For text input look at
  `event.code`: for `KeyCode.Char`, `event.char` holds the typed character (with Shift already applied);
other keys have their own codes (`KeyCode.Enter`, `KeyCode.Up`, `KeyCode.F5`, …).
- `hints(ctx)` returns the `KeyHint(keys, description)` list that `keyHints()` shows while the node has
  focus.

### Mouse and paste

- `onMouse(event, ctx)` gets presses, releases, wheel and motion events over the node, in **absolute**
  coordinates; `local(event)` converts them to `bounds`-relative ones. Consuming a press captures the
  pointer, so the drag and the release come to this node even outside it.
- A left press also focuses the node (or its nearest focusable ancestor) before `onMouse` runs.
- `onPaste(event, ctx)` gets `event.text` when text is pasted while the node has focus.

### The text cursor

The terminal cursor is hidden unless a node places it. A text input calls `ctx.setCursor(x, y)` from
`render` while it has focus, with absolute coordinates such as `contentBounds.x + column`. The cursor is
reset on every frame, and hidden while a modal overlay covers the node.

### Containers

The builder passes child content as the last argument of `add`, and the node arranges the children:

- `add(node, modifier) { … }` builds the lambda's nodes as children of `node`.
- Override `layoutChildren(content, ctx)` to place them: call `child.measure(available, ctx)` to ask a
  child for its size and `child.layout(rect, ctx)` to place it. The default stacks all children over the
  whole `content` area.
- Override `measureContent` to report the size the children need.

Usually it is simpler to build a container from `column`, `row` and `box` in a function.

## State

Widgets with more state than a single value take a **state object**: a plain class the caller creates
with `remember { … }` and passes in every frame. The node reads and changes it; nothing else is needed,
since the next frame is built from the changed state.

```kotlin
/** The value of a [rating], for callers who prefer a state object. */
class RatingState(initial: Int = 3) {
    var value: Int = initial
}

fun Ui.rating(state: RatingState, max: Int = 5, modifier: Modifier = Modifier): RatingNode =
    rating(state.value, max, modifier) { state.value = it }
```

Conventions the built-in widgets follow:

- Values the user picks (a checkbox's state, a selected index) are parameters with a change callback. The
  caller owns them and can store them anywhere.
- Things the caller doesn't care about every frame (text and cursor, scroll offsets, an open dropdown) live
  in a `…State` class. Give it a useful constructor (`TextFieldState("initial")`) and public functions for
  what a caller may want to do from code (`clear()`, `scrollTo(i)`).
- If a widget needs private state the caller should not see, the builder can `remember` it, as `select`
  does with its default `state = remember { SelectState() }` parameter.
- Clamp what you read: the data may have changed since the last frame (a list got shorter), so treat the
  state as a request and correct it in the node.

## Testing

`UiTester` (see [[testing|Testing]]) drives a widget like a user would:

```kotlin
class RatingTest {
    private fun tester() = UiTester(width = 30, height = 3) {
        val state = remember { RatingState(initial = 3) }
        column {
            rating(state)
            text("rated ${state.value}")
        }
    }

    @Test
    fun arrowKeysChangeTheValue() {
        val t = tester()
        t.press("right", "right", "right") // clamped at 5
        assertTrue("rated 5" in t.text, t.text)
        t.press("home")
        assertTrue("rated 1" in t.text, t.text)
    }

    @Test
    fun clickPicksAPoint() {
        val t = tester()
        t.click(2, 0) // the second symbol
        assertTrue("rated 2" in t.text, t.text)
    }

    @Test
    fun drawsWithAsciiGlyphs() {
        val ascii = Theme.forCapabilities(Capabilities(ColorDepth.None, unicode = false))
        val t = UiTester(20, 1, ascii) { rating(4) {} }
        assertEquals("* * * * o", t.text.lines().first())
    }
}
```

Test the fallbacks as well: an ASCII theme, a narrow size, an empty data set. A snapshot of a small demo
(`--snapshot=rating.txt --ascii`) makes a good regression check too.
