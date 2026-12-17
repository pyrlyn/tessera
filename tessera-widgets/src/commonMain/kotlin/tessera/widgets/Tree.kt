package tessera.widgets

import tessera.core.BorderStyle
import tessera.core.Canvas
import tessera.core.Line
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Span
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.ui.Dimension
import tessera.ui.KeyHint
import tessera.ui.Modifier
import tessera.ui.Node
import tessera.ui.Theme
import tessera.ui.Ui
import tessera.ui.UiContext

/**
 * An entry of a [tree]. [id] identifies the item in [TreeState] (expansion, selection) and must be unique
 * within the tree.
 *
 * ```
 * TreeItem("src", children = listOf(TreeItem("Main.kt", id = "src/Main.kt")))
 * ```
 */
public data class TreeItem(
    public val label: Line,
    public val id: String,
    public val children: List<TreeItem> = emptyList(),
) {
    /** An item with a plain-text [label], identified by the label unless [id] is given. */
    public constructor(label: String, id: String = label, children: List<TreeItem> = emptyList()) :
        this(Line(label), id, children)

    /** True when the item has children (it can be expanded). */
    public val hasChildren: Boolean get() = children.isNotEmpty()
}

/**
 * Expanded items, the selected item and the scroll position of a [tree].
 *
 * ```
 * val state = remember { TreeState(expanded = setOf("src")) }
 * tree(state, roots)
 * text("Selected: ${state.selectedId}")
 * ```
 */
public class TreeState(
    expanded: Set<String> = emptySet(),
    selectedId: String? = null,
) {
    private val expandedIds = LinkedHashSet(expanded)
    private var selection: String? = selectedId

    internal val list: ListState = ListState()

    /** Ids of the expanded items. */
    public val expanded: Set<String> get() = expandedIds

    /**
     * Id of the item under the cursor, or null before the first frame. When the selected item is hidden by
     * collapsing an ancestor, the selection moves to that ancestor. Setting it scrolls the item into view.
     */
    public var selectedId: String?
        get() = selection
        set(value) {
            selection = value
            list.revealPending = true
        }

    /** Ids from the root down to the selected item, as of the last frame. */
    public var selectedPath: List<String> = emptyList()
        internal set

    /** Index of the first visible row. */
    public val offset: Int get() = list.offset

    /** Whether the item with [id] is expanded. */
    public fun isExpanded(id: String): Boolean = id in expandedIds

    /** Shows the children of the item with [id]. */
    public fun expand(id: String) {
        expandedIds.add(id)
    }

    /** Hides the children of the item with [id]. */
    public fun collapse(id: String) {
        expandedIds.remove(id)
    }

    /** Expands the item with [id] if it is collapsed, and collapses it otherwise. */
    public fun toggle(id: String) {
        if (!expandedIds.remove(id)) expandedIds.add(id)
    }

    /** Expands every item of [roots] that has children, at any depth. */
    public fun expandAll(roots: List<TreeItem>) {
        for (item in roots) {
            if (item.hasChildren) {
                expandedIds.add(item.id)
                expandAll(item.children)
            }
        }
    }

    /** Collapses every item. */
    public fun collapseAll() {
        expandedIds.clear()
    }

    /** Scrolls the view by [rows] (negative: up) without moving the selection. */
    public fun scrollBy(rows: Int) {
        list.scrollBy(rows)
    }

    internal fun selectQuietly(id: String?) {
        selection = id
    }
}

/** One visible row of a flattened tree. */
internal class TreeRow(
    val item: TreeItem,
    val depth: Int,
    val isLast: Boolean,
    /** Row index of the parent, or -1 for roots. */
    val parent: Int,
    /** For each ancestor level from 1 to depth - 1: whether a vertical guide continues through this row. */
    val guides: List<Boolean>,
)

/** A tree of expandable items with indentation guides; see [tree]. */
public class TreeNode(
    /** Expanded items, selection and scroll position; kept by the caller across frames. */
    public val state: TreeState,
    /** The top-level items. */
    public val roots: List<TreeItem>,
    /** Shown in the muted style when there are no items. */
    public val emptyText: String,
    private val onActivate: ((TreeItem) -> Unit)?,
    /** A disabled tree is skipped by focus, ignores input and is drawn muted without a cursor. */
    private val isEnabled: Boolean = true,
) : Node() {
    override val focusable: Boolean get() = isEnabled
    override val enabled: Boolean get() = isEnabled
    override val defaultWidth: Dimension get() = Dimension.Fill()
    override val defaultHeight: Dimension get() = Dimension.Fill()

    private var flat: List<TreeRow> = emptyList()
    private var barVisible = false

    private fun flatten(items: List<TreeItem>, depth: Int, parent: Int, guides: List<Boolean>, out: MutableList<TreeRow>) {
        for ((i, item) in items.withIndex()) {
            val last = i == items.lastIndex
            val index = out.size
            out.add(TreeRow(item, depth, last, parent, guides))
            if (item.hasChildren && state.isExpanded(item.id)) {
                flatten(item.children, depth + 1, index, if (depth == 0) guides else guides + !last, out)
            }
        }
    }

    /** Ids from a root to the item with [id], or null when it is not in the tree. */
    private fun pathTo(items: List<TreeItem>, id: String): List<String>? {
        for (item in items) {
            if (item.id == id) return listOf(item.id)
            pathTo(item.children, id)?.let { return listOf(item.id) + it }
        }
        return null
    }

    override fun measureContent(available: Size, ctx: UiContext): Size {
        val rows = ArrayList<TreeRow>()
        flatten(roots, 0, -1, emptyList(), rows)
        return Size(available.width, rows.size.coerceAtLeast(1).coerceAtMost(available.height))
    }

    override fun layoutChildren(content: Rect, ctx: UiContext) {
        val rows = ArrayList<TreeRow>()
        flatten(roots, 0, -1, emptyList(), rows)
        flat = rows
        val selectedId = state.selectedId
        var index = if (selectedId == null) -1 else rows.indexOfFirst { it.item.id == selectedId }
        if (index < 0 && selectedId != null) {
            // Hidden under a collapsed ancestor (or gone): fall back to the deepest visible ancestor.
            val path = pathTo(roots, selectedId).orEmpty()
            for (id in path.asReversed()) {
                index = rows.indexOfFirst { it.item.id == id }
                if (index >= 0) break
            }
        }
        if (index < 0) index = 0
        // The selected row moved (rows inserted above, an ancestor collapsed): keep it in view.
        if (index != state.list.selected) state.list.revealPending = true
        state.list.setCursorQuietly(index)
        state.list.sync(rows.size, content.height)
        val row = rows.getOrNull(state.list.selected)
        if (row != null) {
            if (row.item.id != selectedId) state.selectQuietly(row.item.id)
            val path = ArrayList<String>()
            var r: TreeRow? = row
            while (r != null) {
                path.add(r.item.id)
                r = rows.getOrNull(r.parent)
            }
            state.selectedPath = path.asReversed()
        } else {
            state.selectedPath = emptyList()
        }
        barVisible = rows.size > content.height && content.height > 0 && content.width >= 2
    }

    /** Column of the expand marker of [row], relative to the content. */
    private fun markerX(row: TreeRow, theme: Theme): Int =
        CollectionRows.gutter(theme) + row.guides.size * 2 + if (row.depth > 0) 2 else 0

    private fun rowLine(row: TreeRow, theme: Theme): Line {
        val b = theme.borderStyle
        val g = theme.glyphs
        val guide = theme.border
        val spans = ArrayList<Span>()
        for (continues in row.guides) spans.add(Span(if (continues && b.isVisible) b.vertical + " " else "  ", guide))
        if (row.depth > 0) {
            // Rounded corners read as decoration in a tree; its last-child connector uses the square corner.
            val corner = if (b == BorderStyle.Rounded) BorderStyle.Single.bottomLeft else b.bottomLeft
            spans.add(if (b.isVisible) Span((if (row.isLast) corner else b.teeLeft) + b.horizontal, guide) else Span("  "))
        }
        val marker = when {
            row.item.hasChildren -> Span(
                if (state.isExpanded(row.item.id)) g.triangleDown else g.triangleRight,
                theme.muted,
            )
            row.depth > 0 && b.isVisible -> Span(b.horizontal, guide)
            else -> Span(" ")
        }
        spans.add(marker)
        spans.add(Span(" "))
        spans.addAll(row.item.label.spans)
        return Line(spans)
    }

    override fun render(canvas: Canvas, ctx: UiContext) {
        val cb = contentBounds
        if (cb.isEmpty) return
        val c = canvas.sub(cb.x - bounds.x, cb.y - bounds.y, cb.width, cb.height)
        val t = ctx.theme
        if (flat.isEmpty()) {
            CollectionRows.drawEmpty(c, CollectionRows.gutter(t), 0, cb.width, emptyText, t)
            return
        }
        val w = if (barVisible) cb.width - 1 else cb.width
        val list = state.list
        for (r in 0 until cb.height) {
            val i = list.offset + r
            val row = flat.getOrNull(i) ?: break
            val isCursor = isEnabled && i == list.selected
            CollectionRows.drawRow(c, r, w, rowLine(row, t), isCursor, isFocused, t, if (isEnabled) t.text else t.disabled)
        }
        if (barVisible) CollectionRows.drawScrollbar(c, cb.width - 1, 0, cb.height, list.offset, flat.size, cb.height, isFocused, t)
    }

    private fun select(index: Int) {
        flat.getOrNull(index)?.let { state.selectedId = it.item.id }
    }

    override fun onKey(event: KeyEvent, ctx: UiContext): Boolean {
        if (event.ctrl || event.alt) return false
        if (CollectionRows.navigate(event, state.list)) {
            select(state.list.selected)
            return true
        }
        val index = state.list.selected
        val row = flat.getOrNull(index) ?: return false
        val item = row.item
        val expanded = state.isExpanded(item.id)
        return when {
            event.code == KeyCode.Right || CollectionRows.isChar(event, "l") -> {
                if (item.hasChildren && !expanded) state.expand(item.id) else if (item.hasChildren) select(index + 1)
                true
            }
            event.code == KeyCode.Left || CollectionRows.isChar(event, "h") -> {
                if (item.hasChildren && expanded) state.collapse(item.id) else if (row.parent >= 0) select(row.parent)
                true
            }
            event.code == KeyCode.Enter -> when {
                item.hasChildren -> {
                    state.toggle(item.id)
                    true
                }
                onActivate != null -> {
                    onActivate.invoke(item)
                    true
                }
                else -> false
            }
            CollectionRows.isChar(event, " ") && item.hasChildren -> {
                state.toggle(item.id)
                true
            }
            else -> false
        }
    }

    override fun onMouse(event: MouseEvent, ctx: UiContext): Boolean {
        val cb = contentBounds
        val list = state.list
        when (event.action) {
            MouseAction.ScrollUp -> {
                list.scrollBy(-CollectionRows.WHEEL_STEP)
                return true
            }
            MouseAction.ScrollDown -> {
                list.scrollBy(CollectionRows.WHEEL_STEP)
                return true
            }
            MouseAction.Drag -> {
                if (list.draggingScrollbar) list.scrollTo(CollectionRows.scrollbarOffset(event.y - cb.y, cb.height, flat.size, cb.height))
                return true
            }
            MouseAction.Release -> {
                list.draggingScrollbar = false
                return true
            }
            MouseAction.Press -> if (event.button != MouseButton.Left) return false
            else -> return false
        }
        val lx = event.x - cb.x
        val ly = event.y - cb.y
        if (lx !in 0 until cb.width || ly !in 0 until cb.height) return true
        if (barVisible && lx == cb.width - 1) {
            list.draggingScrollbar = true
            list.scrollTo(CollectionRows.scrollbarOffset(ly, cb.height, flat.size, cb.height))
            return true
        }
        val i = list.offset + ly
        val row = flat.getOrNull(i) ?: return true
        val mx = markerX(row, ctx.theme)
        val onMarker = row.item.hasChildren && lx in (mx - if (row.depth > 0) 2 else 0)..mx
        when {
            onMarker -> {
                state.toggle(row.item.id)
                select(i)
            }
            i == list.selected && isFocused -> {
                if (row.item.hasChildren) state.toggle(row.item.id) else onActivate?.invoke(row.item)
            }
            else -> select(i)
        }
        return true
    }

    override fun hints(ctx: UiContext): List<KeyHint> {
        val g = ctx.theme.glyphs
        return buildList {
            add(KeyHint("${g.arrowUp}${g.arrowDown}", "move"))
            add(KeyHint("${g.arrowLeft}${g.arrowRight}", "fold"))
            if (onActivate != null) add(KeyHint(g.enter, "open"))
        }
    }
}

/**
 * A tree of expandable items drawn with indentation guides from the theme's border style (`├─`, `└─`, `│`;
 * with ASCII `+-` and `|`). Only visible rows are drawn.
 *
 * Keys: Up/Down or k/j, PageUp/PageDown, Home/End or g/G move; Right or l expands (or steps into the first
 * child); Left or h collapses (or steps to the parent); Enter and Space expand or collapse a branch, Enter
 * on a leaf calls [onActivate]. Clicking the triangle toggles a branch; clicking a row selects it and
 * clicking the selected row toggles or activates it; the wheel scrolls. With `enabled = false` the tree is
 * skipped by focus, ignores input and is drawn muted.
 *
 * ```
 * val state = remember { TreeState(expanded = setOf("src")) }
 * tree(
 *     state,
 *     listOf(TreeItem("src", children = listOf(TreeItem("Main.kt", "src/Main.kt"))), TreeItem("README.md")),
 *     onActivate = { open(it.id) },
 * )
 * ```
 */
public fun Ui.tree(
    state: TreeState,
    roots: List<TreeItem>,
    modifier: Modifier = Modifier,
    emptyText: String = "Empty",
    enabled: Boolean = true,
    onActivate: ((TreeItem) -> Unit)? = null,
): TreeNode = add(TreeNode(state, roots, emptyText, onActivate, enabled), modifier)
