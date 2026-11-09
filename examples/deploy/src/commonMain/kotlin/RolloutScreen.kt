import tessera.core.line
import tessera.ui.Alignment
import tessera.ui.Intent
import tessera.ui.Justify
import tessera.ui.Modifier
import tessera.ui.TextAlign
import tessera.ui.Ui
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.setValue
import tessera.widgets.ButtonVariant
import tessera.widgets.ProgressStyle
import tessera.widgets.ToastState
import tessera.widgets.button
import tessera.widgets.confirmDialog
import tessera.widgets.divider
import tessera.widgets.gauge
import tessera.widgets.logView
import tessera.widgets.progressBar
import tessera.widgets.sparkline
import tessera.widgets.spinner

const val KEY_BACK = "back"

/** The second screen: step-by-step progress, live traffic, the streaming log and, once done, the way back. */
fun Ui.rolloutScreen(rollout: Rollout, toasts: ToastState, onBack: () -> Unit) {
    var confirmCancel by remember { mutableStateOf(false) }

    // `every` runs its action on a timer for as long as frames keep calling it from here: while the
    // rollout runs. Each run advances the simulation one tick and the UI is rebuilt afterwards.
    if (rollout.isRunning) every(100) { rollout.advance() }

    row(Modifier.fillHeight(), gap = 1) {
        column(Modifier.width((screen.width * 2 / 5).coerceIn(36, 52)).fillHeight()) {
            box("Plan") { stepList(rollout, onBack) }
            if (screen.height >= 30) box("Live traffic") { trafficPanel(rollout) }
            box("Release", Modifier.fillHeight()) {
                releaseSummary(rollout.config)
                if (rollout.config.notes.isNotEmpty()) {
                    divider("Change notes")
                    text(rollout.config.notes, theme.muted)
                }
            }
        }
        box("Log", Modifier.fillWidth().fillHeight(), titleRight = "${rollout.log.size} lines") {
            logView(rollout.log)
        }
    }

    // Esc means "cancel" while running (after a confirmation) and "back" when finished.
    if (rollout.isRunning) onKey("esc", "cancel deploy") { confirmCancel = true } else onKey("esc", "back") { onBack() }

    if (confirmCancel && rollout.isRunning) {
        confirmDialog(
            title = "Cancel deployment?",
            message = "The current step is stopped and ${rollout.config.service} is rolled back to $CURRENT_VERSION.",
            confirmLabel = "Cancel deploy",
            cancelLabel = "Keep going",
            intent = Intent.Danger,
            onConfirm = {
                confirmCancel = false
                rollout.cancel()
                toasts.show("Deployment cancelled, $CURRENT_VERSION keeps serving traffic", Intent.Warning)
                requestFocus(KEY_BACK)
            },
            onDismiss = { confirmCancel = false },
        )
    }
}

/** The title line of the rollout screen: what is happening, with a spinner while it happens. */
fun Ui.rolloutHeader(rollout: Rollout) {
    val c = rollout.config
    val g = theme.glyphs
    // Narrow screens keep just the clock on the right.
    val versions = "${c.region.code} ${g.dot} $CURRENT_VERSION ${g.arrowRight} $NEW_VERSION ${g.dot} "
    header((if (screen.width >= 100) versions else "") + clock(rollout.tick)) {
        when (rollout.outcome) {
            Outcome.Running -> spinner("Deploying ${c.service} to ${c.environment.name}")
            Outcome.Succeeded -> outcome(g.check, Intent.Success, "Deployed ${c.service} to ${c.environment.name}")
            Outcome.Cancelled -> outcome(g.cross, Intent.Danger, "Deployment cancelled, rolled back")
        }
    }
}

/** An icon in the [intent]'s color and a bold message; one line (cut with an ellipsis), never wrapped. */
private fun Ui.outcome(icon: String, intent: Intent, message: String) {
    text(line { span(icon, theme.intent(intent) + theme.strong); span(" $message", theme.strong) }, wrap = false)
}

/** Live numbers while traffic moves over: sparklines of recent history and two gauges. */
private fun Ui.trafficPanel(rollout: Rollout) {
    val labelWidth = 9
    fun metric(label: String, history: List<Double>, value: String, intent: Intent) {
        row(gap = 1) {
            text(label, theme.text, Modifier.width(labelWidth), wrap = false)
            sparkline(history, intent = intent)
            text(value, theme.strong, Modifier.width(8), align = TextAlign.End, wrap = false)
        }
    }
    metric("Requests", rollout.history(40, rollout::requestsAt), "${thousands(rollout.requestsAt(rollout.tick).toInt())}/s", Intent.Info)
    metric("p95", rollout.history(40, rollout::latencyAt), "${rollout.latencyAt(rollout.tick).toInt()} ms", Intent.Accent)
    // A fixed intent keeps the gauges in one color; without it they turn yellow and red as they fill up.
    gauge(rollout.trafficShare, label = NEW_VERSION, intent = Intent.Success, labelWidth = labelWidth - 1, valueWidth = 8)
    gauge(
        rollout.readyPods.toDouble(),
        max = rollout.config.replicas.toDouble(),
        label = "Ready",
        unit = "/${rollout.config.replicas}",
        intent = Intent.Success,
        labelWidth = labelWidth - 1,
        valueWidth = 8,
    )
}

/** One row per step: status icon, name, a progress bar and its time; then the overall progress. */
private fun Ui.stepList(rollout: Rollout, onBack: () -> Unit) {
    val g = theme.glyphs
    for ((i, step) in rollout.steps.withIndex()) {
        val status = rollout.status(i)
        row(gap = 1, align = Alignment.Start) {
            when (status) {
                StepStatus.Running -> spinner()
                StepStatus.Done -> text(g.check, theme.success)
                StepStatus.Failed -> text(g.cross, theme.danger)
                StepStatus.Pending -> text(g.bulletEmpty, theme.muted)
            }
            val nameStyle = when (status) {
                StepStatus.Running -> theme.strong
                StepStatus.Pending -> theme.muted
                else -> theme.text
            }
            text(step.name, nameStyle, Modifier.width(20), wrap = false)
            progressBar(
                rollout.progress(i),
                Modifier.fillWidth(),
                showPercent = false,
                style = ProgressStyle.Thin,
                intent = when (status) {
                    StepStatus.Done -> Intent.Success
                    StepStatus.Failed -> Intent.Danger
                    else -> Intent.Accent
                },
            )
            // Pending steps show their estimate (or "-" once they will never run), the others their time so far.
            val time = when {
                status != StepStatus.Pending -> clock(rollout.elapsed(i))
                rollout.isRunning -> "~${clock(step.ticks)}"
                else -> "-"
            }
            text(time, if (status == StepStatus.Pending) theme.muted else theme.text, Modifier.width(5), align = TextAlign.End, wrap = false)
        }
    }
    divider()
    progressBar(
        rollout.overall,
        label = "Overall",
        intent = when (rollout.outcome) {
            Outcome.Running -> Intent.Accent
            Outcome.Succeeded -> Intent.Success
            Outcome.Cancelled -> Intent.Danger
        },
    )
    val left = rollout.totalTicks - rollout.tick
    val status = when (rollout.outcome) {
        Outcome.Running -> "Elapsed ${clock(rollout.tick)} ${g.dot} about ${duration(left)} left"
        Outcome.Succeeded -> "Finished in ${duration(rollout.totalTicks)}"
        Outcome.Cancelled -> "Stopped after ${duration(rollout.tick)}"
    }
    text(status, theme.muted, wrap = false)
    // Once finished, the way out appears under the result (toasts never cover it there).
    if (!rollout.isRunning) {
        row(justify = Justify.End, gap = 2) {
            button("Quit") { quit() }
            button("Back to form", Modifier.key(KEY_BACK), variant = ButtonVariant.Filled, intent = Intent.Accent) { onBack() }
        }
    }
}
