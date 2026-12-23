---
title: Layout
tags:
  - tessera
  - guide
---

# Layout

Tessera lays out a tree of nodes much like CSS flexbox: rows and columns place their children along a
**main axis** (horizontal for `row`, vertical for `column`) and align them on the **cross axis**. Sizes are
chosen per node with `Modifier`, and each node type has sensible defaults.

The diagrams on this page are real snapshots (`--ascii`) of the snippets shown.

## Containers

| Container                      | What it does                                                                       |
|--------------------------------|------------------------------------------------------------------------------------|
| `column(modifier, gap, align, justify) { }` | Children top to bottom                                              |
| `row(modifier, gap, align, justify) { }`    | Children left to right                                              |
| `box(title, modifier, titleRight, footer, border, padding, gap, highlightFocus) { }` | A column with a border and titles |
| `stack(modifier) { }`          | Children on top of each other, in the same area; later ones draw above              |
| `center(modifier) { }`         | Centers its child in the available space                                            |
| `spacer(weight)`               | Empty space that takes a weighted share of the free space in a row or column        |
| `scroll(state, modifier, scrollbar, gap) { }` | A vertically scrolling column                                        |
| `overlay(placement, modal, dimBackground, onDismiss, modifier) { }` | A layer above the UI: dialogs, menus, popups   |

`box` draws the theme's border (`theme.borderStyle`) and puts `title` in the top border, `titleRight` at its
right end and `footer` in the bottom border. `padding` is the space inside the border (one column on each
side by default). While focus is inside, the border and title switch to the focus color; turn that off
with `highlightFocus = false`. An overload takes styled `Line` titles and a `borderStyle: Style` for the
border color. Passing `border =` explicitly overrides the theme, including its ASCII fallback, so prefer
the default.

### The root is a stack

The content function builds into a root node that fills the screen and works like `stack`: **every
top-level node gets the whole screen**, whatever its modifier says. Start a screen with one container
(usually a `column`) and put everything inside it. Top-level `onKey` bindings, `every` timers and
overlays are fine next to it, since they take no space.

The same applies to children of `stack`: each one gets the stack's full area. Size things inside them.

## Modifier

`Modifier` is an immutable builder shared by all nodes. Every function returns a new modifier:

```kotlin
Modifier.width(30).padding(1).key("sidebar")
Modifier.fillWidth().height(3).onClick { selectAll() }
```

| Function                               | Effect                                                                   |
|----------------------------------------|--------------------------------------------------------------------------|
| `width(cells)`, `height(cells)`, `size(w, h)` | A fixed size, clamped to the available space                      |
| `width(Dimension)`, `height(Dimension)` | Any `Dimension`: `Auto`, `Fixed(n)`, `Fill(weight)`, `Percent(p)`       |
| `fillWidth(weight)`, `fillHeight(weight)`, `fill(weight)` | `Dimension.Fill`: share of free space / stretch       |
| `widthPercent(p)`, `heightPercent(p)`  | `Dimension.Percent`: a percentage of the space offered                   |
| `wrapContent()`                        | `Auto` in both directions: as big as the content                         |
| `minWidth`, `maxWidth`, `minHeight`, `maxHeight` | Bounds applied after the size is resolved                      |
| `padding(all)`, `padding(horizontal, vertical)`, `padding(top, right, bottom, left)`, `padding(Insets)` | Space between the edge and the content |
| `alignSelf(Alignment)`                 | Overrides the parent's cross-axis `align` for this node                  |
| `background(style)`                    | Fills the node's area with `style` before it is drawn                    |
| `key(name)`                            | A stable identity for focus and state (see [[concepts#Keys and identity\|Concepts]]) |
| `onClick { }`                          | Called on a left click (press and release inside the node)               |
| `focusable(false)`                     | Removes the node and its children from the focus chain                   |

A size the modifier leaves unset (`null`) falls back to the node's default, listed [below](#default-sizes).
On a `box`, `Modifier.padding` adds to the box's own inner padding; the border stays at the edge.

## How sizes are resolved

What a `Dimension` means depends on the axis.

**Along the main axis** (width in a row, height in a column), children are placed in order:

- `Fixed(n)`: exactly `n` cells, or less if less is left.
- `Auto`: the content's size.
- `Percent(p)`: `p` percent of the space offered to the child. In a row or column that is the space still
  left after the earlier siblings and gaps, so two `widthPercent(50)` boxes come out as 50% and 25% of the
  row. Use fill weights for proportional splits.
- `Fill(weight)`: after all other children are measured, the free space is shared among the fill
  children in proportion to their weights (`minWidth`/`maxWidth` and friends still apply). Cells lost to
  rounding go to the first fill children.

**Across it** (height in a row, width in a column):

- `Fill`: stretch to the full cross size of the parent.
- Anything else: the node's measured size, positioned by the parent's `align` or the node's `alignSelf`.

When children need more room than there is, the later ones get what is left, down to nothing. A node with
no room is not drawn and is skipped by focus. Put long content in a `scroll`.

A `column` or `row` with a child that fills its main axis takes all the space offered on that axis, so a
`column` holding a `fillHeight()` list grows to the bottom of the screen.

### Default sizes

| Node                                       | Width                         | Height                   |
|--------------------------------------------|-------------------------------|--------------------------|
| `column`, `row`, `box`                     | fill                          | content                  |
| `stack`                                    | fill                          | tallest child            |
| `center`, `scroll`                         | fill                          | fill                     |
| `spacer(weight)`                           | fill(weight)                  | fill(weight)             |
| `overlay`                                  | content                       | content                  |
| `text`                                     | content (fill when `align` is not `Start`) | wrapped lines |
| `draw(width, height)`                      | `width`                       | `height`                 |
| `list`, `table`, `tree`, `logView`         | fill                          | fill                     |
| `textField`, `textArea`, `slider`, `tabs`, `progressBar`, `gauge`, `sparkline`, horizontal `barChart`, `statusBar`, `keyHints`, `divider` | fill | content |
| `divider(vertical = true)`                 | 1                             | fill                     |
| `button`, `checkbox`, `switch`, `radioGroup`, `select`, `badge`, `spinner` | content | content  |

So inside a column, containers and most inputs stretch to the full width and stack up from the top,
while text and buttons keep their natural size.

## Gap, align and justify

`gap` puts empty cells between children. `align` places children on the cross axis (`Start`, `Center`,
`End`); `alignSelf` overrides it per child. `justify` distributes leftover main-axis space: `Start`,
`Center`, `End` or `SpaceBetween`. Leftover space only exists when no child fills the main axis.

```kotlin
column(gap = 1) {
    row(justify = Justify.Start) { text("[a]"); text("[b]"); text("[c]") }
    row(justify = Justify.Center, gap = 1) { text("[a]"); text("[b]"); text("[c]") }
    row(justify = Justify.End, gap = 1) { text("[a]"); text("[b]"); text("[c]") }
    row(justify = Justify.SpaceBetween) { text("[a]"); text("[b]"); text("[c]") }
}
```

```
[a][b][c]

                   [a] [b] [c]

                                       [a] [b] [c]

[a]                     [b]                    [c]
```

On the cross axis:

```kotlin
row(Modifier.height(5), gap = 2, align = Alignment.Center) {
    box(modifier = Modifier.wrapContent()) { text("tall\nbox\nhere") }
    text("centered")
    text("top", modifier = Modifier.alignSelf(Alignment.Start))
    text("bottom", modifier = Modifier.alignSelf(Alignment.End))
    box("stretched", Modifier.fillHeight())
}
```

```
+------+            top          +- stretched ---+
| tall |                         |               |
| box  |  centered               |               |
| here |                         |               |
+------+                 bottom  +---------------+
```

`fillHeight()` stretches the last box to the row's height, and its default width (fill) takes the free
space along the row.

## Worked examples

### Fixed, fill and weights

```kotlin
row(gap = 1) {
    box("fixed 10", Modifier.width(10))
    box("fill 1", Modifier.fillWidth(1))
    box("fill 2", Modifier.fillWidth(2))
}
```

```
+- fix… -+ +- fill 1 --+ +- fill 2 --------------+
+--------+ +-----------+ +-----------------------+
```

The fixed box takes 10 cells, the two gaps 2; the remaining 38 cells are split 1:2.

### Percentages

```kotlin
row {
    box("30%", Modifier.widthPercent(30))
    box("rest", Modifier.fillWidth())
}
```

```
+- 30% -------++- rest --------------------------+
+-------------++---------------------------------+
```

### Width across a column

```kotlin
column(gap = 1) {
    box("default width: fills the column") { text("box") }
    box("wrapContent", Modifier.wrapContent()) { text("box") }
    box("width 24, centered", Modifier.width(24).alignSelf(Alignment.Center)) { text("box") }
}
```

```
+- default width: fills the column --------------+
| box                                            |
+------------------------------------------------+

+- wrapCont… -+
| box         |
+-------------+

             +- width 24, centered -+
             | box                  |
             +----------------------+
```

### An application shell

A header, a sidebar of fixed width, a main area that takes the rest, and a hint bar:

```kotlin
column {
    statusBar("deployctl", "production")
    row(Modifier.fillHeight(), gap = 1) {
        box("Services", Modifier.width(18).fillHeight()) {
            text("api\nweb\nworker")
        }
        box("Details", Modifier.fill()) {
            text("api: 3 replicas, healthy")
        }
    }
    keyHints()
}
```

```
 deployctl                             production
+- Services -----+ +- Details -------------------+
| api            | | api: 3 replicas, healthy    |
| web            | |                             |
| worker         | |                             |
|                | |                             |
|                | |                             |
+----------------+ +-----------------------------+

```

`fillHeight()` on the row makes it take the space between the header and the hints (the last row,
empty here because nothing is focused). Inside the row, the boxes would keep their content height;
`fillHeight()` and `fill()` stretch them to the row's height.

### Centering

```kotlin
center {
    box("Sign in", Modifier.width(30)) {
        text("Press Enter to continue")
    }
}
```

```


       +- Sign in ------------------+
       | Press Enter to continue    |
       +----------------------------+


```

### Layers with stack

```kotlin
stack(Modifier.height(5)) {
    // Every child of a stack gets the whole area; later children draw on top.
    draw(modifier = Modifier.fill()) { canvas, ctx ->
        canvas.fill(Rect(0, 0, canvas.width, canvas.height), ctx.theme.glyphs.shadeLight, ctx.theme.muted)
    }
    center {
        box(modifier = Modifier.wrapContent()) { text("on top") }
    }
}
```

```
..................................................
....................+--------+....................
....................|.on top.|....................
....................+--------+....................
..................................................
```

A box only draws its border and children; it does not clear the cells under it, which is why the
shading shows through. `Modifier.background(theme.text)` on the box blanks its area first.

### Scrolling

```kotlin
val scrollState = remember { ScrollState() }
box("Release notes", Modifier.height(7)) {
    scroll(scrollState) {
        for (n in 1..20) text("$n. Fixed issue #${400 + n}")
    }
}
```

```
+- Release notes ----------------------+
| 1. Fixed issue #401                # |
| 2. Fixed issue #402                | |
| 3. Fixed issue #403                | |
| 4. Fixed issue #404                | |
| 5. Fixed issue #405                | |
+--------------------------------------+
```

A `scroll` lays out its content as a column at full height and shows a window of it, with a scrollbar
when the content overflows (`scrollbar = false` hides it). The mouse wheel scrolls it; PageUp and
PageDown scroll it while focus is inside; and when focus moves to a node inside, the area scrolls to reveal
it. `ScrollState` exposes `offset`, `contentHeight`, `viewportHeight`, `maxOffset` and `atBottom`, and
`scrollTo`, `scrollBy`, `scrollToTop`, `scrollToBottom` and `reveal`.
`ScrollState(stickToBottom = true)` keeps a growing view (a chat, a log) pinned to the end until the user
scrolls up.

`list`, `table`, `tree` and `logView` scroll by themselves and only draw the visible rows; use them
instead of `scroll` for long collections.

### Overlays

An overlay is laid out above everything else and is built only while it should be shown:

```kotlin
column {
    text("Main content")
}
overlay(Placement.Corner(ScreenCorner.TopRight), modal = false) {
    box(modifier = Modifier.wrapContent()) { text("Synced") }
}
```

```
Main content
                             +--------+
                             | Synced |
                             +--------+
```

| `Placement`                             | Position                                                         |
|-----------------------------------------|------------------------------------------------------------------|
| `Placement.Center`                      | Centered on the screen (the default)                             |
| `Placement.Corner(corner, margin = 1)`  | In a `ScreenCorner`, `margin` cells from the edges               |
| `Placement.Anchored(anchorKey, offsetX)`| Below the node with `anchorKey`, or the node built just before the overlay; flips above when there is no room |
| `Placement.Absolute(x, y)`              | At a fixed screen position                                       |

An overlay is sized to its content (give it a `Modifier.width(…)` for a fixed width) and kept on screen.
A `modal` overlay (the default) dims the background, takes all input and keeps focus inside until it is
gone; `onDismiss` is called on Escape and on a click outside. See [[input#Modal overlays|Input]]. The
widgets `dialog`, `confirmDialog`, `menu`, `select` and `toasts` are built on overlays.

### Padding and background

```kotlin
column(Modifier.padding(horizontal = 2, vertical = 1).background(theme.surface)) {
    text("padded and filled")
}
```

`background` paints the whole node, padding included. Choose theme styles that set both colors (such as
`theme.surface` or `theme.selection`) so the text on top stays readable in every color scheme.

## Text

`text(string)` splits on `\n` and wraps at word boundaries to the width it gets. Options:

- `style`: the base style, for example `theme.muted`.
- `wrap = false`: cut long lines with an ellipsis instead of wrapping.
- `align = TextAlign.Center` or `TextAlign.End`: aligned within the full width (the text then fills the
  width).
- `maxLines`: at most this many lines, the last one ending in an ellipsis.

Overloads take a styled `Line` or a `List<Line>`; see [[theming#Styled text|Theming]].

## Free-form drawing

`draw(width, height) { canvas, ctx -> … }` gives you a `Canvas` over the node's area, in local
coordinates. Use it for small custom visuals; for anything interactive, write a node
([[custom-widgets|Custom widgets]]).
