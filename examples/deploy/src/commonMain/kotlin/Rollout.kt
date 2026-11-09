import kotlin.math.sin
import tessera.core.Line
import tessera.core.Span
import tessera.ui.Theme
import tessera.widgets.LogLevel
import tessera.widgets.LogState

// A scripted, deterministic deployment. One tick is one simulated second; the rollout screen advances it
// with `every(100)`, so the demo runs ten times faster than a real deploy, and snapshots taken after the
// same `--wait` always look the same.

/** A log line a step prints, [at] a fraction (0.0 until 1.0) of the way through it. */
class Message(val at: Double, val level: LogLevel, val text: String)

enum class StepKind { Build, Push, Migrate, ScaleUp, Canary, Health, ShiftTraffic, Notify }

/** One step of the plan: its name, how many ticks it takes and what it logs on the way. */
class Step(val kind: StepKind, val name: String, val ticks: Int, val messages: List<Message>)

/** Spreads [lines] evenly over a step. */
private fun spread(vararg lines: Pair<LogLevel, String>): List<Message> =
    lines.mapIndexed { i, (level, text) -> Message(i.toDouble() / lines.size, level, text) }

private val podSuffixes = listOf(
    "x2kqp", "m7fzt", "c4hwd", "p9rnb", "t3vjl", "h8sxe", "q5gmw", "b6tdy", "n2czk", "w7lfa", "r4mjp", "k9bsu",
)

/** The steps a deployment of [c] runs; optional ones depend on the form's flags. */
fun planFor(c: DeployConfig): List<Step> = buildList {
    val s = c.service
    add(
        Step(
            StepKind.Build, "Build image", 34,
            spread(
                LogLevel.Info to "Building $s from main @ $COMMIT",
                LogLevel.Debug to "Step 4/11 : COPY build/libs/$s.jar /app/",
                LogLevel.Debug to "Step 9/11 : RUN ./healthcheck --self-test",
                LogLevel.Info to "Image built: sha256:9c1e04b7 (214 MB)",
            ),
        ),
    )
    add(
        Step(
            StepKind.Push, "Push to registry", 16,
            spread(
                LogLevel.Info to "Pushing registry.acme.dev/$s:$NEW_VERSION",
                LogLevel.Debug to "4 layers pushed, 3 already present",
            ),
        ),
    )
    if (c.migrations) {
        add(
            Step(
                StepKind.Migrate, "Run migrations", 22,
                spread(
                    LogLevel.Info to "Connecting to orders-db (primary, ${c.region.code})",
                    LogLevel.Info to "Applying V48__add_wallet_tokens.sql",
                    LogLevel.Info to "Applying V49__fix_tax_rounding.sql",
                    LogLevel.Debug to "Schema is at version 49",
                ),
            ),
        )
    }
    val pods = (0 until c.replicas).map {
        LogLevel.Debug to "Pod $s-7d9f4-${podSuffixes[it % podSuffixes.size]} ready on node ip-10-0-${12 + it}-7"
    }
    add(
        Step(
            StepKind.ScaleUp, "Roll out ${replicas(c.replicas)}", 10 + 6 * c.replicas,
            spread(LogLevel.Info to "Scaling ${c.environment.cluster}/$s to ${c.replicas} (max surge 25%)", *pods.toTypedArray()),
        ),
    )
    if (c.canary) {
        add(
            Step(
                StepKind.Canary, "Canary at 10%", 40,
                spread(
                    LogLevel.Info to "Routing 10% of traffic to $NEW_VERSION",
                    LogLevel.Debug to "Error rate 0.03% (budget 1.00%)",
                    LogLevel.Warn to "Slow request: POST /cart/checkout took 1.9 s",
                    LogLevel.Debug to "p95 latency 184 ms (baseline 179 ms)",
                    LogLevel.Info to "Canary healthy, promoting",
                ),
            ),
        )
    }
    add(
        Step(
            StepKind.Health, "Health checks", 18,
            spread(
                LogLevel.Info to "GET ${c.healthPath}: 200 in 11 ms",
                LogLevel.Info to "Smoke tests: 14 of 14 passed",
            ),
        ),
    )
    add(
        Step(
            StepKind.ShiftTraffic, "Shift traffic", 14,
            spread(
                LogLevel.Info to "Routing 100% of traffic to $NEW_VERSION",
                LogLevel.Debug to "Draining $CURRENT_VERSION pods (30 s grace period)",
            ),
        ),
    )
    if (c.notify) add(Step(StepKind.Notify, "Notify #deploys", 5, spread(LogLevel.Info to "Posted release notes to Slack #deploys")))
}

enum class StepStatus { Pending, Running, Done, Failed }

enum class Outcome { Running, Succeeded, Cancelled }

/**
 * A running deployment: which tick it is at, the status of every step and the log. [advance] moves it one
 * tick forward; [onFinish] runs once when it succeeds.
 */
class Rollout(val config: DeployConfig, private val theme: Theme, private val onFinish: (Rollout) -> Unit) {
    val steps: List<Step> = planFor(config)
    val log = LogState(maxLines = 500)

    /** Tick at which each step starts. */
    private val starts: List<Int> = steps.runningFold(0) { at, step -> at + step.ticks }.dropLast(1)

    val totalTicks: Int = steps.sumOf { it.ticks }

    var tick: Int = 0
        private set

    var outcome: Outcome = Outcome.Running
        private set

    /** The step that failed or was cancelled, if any. */
    private var stoppedAt: Int = -1

    val isRunning: Boolean get() = outcome == Outcome.Running

    init {
        write(LogLevel.Info, "Deploy #1287 of ${config.service} $NEW_VERSION to ${config.environment.name}")
        emitMessages()
    }

    fun status(i: Int): StepStatus {
        val start = starts[i]
        return when {
            i == stoppedAt -> StepStatus.Failed
            tick >= start + steps[i].ticks -> StepStatus.Done
            tick >= start && isRunning -> StepStatus.Running
            else -> StepStatus.Pending
        }
    }

    /** How far step [i] got, 0.0..1.0. */
    fun progress(i: Int): Double = ((tick - starts[i]).toDouble() / steps[i].ticks).coerceIn(0.0, 1.0)

    /** Ticks step [i] has been running (or took). */
    fun elapsed(i: Int): Int = (tick - starts[i]).coerceIn(0, steps[i].ticks)

    val overall: Double get() = tick.toDouble() / totalTicks

    val current: Int get() = starts.indexOfLast { it <= tick }.coerceAtMost(steps.lastIndex)

    fun advance() {
        if (!isRunning) return
        tick++
        // A step that ends on this tick reports its time before the next one starts talking.
        val ended = starts.indices.firstOrNull { starts[it] + steps[it].ticks == tick }
        if (ended != null) write(LogLevel.Ok, "${steps[ended].name} finished in ${duration(steps[ended].ticks)}")
        if (tick >= totalTicks) {
            outcome = Outcome.Succeeded
            write(LogLevel.Ok, "${config.service} $NEW_VERSION is live in ${config.environment.name}")
            onFinish(this)
        } else {
            emitMessages()
        }
    }

    // ---- live metrics, all derived from the tick so they are deterministic ----

    private fun indexOf(kind: StepKind): Int = steps.indexOfFirst { it.kind == kind }

    /** Percent of traffic served by the new version: 10% during the canary, then shifted to 100%. */
    val trafficShare: Double
        get() {
            if (outcome == Outcome.Cancelled) return 0.0
            val shift = indexOf(StepKind.ShiftTraffic)
            val canary = indexOf(StepKind.Canary)
            val base = if (canary >= 0 && status(canary) != StepStatus.Pending) 10.0 else 0.0
            return base + (100.0 - base) * progress(shift)
        }

    /** New pods that passed their readiness probe. */
    val readyPods: Int
        get() = if (outcome == Outcome.Cancelled) 0 else (progress(indexOf(StepKind.ScaleUp)) * config.replicas).toInt()

    /** Requests per second at tick [t]: two overlapping waves around 1,200. */
    fun requestsAt(t: Int): Double = 1200 + 140 * sin(t * 0.21) + 55 * sin(t * 0.77 + 1)

    /** p95 latency in ms at tick [t]; a little bump while the canary warms up. */
    fun latencyAt(t: Int): Double {
        val canary = indexOf(StepKind.Canary)
        val warmup = canary >= 0 && t in starts[canary] until starts[canary] + 12
        return 178 + 6 * sin(t * 0.5) + 3 * sin(t * 1.3) + if (warmup) 14.0 else 0.0
    }

    /** The last [n] values of [metric], oldest first. */
    fun history(n: Int, metric: (Int) -> Double): List<Double> = (tick - n + 1..tick).map(metric)

    /** Stops after the current tick and rolls back. */
    fun cancel() {
        if (!isRunning) return
        stoppedAt = current
        outcome = Outcome.Cancelled
        write(LogLevel.Warn, "Cancelled by user during \"${steps[stoppedAt].name}\"")
        write(LogLevel.Info, "Rolling back to $CURRENT_VERSION")
        write(LogLevel.Ok, "Rollback complete, $CURRENT_VERSION is serving traffic")
    }

    private fun emitMessages() {
        for ((i, step) in steps.withIndex()) {
            for (m in step.messages) {
                if (starts[i] + (m.at * step.ticks).toInt() == tick) write(m.level, m.text)
            }
        }
    }

    /** Log lines start with the simulated time in the muted style. */
    private fun write(level: LogLevel, text: String) {
        log.append(level, Line(listOf(Span(clock(tick) + " ", theme.muted), Span(text))))
    }
}
