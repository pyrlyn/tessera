---
title: Widgets
tags:
  - tessera
  - reference
---

# Widgets

All widgets live in `tessera.widgets` and are extension functions on `Ui`, so each needs an import
(`import tessera.widgets.button`). Every one takes a `modifier` and returns its node.

Some conventions hold for all of them:

- **You own the values.** A widget gets the current value and reports changes through `onChange`,
  `onSelect` or similar; it never stores your data. Widgets that need more (text and cursor, scroll
  position, selection) take a **state object** you create once with `remember { … }`.
- **`enabled = false`** draws the widget muted, removes it from the focus chain and ignores its input.
- **Colors come from the theme.** Widgets that carry meaning take an `Intent` (`Neutral`, `Accent`, `Info`,
  `Success`, `Warning`, `Danger`); see [[theming|Theming]].
- **Keys and hints.** Focusable widgets publish their keys as hints, which `keyHints()` shows.
- **Mouse.** Clicks need `MouseMode.Buttons` or more, dragging needs `MouseMode.Drag`, hover effects need
  `MouseMode.Motion` (see [[input#Mouse|Input]]).

Snippets below are bodies of a `Ui` function; the output shown is a snapshot.

- [Inputs](#inputs): `button`, `checkbox`, `switch`, `radioGroup`, `textField`, `textArea`, `select`, `slider`,
  `autocomplete`, `numberField`, `multiSelect`, `segmented`, `tagInput`, `datePicker`
- [Collections](#collections): `list`, `table`, `tree`, `tabs`, `logView`
- [Navigation](#navigation): `breadcrumbs`, `pagination`, `collapsible`, `link`
- [Display](#display): `progressBar`, `gauge`, `sparkline`, `barChart`, `spinner`, `badge`, `divider`,
  `statusBar`, `keyHints`, `stepper`, `kbd`
- [Cards and panels](#cards-and-panels): `railCard`, `statusLine`, `notice`, `banner`, `checklist`,
  `keyChoices`, `picker`, `diffBlock`
- [Overlays](#overlays): `dialog`, `confirmDialog`, `toasts`, `menu`, `menuBar`, `commandPalette`

## Inputs

### button

```kotlin
button(label, modifier, variant = ButtonVariant.Outlined, intent = Intent.Neutral, enabled = true, onClick)
```

`ButtonVariant.Filled` is a solid button in the intent color (the primary action), `Outlined` shows
`[ Label ]`, `Ghost` just the label, `Boxed` a bordered box. Focus shows as `› Label ‹` on a filled button, accent
brackets or a border otherwise; hover underlines or bolds the label. Keys: Enter or Space. Mouse: click (runs on release over the button).

```kotlin
row(gap = 2) {
    button("Deploy", variant = ButtonVariant.Filled, intent = Intent.Accent) { /* start */ }
    button("Cancel") { /* close */ }
    button("Details", variant = ButtonVariant.Ghost) { /* expand */ }
}
```

```
  Deploy    [ Cancel ]   Details
```

### checkbox

```kotlin
checkbox(checked, label = "", modifier, enabled = true, onChange: (Boolean) -> Unit)
```

Keys: Space or Enter toggles. Mouse: click.

```kotlin
var notify by remember { mutableStateOf(true) }
checkbox(notify, "Email me when the build fails") { notify = it }
```

```
[✓] Email me when the build fails
```

### switch

```kotlin
switch(on, label = "", modifier, enabled = true, onChange: (Boolean) -> Unit)
```

An on/off pill. Keys: Space or Enter toggles, Left turns off, Right turns on. Mouse: click.

```kotlin
var autoDeploy by remember { mutableStateOf(false) }
switch(autoDeploy, "Auto-deploy main") { autoDeploy = it }
```

```
○ OFF Auto-deploy main
```

### radioGroup

```kotlin
radioGroup(options: List<String>, selected: Int, modifier, horizontal = false, enabled = true, onSelect: (Int) -> Unit)
```

One focus stop for the whole group. Keys: Up/Down (Left/Right when `horizontal`), Home/End. Mouse: click an
option.

```kotlin
var region by remember { mutableStateOf(0) }
radioGroup(listOf("eu-west-1", "us-east-1", "ap-south-1"), region, horizontal = true) { region = it }
```

```
● eu-west-1  ○ us-east-1  ○ ap-south-1
```

### textField

```kotlin
textField(
    state: TextFieldState, placeholder = "", modifier, password = false, label: String? = null,
    compact = false, enabled = true, validate: ((String) -> String?)? = null,
    onChange: ((String) -> Unit)? = null, onSubmit: ((String) -> Unit)? = null,
)
```

A single-line input. By default it is a three-row box with `label` in the border; `compact = true` makes it
one row with a `›` prompt. `TextFieldState(initialText, maxLength)` holds the text (`state.text`) and cursor
and offers editing functions (`insert`, `clear`, `undo`, …). `validate` returns an error message or null;
the message appears under the field once the user has edited it, and Enter only calls `onSubmit` when the
text is valid.

Keys: characters insert; Backspace/Delete; Left/Right; Home/End or Ctrl+A/Ctrl+E; Ctrl or Alt+Left/Right
move by word; Ctrl+U, Ctrl+K and Ctrl+W delete to the start, to the end and the previous word; Ctrl+Z
undoes; Enter submits. Mouse: click places the cursor. Pasted line breaks become spaces.

```kotlin
val email = remember { TextFieldState() }
textField(
    email,
    placeholder = "you@example.com",
    label = "Email",
    validate = { if ('@' in it) null else "Enter an email address" },
    onSubmit = { /* subscribe(it) */ },
)
textField(remember { TextFieldState() }, placeholder = "Password", password = true, compact = true)
```

```
╭─ Email ──────────────────────────────────────────────────╮
│ you@example.com                                          │
╰──────────────────────────────────────────────────────────╯

› Password
```

### textArea

```kotlin
textArea(
    state: TextAreaState, modifier, placeholder = "", label: String? = null,
    minLines = 3, maxLines = 10, enabled = true, onChange: ((String) -> Unit)? = null,
)
```

A multi-line editor in a box. Lines wrap at word boundaries; the box grows from `minLines` to `maxLines`
(or takes its height from the modifier) and scrolls to keep the cursor visible.

Keys: as `textField`, plus Enter for a new line, Up/Down by visual line, Ctrl+Home/Ctrl+End to the start
and end of the text, PageUp/PageDown. Tab still moves focus. Mouse: click places the cursor, the wheel
scrolls.

```kotlin
val message = remember { TextAreaState() }
textArea(message, placeholder = "Describe the change", label = "Commit message", minLines = 3, maxLines = 8)
```

```
╭─ Commit message ─────────────────────────────────────────╮
│ Describe the change                                      │
│                                                          │
│                                                          │
╰──────────────────────────────────────────────────────────╯
```

### select

```kotlin
select(
    options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier, placeholder: String? = null,
    label: String? = null, compact = false, enabled = true, maxVisible = 8, state = remember { SelectState() },
)
```

A closed field that opens a dropdown list (a modal overlay) below itself, or above when there is no room.
Keys while closed: Enter, Space or Alt+Down open; Up/Down and letters change the selection directly. In the
dropdown: Up/Down/Home/End/PageUp/PageDown move, Enter or Space picks, Esc or Tab closes, a letter jumps to the next
option starting with it. Mouse: click opens, click picks, click outside closes. Pass your own
`SelectState` to open it from code (`state.expanded = true`).

```kotlin
val sizes = listOf("Small (1 vCPU)", "Medium (2 vCPU)", "Large (4 vCPU)")
var size by remember { mutableStateOf(1) }
select(sizes, size, onSelect = { size = it }, label = "Instance size")
```

```
╭─ Instance size ───╮
│ Medium (2 vCPU) ▾ │
╰───────────────────╯
```

### slider

```kotlin
slider(
    value: Double, range: ClosedFloatingPointRange<Double>, step = 1.0, onChange: (Double) -> Unit,
    modifier, label: String? = null, showValue = true, format: ((Double) -> String)? = null, enabled = true,
)
```

Values snap to `step` (0 allows any value). Keys: Left/Right by one step, PageDown/PageUp by about a tenth
of the range, Home/End to the ends. Mouse: click on the track, or drag with `MouseMode.Drag`.

```kotlin
var replicas by remember { mutableStateOf(3.0) }
slider(replicas, 1.0..10.0, step = 1.0, label = "Replicas", onChange = { replicas = it })
```

```
Replicas ━━━━━━━━━━●─────────────────────────────────────  3
```

### autocomplete

```kotlin
autocomplete(
    state: TextFieldState, suggestions: List<String>, placeholder = "", modifier, label: String? = null,
    compact = false, enabled = true, maxVisible = 6, matcher = FuzzyMatch::match, onChange: ((String) -> Unit)? = null,
    onSelect: (String) -> Unit = {}, onSubmit: ((String) -> Unit)? = null, dropdown = remember { AutocompleteState() },
)
autocomplete(state, suggestions: (query: String) -> List<String>, …same parameters…)
```

A `textField` with a list of suggestions. Its first parameters are in the same order as `textField`'s, so
`textField(s, "City")` becomes `autocomplete(s, cities, "City")`. Typing opens a list of the `suggestions` that
match the text, best first, with the matched characters highlighted. The list opens below the field, or above
it when there is more room there. It shrinks to fit, so it never covers the field. When no row fits on either
side, no list is shown. `matcher(query, suggestion)` returns a `FuzzyMatch` or null. By default it is
`FuzzyMatch.match`: a case-insensitive fuzzy match where prefix matches rank first, then whole-substring
matches, then scattered ones. When the highlighted suggestion starts with the typed text, its remaining letters
appear dimmed after the cursor. With the provider overload the function gets the current text on every frame.
The list it returns is shown as is, in its own order, and `matcher` only marks the characters to highlight. The
list never takes focus, so typing keeps going into the field. Accepting a suggestion fills the field as one
edit, so a single Ctrl+Z brings back the typed text. It then calls `onChange` (if the text changed) and
`onSelect`. Suggestions longer than the state's `maxLength` are not offered.

Keys: the `textField` editing keys. While the list is open: Up/Down/PageUp/PageDown move; Tab or Enter accepts
the highlighted suggestion, and so does Right at the end of the text when the dimmed completion is shown; Esc
closes the list, and a second Esc goes on to the parent (closing an enclosing dialog). While the list is
closed: Down opens it and Enter calls `onSubmit`. Mouse: click a suggestion to accept it, hover highlights it,
the wheel moves the highlight, and a click outside closes the list.

```kotlin
val city = remember { TextFieldState() }
autocomplete(
    city,
    listOf("Amsterdam", "Berlin", "Bern", "Lisbon", "Uberlingen"),
    label = "City",
    onSelect = { /* show(it) */ },
)
```

```
╭─ City ───────────────────────────────╮
│ bern                                 │
╰──────────────────────────────────────╯
╭──────────────────────────────────────╮
│ Bern                                 │
│ Berlin                               │
│ Uberlingen                           │
╰──────────────────────────────────────╯
```

### numberField

```kotlin
numberField(
    value: Double, onChange: (Double) -> Unit, range = -∞..∞, step = 1.0, modifier, decimals: Int? = null,
    format: ((Double) -> String)? = null, label: String? = null, compact = false, enabled = true,
    state = remember { NumberFieldState() },
)
```

A spin box: the value between `-` and `+`, in a box with `label` in its border, or on one row
(`Label [- 42 +]`) when `compact`. Values are rounded to `decimals` (by default as many digits as `step` and
the start of `range` need) and kept inside `range`. `format` only changes how the value looks while you are
not typing (for example `"512 MB"`). The `-` or `+` is dimmed when the value is already at that end of the
range. A compact field that is too narrow shortens its label with an ellipsis, or drops it, before the value
loses room.

Keys: Up/Down or `+`/`-` change the value by one `step`, and PageUp/PageDown by ten steps. Home/End jump to
the ends of a finite `range`. Typing a digit replaces the text; Backspace, Left/Right and the other
`textField` editing keys edit the current text instead. When `range` allows negative values, `-` starts typing
a negative number instead of stepping (Down still steps). While typing, `+`, `=`, and a `-` that cannot be a
sign where the cursor is (as in `12-`), step from the typed value. A sign at the start or after an exponent
(`1e-3`) is typed. Enter or leaving the field commits the text, clamped to `range`; Esc cancels it. Text that
cannot become a number is drawn in the danger style. Unfinished text such as `-`, `.` or `1e` is drawn in the
danger style only after Enter rejects it. Enter keeps rejected text so it can be corrected. Letters typed while
you are not editing go on to app key bindings. Mouse: click `-` or `+` to step; the wheel steps while the field
has focus.

```kotlin
var replicas by remember { mutableStateOf(3.0) }
numberField(replicas, onChange = { replicas = it }, range = 1.0..20.0, label = "Replicas", compact = true)
var memory by remember { mutableStateOf(1536.0) }
numberField(
    memory, onChange = { memory = it }, range = 256.0..8192.0, step = 256.0, label = "Memory",
    format = { "${it.toInt()} MB" },
)
```

```
Replicas [- 3   +]

╭─ Memory ───────╮
│ - 1536 MB    + │
╰────────────────╯
```

### multiSelect

```kotlin
multiSelect(
    options: List<String>, selected: Set<Int>, onChange: (Set<Int>) -> Unit, modifier, placeholder: String? = null,
    label: String? = null, compact = false, enabled = true, maxVisible = 8, state = remember { MultiSelectState() },
)
```

Like `select`, but for choosing several options. The closed field shows the selected labels joined with `, `.
When they do not fit, it cuts them with an ellipsis and adds `+N`, the number of labels left out. With nothing
selected it shows `placeholder`. The dropdown is a modal overlay with a check box per option.
Keys while closed: Enter, Space or Alt+Down open. In the dropdown: Up/Down/Home/End/PageUp/PageDown move,
Space toggles the highlighted option, `a` selects all options (or none when all are selected), and Enter, Tab or
Esc closes. Mouse: click opens, click toggles an option (the list stays open), hover and the wheel move the
highlight, click outside closes. `onChange` gets the new set of indices in ascending order. Indices outside
`options` are ignored.

```kotlin
val langs = listOf("Kotlin", "Rust", "Go", "Zig", "Swift")
var picked by remember { mutableStateOf(setOf(0, 1, 3, 4)) }
multiSelect(langs, picked, onChange = { picked = it }, label = "Languages", modifier = Modifier.width(26))
```

```
╭─ Languages ────────────╮
│ Kotlin, Rust, Zi… +2 ▾ │
╰────────────────────────╯
╭────────────────────────╮
│ [✓] Kotlin             │
│ [✓] Rust               │
│ [ ] Go                 │
│ [✓] Zig                │
│ [✓] Swift              │
╰────────────────────────╯
```

### segmented

```kotlin
segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier, enabled = true)
```

A segmented control: one row of mutually exclusive buttons, separated by the border's vertical line (`|` with
ASCII borders). The whole group is one focus stop. The selected segment uses the surface style (reverse
video). While the control has focus, the selected segment uses the selection style and the separators use the
focus color, as on the `tabs` bar. The segment under the mouse pointer is drawn in bold. When the labels don't
fit, short segments keep their width and the others share the remaining space, with their labels cut.
Keys: Left/Right (no wrap), Home/End, 1…9. Mouse: click a segment.

```kotlin
var range by remember { mutableStateOf(1) }
segmented(listOf("Day", "Week", "Month"), range, onSelect = { range = it })
```

```
 Day │ Week │ Month
```

### tagInput

```kotlin
tagInput(
    tags: List<String>, onChange: (List<String>) -> Unit, modifier, placeholder = "", label: String? = null,
    compact = false, enabled = true, suggestions: List<String>? = null, validate: ((String) -> String?)? = null,
    state = remember { TagInputState() },
)
```

A list of tags shown as chips, followed by a text entry. By default it is a box with `label` in the border, like
`textField`; `compact = true` drops the border and uses a `›` prompt. Chips are ` tag ✗ ` in the surface style
(`[tag x]` with ASCII glyphs). When chips don't fit, they wrap onto more lines and the widget grows.
Enter or `,` turns the typed text into a tag. The text is trimmed, and empty text and duplicates are dropped.
When `validate` rejects the text, the text stays and the message appears under the field. Pasted text is split
at commas and line breaks. With `suggestions`, the rest of the first suggestion that matches the typed text
(ignoring case and tags already added) is shown muted after the cursor. `state.input` holds the pending text.

Keys: the `textField` editing keys; Enter or `,` adds a tag; Tab, or Right at the end of the text, accepts the
suggestion. With the entry empty, Backspace selects the last chip and a second Backspace removes it. Left at
the start of the text selects the last chip. While a chip is selected, Left/Right move the selection (Right past
the last chip returns to the text), Delete removes the chip, Esc or typing returns to the text. Mouse: click a
chip to select it, click its `✗` to remove it, click the text to place the cursor.

```kotlin
var topics by remember { mutableStateOf(listOf("kotlin", "native")) }
tagInput(
    topics,
    onChange = { topics = it },
    placeholder = "Add a topic",
    label = "Topics",
    suggestions = listOf("multiplatform", "terminal", "tui"),
)
```

```
╭─ Topics ───────────────────────────────────────╮
│  kotlin ✗   native ✗   terminal ✗   tui ✗      │
│                                                │
╰────────────────────────────────────────────────╯
```

### datePicker

```kotlin
datePicker(
    date: Date, onChange: (Date) -> Unit, modifier, enabled = true, firstDayOfWeek = DayOfWeek.Monday,
    today: Date? = null, onSubmit: ((Date) -> Unit)? = null,
)
```

A 20×8 month calendar. It always shows the month of `date` and marks the selected day in the selection style
(the inactive selection style while the calendar does not have focus). When `today` is given, that day is drawn
in the accent color and underlined. In themes whose inactive selection is itself an underline, such as
`Theme.Mono`, it is bold instead, so it never looks like the selected day. `Date(year, month, day)` is a small
calendar date type with no dependencies. It provides `dayOfWeek`, `lengthOfMonth`, `plusDays`, `plusMonths`,
`plusYears`, `toEpochDay`/`Date.fromEpochDay`, `Date.isLeapYear` and `Date.daysInMonth`. Invalid dates are
rejected. When the month changes, the day is kept where possible: Jan 31 plus one month is Feb 28 or 29.

Keys: Left/Right by a day, Up/Down by a week, PageUp/PageDown by a month (Shift for a year), Home/End to the first
and last day of the month, `t` to `today`, Enter calls `onSubmit`. Mouse: click a day to select it, click the
header arrows or turn the wheel to change the month.

```kotlin
var day by remember { mutableStateOf(Date(2026, 11, 9)) }
datePicker(day, onChange = { day = it }, today = Date(2026, 11, 11), onSubmit = { /* book(it) */ })
```

```
←  November 2026   →
Mo Tu We Th Fr Sa Su
                   1
 2  3  4  5  6  7  8
 9 10 11 12 13 14 15
16 17 18 19 20 21 22
23 24 25 26 27 28 29
30
```

## Collections

`list`, `table`, `tree` and `logView` fill the space they get, scroll by themselves and draw only the
visible rows, so they handle thousands of items. They share these keys: Up/Down or k/j, PageUp/PageDown,
Home/End or g/G; the mouse wheel scrolls, a click selects, and a click on the selected row activates it.

### list

```kotlin
list(
    state: ListState, items: List<T>, modifier, multiSelect = false, emptyText = "No items", enabled = true,
    onActivate: ((T) -> Unit)? = null, itemContent: (item: T, info: ItemInfo) -> Line = { item, _ -> Line(item.toString()) },
)
```

`ListState` holds the cursor (`selected`), the scroll `offset` and, with `multiSelect`, the `checked`
indices (Space toggles). Enter calls `onActivate`. `itemContent` builds each visible row as a styled
`Line`; `ItemInfo` tells it the index and whether the row is selected, checked or focused. The cursor row
is drawn in the theme's selection style.

```kotlin
val branches = listOf(Branch("main", 0), Branch("feature/login", 3), Branch("fix/timeout", 1))
val state = remember { ListState() }
list(state, branches, onActivate = { /* checkout(it) */ }) { branch, info ->
    line {
        span(branch.name, if (info.isSelected) theme.strong else theme.text)
        if (branch.ahead > 0) span("  +${branch.ahead}", theme.muted)
    }
}
```

```
  main
  feature/login  +3
  fix/timeout  +1
```

### table

```kotlin
table(
    state: TableState, columns: List<Column>, rows: List<List<String>>, modifier, showHeader = true,
    emptyText = "No rows", enabled = true, onSort: ((column: Int, ascending: Boolean) -> Unit)? = null,
    onActivate: ((row: Int) -> Unit)? = null,
)
```

An overload takes `rows: List<List<Line>>` for styled cells. `Column(title, width, align, sortable)` sets a
column's width (`ColumnWidth.Fixed(n)`, `Fill(weight)` or `Auto`) and alignment. `TableState` extends
`ListState` with `sortColumn` and `ascending`.

Sorting is up to you: read `state.sortColumn` and `state.ascending` and pass the rows in that order. With
`onSort`, clicking a header sorts by it (again flips the direction), `s` sorts by the next sortable
column and `S` flips the direction. Enter or a click on the selected row calls `onActivate`.

```kotlin
val state = remember { TableState(sortColumn = 0) }
val services = listOf(listOf("api", "3/3", "12 ms"), listOf("web", "2/2", "48 ms"), listOf("worker", "1/2", "-"))
val sorted = services.sortedBy { it[state.sortColumn ?: 0] }.let { if (state.ascending) it else it.reversed() }
table(
    state,
    columns = listOf(
        Column("Service", ColumnWidth.Fill()),
        Column("Ready", ColumnWidth.Fixed(6), align = Alignment.End),
        Column("p50", ColumnWidth.Fixed(7), align = Alignment.End),
    ),
    rows = sorted,
    onSort = { _, _ -> }, // state already holds the new order; rows are re-sorted next frame
    onActivate = { row -> /* open(sorted[row]) */ },
)
```

```
  Service ▴               Ready      p50
────────────────────────────────────────
  api                       3/3    12 ms
  web                       2/2    48 ms
  worker                    1/2        -
```

### tree

```kotlin
tree(state: TreeState, roots: List<TreeItem>, modifier, emptyText = "Empty", enabled = true, onActivate: ((TreeItem) -> Unit)? = null)
```

`TreeItem(label, id = label, children)` describes an entry; `id` must be unique in the tree. `TreeState`
holds the expanded ids (`expand`, `collapse`, `toggle`, `expandAll`, `collapseAll`), `selectedId` and
`selectedPath`. Keys: Right or l expands (or steps into the first child), Left or h collapses (or steps
to the parent), Enter and Space toggle a branch, Enter on a leaf calls `onActivate`. Mouse: click the
triangle to toggle.

```kotlin
val state = remember { TreeState(expanded = setOf("src")) }
val roots = listOf(
    TreeItem("src", children = listOf(TreeItem("Main.kt", "src/Main.kt"), TreeItem("Model.kt", "src/Model.kt"))),
    TreeItem("build.gradle.kts"),
)
tree(state, roots, onActivate = { /* open(it.id) */ })
```

```
  ▾ src
  ├── Main.kt
  └── Model.kt
    build.gradle.kts
```

### tabs

```kotlin
tabs(titles: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier, content: Ui.(selected: Int) -> Unit)
tabs(state: TabsState, titles: List<String>, modifier, content: Ui.(selected: Int) -> Unit)
```

A tab bar with the selected tab's content below it. The bar is focusable: Left/Right (h/l), Home/End and
1…9 switch tabs. While focus is anywhere inside, Ctrl+PageUp/PageDown, `[`/`]` and Alt+1…9 switch too.
Mouse: click a title. Each tab's content has its own key scope; state remembered inside a tab is dropped
while the tab is hidden, so hoist what must survive a switch.

```kotlin
val tabsState = remember { TabsState() }
tabs(tabsState, listOf("Overview", "Logs", "Settings")) { selected ->
    when (selected) {
        0 -> text("All systems operational")
        1 -> text("No new log lines")
        else -> text("Nothing to configure")
    }
}
```

```
 Overview   Logs   Settings
━━━━━━━━━━──────────────────────────────
All systems operational
```

### logView

```kotlin
logView(state: LogState, modifier, wrap = true, emptyText = "No messages", scrollbar = true)
```

The rightmost column is kept for the scrollbar, so wrapping doesn't jump when it appears; pass
`scrollbar = false` to use the full width (mouse wheel and keys still scroll).

`LogState(maxLines = 1000)` keeps the newest entries; add them with `append(message)`,
`append(level, message)` or styled `Line`s. Levels (`Debug`, `Info`, `Ok`, `Warn`, `Error`) are drawn as
colored tags. The view follows new lines while it is at the bottom; scrolled up, it shows a "new lines"
marker, and End, a click on the marker or scrolling down resumes following.

```kotlin
val log = remember { LogState(maxLines = 500) }
var n by remember { mutableStateOf(0) }
every(1000) {
    n++
    log.append(if (n % 5 == 0) LogLevel.Warn else LogLevel.Info, "GET /api/orders 200 (${10 + n % 7} ms)")
}
box("Access log", Modifier.fill()) { logView(log) }
```

```
╭─ Access log ─────────────────────────────────────────────╮
│ INF GET /api/orders 200 (11 ms)                          │
│ INF GET /api/orders 200 (12 ms)                          │
│ INF GET /api/orders 200 (13 ms)                          │
│ INF GET /api/orders 200 (14 ms)                          │
│ WRN GET /api/orders 200 (15 ms)                          │
│ INF GET /api/orders 200 (16 ms)                          │
╰──────────────────────────────────────────────────────────╯
```

## Navigation

Widgets for moving around an app: where you are, which page, which section is open.

### breadcrumbs

```kotlin
breadcrumbs(items: List<String>, onSelect: (Int) -> Unit, modifier, separator = theme.glyphs.prompt, enabled = true)
```

A trail from the root to the current location. The last item is the current one (strong). The others are
accented and lead back up, and with `Theme.Mono` they are also underlined so they still differ from the current
crumb. The trail is one focus stop: Left/Right and Home/End move a cursor over the crumbs before the current one,
and Enter or Space calls `onSelect` with the cursor's index. The cursor starts on the parent and goes back there
whenever `items` changes. Mouse: click a crumb (the click goes to the crumb that was drawn under the pointer when
it was pressed). Hover underlines a crumb. When the trail is too wide, the middle collapses into an ellipsis,
keeping the first crumb and the last two (and the cursor's crumb when it fits). An ellipsis that hides the
cursor's crumb is highlighted while focused. Narrower still, fewer crumbs are kept, then `… current` without the
separator. If there is no room even for that, only the current crumb is drawn, and the keys do nothing because
the cursor cannot be shown. The separator is `›` (`>` with ASCII glyphs).

```kotlin
var path by remember { mutableStateOf(listOf("Home", "Projects", "Tessera", "src")) }
breadcrumbs(path, onSelect = { path = path.take(it + 1) })
```

```
Home › Projects › Tessera › src
Home › … › Tessera › src          (narrow)
… src                             (very narrow)
```

### pagination

```kotlin
pagination(page: Int, pageCount: Int, onPage: (Int) -> Unit, modifier, enabled = true, maxButtons = 7)
```

Page buttons between previous/next arrows. `page` is 0-based. The current page is drawn in the selection style,
and the arrows are muted at the ends. While focused, the live arrows switch to the strong accent. At most
`maxButtons` numbers and ellipses are shown, always including the first and last page. In a narrow space fewer
numbers are shown, down to the current page alone, which is then underlined while focused. With `pageCount` 0
or 1 it is not focusable. Keys: Left/Right previous/next, Home/End first/last. Mouse: click a number or an
arrow.

```kotlin
var page by remember { mutableStateOf(5) }
pagination(page, pageCount = 20, onPage = { page = it })
```

```
← 1 … 5 6 7 … 20 →
```

### collapsible

```kotlin
collapsible(title: String, expanded: Boolean, onToggle: (Boolean) -> Unit, modifier, enabled = true, content: Ui.() -> Unit)
```

An accordion section: a focusable header `▾ Title` (`▸ Title` while collapsed, `v`/`>` with ASCII glyphs).
Only while `expanded`, the content is drawn below it, indented by two cells. Keys: Enter or Space toggles, Right
expands, Left collapses. Mouse: click the header. You keep `expanded`; `onToggle` receives the new value.

```kotlin
var advanced by remember { mutableStateOf(true) }
var verbose by remember { mutableStateOf(false) }
collapsible("Advanced", advanced, onToggle = { advanced = it }) {
    checkbox(verbose, "Verbose output") { verbose = it }
}
```

```
▾ Advanced
  [ ] Verbose output
```

### link

```kotlin
link(text: String, modifier, enabled = true, onClick: () -> Unit)
```

Inline text underlined in the accent color. Focus draws it in the selection style and hover in the strong
accent. Disabled, it is muted and not underlined. Keys: Enter or Space, like a button. Mouse: click (runs on
release over the link).

```kotlin
row(gap = 1) {
    text("Build failed.")
    link("Show log") { showLog = true }
}
```

```
Build failed. Show log
```

## Display

These widgets are not focusable and keep no state: everything they show is a parameter.

| Widget | Signature (after `modifier`, which every widget takes) |
|--------|---------------------------------------------------------|
| `progressBar` | `progressBar(progress: Double?, label: String? = null, showPercent = true, intent = Intent.Accent, style = ProgressStyle.Smooth)`: `null` progress animates an indeterminate bar; `ProgressStyle.Thin` is a line |
| `gauge` | `gauge(value, max = 100.0, label = "", unit = "%", intent: Intent? = null, thresholds = GaugeThresholds.Default, labelWidth: Int? = null, valueWidth: Int? = null)`: colored green → yellow → red by `thresholds` unless `intent` is fixed; equal `labelWidth`/`valueWidth` line up several gauges |
| `sparkline` | `sparkline(values: List<Double>, min: Double? = null, max: Double? = null, intent = Intent.Accent)`: one row of bars, newest on the right |
| `barChart` | `barChart(bars: List<Pair<String, Double>>, horizontal = true, intent = Intent.Accent, max: Double? = null, showValues = true, barWidth = 3, format = …)`: labelled bars, horizontal rows or vertical columns |
| `spinner` | `spinner(label: String? = null, style = SpinnerStyle.Dots, intent = Intent.Accent)`: animates while on screen (`SpinnerStyle.Line` turns `\|/-\`) |
| `badge` | `badge(text, intent = Intent.Accent, variant = BadgeVariant.Filled)`: ` text ` on the intent color, or `[text]` with `Outline` |
| `divider` | `divider(label: String? = null, vertical = false)`: a horizontal rule with an optional label, or a vertical line in a row |
| `statusBar` | `statusBar(left, right = "", style = StatusBarStyle.Surface)` with `String`s or styled `Line`s: a reverse-video bar, or `Plain` |
| `keyHints` | `keyHints(hints: List<KeyHint>? = null)`: the hints of the focused widget and active bindings, or a fixed list |
| `stepper` | `stepper(steps: List<String>, current: Int, errorAt: Int? = null, vertical = false)`: `✓ Plan ─── ● Build ─── ○ Deploy`; done steps in the success color, `current` in the strong accent, pending muted, `errorAt` as `✗` in the danger color (`v * o x` with ASCII); narrow rows shorten the connectors, then keep only the current step's label (dropped when not even one character fits before the ellipsis); `vertical` puts one step per row and stops at the node's height |
| `kbd` | `kbd(keys: String)`: a key cap such as ` Ctrl+S ` on the theme's surface (reverse video), for help screens |

```kotlin
column(gap = 1) {
    progressBar(0.42, label = "Uploading")
    progressBar(null, label = "Waiting for runner", style = ProgressStyle.Thin)
    gauge(63.0, label = "CPU", labelWidth = 4, valueWidth = 5)
    gauge(11.2, max = 16.0, label = "Mem", unit = "G", labelWidth = 4, valueWidth = 5)
    sparkline(listOf(12.0, 18.0, 15.0, 22.0, 30.0, 27.0, 35.0), modifier = Modifier.width(20), intent = Intent.Info)
    barChart(listOf("Mon" to 12.0, "Tue" to 30.0, "Wed" to 21.5))
    row(gap = 1) {
        spinner("Fetching releases")
        badge("passed", Intent.Success)
        badge("beta", variant = BadgeVariant.Outline)
    }
    divider("Advanced")
    statusBar(Line("main.kt"), line { span("Ln 12, Col 4"); span("  UTF-8") })
    keyHints()
}
```

```
Uploading ██████████████████▉░░░░░░░░░░░░░░░░░░░░░░░░░░  42%

Waiting for runner ━━━━━━━━━━───────────────────────────────

CPU   ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━──────────────────   63%

Mem   ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━────────────── 11.2G

             ▁▃▂▄▆▆█

Mon ████████████████████▍ 12
Tue ███████████████████████████████████████████████████ 30
Wed ████████████████████████████████████▌ 21.5

⠋ Fetching releases  passed  [beta]

── Advanced ────────────────────────────────────────────────

 main.kt                                Ln 12, Col 4  UTF-8
```

With `--ascii` the same frame draws its bars with `#`, `=` and `-`, and with `--mono` color gives way to
bold (bars) and reverse video (filled badges, the status bar).

Put `keyHints()` (or a `statusBar`) in the last row of the screen: it is the cheapest way to make an app
discoverable.

```kotlin
column(gap = 1) {
    stepper(listOf("Plan", "Build", "Deploy"), current = 1)
    row(gap = 1) {
        kbd("Ctrl+S")
        text("save", theme.muted)
    }
}
```

```
✓ Plan ─── ● Build ─── ○ Deploy

 Ctrl+S  save
```

## Cards and panels

Building blocks for transcript-style screens such as chat clients, build monitors and review tools. They
only draw what they are given: you run the command, rank the matches and compute the diff. None adds a
margin; put them in a padded column to indent them. Glyphs come from the theme (rails and connectors from
its border style, `·` and `…` from its glyphs), so `--ascii` and `--mono` keep working, and each glyph can
be overridden.

### railCard

```kotlin
railCard(title, phase = CardPhase.Done, body: List<Line> = emptyList(), modifier, subject: String? = null,
    meta: List<String> = emptyList(), icon: String? = null, footer: Line? = null, status: String? = null,
    expanded = false, foldHead = 6, foldTail = 5, foldHint: ((Int) -> Line)? = null, intent = Intent.Info,
    rail: String? = null, separator: String? = null, tick: Long? = null, reducedMotion = false,
    spinner = SpinnerStyle.Dots, wrap = true, content: (Ui.() -> Unit)? = null)
```

One unit of work, such as a command and its output, against a left rail. The header (`icon title subject ·
meta…`) and the rail are in the `intent` color, or the danger color once `CardPhase.Failed`. A body longer
than `foldHead + foldTail + 1` lines folds its middle into a muted hint (`… N more lines`, or `foldHint`)
unless `expanded`; a failed card never folds. `footer` ends a finished card (muted, or in the danger color
when failed). While `CardPhase.Pending` the rail is a spinner and the last row is `status`: the spinner
follows `tick` if you pass one, otherwise it animates on its own; `reducedMotion` stops it on its first
frame. `content` is built between the body and the footer, without the rail (a `diffBlock`, say). Long body
lines wrap under the rail, or are cut when `wrap = false`. `CardFold.of(count, head, tail)` is the folding
rule as a function.

```kotlin
railCard(
    "bash", subject = "seq 20", icon = "⚙", meta = listOf("8ms", "exit 0"),
    body = (1..20).map { Line("$it") } + Line("[exit 0 in 8ms]"), footer = Line("✓ 0B 8ms"),
)
railCard("bash", CardPhase.Pending, subject = "sleep 5", icon = "⚙", status = "0.7s")
```

```
⚙ bash seq 20 · 8ms · exit 0
│ 1
│ 2
│ 3
│ 4
│ 5
│ 6
│ … 10 more lines
│ 17
│ 18
│ 19
│ 20
│ [exit 0 in 8ms]
│ ✓ 0B 8ms
⚙ bash sleep 5
⠧ 0.7s
```

### statusLine

```kotlin
statusLine(segments: List<StatusSegment>, modifier, separator: String? = null, style: Style? = null)
```

A one-row line of segments joined by a muted ` · ` (` . ` with ASCII glyphs). It never wraps: while the
segments don't fit, the one with the lowest `priority` (the latest of equals) is dropped, so the result
depends only on the width. `StatusSegment.PINNED` segments stay; if they alone overflow, the start group is
cut with an ellipsis. `StatusSegment(text, priority = 0, side = StatusSide.Start)` is plain text;
`side = StatusSide.End` segments are right-aligned. `StatusSegment.badge(label, intent, variant)` draws a
`badge`. `StatusSegment.fit(segments, width, separatorWidth)` is the fitting rule as a function.

```kotlin
statusLine(listOf(
    StatusSegment("sonnet-5", StatusSegment.PINNED),
    StatusSegment("ctx ▰▰▰▱▱ 41%", StatusSegment.PINNED),
    StatusSegment("workspace-write", 2),
    StatusSegment("cache 60%", 0),
    StatusSegment("⎇ main +12 −3", 3),
    StatusSegment.badge("default", Intent.Neutral),
))
```

```
sonnet-5 · ctx ▰▰▰▱▱ 41% · workspace-write · cache 60% · ⎇ main +12 −3 · [default]
sonnet-5 · ctx ▰▰▰▱▱ 41% · workspace-write · ⎇ main +12 −3 · [default]
sonnet-5 · ctx ▰▰▰▱▱ 41% · ⎇ main +12 −3 · [default]
```

(The same line at 90, 70 and 55 columns.)

### notice and banner

```kotlin
notice(message: String, intent = Intent.Neutral, modifier, tag: String? = null, style: Style? = null)
banner(message: String, intent = Intent.Danger, modifier, badge = "!")
```

`notice` is a message line drawn entirely in its level's style: muted for `Intent.Neutral`, the intent's
color otherwise (`Theme.noticeStyle(intent)`). `tag` goes first; lines after the first, from `\n` or from
wrapping, are indented under the message. `banner` is a single row for something that must stay visible: a
filled badge (reverse video without colors) and the bold message in the same color, cut with an ellipsis.

```kotlin
notice("hook `fmt` ran", tag = "[info]")
notice("skill `deploy` skipped: bad frontmatter", Intent.Warning, tag = "[warn]")
notice("budget exceeded", Intent.Danger, tag = theme.glyphs.cross)
notice("compacted; earlier turns summarised as —\nEarlier: the user asked for the loop.", tag = "—")
banner("sandbox off: shell commands run unconfined")
```

```
[info] hook `fmt` ran
[warn] skill `deploy` skipped: bad frontmatter
✗ budget exceeded
— compacted; earlier turns summarised as —
  Earlier: the user asked for the loop.
 !  sandbox off: shell commands run unconfined
```

### checklist

```kotlin
checklist(items: List<ChecklistItem>, modifier, title: String? = null, marks = ChecklistMarks())
```

A titled task list. `ChecklistItem(label, state)` is `CheckState.Done`, `Active` or `Pending`; the title is
in the theme's title style and the active row is strong. Long labels wrap under themselves. The default
marks `[x] [~] [ ]` are plain ASCII; `ChecklistMarks(done, active, pending)` changes them.

```kotlin
checklist(
    listOf(
        ChecklistItem("read the loop", CheckState.Done),
        ChecklistItem("write cells", CheckState.Active),
        ChecklistItem("snapshots"),
    ),
    title = "todo",
)
```

```
todo
[x] read the loop
[~] write cells
[ ] snapshots
```

### keyChoices

```kotlin
keyChoices(choices: List<KeyChoice>, modifier, style = KeyChoiceStyle.Mnemonic, gap = 2, enabled = true,
    state = remember…, onChoose: (KeyChoice) -> Unit)
```

A row of answers, each with the key that picks it: `KeyChoice("y", "yes")` is written `[y]es` with
`Mnemonic` (`[enter] run` when the label doesn't start with the key) and `1) staging` with `Numbered`. It is
focusable, so it takes focus as the first widget of a `dialog` or other modal overlay. Keys: a choice's key
picks it; Left/Right and Home/End move a highlight that Enter picks. Mouse: click a choice.

```kotlin
if (asking) dialog("approve bash git push --force?", onDismiss = { asking = false }) {
    keyChoices(listOf(KeyChoice("y", "yes"), KeyChoice("s", "session"), KeyChoice("n", "no"), KeyChoice("e", "edit"))) {
        answer(it.key)
        asking = false
    }
}
```

```
[y]es  [s]ession  [n]o  [e]dit
```

### picker

```kotlin
picker(items: List<PickerItem>, state: ListState, modifier, title: String? = null, query = "", maxVisible = 10,
    separator: String? = null, connector: String? = null, emptyText = "No matches", enabled = true,
    onChoose: ((PickerItem) -> Unit)? = null)
```

A titled `list` to pick from, at most `maxVisible` rows tall. `PickerItem(label, secondary, meta, children)`
shows the label, then the muted `secondary` text behind ` · ` and the muted `meta` right-aligned; children
sit under their parent after a `└` connector (`+` with ASCII borders), two cells deeper per level. A
non-blank `query` filters every depth with `FuzzyMatch`, flat and best first, highlighting the matched
characters; pass `""` if you rank the items yourself. Keys and mouse work as in `list`; you can also drive
`state.selected` from a text field. `PickerNode.rows(items, query)` returns the rows shown.

```kotlin
val sessions = remember { ListState() }
picker(
    listOf(
        PickerItem("auth work", "/tmp/work", "3h", listOf(PickerItem("auth: try b", "/tmp/work", "2h"))),
        PickerItem("docs", "/tmp/work", "9d"),
    ),
    sessions,
    title = "resume:",
) { resume(it) }
```

```
resume:
▸ auth work · /tmp/work               3h
  └ auth: try b · /tmp/work           2h
  docs · /tmp/work                    9d
```

### diffBlock

```kotlin
diffBlock(path, rows: List<DiffRow>, modifier, added: Int? = null, removed: Int? = null, layout = DiffLayout.Stacked,
    lineNumbers = layout == DiffLayout.SideBySide, expanded = true, onToggle: ((Boolean) -> Unit)? = null,
    icon: String? = null, minus: String? = null)
```

One file's diff, already computed: a strong header `± path  +n −m` (`* path  +n -m` with ASCII glyphs) and,
while `expanded`, the rows. `DiffLine(kind, text, oldNumber, newNumber)` spans the width: `Context`,
`Added` (`+`, success color), `Removed` (`-`, danger color), `Hunk` (info color) and `Meta` (muted) lines.
`DiffPair(old, new)` pairs lines for `DiffLayout.SideBySide`: old on the left, new on the right, a divider
between, and an empty half where one side is null; stacked, the old line comes first. Give a line
`DiffSegment(text, emphasized = true)` pieces for a word diff: changed words are drawn reversed, the rest
of the line dimmed. `lineNumbers` puts each side's number before the sign. The block never diffs and never
chooses a layout for you. With `onToggle` the header is focusable and Enter, Space or a click toggles it.
Put blocks in a `scroll` to scroll a long diff.

```kotlin
diffBlock(
    "src/loop.rs",
    listOf(
        DiffLine(DiffKind.Hunk, "@@ -10,3 +10,3 @@"),
        DiffPair(DiffLine(DiffKind.Context, "fn step() {", 10, 10), DiffLine(DiffKind.Context, "fn step() {", 10, 10)),
        DiffPair(DiffLine(DiffKind.Removed, "    count;", oldNumber = 11), DiffLine(DiffKind.Added, "    quantity;", newNumber = 11)),
        DiffPair(null, DiffLine(DiffKind.Added, "    tax;", newNumber = 12)),
    ),
    added = 2, removed = 1, layout = DiffLayout.SideBySide,
)
```

```
± src/loop.rs  +2 −1
@@ -10,3 +10,3 @@
10  fn step() {        │10  fn step() {
11 -    count;         │11 +    quantity;
                       │12 +    tax;
```

## Overlays

Overlays are built only while they are shown. Modal ones take focus and give it back when they close (see
[[input#Modal overlays|Input]]).

### dialog

```kotlin
dialog(title, onDismiss: () -> Unit, buttons: List<DialogButton> = emptyList(), modifier, width = 50, content: Ui.() -> Unit)
```

A centered modal box with a right-aligned row of buttons. `DialogButton(label, intent, onClick)` is
outlined for `Intent.Neutral` and filled otherwise; buttons don't close the dialog by themselves. Keys:
Tab, Left and Right move between buttons; Escape calls `onDismiss`. Mouse: click outside calls
`onDismiss`.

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

### confirmDialog

```kotlin
confirmDialog(
    title, message, onConfirm: () -> Unit, onDismiss: () -> Unit, confirmLabel = "OK", cancelLabel = "Cancel",
    intent = Intent.Accent, modifier, width = 50,
)
```

A yes/no dialog. Focus starts on the cancel button, so a stray Enter is harmless.

```kotlin
var confirmDelete by remember { mutableStateOf(false) }
button("Delete", intent = Intent.Danger) { confirmDelete = true }
if (confirmDelete) {
    confirmDialog(
        title = "Delete branch?",
        message = "feature/login will be removed. This cannot be undone.",
        confirmLabel = "Delete",
        intent = Intent.Danger,
        onConfirm = { confirmDelete = false /* delete() */ },
        onDismiss = { confirmDelete = false },
    )
}
```

```
     ╭─ Delete branch? ───────────────────────────────╮
     │ feature/login will be removed. This cannot be  │
     │ undone.                                        │
     │                                                │
     │                         [ Cancel ]    Delete   │
     ╰────────────────────────────────────────────────╯
```

### toasts

```kotlin
toasts(state: ToastState, corner = ScreenCorner.BottomRight, width = 40, margin = 1)
```

Notifications stacked in a screen corner. `ToastState(maxVisible = 4)` queues them:
`show(message, intent = Intent.Info, durationMillis = 4000)` returns an id for `dismiss(id)`; a duration
of 0 keeps the toast until dismissed. The timeout starts when the toast first appears. Toasts never take
focus; a click dismisses one. Call `toasts(…)` once, anywhere in the tree.

```kotlin
val toastState = remember { ToastState() }
button("Save") { toastState.show("Settings saved", Intent.Success) }
toasts(toastState)
```

```
                             ╭──────────────────╮
                             │ ✓ Settings saved │
                             ╰──────────────────╯
```

### menu

```kotlin
menu(state: MenuState, items: List<MenuItem>, modifier, anchorKey: String? = null)
```

A popup list shown while `state.isOpen` (`open()`, `close()`, `toggle()`). It opens below the node built
just before it, or the node with `anchorKey`, and flips above when there is no room.
`MenuItem(label, shortcut, enabled, separator, onSelect)` describes an entry; the shortcut is only
displayed, so bind it yourself with `onKey`. `MenuItem.separator()` draws a line. Keys: Up/Down,
Home/End, PageUp/PageDown, Enter or Space chooses, a letter moves to the next item starting with it (and chooses it
when it is the only one), Esc closes. Mouse: hover highlights, click chooses, click outside closes, the wheel moves the highlight.

```kotlin
val fileMenu = remember { MenuState() }
button("File") { fileMenu.toggle() }
menu(
    fileMenu,
    listOf(
        MenuItem("New", "Ctrl+N") { /* newFile() */ },
        MenuItem("Open…", "Ctrl+O") { /* openFile() */ },
        MenuItem.separator(),
        MenuItem("Quit", "Q") { quit() },
    ),
)
```

```
[ File ]
╭────────────────╮
│ New     Ctrl+N │
│ Open…   Ctrl+O │
├────────────────┤
│ Quit         Q │
╰────────────────╯
```

### menuBar

```kotlin
menuBar(menus: List<Pair<String, List<MenuItem>>>, modifier, state = remember { MenuBarState() })
```

A row of menu titles, each opening a drop-down `menu`. F10 opens the selected menu and Alt plus a title's
first letter opens that menu, while focus is anywhere in the container that builds the bar, so build it at
the top level. With the bar focused, Left/Right select a title and Enter or Down opens it; in an open menu,
Left/Right move to the neighbouring menu. Mouse: click a title. Use `Modifier.focusable(false)` to keep the
bar out of the Tab order (F10 and Alt still work).

```kotlin
var showAbout by remember { mutableStateOf(false) }
menuBar(
    listOf(
        "File" to listOf(MenuItem("Open…", "Ctrl+O") { /* openFile() */ }, MenuItem("Quit") { quit() }),
        "Help" to listOf(MenuItem("About") { showAbout = true }),
    ),
)
if (showAbout) text("Tessera 1.0")
```

```
 File  Help
╭────────────────╮
│ Open…   Ctrl+O │
│ Quit           │
╰────────────────╯
```

### commandPalette

```kotlin
commandPalette(
    commands: List<Command>, onDismiss: () -> Unit, onRun: (Command) -> Unit, modifier,
    placeholder = "Type a command...", title: String? = null, width = 60, maxVisible = 10,
    state = remember { CommandPaletteState() },
): CommandPaletteNode
```

A modal search box near the top of the screen. It has a query line and the `commands` that match it, filtered
as you type with `FuzzyMatch` (the same matcher as `autocomplete`). Matched characters are highlighted, each
command's keys are shown right-aligned in muted, and a `matching/total` count sits in the bottom border.
`Command(label, keys, group, enabled)` describes an entry. `keys` (for example `^S`) is only displayed, so
bind the shortcut yourself with `onKey`. `group` is shown before the label (`File: Save`) and can be searched
too, though label matches rank first. The label always comes first: on a narrow palette the group is hidden
before the label is cut, and a cut label ends with an ellipsis. Disabled commands are drawn muted and are
skipped. When nothing matches, the list shows "No matches". The box is `width` cells wide, or as wide as
`modifier` says when it sets a width (as with `dialog`). It is centred horizontally, a sixth of the way down
the screen. Build the palette only while it should be shown: it takes focus and gives it back when it closes,
and every opening starts with an empty query unless you pass your own `CommandPaletteState`. Running a command
calls `onDismiss` first, then `onRun`. The returned `CommandPaletteNode` exposes `matches` and `state`.
`FuzzyMatch.match(query, text)` (score and matched positions) and `FuzzyMatch.filter(query, items) { text }`
are public for your own lists. Every prefix match scores above every contiguous match, and every contiguous
match scores above every scattered one.

Keys: typing edits the query (the `textField` editing keys), Up/Down/PageUp/PageDown move the highlight, Enter
runs, Esc calls `onDismiss`. Mouse: hover highlights, a click runs, the wheel moves the highlight, a click
outside calls `onDismiss`.

```kotlin
var palette by remember { mutableStateOf(false) }
onKey("ctrl+p", "commands") { palette = true }
if (palette) {
    commandPalette(
        commands = listOf(
            Command("Open File", "^O", "File"),
            Command("Save", "^S", "File"),
            Command("Toggle Terminal", "^`", "View"),
            Command("Quit", "^Q"),
        ),
        onDismiss = { palette = false },
        onRun = { /* run(it) */ },
        title = "Commands",
    )
}
```

```
        ╭─ Commands ───────────────────────────────╮
        │ › sa                                     │
        ├──────────────────────────────────────────┤
        │ File: Save                            ^S │
        │ File: Save As                            │
        ╰──────────────────────────────────── 2/5 ─╯
```

## Text

`text(…)` is part of `Ui` itself; see [[layout#Text|Layout]] and
[[theming#Styled text|Theming]]. For anything not in this catalog, write your own node:
[[custom-widgets|Custom widgets]].
