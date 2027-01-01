package tessera.widgets

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import tessera.core.BorderStyle
import tessera.core.Glyphs
import tessera.core.Line
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Theme
import tessera.ui.testing.UiTester

class PanelWidgetsTest {
    private val ascii = Theme.Default.copy(glyphs = Glyphs.Ascii, borderStyle = BorderStyle.Ascii)

    private fun UiTester.line(y: Int): String = text.lines()[y]

    private fun numbered(n: Int): List<Line> = (1..n).map { Line("$it") }

    // ---- railCard ---------------------------------------------------------------------------------------

    private val seq20 = numbered(20) + Line("[exit 0 in 8ms]")

    @Test
    fun railCardFoldsTheMiddleOfALongBody() {
        val t = UiTester(60, 14) {
            railCard(
                "bash", body = seq20, subject = "seq 20", icon = "⚙", meta = listOf("8ms", "exit 0"),
                footer = Line("✓ 0B 8ms"),
            )
        }
        val expected = """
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
        """.trimIndent()
        assertEquals(expected, t.text)
        val r = t.render()
        assertEquals(Theme.Default.info.fg, r.style(0, 0).fg)
        assertEquals(Theme.Default.info.fg, r.style(0, 1).fg)
        assertEquals(Theme.Default.muted, r.style(2, 7))
        assertEquals(Theme.Default.muted, r.style(2, 13))
    }

    @Test
    fun railCardNeverFoldsAFailure() {
        val body = numbered(20) + Line("[exit 1 in 8ms]")
        val t = UiTester(60, 23) {
            railCard(
                "bash", CardPhase.Failed, body, subject = "seq 20 && exit 1", icon = "⚙",
                meta = listOf("8ms", "exit 1"), footer = Line("✗ 0B 8ms"),
            )
        }
        val lines = t.text.lines()
        assertEquals("⚙ bash seq 20 && exit 1 · 8ms · exit 1", lines[0])
        assertEquals((1..20).map { "│ $it" } + "│ [exit 1 in 8ms]" + "│ ✗ 0B 8ms", lines.drop(1))
        val r = t.render()
        assertEquals(Theme.Default.danger.fg, r.style(0, 0).fg)
        assertEquals(Theme.Default.danger.fg, r.style(0, 5).fg)
        assertEquals(Theme.Default.danger.fg, r.style(2, 22).fg)
    }

    @Test
    fun railCardFoldEdges() {
        // Hiding a single line saves nothing, so head + tail + 1 lines show whole.
        val whole = UiTester(20, 13) { railCard("t", body = numbered(12)) }
        assertEquals(listOf("t") + (1..12).map { "│ $it" }, whole.text.lines())
        val folded = UiTester(20, 13) { railCard("t", body = numbered(13)) }
        assertEquals("│ … 2 more lines", folded.line(7))
        assertEquals("│ 9", folded.line(8))
        val expanded = UiTester(20, 14) { railCard("t", body = numbered(13), expanded = true) }
        assertEquals("│ 13", expanded.line(13))
        assertEquals(CardFold(2, 2, 9), CardFold.of(13, 2, 2))
        assertEquals(CardFold(5, 0, 0), CardFold.of(5, 2, 2))
    }

    @Test
    fun railCardCustomFoldAndHint() {
        val t = UiTester(30, 6) {
            railCard("t", body = numbered(10), foldHead = 2, foldTail = 2, foldHint = { Line("+$it hidden, ctrl+o") })
        }
        assertEquals(listOf("t", "│ 1", "│ 2", "│ +6 hidden, ctrl+o", "│ 9", "│ 10"), t.text.lines())
    }

    @Test
    fun railCardPendingFollowsTheTick() {
        val t = UiTester(30, 2) {
            railCard("bash", CardPhase.Pending, subject = "sleep 5", icon = "⚙", status = "0.7s", tick = 7)
        }
        assertEquals("⚙ bash sleep 5\n⠧ 0.7s", t.text)
    }

    @Test
    fun railCardPendingSpinsOnItsOwn() {
        val t = UiTester(30, 3) { railCard("bash", CardPhase.Pending, body = listOf(Line("Compiling")), status = "1s") }
        assertEquals("⠋ Compiling", t.line(1))
        assertEquals("⠋ 1s", t.line(2))
        t.advance(80)
        assertEquals("⠙ Compiling", t.line(1))
    }

    @Test
    fun railCardReducedMotionIsStatic() {
        val t = UiTester(30, 2) {
            railCard("bash", CardPhase.Pending, subject = "sleep 30", icon = "⚙", status = "running", reducedMotion = true)
        }
        assertEquals("⚙ bash sleep 30\n⠋ running", t.text)
        assertNull(t.runtime.nextWakeup())
        t.advance(500)
        assertEquals("⠋ running", t.line(1))
    }

    @Test
    fun railCardAscii() {
        val t = UiTester(30, 6, ascii) { railCard("build", body = numbered(13), foldHead = 2, foldTail = 2, footer = Line("+ ok")) }
        assertEquals(listOf("build", "| 1", "| 2", "| ... 9 more lines", "| 12", "| 13"), t.text.lines().take(6))
        val pending = UiTester(30, 2, ascii) { railCard("build", CardPhase.Pending, status = "running", reducedMotion = true) }
        assertEquals("build\n| running", pending.text)
    }

    @Test
    fun railCardWithoutColorsKeepsTheText() {
        val build: tessera.ui.Ui.() -> Unit = {
            railCard("bash", body = seq20, subject = "seq 20", icon = "⚙", footer = Line("✓ 0B 8ms"))
        }
        val mono = UiTester(60, 14, Theme.Mono, build)
        assertEquals(UiTester(60, 14, content = build).text, mono.text)
        assertNull(mono.render().style(0, 0).fg)
    }

    @Test
    fun railCardWrapsUnderTheRailOrCuts() {
        val body = listOf(Line("abcdefghijklmnop"))
        val wrapped = UiTester(12, 3) { railCard("a-long-title-here", body = body) }
        assertEquals(listOf("a-long-titl…", "│ abcdefghij", "│ klmnop"), wrapped.text.lines())
        val cut = UiTester(12, 2) { railCard("t", body = body, wrap = false) }
        assertEquals("│ abcdefghi…", cut.line(1))
    }

    @Test
    fun railCardContentGoesBetweenBodyAndFooter() {
        val t = UiTester(30, 4) {
            railCard("edit", body = listOf(Line("ok")), footer = Line("✓ done")) { text("± a.rs  +1") }
        }
        assertEquals(listOf("edit", "│ ok", "± a.rs  +1", "│ ✓ done"), t.text.lines())
    }

    // ---- notice and banner ------------------------------------------------------------------------------

    @Test
    fun noticesTagAndHangTheirLines() {
        val t = UiTester(70, 6) {
            column {
                notice("hook `fmt` ran", tag = "[info]")
                notice("skill `deploy` skipped: bad frontmatter", Intent.Warning, tag = "[warn]")
                notice("80% of the session budget spent", Intent.Warning, tag = "[budget]")
                notice("budget exceeded: spent \$5.00 of \$5.00", Intent.Danger, tag = "✗")
                notice("compacted; earlier turns summarised as —\nEarlier: the user asked for the loop; main.rs was read.", tag = "—")
            }
        }
        val expected = """
            [info] hook `fmt` ran
            [warn] skill `deploy` skipped: bad frontmatter
            [budget] 80% of the session budget spent
            ✗ budget exceeded: spent ${'$'}5.00 of ${'$'}5.00
            — compacted; earlier turns summarised as —
              Earlier: the user asked for the loop; main.rs was read.
        """.trimIndent()
        assertEquals(expected, t.text)
        val r = t.render()
        assertEquals(Theme.Default.muted, r.style(0, 0))
        assertEquals(Theme.Default.warning.fg, r.style(0, 1).fg)
        assertEquals(Theme.Default.danger.fg, r.style(2, 3).fg)
    }

    @Test
    fun noticeWrapsUnderTheMessage() {
        val t = UiTester(12, 3) { notice("aaaa bbbb cccc", tag = "[w]") }
        assertEquals(listOf("[w] aaaa", "    bbbb", "    cccc"), t.text.lines())
    }

    @Test
    fun bannerHasAFilledBadge() {
        val message = "sandbox off (danger-full-access): shell commands run unconfined with your full access"
        val t = UiTester(90, 1) { banner(message) }
        assertEquals(" !  $message", t.text)
        val r = t.render()
        assertEquals(Theme.Default.intentFilled(Intent.Danger).bg, r.style(1, 0).bg)
        assertEquals(Theme.Default.danger.fg, r.style(4, 0).fg)
        assertEquals(true, r.style(4, 0).bold)
        assertEquals(" !  sandbox off (da…", UiTester(20, 1) { banner(message) }.text)
        assertEquals(" !  sandbox off (da...", UiTester(22, 1, ascii) { banner(message) }.text)
        val mono = UiTester(20, 1, Theme.Mono) { banner(message) }
        assertEquals(" !  sandbox off (da…", mono.text)
        assertNotEquals(mono.render().style(1, 0), mono.render().style(4, 0))
    }

    // ---- checklist --------------------------------------------------------------------------------------

    @Test
    fun checklistMarksEachRow() {
        val t = UiTester(30, 4) {
            checklist(
                listOf(
                    ChecklistItem("read the loop", CheckState.Done),
                    ChecklistItem("write cells", CheckState.Active),
                    ChecklistItem("snapshots"),
                ),
                Modifier.padding(top = 0, right = 0, bottom = 0, left = 1),
                title = "todo",
            )
        }
        assertEquals(listOf(" todo", " [x] read the loop", " [~] write cells", " [ ] snapshots"), t.text.lines())
        val r = t.render()
        assertEquals(Theme.Default.title, r.style(1, 0))
        assertEquals(Theme.Default.strong, r.style(5, 2))
        assertEquals(Theme.Default.text, r.style(5, 3))
    }

    @Test
    fun checklistWrapsAndTakesOtherMarks() {
        val t = UiTester(11, 2) { checklist(listOf(ChecklistItem("aaa bbb ccc")), marks = ChecklistMarks("✓", "▸", "○")) }
        assertEquals(listOf("○ aaa bbb", "  ccc"), t.text.lines())
    }

    // ---- statusLine -------------------------------------------------------------------------------------

    private val segments = listOf(
        StatusSegment("sonnet-5", StatusSegment.PINNED),
        StatusSegment("ctx ▰▰▰▱▱ 41%", StatusSegment.PINNED),
        StatusSegment("\$4.20/5", StatusSegment.PINNED),
        StatusSegment("workspace-write", 2),
        StatusSegment("0 tasks", 1),
        StatusSegment("cache 60%", 0),
        StatusSegment("⎇ main +12 −3", 3),
        StatusSegment.badge("default", Intent.Neutral),
    )

    private fun status(width: Int, theme: Theme = Theme.Default): String =
        UiTester(width, 1, theme) { statusLine(segments) }.text

    @Test
    fun statusLineShowsEverySegmentWhenWide() {
        assertEquals(
            "sonnet-5 · ctx ▰▰▰▱▱ 41% · \$4.20/5 · workspace-write · 0 tasks · cache 60% · ⎇ main +12 −3 · [default]",
            status(160),
        )
    }

    @Test
    fun statusLineDropsTheLowestPriorityFirst() {
        assertEquals("sonnet-5 · ctx ▰▰▰▱▱ 41% · \$4.20/5 · workspace-write · 0 tasks · ⎇ main +12 −3 · [default]", status(90))
        assertEquals("sonnet-5 · ctx ▰▰▰▱▱ 41% · \$4.20/5 · ⎇ main +12 −3 · [default]", status(62))
        assertEquals("sonnet-5 · ctx ▰▰▰▱▱ 41% · \$4.20/5 · [default]", status(50))
    }

    @Test
    fun statusLineCutsPinnedSegmentsLast() {
        assertEquals("sonnet-5 · ctx ▰▰▰▱▱ 41% · \$4.20/5 · [d…", status(40))
    }

    @Test
    fun statusLineFitDropsTheLatestOfEqualPriorities() {
        val abc = listOf(StatusSegment("aa"), StatusSegment("bb"), StatusSegment("cc"))
        assertEquals(listOf("aa", "bb"), StatusSegment.fit(abc, 7, 3).map { it.toString() })
        assertEquals(listOf("aa"), StatusSegment.fit(abc, 6, 3).map { it.toString() })
        assertEquals(12, StatusSegment.lineWidth(abc, 3))
    }

    @Test
    fun statusLineAlignsTheEndGroup() {
        val t = UiTester(20, 1) {
            statusLine(listOf(StatusSegment("left"), StatusSegment("right", side = StatusSide.End)))
        }
        assertEquals("left           right", t.text)
        // The end group keeps its place; the start group gives way.
        val tight = UiTester(8, 1) {
            statusLine(
                listOf(
                    StatusSegment("left", StatusSegment.PINNED),
                    StatusSegment("right", StatusSegment.PINNED, StatusSide.End),
                ),
            )
        }
        assertEquals("l… right", tight.text)
    }

    @Test
    fun statusLineAsciiAndColors() {
        assertEquals("sonnet-5 . ctx ▰▰▰▱▱ 41% . \$4.20/5 . [default]", status(50, ascii))
        val r = UiTester(40, 1) {
            statusLine(listOf(StatusSegment("a"), StatusSegment.badge("plan", Intent.Info, BadgeVariant.Filled)))
        }.render()
        assertEquals(Theme.Default.muted, r.style(2, 0))
        assertEquals(Theme.Default.intentFilled(Intent.Info).bg, r.style(4, 0).bg)
        assertEquals(status(50), status(50, Theme.Mono))
    }

    @Test
    fun statusLineDocsExample() {
        val docs = listOf(
            StatusSegment("sonnet-5", StatusSegment.PINNED),
            StatusSegment("ctx ▰▰▰▱▱ 41%", StatusSegment.PINNED),
            StatusSegment("workspace-write", 2),
            StatusSegment("cache 60%", 0),
            StatusSegment("⎇ main +12 −3", 3),
            StatusSegment.badge("default", Intent.Neutral),
        )
        val lines = listOf(90, 70, 55).map { w -> UiTester(w, 1) { statusLine(docs) }.text }
        assertEquals(
            listOf(
                "sonnet-5 · ctx ▰▰▰▱▱ 41% · workspace-write · cache 60% · ⎇ main +12 −3 · [default]",
                "sonnet-5 · ctx ▰▰▰▱▱ 41% · workspace-write · ⎇ main +12 −3 · [default]",
                "sonnet-5 · ctx ▰▰▰▱▱ 41% · ⎇ main +12 −3 · [default]",
            ),
            lines,
        )
    }
}
