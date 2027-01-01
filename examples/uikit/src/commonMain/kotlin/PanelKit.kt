import tessera.core.Line
import tessera.ui.Intent
import tessera.widgets.CardPhase
import tessera.widgets.CheckState
import tessera.widgets.ChecklistItem
import tessera.widgets.DiffKind
import tessera.widgets.DiffLayout
import tessera.widgets.DiffLine
import tessera.widgets.DiffPair
import tessera.widgets.DiffSegment
import tessera.widgets.KeyChoice
import tessera.widgets.KeyChoiceStyle
import tessera.widgets.ListState
import tessera.widgets.PickerItem
import tessera.widgets.StatusSegment
import tessera.widgets.banner
import tessera.widgets.checklist
import tessera.widgets.diffBlock
import tessera.widgets.keyChoices
import tessera.widgets.notice
import tessera.widgets.picker
import tessera.widgets.railCard
import tessera.widgets.statusLine

private val OUTPUT = (1..14).map { Line("line $it") }
private val SESSIONS = listOf(
    PickerItem("auth work", "/tmp/work", "3h", listOf(PickerItem("auth: try b", "/tmp/work", "2h"))),
    PickerItem("docs", "/tmp/work", "9d"),
)
private val STATUS = listOf(
    StatusSegment("sonnet-5", StatusSegment.PINNED),
    StatusSegment("ctx ▰▰▰▱▱ 41%", StatusSegment.PINNED),
    StatusSegment("workspace-write", 2),
    StatusSegment("cache 60%", 0),
    StatusSegment("⎇ main +12 −3", 3),
    StatusSegment.badge("default", Intent.Neutral),
)

private fun diffRows(sideBySide: Boolean) = if (sideBySide) {
    listOf(
        DiffLine(DiffKind.Hunk, "@@ -10,3 +10,3 @@"),
        DiffPair(DiffLine(DiffKind.Context, "fn step() {", 10, 10), DiffLine(DiffKind.Context, "fn step() {", 10, 10)),
        DiffPair(DiffLine(DiffKind.Removed, "    count;", oldNumber = 11), DiffLine(DiffKind.Added, "    quantity;", newNumber = 11)),
        DiffPair(null, DiffLine(DiffKind.Added, "    tax;", newNumber = 12)),
    )
} else {
    listOf(
        DiffLine(DiffKind.Hunk, "@@ -10,3 +10,3 @@"),
        DiffLine(DiffKind.Context, "fn step() {"),
        DiffLine(DiffKind.Removed, listOf(DiffSegment("    let total = price * "), DiffSegment("count;", emphasized = true))),
        DiffLine(DiffKind.Added, listOf(DiffSegment("    let total = price * "), DiffSegment("quantity;", emphasized = true))),
        DiffLine(DiffKind.Added, "    tax;"),
    )
}

/**
 * States of the cards and panels for transcript-style screens. The Pyrlyn TUI Kit in Figma has no component sets
 * for them yet, so they are not part of [allCells] and are not exported; the browser shows them.
 */
fun panelKit(): List<KitCell> = kit {
    category("Panels") {
        component("Rail card", "railCard(\"bash\", phase, output, subject = \"make\", footer = Line(\"✓ 2 KB\"))", "One unit of work against a rail; long output folds, a running card spins.") {
            for (s in listOf("Pending", "Reduced motion", "Done folded", "Failed")) {
                state("State=$s", 40, 16) {
                    val phase = when (s) {
                        "Failed" -> CardPhase.Failed
                        "Done folded" -> CardPhase.Done
                        else -> CardPhase.Pending
                    }
                    railCard(
                        "bash", phase, if (phase == CardPhase.Pending) OUTPUT.take(2) else OUTPUT, subject = "make all", icon = "⚙",
                        meta = if (phase == CardPhase.Pending) emptyList() else listOf("8ms", "exit ${if (phase == CardPhase.Failed) 1 else 0}"),
                        footer = Line(if (phase == CardPhase.Failed) "✗ 2 KB 8ms" else "✓ 2 KB 8ms"),
                        status = if (s == "Reduced motion") "running" else "0.7s", tick = 7, reducedMotion = s == "Reduced motion",
                    )
                }
            }
        }
        component("Status line", "statusLine(segments)", "One row of segments; the lowest priority goes first when it is narrow.") {
            for (w in listOf(90, 70, 55)) state("Width=$w", w, 1) { statusLine(STATUS) }
        }
        component("Notice", "notice(\"skill skipped\", Intent.Warning, tag = \"[warn]\")", "A message line in its level's style, with a hanging indent.") {
            val levels = listOf(
                Triple("Info", Intent.Neutral, "[info]"), Triple("Warn", Intent.Warning, "[warn]"),
                Triple("Error", Intent.Danger, "✗"), Triple("Summary", Intent.Neutral, "—"),
            )
            for ((name, intent, tag) in levels) {
                state("Level=$name", 48, 2) {
                    notice(if (name == "Summary") "compacted; earlier turns summarised\nEarlier: the loop was read." else "skill `deploy` skipped", intent, tag = tag)
                }
            }
        }
        component("Banner", "banner(\"sandbox off: commands run unconfined\")", "A pinned one-row warning with a filled badge.") {
            for ((name, intent) in listOf("Danger" to Intent.Danger, "Warning" to Intent.Warning)) {
                state("Level=$name", 48, 1) { banner("sandbox off: commands run unconfined", intent) }
            }
        }
        component("Checklist", "checklist(items, title = \"todo\")", "A titled task list; the active row is strong.") {
            state("Default", 30, 4) {
                checklist(
                    listOf(
                        ChecklistItem("read the loop", CheckState.Done),
                        ChecklistItem("write cells", CheckState.Active),
                        ChecklistItem("snapshots"),
                    ),
                    title = "todo",
                )
            }
        }
        component("Key choices", "keyChoices(choices) { answer(it.key) }", "Answers picked by their key, by arrows and Enter, or by a click.") {
            val yesNo = listOf(KeyChoice("y", "yes"), KeyChoice("s", "session"), KeyChoice("n", "no"), KeyChoice("e", "edit"))
            state("Style=Mnemonic, State=Default", 40, 1) { keyChoices(yesNo) {} }
            state("Style=Mnemonic, State=Focused", 40, 1, focused = true, act = { press("right") }) { keyChoices(yesNo) {} }
            state("Style=Numbered, State=Default", 40, 1) {
                keyChoices(listOf(KeyChoice("1", "staging"), KeyChoice("2", "production")), style = KeyChoiceStyle.Numbered) {}
            }
        }
        component("Picker", "picker(items, state, title = \"resume:\") { resume(it) }", "A titled list with nested rows, muted details and right-aligned meta.", exact = true) {
            state("State=Default", 40, 4) { picker(SESSIONS, remember { ListState() }, title = "resume:") }
            state("State=Focused", 40, 4, focused = true, act = { press("down") }) { picker(SESSIONS, remember { ListState() }, title = "resume:") }
            state("State=Filtered", 40, 2) { picker(SESSIONS, remember { ListState() }, title = "try", query = "try") }
        }
        component("Diff", "diffBlock(\"src/loop.rs\", rows, added = 2, removed = 1)", "A computed diff: stacked or side by side, with word emphasis.") {
            state("Layout=Stacked", 48, 6) { diffBlock("src/loop.rs", diffRows(false), added = 2, removed = 1) }
            state("Layout=Side by side", 48, 5) {
                diffBlock("src/loop.rs", diffRows(true), added = 2, removed = 1, layout = DiffLayout.SideBySide)
            }
            state("Layout=Collapsed", 48, 1) { diffBlock("src/loop.rs", diffRows(false), added = 2, removed = 1, expanded = false) }
        }
    }
}
