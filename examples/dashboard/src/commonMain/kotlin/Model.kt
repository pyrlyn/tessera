import kotlin.math.roundToInt
import kotlin.math.sin
import tessera.core.Line
import tessera.core.line
import tessera.ui.Intent
import tessera.ui.Theme
import tessera.widgets.LogLevel
import tessera.widgets.LogState

// The dashboard's state lives in plain Kotlin classes, kept across frames with `remember { Dashboard(theme) }`.
// Colors are given as an [Intent] or taken from the [Theme] (never hard-coded), so the same data looks right
// in color, in --mono and with --ascii glyphs.
//
// All "live" numbers are derived from [Dashboard.tick] (advanced by `every(1000)`), never from a random
// generator, so headless snapshots are reproducible.

/** A shell session: one tab in the top bar and one row in the Sessions panel. */
class Session(
    val name: String,
    val kind: String,
    /** Color of the connection dot, or null for no dot. */
    val dot: Intent?,
    /** Shown above the scrollback. */
    val cwd: String,
    val blocks: MutableList<Block>,
    /** The repository state for the context chips, or null outside a git checkout. */
    val git: GitState? = null,
) {
    /** The last path segment of [cwd] (`orbit-api`, `deploy@prod-eu-1:~`). */
    val dirName: String get() = cwd.substringAfterLast('/')

    /** [cwd] without [dirName] (`~/projects/`), or "" when it has no slash. */
    val parentDir: String get() = cwd.removeSuffix(dirName)
}

enum class BlockStatus { Ok, Failed, Running, Stopped }

/**
 * One command and its output in a session's scrollback. [body] builds the styled lines when the UI is drawn,
 * because styles come from the theme.
 */
class Block(
    val command: String,
    val status: BlockStatus,
    /** Duration and time shown at the right end of the title. */
    val meta: (Theme) -> Line,
    /** True for the block of the running dev server, which shows a live log instead of [body]. */
    val isDevServer: Boolean = false,
    val body: (Theme) -> List<Line>,
)

enum class RunState { Ok, Failed, Never, Running }

class Workflow(val name: String, var state: RunState, /** Clock second of the last run, or null for never. */ var lastRunAt: Long?) {
    var runningSince: Long = 0
}

class HistoryEntry(val command: String, /** Clock second at which it ran. */ val at: Long)

class Port(val port: Int, val name: String, val pid: Int?, val process: String)

class Process(val pid: Int, val name: String, private val baseCpu: Double, val memory: String) {
    /** CPU usage for the given tick: the base value with a slow, deterministic wobble. */
    fun cpu(tick: Long): Double {
        if (baseCpu < 0.05) return baseCpu
        val phase = (pid % 7).toDouble()
        val wobble = 1.0 + 0.35 * (sin(tick * 0.9 + phase) - sin(phase))
        return ((baseCpu * wobble) * 10).roundToInt() / 10.0
    }
}

/** A request served by the dev server, replayed in a loop to make the log move. */
class ApiCall(val method: String, val path: String, val status: Int, val millis: Int)

/** A completion offered by the prompt; [source] is "history", or what the agent looked at ("diff"). */
class Suggestion(val text: String, val source: String, val fromAgent: Boolean = false)

/** Everything the dashboard shows. */
class Dashboard(private val theme: Theme) {
    // Separators come from the theme's glyphs, so `--ascii` shows "." and "->" instead of "·" and "→".
    private val dot = theme.glyphs.dot
    private val arrow = theme.glyphs.arrowRight

    /** Seconds since the app started; advanced by [tick]. */
    var tick: Long = 0
        private set

    /** Wall clock at start: 14:30:19. */
    private val startClock = 14 * 3600L + 30 * 60 + 19

    val clockSeconds: Long get() = startClock + tick

    // ---- sessions ------------------------------------------------------------------------------------------

    val sessions: MutableList<Session> = demoSessions()

    val lastRun: LastRun = LastRun()

    // ---- dev server (the live block in orbit-api) ------------------------------------------------------------

    var devRunning: Boolean = true
        private set

    /** Seconds the dev server has been up. */
    var devUptime: Long = 42
        private set

    /** Requests logged by the dev server, shown in the "pnpm dev" block. */
    val devLog: LogState = LogState(maxLines = 500).apply {
        for (call in API_CALLS.take(4)) append(apiLine(call, theme))
    }

    private var nextCall = 4

    // ---- sidebar --------------------------------------------------------------------------------------------

    val workflows: List<Workflow> = listOf(
        Workflow("deploy:staging", RunState.Ok, startClock - 2 * 3600),
        Workflow("db:migrate", RunState.Ok, startClock - 26 * 3600),
        Workflow("seed:test", RunState.Failed, startClock - 3 * 86400),
        Workflow("rotate:keys", RunState.Never, null),
    )

    val history: MutableList<HistoryEntry> = mutableListOf(
        HistoryEntry("pnpm dev", startClock - 42),
        HistoryEntry("pnpm test", startClock - 82),
        HistoryEntry("git status -sb", startClock - 128),
        HistoryEntry("docker compose up -d", startClock - 480),
        HistoryEntry("psql \$DATABASE_URL", startClock - 900),
    )

    val ports: List<Port> = listOf(
        Port(5173, "vite", 48211, "node"),
        Port(5432, "postgres", 1187, "postgres"),
        Port(6379, "redis", 1204, "redis-server"),
        Port(8080, "api $dot docker", 902, "dockerd"),
        Port(9229, "inspector", null, "node --inspect"),
    )

    fun isListening(port: Port): Boolean = when (port.port) {
        5173 -> devRunning
        9229 -> false
        else -> true
    }

    /** Seconds the `docker logs` job has been running. */
    val dockerLogsUptime: Long get() = 12 * 60 + 10 + tick

    // ---- monitor --------------------------------------------------------------------------------------------

    /** Total CPU over the last 20 samples, oldest first. */
    val cpuHistory: MutableList<Double> =
        mutableListOf(30, 26, 41, 52, 47, 35, 44, 58, 63, 49, 40, 31, 45, 54, 61, 78, 66, 48, 42, 38).map { it.toDouble() }.toMutableList()

    private val coreBase = listOf(62, 41, 28, 87, 19, 33, 47, 22)

    /** Per-core usage in percent. */
    val cores: List<Int>
        get() = coreBase.mapIndexed { i, base ->
            (base + 12 * (sin(tick * 0.6 + i * 1.7) - sin(i * 1.7))).roundToInt().coerceIn(2, 99)
        }

    val memoryUsed: Double get() = round1(11.2 + 0.6 * sin(tick * 0.25))
    val memoryCache: Double get() = round1(5.8 - 0.3 * sin(tick * 0.25))
    val memorySwap: Double = 1.9
    val memoryTotal: Double = 32.0

    /** Download and upload rates in KB/s, oldest first. */
    val netDown: MutableList<Double> =
        listOf(2, 3, 3, 4, 6, 5, 7, 6, 8, 7, 5, 4, 5, 6, 7, 6, 5, 4, 6, 7, 8, 6, 5, 6, 7, 5, 6, 7).map { it * 345.0 }.toMutableList()
    val netUp: MutableList<Double> =
        listOf(1, 1, 2, 1, 3, 2, 2, 3, 2, 4, 3, 2, 2, 3, 4, 3, 2, 2, 3, 2, 4, 5, 3, 2, 3, 3, 4, 3).map { it * 104.0 }.toMutableList()

    val processes: MutableList<Process> = mutableListOf(
        Process(48211, "node $dot vite", 23.4, "412M"),
        Process(1187, "postgres", 8.1, "1.2G"),
        Process(902, "dockerd", 4.7, "620M"),
        Process(48230, "esbuild", 2.9, "96M"),
        Process(1204, "redis-server", 1.2, "84M"),
        Process(47790, "zsh", 0.3, "6M"),
        Process(3321, "ssh", 0.1, "9M"),
        Process(1, "launchd", 0.0, "22M"),
    )

    val load: List<Double> get() = listOf(1.84, 1.62, 1.40).mapIndexed { i, v -> round2(v + 0.2 * sin(tick * 0.1 / (i + 1))) }

    /** Uptime in minutes. */
    val uptimeMinutes: Long get() = 6 * 1440 + 4 * 60 + 12 + tick / 60

    val diskUsed: Int = 312
    val diskTotal: Int = 512

    /** Operations log shown in the Monitor's "Logs" tab. */
    val opsLog: LogState = LogState(maxLines = 500).apply {
        append(LogLevel.Ok, "12:31:02  deploy:staging finished in 1m 48s")
        append(LogLevel.Info, "13:05:40  redis  saved snapshot (84 MB)")
        append(LogLevel.Warn, "14:02:44  postgres  slow query 1.8s on invoices")
        append(LogLevel.Info, "14:29:37  vite  dev server ready in 312 ms")
        append(LogLevel.Warn, "14:29:59  api  GET /v1/customers/cus_8fK2 $arrow 404")
    }

    // ---- simulation -----------------------------------------------------------------------------------------

    /** Advances the simulation by one second. */
    fun tick() {
        tick++
        cpuHistory.removeAt(0)
        cpuHistory.add(cores.average().roundToInt().toDouble())
        netDown.removeAt(0)
        netDown.add((2100 + 700 * sin(tick * 0.8) + 300 * sin(tick * 2.3)).coerceAtLeast(200.0))
        netUp.removeAt(0)
        netUp.add((300 + 120 * sin(tick * 1.1 + 1)).coerceAtLeast(40.0))

        if (devRunning) {
            devUptime++
            val call = API_CALLS[nextCall % API_CALLS.size]
            nextCall++
            devLog.append(apiLine(call, theme))
            if (call.status >= 400) {
                val level = if (call.status >= 500) LogLevel.Error else LogLevel.Warn
                opsLog.append(level, "${clock(clockSeconds)}  api  ${call.method} ${call.path} $arrow ${call.status}")
            }
        }
        for (w in workflows) {
            if (w.state == RunState.Running && tick - w.runningSince >= WORKFLOW_SECONDS) finishWorkflow(w)
        }
        if (tick % 15 == 0L) opsLog.append(LogLevel.Info, "${clock(clockSeconds)}  redis  expired ${(tick % 7) + 1}.2k keys")
    }

    fun stopDevServer() {
        if (!devRunning) return
        devRunning = false
        devLog.append(Line("^C", theme.muted))
        devLog.append(Line("[vite] server stopped after ${duration(devUptime)}", theme.warning))
        opsLog.append(LogLevel.Warn, "${clock(clockSeconds)}  vite  dev server stopped (SIGINT)")
    }

    fun startDevServer() {
        if (devRunning) return
        devRunning = true
        devUptime = 0
        devLog.append(line { span("VITE", theme.accentStrong); span(" v6.0.3  restarted, ready in 287 ms") })
        opsLog.append(LogLevel.Ok, "${clock(clockSeconds)}  vite  dev server restarted")
    }

    /** Pending notifications for the UI to show as toasts. */
    val notices: MutableList<Pair<String, Intent>> = mutableListOf()

    fun runWorkflow(w: Workflow) {
        if (w.state == RunState.Running) return
        w.state = RunState.Running
        w.runningSince = tick
        opsLog.append(LogLevel.Info, "${clock(clockSeconds)}  ${w.name}  started")
    }

    private fun finishWorkflow(w: Workflow) {
        w.state = RunState.Ok
        w.lastRunAt = clockSeconds
        opsLog.append(LogLevel.Ok, "${clock(clockSeconds)}  ${w.name}  finished in ${WORKFLOW_SECONDS}s")
        notices.add("${w.name} finished" to Intent.Success)
    }

    /** Seconds since the workflow last ran, for its age label. */
    fun age(w: Workflow): Long? = w.lastRunAt?.let { clockSeconds - it }

    fun killProcess(p: Process) {
        processes.remove(p)
        opsLog.append(LogLevel.Warn, "${clock(clockSeconds)}  kill  sent SIGTERM to ${p.pid} (${p.name})")
        notices.add("Sent SIGTERM to ${p.pid} ${p.name}" to Intent.Warning)
    }

    private companion object {
        const val WORKFLOW_SECONDS = 4L
    }
}

// ---- formatting helpers -------------------------------------------------------------------------------------

fun round1(v: Double): Double = (v * 10).roundToInt() / 10.0
fun round2(v: Double): Double = (v * 100).roundToInt() / 100.0

/** `14:30:19`, or `14:30` without seconds. */
fun clock(seconds: Long, withSeconds: Boolean = true): String {
    val h = (seconds / 3600) % 24
    val m = (seconds / 60) % 60
    val s = seconds % 60
    val hm = "${two(h)}:${two(m)}"
    return if (withSeconds) "$hm:${two(s)}" else hm
}

/** `00:42` style minutes and seconds. */
fun duration(seconds: Long): String = "${two(seconds / 60)}:${two(seconds % 60)}"

/** A compact age: `now`, `5m`, `2h`, `3d`. */
fun age(seconds: Long?): String = when {
    seconds == null -> "never"
    seconds < 60 -> "now"
    seconds < 3600 -> "${seconds / 60}m"
    seconds < 86400 -> "${seconds / 3600}h"
    else -> "${seconds / 86400}d"
}

/** A network rate given in KB/s: `312 KB/s` or `2.4 MB/s`. */
fun rate(kbPerSecond: Double): String =
    if (kbPerSecond >= 1000) "${round1(kbPerSecond / 1000)} MB/s" else "${kbPerSecond.roundToInt()} KB/s"

private fun two(n: Long): String = n.toString().padStart(2, '0')

// ---- demo data ----------------------------------------------------------------------------------------------

val API_CALLS: List<ApiCall> = listOf(
    ApiCall("GET", "/v1/invoices", 200, 18),
    ApiCall("POST", "/v1/invoices/inv_42/pdf", 201, 96),
    ApiCall("POST", "/v1/webhooks/stripe", 200, 42),
    ApiCall("GET", "/v1/customers/cus_8fK2", 404, 6),
    ApiCall("GET", "/v1/invoices?status=open", 200, 22),
    ApiCall("GET", "/v1/customers/cus_3Lq9", 200, 14),
    ApiCall("PUT", "/v1/invoices/inv_43", 200, 31),
    ApiCall("POST", "/v1/payments/intents", 201, 128),
    ApiCall("GET", "/healthz", 200, 1),
    ApiCall("GET", "/v1/invoices/inv_42/pdf", 200, 54),
    ApiCall("GET", "/v1/customers/cus_8fK2", 404, 5),
    ApiCall("POST", "/v1/webhooks/stripe", 500, 212),
)

/** The dev server's request line: `[api] GET  /v1/invoices   200  18ms`, the status colored by outcome. */
fun apiLine(call: ApiCall, theme: Theme): Line = line {
    span("[api] ", theme.muted)
    span("${call.method.padEnd(4)} ${call.path.padEnd(28)}")
    val statusStyle = if (call.status >= 400) theme.danger + theme.strong else theme.success
    span(call.status.toString(), statusStyle)
    span("${call.millis}ms".padStart(6), theme.muted)
}

val SUGGESTIONS: List<Suggestion> = listOf(
    Suggestion("git commit -m \"feat(billing): add invoice PDF export\"", "diff", fromAgent = true),
    Suggestion("git commit --amend --no-edit", "history"),
    Suggestion("git commit -am \"wip\"", "history"),
    Suggestion("git status -sb", "history"),
    Suggestion("git push -u origin feat/billing-v2", "branch", fromAgent = true),
    Suggestion("pnpm test --filter @orbit/api", "history"),
    Suggestion("pnpm dev", "history"),
    Suggestion("docker compose up -d", "history"),
    Suggestion("psql \$DATABASE_URL", "history"),
)

val AGENT_PROMPTS: List<String> = listOf("why 404 for cus_8fK2?", "add pdf_url migration", "summarize test run")
