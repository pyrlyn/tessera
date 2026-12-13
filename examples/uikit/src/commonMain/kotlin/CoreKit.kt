import tessera.core.BorderStyle
import tessera.core.Line
import tessera.ui.Intent
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.widgets.BadgeVariant
import tessera.widgets.ButtonVariant
import tessera.widgets.Column
import tessera.widgets.ColumnWidth
import tessera.widgets.DialogButton
import tessera.widgets.ListState
import tessera.widgets.LogLevel
import tessera.widgets.LogState
import tessera.widgets.MenuBarState
import tessera.widgets.MenuItem
import tessera.widgets.MenuState
import tessera.widgets.ProgressStyle
import tessera.widgets.SpinnerStyle
import tessera.widgets.StatusBarStyle
import tessera.widgets.TableState
import tessera.widgets.TabsState
import tessera.widgets.TextAreaState
import tessera.widgets.TextFieldState
import tessera.widgets.ToastState
import tessera.widgets.TreeItem
import tessera.widgets.TreeState
import tessera.widgets.badge
import tessera.widgets.barChart
import tessera.widgets.button
import tessera.widgets.checkbox
import tessera.widgets.confirmDialog
import tessera.widgets.dialog
import tessera.widgets.divider
import tessera.widgets.gauge
import tessera.widgets.keyHints
import tessera.widgets.list
import tessera.widgets.logView
import tessera.widgets.menu
import tessera.widgets.menuBar
import tessera.widgets.progressBar
import tessera.widgets.radioGroup
import tessera.widgets.select
import tessera.widgets.slider
import tessera.widgets.sparkline
import tessera.widgets.spinner
import tessera.widgets.statusBar
import tessera.widgets.switch
import tessera.widgets.table
import tessera.widgets.tabs
import tessera.widgets.textArea
import tessera.widgets.textField
import tessera.widgets.toasts
import tessera.widgets.tree

private val STATES = listOf("Default", "Focused", "Hover", "Disabled")
private val FRUITS = listOf("Kotlin", "Rust", "Go", "Swift", "Zig")
private val SPARK = listOf(3.0, 5.0, 4.0, 8.0, 6.0, 9.0, 7.0, 12.0, 10.0, 13.0, 9.0, 15.0, 14.0, 17.0, 16.0, 19.0)

/** The services table of the Table cells and of the keyboard flow ([keyboardFlow]). */
val SERVICE_COLUMNS = listOf(Column("Service", ColumnWidth.Fill()), Column("Region"), Column("CPU", align = tessera.ui.Alignment.End))
val SERVICE_ROWS = listOf(
    listOf("api-gateway", "eu-west-1", "42%"),
    listOf("billing", "us-east-1", "17%"),
    listOf("search", "eu-west-1", "8%"),
    listOf("worker", "ap-south-1", "3%"),
)
const val SERVICE_TABLE_WIDTH = 42

/** The file menu of the Menu cell and of the keyboard flow. */
val FILE_MENU = listOf(
    MenuItem("New file", "^N"), MenuItem("Open…", "^O"), MenuItem("Save", "^S"),
    MenuItem.separator(), MenuItem("Export", enabled = false), MenuItem("Quit", "^Q"),
)

/** Every built-in control in each of its states. */
fun coreKit(): List<KitCell> = kit {
    category("Foundations") {
        component("Box", "box(\"Title\") { … }", "Bordered container with a title, a right title and a footer; the border turns accent while focus is inside.") {
            for (b in listOf("Rounded" to BorderStyle.Rounded, "Single" to BorderStyle.Single, "Double" to BorderStyle.Double, "Heavy" to BorderStyle.Heavy, "Ascii" to BorderStyle.Ascii)) {
                for (focus in listOf(false, true)) {
                    state("Border=${b.first}, State=${if (focus) "Focused" else "Default"}", 28, 6, focused = focus) {
                        box("Settings", Modifier.width(26), titleRight = "1/3", border = b.second) {
                            checkbox(true, "Remember me") {}
                        }
                    }
                }
            }
        }
        component("Divider", "divider(\"Section\")", "A horizontal or vertical rule, optionally with a label.") {
            state("Label=None", 30, 1) { divider() }
            state("Label=Text", 30, 1) { divider("Advanced") }
        }
    }

    category("Inputs") {
        component("Button", "button(\"Deploy\", variant = ButtonVariant.Filled) { … }", "Four variants; focus shows as edge marks, accent brackets, a fill or a border, hover underlines or bolds the label, disabled is muted.") {
            for (v in ButtonVariant.entries) for (s in STATES) {
                state("Style=${v.name}, State=$s", 20, 4, focused = s == "Focused", act = { if (s == "Hover") hover("Deploy") }) {
                    button("Deploy", variant = v, intent = Intent.Accent, enabled = s != "Disabled") {}
                }
            }
        }
        component("Button intent", "button(\"Delete\", intent = Intent.Danger) { … }", "Every variant can carry an intent: neutral, accent, info, success, warning or danger.") {
            for (v in listOf(ButtonVariant.Filled, ButtonVariant.Outlined)) for (i in Intent.entries) {
                state("Style=${v.name}, Tone=${i.name}", 20, 4) { button(i.name, variant = v, intent = i) {} }
            }
        }
        component("Checkbox", "checkbox(checked, \"Remember me\") { checked = it }", "Space or a click toggles. Focus highlights the label.") {
            for (c in listOf(false, true)) for (s in STATES) {
                state("Checked=${if (c) "On" else "Off"}, State=$s", 24, 1, focused = s == "Focused", act = { if (s == "Hover") hover("Remember") }) {
                    checkbox(c, "Remember me", enabled = s != "Disabled") {}
                }
            }
        }
        component("Switch", "switch(on, \"Dark mode\") { on = it }", "An on/off toggle for settings that apply immediately.") {
            for (c in listOf(false, true)) for (s in STATES) {
                state("On=${if (c) "On" else "Off"}, State=$s", 24, 1, focused = s == "Focused", act = { if (s == "Hover") hover("Dark") }) {
                    switch(c, "Dark mode", enabled = s != "Disabled") {}
                }
            }
        }
        component("Radio group", "radioGroup(listOf(\"Day\", \"Week\"), selected) { selected = it }", "One choice out of a few; arrows move, vertical or horizontal.") {
            for (h in listOf(false, true)) for (s in listOf("Default", "Focused", "Disabled")) {
                state("Layout=${if (h) "Horizontal" else "Vertical"}, State=$s", 40, 3, focused = s == "Focused") {
                    radioGroup(listOf("Daily", "Weekly", "Monthly"), 1, horizontal = h, enabled = s != "Disabled") {}
                }
            }
        }
        component("Text field", "textField(state, placeholder = \"you@example.com\", label = \"Email\")", "Single-line input with cursor, selection, undo, password masking and validation.") {
            for (compact in listOf(false, true)) {
                val style = if (compact) "Compact" else "Boxed"
                for (s in listOf("Placeholder", "Filled", "Focused", "Error", "Password", "Disabled")) {
                    state("Style=$style, State=$s", 34, 4, focused = s == "Focused" || s == "Error", act = { if (s == "Error") { type("x"); press("backspace") } }) {
                        val st = remember {
                            TextFieldState(
                                when (s) {
                                    "Placeholder" -> ""
                                    "Error" -> "ada@"
                                    "Password" -> "hunter2"
                                    else -> "ada@lovelace.dev"
                                },
                            )
                        }
                        textField(
                            st, placeholder = "you@example.com", label = "Email", compact = compact,
                            modifier = Modifier.width(32), password = s == "Password", enabled = s != "Disabled",
                            validate = if (s == "Error") { t -> if ('.' in t.substringAfter('@')) null else "Enter a valid email" } else null,
                        )
                    }
                }
            }
        }
        component("Text area", "textArea(state, label = \"Message\")", "Multi-line editor that grows between minLines and maxLines, then scrolls.") {
            for (s in listOf("Placeholder", "Focused")) {
                state("State=$s", 36, 7, focused = s == "Focused") {
                    val st = remember { TextAreaState(if (s == "Focused") "Ship the release notes\nand tag v1.4.0" else "") }
                    textArea(st, label = "Message", placeholder = "Write a message…", modifier = Modifier.width(34), minLines = 3, maxLines = 3)
                }
            }
        }
        component("Select", "select(options, selected, onSelect = { selected = it }, label = \"Region\")", "Dropdown choice. Enter or a click opens the list; type to jump.") {
            for (compact in listOf(false, true)) {
                val style = if (compact) "Compact" else "Boxed"
                for (s in listOf("Default", "Focused", "Open", "Disabled")) {
                    state("Style=$style, State=$s", 30, 11, focused = s != "Default" && s != "Disabled", act = { if (s == "Open") press("enter") }) {
                        select(
                            listOf("eu-west-1", "eu-central-1", "us-east-1", "ap-south-1"), 1, {}, label = "Region",
                            compact = compact, modifier = Modifier.width(26), enabled = s != "Disabled",
                        )
                    }
                }
            }
        }
        component("Slider", "slider(volume, 0.0..100.0, step = 5.0, onChange = { volume = it })", "Numeric value in a range; arrows step, drag with the mouse.") {
            for (s in listOf("Default", "Focused", "Disabled")) {
                state("State=$s", 36, 1, focused = s == "Focused") {
                    slider(65.0, 0.0..100.0, step = 5.0, onChange = {}, label = "Volume", modifier = Modifier.width(34), enabled = s != "Disabled")
                }
            }
        }
    }

    category("Collections") {
        component("List", "list(state, items)", "Scrollable list with a cursor, optional multi-select and custom rows.", exact = true) {
            for (s in listOf("Default", "Focused", "Multi-select")) {
                state("State=$s", 22, 5, focused = s != "Default") {
                    val st = remember { ListState(1) }
                    list(st, FRUITS, modifier = Modifier.size(22, 5), multiSelect = s == "Multi-select")
                }
            }
        }
        component("Table", "table(state, columns, rows, onSort = { col, asc -> … })", "Columns with fixed, fill or auto widths, sortable headers and a row cursor.", exact = true) {
            for (s in listOf("Default", "Focused")) {
                state("State=$s", 42, 6, focused = s == "Focused") {
                    val st = remember { TableState(sortColumn = 2) }
                    table(
                        st,
                        SERVICE_COLUMNS,
                        SERVICE_ROWS,
                        modifier = Modifier.size(SERVICE_TABLE_WIDTH, 6), onSort = { _, _ -> },
                    )
                }
            }
        }
        component("Tree", "tree(state, roots)", "Expandable hierarchy with guide lines.", exact = true) {
            for (s in listOf("Default", "Focused")) {
                state("State=$s", 24, 6, focused = s == "Focused") {
                    val st = remember { TreeState(expanded = setOf("src", "main"), selectedId = "App.kt") }
                    tree(
                        st,
                        listOf(
                            TreeItem("src", children = listOf(TreeItem("main", children = listOf(TreeItem("App.kt"), TreeItem("Routes.kt"))), TreeItem("test"))),
                            TreeItem("build.gradle.kts"),
                        ),
                        modifier = Modifier.size(24, 6),
                    )
                }
            }
        }
        component("Tabs", "tabs(state, listOf(\"Overview\", \"Logs\")) { i -> … }", "Tab bar with the selected tab underlined; arrows or a click switch.", exact = true) {
            for (s in listOf("Default", "Focused")) {
                state("State=$s", 38, 3, focused = s == "Focused") {
                    val st = remember { TabsState(0) }
                    tabs(st, listOf("Overview", "Logs", "Settings"), Modifier.width(38)) { text("Tab content", theme.muted) }
                }
            }
        }
        component("Log view", "logView(state)", "Streaming log with level labels, follow mode and wrapping.", exact = true) {
            state("State=Default", 50, 5) {
                val st = remember {
                    LogState().apply {
                        append(LogLevel.Info, "server listening on :8080")
                        append(LogLevel.Debug, "GET /healthz 200 1ms")
                        append(LogLevel.Warn, "slow query: 812ms")
                        append(LogLevel.Error, "upstream timed out")
                        append(LogLevel.Info, "retrying in 2s")
                    }
                }
                logView(st, Modifier.size(50, 5))
            }
        }
    }

    category("Display") {
        component("Progress bar", "progressBar(0.62, label = \"Upload\")", "Determinate progress with sub-cell precision, or an indeterminate sweep.") {
            for (st in ProgressStyle.entries) for (i in listOf(Intent.Accent, Intent.Success, Intent.Warning, Intent.Danger)) {
                state("Style=${st.name}, Tone=${i.name}", 40, 1) {
                    progressBar(0.62, Modifier.width(38), label = "Upload", intent = i, style = st)
                }
            }
        }
        component("Spinner", "spinner(\"Building\")", "Activity indicator with a label.") {
            for (st in SpinnerStyle.entries) state("Style=${st.name}", 20, 1) { spinner("Building…", style = st) }
        }
        component("Badge", "badge(\"live\", Intent.Success)", "Short status label, filled or outlined.") {
            for (v in BadgeVariant.entries) for (i in Intent.entries) {
                state("Style=${v.name}, Tone=${i.name}", 14, 1) { badge(i.name.lowercase(), i, v) }
            }
        }
        component("Gauge", "gauge(cpu, label = \"CPU\")", "Labelled meter that turns warning and danger above thresholds.") {
            for ((n, v) in listOf("Low" to 34.0, "Medium" to 68.0, "High" to 93.0)) {
                state("Level=$n", 36, 1) { gauge(v, label = "CPU", modifier = Modifier.width(34)) }
            }
        }
        component("Sparkline", "sparkline(samples)", "A trend in one row of block characters.") {
            for (i in listOf(Intent.Accent, Intent.Success, Intent.Info)) state("Tone=${i.name}", 16, 1) { sparkline(SPARK, Modifier.width(16), intent = i) }
        }
        component("Bar chart", "barChart(listOf(\"Mon\" to 12.0, …))", "Horizontal or vertical bars with values.") {
            val bars = listOf("Mon" to 12.0, "Tue" to 30.0, "Wed" to 18.0, "Thu" to 24.0, "Fri" to 9.0)
            state("Orientation=Horizontal", 34, 5) { barChart(bars, horizontal = true, modifier = Modifier.width(32)) }
            state("Orientation=Vertical", 34, 9) { barChart(bars, horizontal = false, modifier = Modifier.size(32, 8)) }
        }
        component("Key hints", "keyHints()", "The keys that work right now, collected from the focused widget and bindings.") {
            state("State=Default", 60, 1) {
                keyHints(hints = listOf(KeyHint("↑↓", "move"), KeyHint("Enter", "open"), KeyHint("/", "filter"), KeyHint("^Q", "quit")))
            }
        }
        component("Status bar", "statusBar(\"main ↑2\", \"utf-8 · 120×36\")", "A full-width bar for mode, branch and terminal info.") {
            for (st in StatusBarStyle.entries) state("Style=${st.name}", 50, 1) {
                statusBar(Line(" NORMAL  main ↑2"), Line("utf-8 · 120×36 "), Modifier.width(50), st)
            }
        }
    }

    category("Overlays") {
        component("Dialog", "dialog(\"Rename\", onDismiss = { … }, buttons = listOf(…)) { … }", "Modal window with buttons; Esc or a click outside dismisses it.") {
            state("Type=Content", 46, 10, focused = true) {
                dialog("Rename branch", onDismiss = {}, buttons = listOf(DialogButton("Cancel") {}, DialogButton("Rename", Intent.Accent) {}), width = 44) {
                    text("feat/billing-v2 → feat/invoices", theme.muted)
                }
            }
            state("Type=Confirm", 46, 10, focused = true) {
                confirmDialog("Delete 3 files?", "This cannot be undone.", onConfirm = {}, onDismiss = {}, confirmLabel = "Delete", intent = Intent.Danger, width = 44)
            }
        }
        component("Menu", "menu(state, items)", "Drop-down menu with shortcuts, separators and disabled items.") {
            state("State=Open", 30, 9, focused = true) {
                val st = remember { MenuState().apply { open() } }
                menu(st, FILE_MENU)
            }
        }
        component("Menu bar", "menuBar(listOf(\"File\" to fileItems, …))", "Top-level menus opened with a click, Enter or Alt+letter.") {
            for (open in listOf(false, true)) {
                state("State=${if (open) "Open" else "Closed"}", 40, if (open) 6 else 1, focused = open, act = { if (open) press("enter") }) {
                    menuBar(
                        listOf(
                            "File" to listOf(MenuItem("New", "^N"), MenuItem("Open…", "^O"), MenuItem("Quit", "^Q")),
                            "Edit" to listOf(MenuItem("Undo", "^Z")),
                            "View" to listOf(MenuItem("Zoom in", "+")),
                            "Help" to listOf(MenuItem("About")),
                        ),
                        Modifier.width(38),
                    )
                }
            }
        }
        component("Toast", "toasts.show(\"Saved\", Intent.Success)", "Short notifications that stack in a corner and expire.") {
            for (i in listOf(Intent.Info, Intent.Success, Intent.Warning, Intent.Danger)) {
                state("Tone=${i.name}", 40, 4) {
                    val st = remember { ToastState().apply { show(when (i) { Intent.Success -> "Deployed to staging"; Intent.Warning -> "Disk 91% full"; Intent.Danger -> "Build failed"; else -> "3 new commits" }, i) } }
                    toasts(st)
                }
            }
        }
    }
}
