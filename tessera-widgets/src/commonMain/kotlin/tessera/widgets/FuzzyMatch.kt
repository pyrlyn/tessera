package tessera.widgets

import tessera.core.Canvas
import tessera.core.Style
import tessera.core.displayWidth
import tessera.core.graphemeWidth
import tessera.core.graphemes

/**
 * How well a query matches a text, as computed by [FuzzyMatch.match]: a [score] (higher is better) and the
 * [positions] of the matched graphemes in the text, for highlighting.
 *
 * ```
 * val m = FuzzyMatch.match("opf", "Open File")   // positions [0, 1, 5], a subsequence match
 * val ranked = FuzzyMatch.filter("sa", listOf("Save", "Save As", "Close")) { it }
 * ```
 */
public class FuzzyMatch(
    /** Higher is better: prefix matches beat substring matches, which beat scattered subsequence matches. */
    public val score: Int,
    /** Grapheme indices of the text that matched the query, ascending. */
    public val positions: List<Int>,
) {
    override fun equals(other: Any?): Boolean =
        other is FuzzyMatch && other.score == score && other.positions == positions

    override fun hashCode(): Int = score * 31 + positions.hashCode()

    override fun toString(): String = "FuzzyMatch(score=$score, positions=$positions)"

    /** Matching and ranking functions. */
    public companion object {
        private const val PREFIX = 3000
        private const val SUBSTRING = 2000
        private const val SUBSEQUENCE = 1000
        private const val MAX_LENGTH_PENALTY = 500
        private const val MAX_POSITION_PENALTY = 200

        /** Lowest score of a substring match; subsequence matches stay below it. */
        private const val SUBSTRING_MIN = SUBSTRING - MAX_POSITION_PENALTY - MAX_LENGTH_PENALTY

        /**
         * Matches [query] against [text], ignoring case and comparing grapheme by grapheme. Returns null when
         * the query's characters do not all appear in the text in order. An empty (or blank) query matches
         * everything with score 0. Ranking: every prefix match scores higher than every contiguous match (higher
         * at a word start), which scores higher than every scattered subsequence (higher with consecutive and
         * word-start characters); within a class shorter texts win ties.
         */
        public fun match(query: String, text: String): FuzzyMatch? {
            val q = query.trim().graphemes().map { it.lowercase() }
            if (q.isEmpty()) return FuzzyMatch(0, emptyList())
            val gs = text.graphemes()
            val t = gs.map { it.lowercase() }
            if (q.size > t.size) return null
            val lengthPenalty = (t.size - q.size).coerceAtMost(MAX_LENGTH_PENALTY)
            val at = indexOf(t, q)
            if (at == 0) return FuzzyMatch(PREFIX - lengthPenalty, List(q.size) { it })
            if (at > 0) {
                val bonus = if (isWordStart(gs, at)) 300 else 0
                return FuzzyMatch(SUBSTRING + bonus - at.coerceAtMost(MAX_POSITION_PENALTY) - lengthPenalty, List(q.size) { at + it })
            }
            // Greedy subsequence, preferring a word-start occurrence when one exists before the next fallback.
            val positions = ArrayList<Int>(q.size)
            var from = 0
            for (c in q) {
                var hit = -1
                var firstHit = -1
                for (i in from until t.size) {
                    if (t[i] != c) continue
                    if (firstHit < 0) firstHit = i
                    if (isWordStart(gs, i)) {
                        hit = i
                        break
                    }
                }
                if (firstHit < 0) return null
                // A word start counts only when the rest of the query still fits after it.
                if (hit < 0 || !fits(t, q, positions.size + 1, hit + 1)) hit = firstHit
                positions.add(hit)
                from = hit + 1
            }
            var score = SUBSEQUENCE - lengthPenalty - positions[0].coerceAtMost(MAX_POSITION_PENALTY)
            for ((k, p) in positions.withIndex()) {
                if (isWordStart(gs, p)) score += 30
                if (k > 0 && positions[k - 1] == p - 1) score += 20 else if (k > 0) score -= (p - positions[k - 1]).coerceAtMost(20)
            }
            // Keep the classes in separate bands: no scattered match outranks a contiguous one.
            return FuzzyMatch(score.coerceIn(1, SUBSTRING_MIN - 1), positions)
        }

        /**
         * The [items] whose [text] matches [query], best first (ties keep the original order). An empty query
         * keeps every item in its original order.
         */
        public fun <T> filter(query: String, items: List<T>, text: (T) -> String): List<Pair<T, FuzzyMatch>> =
            rank(items, { match(query, text(it)) })

        internal fun <T> rank(items: List<T>, matcher: (T) -> FuzzyMatch?): List<Pair<T, FuzzyMatch>> {
            val out = ArrayList<Pair<T, FuzzyMatch>>()
            for (item in items) matcher(item)?.let { out.add(item to it) }
            // sortedByDescending is stable, so equal scores keep the input order.
            return out.sortedByDescending { it.second.score }
        }

        private fun indexOf(t: List<String>, q: List<String>): Int {
            for (i in 0..t.size - q.size) {
                var ok = true
                for (j in q.indices) if (t[i + j] != q[j]) { ok = false; break }
                if (ok) return i
            }
            return -1
        }

        private fun fits(t: List<String>, q: List<String>, qFrom: Int, tFrom: Int): Boolean {
            var i = tFrom
            for (j in qFrom until q.size) {
                while (i < t.size && t[i] != q[j]) i++
                if (i >= t.size) return false
                i++
            }
            return true
        }

        private fun isWordStart(gs: List<String>, i: Int): Boolean {
            if (i == 0) return true
            val prev = gs[i - 1]
            val cur = gs[i]
            if (prev.isEmpty() || cur.isEmpty()) return false
            val p = prev[0]
            val c = cur[0]
            if (!p.isLetterOrDigit()) return true
            return p.isLowerCase() && c.isUpperCase()
        }
    }
}

/**
 * Draws [text] at ([x], [y]) in [style], with the graphemes at [positions] layered with [matchStyle]. Cuts the
 * text to [maxWidth] cells, ending with [ellipsis] when something was cut. Returns the cells drawn.
 */
internal fun Canvas.highlightedText(
    x: Int,
    y: Int,
    text: String,
    positions: Collection<Int>,
    style: Style,
    matchStyle: Style,
    maxWidth: Int,
    ellipsis: String,
): Int {
    if (maxWidth <= 0) return 0
    val total = text.displayWidth()
    val cut = total > maxWidth
    val limit = if (cut) (maxWidth - ellipsis.displayWidth()).coerceAtLeast(0) else maxWidth
    val marks = if (positions is Set<Int>) positions else positions.toSet()
    var cx = 0
    for ((i, g) in text.graphemes().withIndex()) {
        val w = graphemeWidth(g)
        if (cx + w > limit) break
        text(x + cx, y, g, if (i in marks) style + matchStyle else style)
        cx += w
    }
    if (cut) cx += text(x + cx, y, ellipsis, style, maxWidth - cx)
    return cx
}

/** How matched characters stand out on a row: accented normally, bold and underlined on a highlighted row. */
internal fun matchStyle(t: tessera.ui.Theme, onHighlight: Boolean): Style =
    if (onHighlight) Style(bold = true, underline = true) else t.accentStrong
