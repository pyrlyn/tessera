package tessera.core

/** A run of text drawn with one style. */
public data class Span(public val text: String, public val style: Style = Style.Default) {
    public val width: Int get() = text.displayWidth()
}

/** One line of styled text made of [spans]. */
public data class Line(public val spans: List<Span>) {
    public constructor(text: String, style: Style = Style.Default) : this(listOf(Span(text, style)))

    public val width: Int get() = spans.sumOf { it.width }

    public val plainText: String get() = spans.joinToString("") { it.text }

    public val isEmpty: Boolean get() = spans.all { it.text.isEmpty() }

    public operator fun plus(span: Span): Line = Line(spans + span)

    public operator fun plus(other: Line): Line = Line(spans + other.spans)

    /** Puts [base] underneath every span: properties a span doesn't set come from [base]. */
    public fun withBase(base: Style): Line = Line(spans.map { Span(it.text, base + it.style) })

    /** Cuts the line to [maxWidth] cells, ending with [ellipsis] when something was removed. */
    public fun truncate(maxWidth: Int, ellipsis: String = "…"): Line {
        if (width <= maxWidth) return this
        if (maxWidth <= 0) return Empty
        val budget = maxWidth - ellipsis.displayWidth()
        if (budget < 0) return Line(ellipsis.takeWidth(maxWidth), spans.lastOrNull()?.style ?: Style.Default)
        val out = ArrayList<Span>()
        var used = 0
        for (span in spans) {
            val w = span.width
            if (used + w <= budget) {
                out.add(span)
                used += w
            } else {
                val part = span.text.takeWidth(budget - used)
                out.add(Span(part + ellipsis, span.style))
                return Line(out)
            }
        }
        return Line(out)
    }

    override fun toString(): String = plainText

    public companion object {
        public val Empty: Line = Line(emptyList())
    }
}

/** Builds a [Line] span by span: `line { +"plain "; span("bold", Style.Bold) }`. */
public class LineBuilder {
    private val spans = ArrayList<Span>()

    public fun span(text: String, style: Style = Style.Default) {
        if (text.isNotEmpty()) spans.add(Span(text, style))
    }

    public fun span(span: Span) {
        spans.add(span)
    }

    public operator fun String.unaryPlus() {
        span(this)
    }

    public operator fun Span.unaryPlus() {
        span(this)
    }

    public fun build(): Line = Line(spans.toList())
}

public fun line(build: LineBuilder.() -> Unit): Line = LineBuilder().apply(build).build()

public fun String.styled(style: Style): Span = Span(this, style)

public operator fun Span.plus(other: Span): Line = Line(listOf(this, other))
