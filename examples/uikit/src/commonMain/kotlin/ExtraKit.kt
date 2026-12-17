import tessera.ui.Modifier
import tessera.widgets.Command
import tessera.widgets.Date
import tessera.widgets.TextFieldState
import tessera.widgets.autocomplete
import tessera.widgets.breadcrumbs
import tessera.widgets.collapsible
import tessera.widgets.commandPalette
import tessera.widgets.datePicker
import tessera.widgets.kbd
import tessera.widgets.link
import tessera.widgets.multiSelect
import tessera.widgets.numberField
import tessera.widgets.pagination
import tessera.widgets.segmented
import tessera.widgets.stepper
import tessera.widgets.tagInput

private val CITIES = listOf("Amsterdam", "Berlin", "Bern", "Lisbon", "Madrid", "Uberlingen")
private val REGIONS = listOf("eu-west-1", "eu-central-1", "us-east-1", "ap-south-1")
/** The commands of the Command palette cells and of the keyboard flow. */
val COMMANDS = listOf(
    Command("Save", "^S", "File"), Command("Save as…", null, "File"), Command("Open recent", "^R", "File"),
    Command("Toggle sidebar", "^B", "View"), Command("Search in files", "⇧^F", "Edit"), Command("Settings", "^,"),
)

/** States of the controls added in the second round. */
fun extraKit(): List<KitCell> = kit {
    category("Inputs") {
        component("Autocomplete", "autocomplete(city, cities, label = \"City\", onSelect = { … })", "A text field with fuzzy-matched suggestions; Tab or Enter accepts, the rest of a prefix match shows dimmed.") {
            for (compact in listOf(false, true)) {
                val style = if (compact) "Compact" else "Boxed"
                for (s in listOf("Placeholder", "Focused", "Open", "Completion", "Disabled")) {
                    state(
                        "Style=$style, State=$s", 34, 10, focused = s != "Placeholder" && s != "Disabled",
                        act = { if (s == "Open") type("ber"); if (s == "Completion") type("Lis") },
                    ) {
                        val st = remember { TextFieldState() }
                        autocomplete(st, CITIES, "Start typing a city", Modifier.width(32), label = "City", compact = compact, enabled = s != "Disabled")
                    }
                }
            }
        }
        component("Number field", "numberField(replicas, { replicas = it }, 1.0..10.0, label = \"Replicas\")", "A spin box: arrows or +/- step, typing edits, the value is clamped to the range.") {
            for (compact in listOf(false, true)) {
                val style = if (compact) "Compact" else "Boxed"
                for (s in listOf("Default", "Focused", "Editing", "Error", "Disabled")) {
                    state(
                        "Style=$style, State=$s", 24, 4, focused = s != "Default" && s != "Disabled",
                        act = { if (s == "Editing") type("12"); if (s == "Error") type("1..") },
                    ) {
                        numberField(3.0, {}, 1.0..64.0, modifier = Modifier.width(22), label = "Replicas", compact = compact, enabled = s != "Disabled")
                    }
                }
            }
        }
        component("Multi-select", "multiSelect(regions, selected, { selected = it }, label = \"Regions\")", "Several choices in a dropdown; Space toggles a row, a selects all or none.") {
            for (compact in listOf(false, true)) {
                val style = if (compact) "Compact" else "Boxed"
                for (s in listOf("Placeholder", "Default", "Focused", "Open", "Disabled")) {
                    state("Style=$style, State=$s", 32, 11, focused = s == "Focused" || s == "Open", act = { if (s == "Open") press("enter") }) {
                        multiSelect(
                            REGIONS, if (s == "Placeholder") emptySet() else setOf(0, 2), {}, Modifier.width(30),
                            placeholder = "Choose regions", label = "Regions", compact = compact, enabled = s != "Disabled",
                        )
                    }
                }
            }
        }
        component("Segmented", "segmented(listOf(\"Day\", \"Week\", \"Month\"), range) { range = it }", "A toggle-button group for a few exclusive options.") {
            for (s in listOf("Default", "Focused", "Hover", "Disabled")) {
                state("State=$s", 30, 1, focused = s == "Focused", act = { if (s == "Hover") hover("Month") }) {
                    segmented(listOf("Day", "Week", "Month"), 1, {}, enabled = s != "Disabled")
                }
            }
        }
        component("Tag input", "tagInput(tags, { tags = it }, label = \"Topics\")", "Chips plus an entry: Enter or a comma adds a tag, Backspace removes the last one, x removes a chip.") {
            for (s in listOf("Placeholder", "Default", "Focused", "Chip selected", "Disabled")) {
                state("State=$s", 40, 5, focused = s == "Focused" || s == "Chip selected", act = { if (s == "Focused") type("comp"); if (s == "Chip selected") press("backspace") }) {
                    tagInput(
                        if (s == "Placeholder") emptyList() else listOf("kotlin", "native", "tui"), {}, Modifier.width(38),
                        placeholder = "Add a topic", label = "Topics", enabled = s != "Disabled",
                    )
                }
            }
        }
        component("Date picker", "datePicker(date, { date = it }, today = Date(2026, 11, 9))", "A month calendar; arrows move by day and week, PgUp/PgDn by month.") {
            for (s in listOf("Default", "Focused", "Disabled")) {
                state("State=$s", 24, 9, focused = s == "Focused") {
                    datePicker(Date(2026, 11, 18), {}, enabled = s != "Disabled", today = Date(2026, 11, 9))
                }
            }
        }
    }

    category("Navigation") {
        component("Breadcrumbs", "breadcrumbs(listOf(\"projects\", \"orbit\", \"src\"), onSelect = { … })", "A clickable path; the middle collapses into … when the row is too narrow.") {
            for (s in listOf("Default", "Focused", "Collapsed")) {
                state("State=$s", if (s == "Collapsed") 30 else 50, 1, focused = s == "Focused") {
                    breadcrumbs(listOf("~", "projects", "orbit", "src", "main", "Routes.kt"), {})
                }
            }
        }
        component("Pagination", "pagination(page, pageCount = 20, onPage = { page = it })", "Page buttons with ellipses; arrows step, Home and End jump.") {
            for ((pages, count, page) in listOf(Triple("Many", 20, 5), Triple("Few", 3, 0))) for (s in listOf("Default", "Focused", "Disabled")) {
                state("Pages=$pages, State=$s", 44, 1, focused = s == "Focused") {
                    pagination(page, count, {}, enabled = s != "Disabled")
                }
            }
        }
        component("Collapsible", "collapsible(\"Advanced\", open, { open = it }) { … }", "An accordion section: Enter, Space or a click toggles, Right and Left expand and collapse.") {
            for (open in listOf(false, true)) for (s in listOf("Default", "Focused", "Disabled")) {
                state("Expanded=${if (open) "Yes" else "No"}, State=$s", 34, 4, focused = s == "Focused") {
                    collapsible("Advanced options", open, {}, enabled = s != "Disabled") {
                        text("Retries: 3", theme.muted)
                        text("Timeout: 30s", theme.muted)
                    }
                }
            }
        }
        component("Link", "link(\"Open the docs\") { … }", "Underlined accent text that acts like a button.") {
            for (s in listOf("Default", "Focused", "Hover", "Disabled")) {
                state("State=$s", 20, 1, focused = s == "Focused", act = { if (s == "Hover") hover("docs") }) {
                    link("Open the docs", enabled = s != "Disabled") {}
                }
            }
        }
    }

    category("Display") {
        component("Stepper", "stepper(listOf(\"Plan\", \"Build\", \"Deploy\"), current = 1)", "Progress through a wizard or pipeline; done, current, pending and failed steps.") {
            for (vertical in listOf(false, true)) for ((st, cur, err) in listOf(Triple("In progress", 1, null), Triple("Failed", 2, 2), Triple("Done", 4, null))) {
                state("Layout=${if (vertical) "Vertical" else "Horizontal"}, Status=$st", 48, if (vertical) 8 else 1) {
                    stepper(listOf("Plan", "Build", "Test", "Deploy"), cur, errorAt = err, vertical = vertical)
                }
            }
        }
        component("Kbd", "kbd(\"Ctrl+S\")", "A key cap for help screens and hints.") {
            for (k in listOf("Ctrl+S", "Enter", "Esc", "⇧Tab")) state("Keys=$k", 12, 1) { kbd(k) }
        }
    }

    category("Overlays") {
        component("Command palette", "commandPalette(commands, onDismiss = { … }, onRun = { run(it) })", "A modal fuzzy finder over commands, with their shortcuts.") {
            for (s in listOf("All", "Filtered", "No matches")) {
                state("State=$s", 62, 14, focused = true, act = { if (s == "Filtered") type("sav"); if (s == "No matches") type("zzz") }) {
                    commandPalette(COMMANDS, onDismiss = {}, onRun = {}, title = "Commands", width = 56, maxVisible = 6)
                }
            }
        }
    }
}
