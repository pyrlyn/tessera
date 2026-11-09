package tessera.ui

import tessera.core.Insets
import tessera.core.Style

/** How big a node wants to be along one axis. */
public sealed class Dimension {
    /** As big as the content. */
    public data object Auto : Dimension()

    /** Exactly [cells] cells (clamped to the available space). */
    public data class Fixed(public val cells: Int) : Dimension()

    /**
     * Along the parent's main axis: a share of the space left after the other children, proportional to
     * [weight]. Across it: stretch to the parent's full size.
     */
    public data class Fill(public val weight: Int = 1) : Dimension() {
        init {
            require(weight > 0) { "Fill weight must be positive" }
        }
    }

    /** A percentage of the space the parent offers. */
    public data class Percent(public val percent: Int) : Dimension() {
        init {
            require(percent in 0..100) { "Percent must be in 0..100" }
        }
    }
}

/** Where a node sits along an axis when it is smaller than the space it was given. */
public enum class Alignment { Start, Center, End }

/** How a row or column distributes free space along its main axis. */
public enum class Justify { Start, Center, End, SpaceBetween }

/**
 * Layout and behavior options common to every node, built fluently:
 *
 * ```
 * Modifier.width(30).padding(1).key("sidebar")
 * Modifier.fillWidth().height(3).onClick { … }
 * ```
 *
 * Every function returns a new modifier; modifiers are immutable. A `null` size means "the node's
 * default" (most containers fill the width, text wraps its content).
 */
public open class Modifier internal constructor(
    public val width: Dimension? = null,
    public val height: Dimension? = null,
    public val minWidth: Int = 0,
    public val maxWidth: Int = Int.MAX_VALUE,
    public val minHeight: Int = 0,
    public val maxHeight: Int = Int.MAX_VALUE,
    /** Space between the node's edge (or border) and its content. */
    public val padding: Insets = Insets.Zero,
    /** Fills the node's area before it is drawn. */
    public val background: Style? = null,
    /** A stable identity for focus, scroll reveal and state. Defaults to the node's position in the tree. */
    public val key: String? = null,
    /** Overrides the parent's cross-axis alignment for this node. */
    public val alignSelf: Alignment? = null,
    /** Called on a left click (press and release inside the node). */
    public val onClick: (() -> Unit)? = null,
    /** Whether the node and its children can be focused. */
    public val focusable: Boolean? = null,
) {
    private fun copy(
        width: Dimension? = this.width,
        height: Dimension? = this.height,
        minWidth: Int = this.minWidth,
        maxWidth: Int = this.maxWidth,
        minHeight: Int = this.minHeight,
        maxHeight: Int = this.maxHeight,
        padding: Insets = this.padding,
        background: Style? = this.background,
        key: String? = this.key,
        alignSelf: Alignment? = this.alignSelf,
        onClick: (() -> Unit)? = this.onClick,
        focusable: Boolean? = this.focusable,
    ): Modifier = Modifier(
        width, height, minWidth, maxWidth, minHeight, maxHeight, padding, background, key, alignSelf, onClick, focusable,
    )

    public fun width(cells: Int): Modifier = copy(width = Dimension.Fixed(cells))
    public fun height(cells: Int): Modifier = copy(height = Dimension.Fixed(cells))
    public fun size(width: Int, height: Int): Modifier = copy(width = Dimension.Fixed(width), height = Dimension.Fixed(height))
    public fun width(dimension: Dimension): Modifier = copy(width = dimension)
    public fun height(dimension: Dimension): Modifier = copy(height = dimension)

    /** Takes a [weight]ed share of the free width (in a row) or stretches to the full width (in a column). */
    public fun fillWidth(weight: Int = 1): Modifier = copy(width = Dimension.Fill(weight))

    /** Takes a [weight]ed share of the free height (in a column) or stretches to the full height (in a row). */
    public fun fillHeight(weight: Int = 1): Modifier = copy(height = Dimension.Fill(weight))

    public fun fill(weight: Int = 1): Modifier = copy(width = Dimension.Fill(weight), height = Dimension.Fill(weight))

    /** Sizes to the content in both directions. */
    public fun wrapContent(): Modifier = copy(width = Dimension.Auto, height = Dimension.Auto)

    public fun widthPercent(percent: Int): Modifier = copy(width = Dimension.Percent(percent))
    public fun heightPercent(percent: Int): Modifier = copy(height = Dimension.Percent(percent))

    public fun minWidth(cells: Int): Modifier = copy(minWidth = cells)
    public fun maxWidth(cells: Int): Modifier = copy(maxWidth = cells)
    public fun minHeight(cells: Int): Modifier = copy(minHeight = cells)
    public fun maxHeight(cells: Int): Modifier = copy(maxHeight = cells)

    public fun padding(all: Int): Modifier = copy(padding = Insets.all(all))
    public fun padding(horizontal: Int = 0, vertical: Int = 0): Modifier =
        copy(padding = Insets.symmetric(horizontal, vertical))
    public fun padding(top: Int, right: Int, bottom: Int, left: Int): Modifier =
        copy(padding = Insets(top, right, bottom, left))
    public fun padding(insets: Insets): Modifier = copy(padding = insets)

    public fun background(style: Style): Modifier = copy(background = style)
    public fun key(key: String): Modifier = copy(key = key)
    public fun alignSelf(alignment: Alignment): Modifier = copy(alignSelf = alignment)
    public fun onClick(handler: () -> Unit): Modifier = copy(onClick = handler)
    public fun focusable(value: Boolean): Modifier = copy(focusable = value)

    /** The empty modifier: `Modifier.width(10)` starts from here. */
    public companion object : Modifier()
}
