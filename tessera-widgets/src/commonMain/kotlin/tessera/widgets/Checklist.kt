package tessera.widgets

import tessera.core.Line
import tessera.ui.Axis
import tessera.ui.FlexNode
import tessera.ui.Modifier
import tessera.ui.Ui

/** Progress of one [ChecklistItem]. */
public enum class CheckState { Done, Active, Pending }

/** One row of a [checklist]. */
public data class ChecklistItem(
    /** The row text. */
    public val label: String,
    /** Done, in progress or not started. */
    public val state: CheckState = CheckState.Pending,
)

/** The marks a [checklist] draws before each row, one per [CheckState]. */
public data class ChecklistMarks(
    public val done: String = "[x]",
    public val active: String = "[~]",
    public val pending: String = "[ ]",
) {
    /** The mark for [state]. */
    public fun of(state: CheckState): String = when (state) {
        CheckState.Done -> done
        CheckState.Active -> active
        CheckState.Pending -> pending
    }
}

/** A [checklist]: its optional title and rows. */
public class ChecklistNode(
    /** The title row, or null for none. */
    public val title: String?,
    /** The rows. */
    public val items: List<ChecklistItem>,
) : FlexNode(Axis.Vertical)

/**
 * A titled list of tasks with their progress:
 *
 * ```
 * todo
 * [x] read the loop
 * [~] write cells
 * [ ] snapshots
 * ```
 *
 * The [title] is in the theme's title style and the row in progress is strong; long labels wrap under
 * themselves. The default [marks] are plain ASCII, so they read the same in every terminal.
 *
 * ```
 * checklist(
 *     listOf(ChecklistItem("read the loop", CheckState.Done), ChecklistItem("write cells", CheckState.Active)),
 *     title = "todo",
 * )
 * ```
 */
public fun Ui.checklist(
    items: List<ChecklistItem>,
    modifier: Modifier = Modifier,
    title: String? = null,
    marks: ChecklistMarks = ChecklistMarks(),
): ChecklistNode {
    val t = theme
    val lines = ArrayList<PrefixedLine>()
    if (!title.isNullOrEmpty()) lines.add(PrefixedLine(Line(title), base = t.title, wrap = false))
    for (item in items) {
        val base = if (item.state == CheckState.Active) t.strong else t.text
        lines.add(PrefixedLine(Line(item.label), Line(marks.of(item.state) + " "), base = base))
    }
    return add(ChecklistNode(title, items), modifier) { add(PrefixedRowsNode(lines)) }
}
