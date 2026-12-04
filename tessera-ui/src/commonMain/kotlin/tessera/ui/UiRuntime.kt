package tessera.ui

import tessera.core.Buffer
import tessera.core.Canvas
import tessera.core.Color
import tessera.core.Position
import tessera.core.Rect
import tessera.core.Size
import tessera.core.Style
import tessera.terminal.Event
import tessera.terminal.KeyCode
import tessera.terminal.KeyEvent
import tessera.terminal.KeyEventKind
import tessera.terminal.MouseAction
import tessera.terminal.MouseButton
import tessera.terminal.MouseEvent
import tessera.terminal.PasteEvent

/**
 * Drives a UI: rebuilds the tree from the content function, lays it out, draws it into a [Buffer] and routes
 * input events. [runApp] wraps it with a real terminal; `UiTester` wraps it for tests.
 *
 * Frame cycle: [update] (build + layout + focus) → [render]. Call [update] again after [dispatch] or
 * [fireTimers] changed something.
 */
public class UiRuntime(
    override var theme: Theme,
    /** Milliseconds since start; injectable for tests. */
    private val clock: () -> Long,
    private val content: Ui.() -> Unit,
) : UiContext {
    public var root: Node = RootNode()
        private set

    public val buffer: Buffer = Buffer(0, 0)

    /** Where the terminal cursor should be after the last [render], or null to hide it. */
    public var cursor: Position? = null
        private set

    public var quitRequested: Boolean = false
        private set

    override var time: Long = 0
        private set

    override var screen: Size = Size.Zero
        private set

    override var focusedKey: String? = null
        private set

    override var hints: List<KeyHint> = emptyList()
        private set

    private val memory = HashMap<String, Remembered>()
    private val touched = HashSet<String>()
    private val timers = HashMap<String, Timer>()
    private val liveTimers = HashSet<String>()
    private var pendingFocus: String? = null
    private var nextFrameAt: Long? = null
    private var overlays: List<OverlayNode> = emptyList()
    private val savedFocus = HashMap<String, String?>()
    private var hoverPos: Position? = null
    private var captured: String? = null
    private var swallowing = false
    private var lastFocused: String? = null
    private var nodesByKey: Map<String, Node> = emptyMap()

    private class Remembered(val keys: List<Any?>, val value: Any?)
    private class Timer(val interval: Long, var nextAt: Long, var action: () -> Unit)

    private class RootNode : StackNode() {
        override val defaultHeight: Dimension get() = Dimension.Fill()
    }

    // ---- UiContext ----------------------------------------------------------------------------------------

    override fun requestFocus(key: String) {
        pendingFocus = key
    }

    override fun requestFrame(delayMillis: Long) {
        val at = time + delayMillis.coerceAtLeast(0)
        nextFrameAt = nextFrameAt?.let { minOf(it, at) } ?: at
    }

    override fun setCursor(x: Int, y: Int) {
        cursor = Position(x, y)
    }

    override fun quit() {
        quitRequested = true
    }

    internal fun <T> remember(slot: String, keys: List<Any?>, init: () -> T): T {
        touched.add(slot)
        val existing = memory[slot]
        if (existing != null && existing.keys == keys) {
            @Suppress("UNCHECKED_CAST")
            return existing.value as T
        }
        val v = init()
        memory[slot] = Remembered(keys, v)
        return v
    }

    internal fun every(slot: String, interval: Long, action: () -> Unit) {
        liveTimers.add(slot)
        val t = timers[slot]
        if (t == null || t.interval != interval) timers[slot] = Timer(interval, time + interval, action) else t.action = action
    }

    // ---- frame --------------------------------------------------------------------------------------------

    /** Rebuilds the tree for a screen of [size], lays it out and settles focus. */
    public fun update(size: Size) {
        time = clock()
        screen = size
        touched.clear()
        liveTimers.clear()
        val r = RootNode()
        r.key = "root"
        r.modifier = Modifier
        root = r
        // Build with the focus that was asked for, so focus-dependent content and hints are current;
        // settleFocus() falls back to the previous focus if the requested node doesn't exist.
        val previousFocus = focusedKey
        pendingFocus?.let { focusedKey = it }
        // This frame serves a frame request that is due; requests made while building stay.
        if (nextFrameAt != null && nextFrameAt!! <= time) nextFrameAt = null
        Ui(this, r).content()
        memory.keys.retainAll(touched)
        timers.keys.retainAll(liveTimers)

        nodesByKey = buildMap { r.descendants().forEach { put(it.key, it) } }
        layoutAll()
        settleFocus(previousFocus)
        if (focusedKey != lastFocused) {
            if (revealFocused()) layoutAll()
            lastFocused = focusedKey
        }
        applyFlags()
        hints = collectHints()
    }

    private fun layoutAll() {
        val r = root
        r.layout(Rect(0, 0, screen.width, screen.height), this)
        overlays = r.descendants().filterIsInstance<OverlayNode>().toList()
        for (o in overlays) layoutOverlay(o)
        computeVisibility(r, Rect(0, 0, screen.width, screen.height))
        for (o in overlays) computeVisibility(o, o.bounds.intersect(Rect(0, 0, screen.width, screen.height)))
    }

    private fun layoutOverlay(o: OverlayNode) {
        val scr = Rect(0, 0, screen.width, screen.height)
        val s = o.measure(screen, this)
        val rect = when (val p = o.placement) {
            Placement.Center -> Rect((screen.width - s.width) / 2, (screen.height - s.height) / 2, s.width, s.height)
            is Placement.Absolute -> Rect(p.x, p.y, s.width, s.height)
            is Placement.Corner -> when (p.corner) {
                ScreenCorner.TopLeft -> Rect(p.margin, p.margin, s.width, s.height)
                ScreenCorner.TopRight -> Rect(screen.width - s.width - p.margin, p.margin, s.width, s.height)
                ScreenCorner.BottomLeft -> Rect(p.margin, screen.height - s.height - p.margin, s.width, s.height)
                ScreenCorner.BottomRight ->
                    Rect(screen.width - s.width - p.margin, screen.height - s.height - p.margin, s.width, s.height)
            }
            is Placement.Anchored -> {
                val anchor = p.anchorKey?.let { nodesByKey[it] } ?: previousSibling(o)
                val a = anchor?.bounds ?: Rect(0, 0, 0, 0)
                val below = a.bottom
                val y = if (below + s.height <= screen.height || a.y - s.height < 0) below else a.y - s.height
                val x = (a.x + p.offsetX).coerceAtMost(screen.width - s.width).coerceAtLeast(0)
                Rect(x, y, s.width, s.height)
            }
        }
        val clamped = Rect(
            rect.x.coerceIn(0, maxOf(0, screen.width - rect.width)),
            rect.y.coerceIn(0, maxOf(0, screen.height - rect.height)),
            rect.width,
            rect.height,
        ).intersect(scr)
        o.layout(clamped, this)
    }

    private fun previousSibling(n: Node): Node? {
        val siblings = n.parent?.children ?: return null
        val i = siblings.indexOf(n)
        return (i - 1 downTo 0).map { siblings[it] }.firstOrNull { !it.isOverlay }
    }

    private fun computeVisibility(n: Node, visible: Rect) {
        n.visibleBounds = visible
        val clip = n.childClip.intersect(visible)
        for (c in n.children) {
            if (c.isOverlay) continue
            computeVisibility(c, c.bounds.intersect(clip))
        }
    }

    private val topModal: OverlayNode? get() = overlays.lastOrNull { it.modal }

    private fun focusChain(): List<Node> {
        val scope: Node = topModal ?: root
        val out = ArrayList<Node>()
        fun walk(n: Node) {
            if (n.modifier.focusable == false || !n.enabled) return
            if (n !== scope && n is OverlayNode && n.modal) return
            if (n.focusable && !n.bounds.isEmpty) out.add(n)
            for (c in n.children) walk(c)
        }
        walk(scope)
        return out
    }

    private fun settleFocus(previousFocus: String?) {
        // Modal overlays: remember focus when one opens, restore it when it closes.
        val modalKeys = overlays.filter { it.modal }.map { it.key }.toSet()
        for (k in modalKeys) if (k !in savedFocus) {
            // The focus from before this update: the opener, even if it asked to focus into the modal.
            savedFocus[k] = previousFocus
            focusedKey = null
        }
        val closed = savedFocus.keys.filter { it !in modalKeys }
        for (k in closed) {
            val restore = savedFocus.remove(k)
            if (restore != null) pendingFocus = pendingFocus ?: restore
        }
        val chain = focusChain()
        val keys = chain.map { it.key }
        pendingFocus?.let {
            if (it in keys) focusedKey = it else if (focusedKey == it) focusedKey = previousFocus
        }
        pendingFocus = null
        if (focusedKey !in keys) focusedKey = keys.firstOrNull()
    }

    /** Scrolls enclosing scroll areas so the focused node is visible. Returns true if something moved. */
    private fun revealFocused(): Boolean {
        val n = focusedKey?.let { nodesByKey[it] } ?: return false
        var moved = false
        for (a in n.ancestors()) {
            if (a is ScrollNode) {
                val top = n.bounds.y - (a.contentBounds.y - a.state.offset)
                a.state.reveal(top, top + n.bounds.height.coerceAtMost(a.contentBounds.height))
                moved = true
            }
        }
        return moved
    }

    private fun applyFlags() {
        val f = focusedKey?.let { nodesByKey[it] }
        if (f != null) {
            f.isFocused = true
            f.isFocusWithin = true
            f.ancestors().forEach { it.isFocusWithin = true }
        }
        hoverPos?.let { p ->
            val h = hitTest(p.x, p.y)
            if (h != null) {
                h.isHovered = true
                h.ancestors().forEach { it.isHovered = true }
            }
        }
        captured?.let { nodesByKey[it]?.isPressed = true }
    }

    private fun collectHints(): List<KeyHint> {
        val start = focusedKey?.let { nodesByKey[it] } ?: topModal ?: root
        val out = LinkedHashMap<String, KeyHint>()
        for (n in sequenceOf(start) + start.ancestors()) {
            for (h in n.hints(this)) out.getOrPut(h.key) { h }
            for (b in n.bindings) if (b.description != null) {
                val label = b.binding.label()
                out.getOrPut(label) { KeyHint(label, b.description) }
            }
            if (n === topModal) break
        }
        return out.values.toList()
    }

    /** Draws the current tree into [buffer]. */
    public fun render(): Buffer {
        buffer.resize(screen.width, screen.height)
        buffer.clear()
        cursor = null
        renderNode(root)
        for (o in overlays) {
            if (o.dimBackground) {
                val dim = Style(fg = theme.muted.fg ?: Color.Default, bg = Color.Default, bold = false, reverse = false, underline = false)
                Canvas(buffer, Rect(0, 0, screen.width, screen.height)).paint(style = dim)
                // A modal hides the cursor of the content underneath.
                cursor = null
            }
            Canvas(buffer, o.bounds).fill(style = Style.Default)
            renderNode(o)
        }
        return buffer
    }

    private fun renderNode(n: Node) {
        if (n.visibleBounds.isEmpty && n.bounds.isEmpty) return
        val canvas = Canvas(buffer, n.bounds, n.visibleBounds)
        n.modifier.background?.let { canvas.fill(style = it) }
        n.render(canvas, this)
        for (c in n.children) if (!c.isOverlay) renderNode(c)
        n.renderOver(canvas, this)
    }

    // ---- input --------------------------------------------------------------------------------------------

    /**
     * Routes [event] to the UI. Returns true if something handled it. Call [update] afterwards. Key releases
     * (reported only under the kitty keyboard protocol) are not routed: handlers act on presses and repeats.
     */
    public fun dispatch(event: Event): Boolean = when (event) {
        is KeyEvent -> event.kind != KeyEventKind.Release && dispatchKey(event)
        is MouseEvent -> dispatchMouse(event)
        is PasteEvent -> bubble(focusedNode()) { it.onPaste(event, this) }
        else -> false
    }

    private fun focusedNode(): Node = focusedKey?.let { nodesByKey[it] } ?: topModal ?: root

    private inline fun bubble(start: Node, handler: (Node) -> Boolean): Boolean {
        val stop = topModal
        var n: Node? = start
        while (n != null) {
            if (n.enabled && handler(n)) return true
            if (n === stop) return false
            n = n.parent
        }
        return false
    }

    private fun dispatchKey(e: KeyEvent): Boolean {
        // Alt+key bindings (menu mnemonics) win over the focused widget's own Alt shortcuts.
        if (e.alt && bubble(focusedNode()) { n -> n.bindings.lastOrNull { it.binding.matches(e) }?.handler?.invoke() != null }) {
            return true
        }
        val handled = bubble(focusedNode()) { n ->
            if (n.onKey(e, this)) {
                true
            } else {
                val b = n.bindings.lastOrNull { it.binding.matches(e) }
                b?.handler?.invoke()
                b != null
            }
        }
        if (handled) return true
        if (e.code == KeyCode.Tab && !e.ctrl && !e.alt) {
            moveFocus(if (e.shift) -1 else 1)
            return true
        }
        return false
    }

    /** Moves focus [delta] steps along the focus chain, wrapping around. */
    public fun moveFocus(delta: Int) {
        val chain = focusChain()
        if (chain.isEmpty()) return
        val i = chain.indexOfFirst { it.key == focusedKey }
        val next = if (i < 0) (if (delta > 0) 0 else chain.size - 1) else (i + delta).mod(chain.size)
        pendingFocus = chain[next].key
    }

    /** The deepest node under (x, y), searching overlays first. */
    public fun hitTest(x: Int, y: Int): Node? {
        for (o in overlays.asReversed()) {
            if (o.visibleBounds.contains(x, y)) return deepest(o, x, y)
            if (o.modal) return null
        }
        return deepest(root, x, y)
    }

    private fun deepest(n: Node, x: Int, y: Int): Node? {
        if (!n.visibleBounds.contains(x, y)) return null
        for (c in n.children.asReversed()) {
            if (c.isOverlay) continue
            deepest(c, x, y)?.let { return it }
        }
        return n
    }

    private fun dispatchMouse(e: MouseEvent): Boolean {
        if (e.action == MouseAction.Move || e.action == MouseAction.Drag) hoverPos = Position(e.x, e.y)
        // The rest of a press that only dismissed a modal overlay goes nowhere (it must not click what was under it).
        if (swallowing) {
            when (e.action) {
                MouseAction.Drag -> return true
                MouseAction.Release -> {
                    swallowing = false
                    return true
                }
                else -> swallowing = false
            }
        }
        val cap = captured?.let { nodesByKey[it] }
        if (cap != null && (e.action == MouseAction.Drag || e.action == MouseAction.Release)) {
            cap.onMouse(e, this)
            if (e.action == MouseAction.Release) {
                captured = null
                if (cap.visibleBounds.contains(e.x, e.y)) cap.modifier.onClick?.invoke()
            }
            return true
        }
        if (e.action == MouseAction.Release) captured = null
        val hit = hitTest(e.x, e.y)
        if (e.action == MouseAction.Press) {
            hoverPos = Position(e.x, e.y)
            // A press outside overlays dismisses them, top first; a modal overlay swallows the press.
            for (o in overlays.asReversed()) {
                if (o.visibleBounds.contains(e.x, e.y)) break
                o.onDismiss?.invoke()
                if (o.modal) {
                    swallowing = true
                    return true
                }
            }
        }
        if (hit == null) return false
        if (e.action == MouseAction.Press && e.button == MouseButton.Left) {
            val target = (sequenceOf(hit) + hit.ancestors()).firstOrNull {
                it.focusable && it.enabled && it.modifier.focusable != false
            }
            if (target != null) pendingFocus = target.key
        }
        return bubble(hit) { n ->
            val consumed = n.onMouse(e, this)
            val clickable = e.action == MouseAction.Press && e.button == MouseButton.Left && n.modifier.onClick != null
            if ((consumed || clickable) && e.action == MouseAction.Press) captured = n.key
            consumed || clickable
        }
    }

    // ---- timers -------------------------------------------------------------------------------------------

    /** Milliseconds until the next timer or requested frame, or null if nothing is scheduled. */
    public fun nextWakeup(): Long? {
        val now = clock()
        val next = (timers.values.map { it.nextAt } + listOfNotNull(nextFrameAt)).minOrNull() ?: return null
        return (next - now).coerceAtLeast(0)
    }

    /** Runs due timers. Returns true if a timer ran or a requested frame is due (the UI should update). */
    public fun fireTimers(): Boolean {
        val now = clock()
        var any = false
        for (t in timers.values.toList()) {
            if (t.nextAt <= now) {
                t.action()
                t.nextAt = if (t.nextAt + t.interval <= now) now + t.interval else t.nextAt + t.interval
                any = true
            }
        }
        val frame = nextFrameAt
        if (frame != null && frame <= now) {
            nextFrameAt = null
            any = true
        }
        return any
    }
}
