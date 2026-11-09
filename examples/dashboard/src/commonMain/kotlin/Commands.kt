import tessera.core.Line
import tessera.core.line
import tessera.ui.Intent
import tessera.ui.Theme

// The scrollback of each session and the few commands this demo "runs". Output is canned and
// deterministic; a block's lines are built from the theme when drawn.

/** Git state shown in the context chips under the scrollback. */
class GitState(var branch: String = "feat/billing-v2", var ahead: Int = 2, var dirty: Int = 3)

/** Result of the last command, shown at the right of the context chips. */
class LastRun(var exitCode: Int = 0, var duration: String = "4.21s")

private fun meta(duration: String, at: String): (Theme) -> Line = { t -> Line("$duration ${t.glyphs.dot} $at", t.muted) }

fun demoSessions(): MutableList<Session> = mutableListOf(
    Session("orbit-api", "zsh", null, "~/projects/orbit-api", orbitBlocks(), GitState()),
    Session("prod-eu-1", "ssh", Intent.Success, "deploy@prod-eu-1:~", prodBlocks()),
    Session("staging-db", "psql", Intent.Warning, "orbit_staging", stagingBlocks()),
    Session("worker-logs", "tail", null, "~/projects/orbit-worker", workerBlocks(), GitState("main", ahead = 0, dirty = 0)),
)

private fun orbitBlocks(): MutableList<Block> = mutableListOf(
    Block("git status -sb", BlockStatus.Ok, meta("0.08s", "14:28:51")) { t ->
        listOf(
            line {
                span("## ", t.strong)
                span("feat/billing-v2", t.strong)
                span("...origin/feat/billing-v2 ", t.muted)
                span("[ahead 2]", t.success)
            },
            line { span(" M ", t.warning); span("src/billing/invoice.ts") },
            line { span(" M ", t.warning); span("src/billing/stripe.ts") },
            line { span("?? ", t.info); span("src/billing/__tests__/pdf-export.test.ts") },
        )
    },
    Block(
        "pnpm test --filter @orbit/api",
        BlockStatus.Ok,
        meta = { t -> line { span("128 passed", t.success + t.strong); span(" ${t.glyphs.dot} 4.21s ${t.glyphs.dot} 14:29:37", t.muted) } },
    ) { t ->
        val files = listOf(
            Triple("billing/invoice.test.ts", "(24 tests)", "312ms"),
            Triple("billing/pdf-export.test.ts", "(9 tests)", "488ms"),
            Triple("webhooks/stripe.test.ts", "(31 tests)", "441ms"),
        )
        files.map { (file, tests, time) ->
            line {
                span("${t.glyphs.check} ", t.success)
                span(file.padEnd(30))
                span(tests.padEnd(12), t.muted)
                span(time, t.muted)
            }
        } + listOf(
            Line("  ${t.glyphs.ellipsis} 9 more files", t.muted),
            line {
                span(" Test Files  ", t.strong)
                span("12 passed", t.success)
                span(" (12)", t.muted)
                span("    Tests  ", t.strong)
                span("128 passed", t.success)
                span(" (128)", t.muted)
            },
        )
    },
    Block("pnpm dev", BlockStatus.Running, meta = { Line.Empty }, isDevServer = true) { emptyList() },
)

private fun prodBlocks(): MutableList<Block> = mutableListOf(
    Block("uptime", BlockStatus.Ok, meta("0.01s", "14:12:03")) {
        listOf(Line(" 14:12:03 up 41 days,  3:12,  2 users,  load average: 0.42, 0.51, 0.48"))
    },
    Block("systemctl status orbit-api --no-pager", BlockStatus.Ok, meta("0.05s", "14:12:20")) { t ->
        listOf(
            line { span("${t.glyphs.bullet} ", t.success); span("orbit-api.service", t.strong); span(" - Orbit API") },
            line { span("     Loaded: ", t.muted); span("loaded (/etc/systemd/system/orbit-api.service; enabled)") },
            line { span("     Active: ", t.muted); span("active (running)", t.success + t.strong); span(" since Mon 2026-11-02 09:14:07 UTC") },
            line { span("   Main PID: ", t.muted); span("2214 (node)") },
            line { span("     Memory: ", t.muted); span("384.2M") },
        )
    },
)

private fun stagingBlocks(): MutableList<Block> = mutableListOf(
    Block("select status, count(*) from invoices group by 1;", BlockStatus.Ok, meta("3.2ms", "14:18:44")) { t ->
        listOf(
            Line(" status  | count ", t.strong),
            Line("---------+-------", t.muted),
            Line(" draft   |   214 "),
            Line(" open    |  1873 "),
            Line(" paid    | 12408 "),
            Line(" void    |    37 "),
            Line("(4 rows)", t.muted),
        )
    },
)

private fun workerBlocks(): MutableList<Block> = mutableListOf(
    Block("tail -n 4 logs/worker.log", BlockStatus.Ok, meta("0.00s", "14:30:08")) { t ->
        listOf(
            line { span("14:29:58 ", t.muted); span("INFO ", t.info); span(" pdf.render   inv_42 rendered in 812ms") },
            line { span("14:30:02 ", t.muted); span("INFO ", t.info); span(" mail.send    receipt sent to billing@acme.io") },
            line { span("14:30:05 ", t.muted); span("WARN ", t.warning); span(" stripe.sync  rate limited, retrying in 2s") },
            line { span("14:30:07 ", t.muted); span("INFO ", t.info); span(" stripe.sync  synced 48 events") },
        )
    },
)

/**
 * "Runs" [command] in [session]: appends a block with canned output and records it in the history.
 * Lines starting with `#` are questions for the agent.
 */
fun Dashboard.run(session: Session, command: String) {
    val cmd = command.trim()
    if (cmd.isEmpty()) return
    if (cmd == "clear") {
        session.blocks.retainAll { it.isDevServer }
        return
    }
    history.add(0, HistoryEntry(cmd, clockSeconds))
    val at = clock(clockSeconds)
    val git = session.git
    val block = when {
        cmd.startsWith("#") -> agentAnswer(cmd.removePrefix("#").trim(), at)
        cmd.startsWith("git ") && git == null -> Block(cmd, BlockStatus.Failed, meta("0.00s", at)) { t ->
            listOf(Line("fatal: not a git repository (or any of the parent directories): .git", t.danger))
        }
        // The remaining commands only exist in the project checkouts.
        git == null -> unknownCommand(cmd, at)
        cmd.startsWith("git commit") -> {
            val message = Regex("-m \"([^\"]*)\"").find(cmd)?.groupValues?.get(1) ?: "wip"
            git.ahead++
            git.dirty = 0
            Block(cmd, BlockStatus.Ok, meta("0.21s", at)) { t ->
                listOf(
                    line { span("[${git.branch} ", t.muted); span("4e1c9a2", t.warning); span("] ", t.muted); span(message) },
                    line {
                        span(" 3 files changed, ")
                        span("214 insertions(+)", t.success)
                        span(", ")
                        span("12 deletions(-)", t.danger)
                    },
                )
            }
        }
        cmd.startsWith("git push") -> {
            git.ahead = 0
            Block(cmd, BlockStatus.Ok, meta("1.38s", at)) { t ->
                listOf(
                    Line("To github.com:orbit/orbit-api.git", t.muted),
                    Line("   9c41e0b..4e1c9a2  feat/billing-v2 -> feat/billing-v2"),
                )
            }
        }
        cmd.startsWith("git status") -> Block(cmd, BlockStatus.Ok, meta("0.07s", at)) { t ->
            listOf(
                line {
                    span("## ${git.branch}", t.strong)
                    span("...origin/${git.branch}", t.muted)
                    if (git.ahead > 0) span(" [ahead ${git.ahead}]", t.success)
                },
            ) + if (git.dirty == 0) listOf(Line("nothing to commit, working tree clean", t.muted)) else emptyList()
        }
        cmd == "pnpm dev" -> {
            startDevServer()
            Block(cmd, BlockStatus.Ok, meta("0.29s", at)) { t -> listOf(Line("dev server restarted in the block above", t.muted)) }
        }
        else -> unknownCommand(cmd, at)
    }
    session.blocks.add(block)
    lastRun.exitCode = if (block.status == BlockStatus.Failed) 127 else 0
    lastRun.duration = if (block.status == BlockStatus.Failed) "0.00s" else "0.21s"
}

private fun unknownCommand(cmd: String, at: String): Block = Block(cmd, BlockStatus.Failed, meta("0.00s", at)) { t ->
    listOf(
        Line("zsh: command not found: ${cmd.substringBefore(' ')}", t.danger),
        Line("(this demo knows git status, git commit, git push, pnpm dev, clear and # questions)", t.muted),
    )
}

private fun agentAnswer(question: String, at: String): Block {
    val answer = when {
        "404" in question -> listOf(
            "cus_8fK2 exists in prod but not in your local seed: seed:test failed 3d ago,",
            "so the customers table stops at cus_7zQ1. Run the seed:test workflow (F5),",
            "then retry GET /v1/customers/cus_8fK2.",
        )
        "migration" in question -> listOf(
            "Suggested migration 0042_invoice_pdf_url.sql:",
            "  alter table invoices add column pdf_url text;",
            "  create index invoices_pdf_url_idx on invoices (pdf_url);",
        )
        "test" in question -> listOf(
            "128 tests in 12 files passed in 4.21s. The slowest file is",
            "billing/pdf-export.test.ts (488ms); no flaky tests in the last 20 runs.",
        )
        else -> listOf("I looked at the open blocks but found nothing about \"$question\".")
    }
    return Block("# $question", BlockStatus.Ok, meta("agent", at)) { _ ->
        answer.map { Line(it) }
    }
}
