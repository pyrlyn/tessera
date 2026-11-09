import kotlin.math.round
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.widgets.BadgeVariant
import tessera.widgets.ProgressStyle
import tessera.widgets.SpinnerStyle
import tessera.widgets.badge
import tessera.widgets.barChart
import tessera.widgets.divider
import tessera.widgets.gauge
import tessera.widgets.progressBar
import tessera.widgets.sparkline
import tessera.widgets.spinner

/** Tab 3: progress, gauges, charts, spinners and badges, animated by the gallery's tick counter. */
fun Ui.chartsTab(s: GalleryState) {
    panels {
        section {
            progress(s)
            gauges(s)
            statusIndicators()
        }
        section {
            sparklines(s)
            verticalBars()
        }
        section {
            horizontalBars()
        }
    }
}

private fun Ui.progress(s: GalleryState) = box("Progress bars", gap = 1) {
    // Labels padded to one width line the tracks up.
    // A download that restarts every 20 seconds.
    val download = (s.tick % 40) / 40.0
    progressBar(download, label = "Download")
    progressBar(0.62, label = "Build   ", style = ProgressStyle.Thin, intent = Intent.Info)
    progressBar(1.0, label = "Tests   ", intent = Intent.Success)
    progressBar(0.27, label = "Upload  ", showPercent = false, intent = Intent.Danger)
    // null = indeterminate: a segment moves back and forth.
    progressBar(null, label = "Waiting ", style = ProgressStyle.Thin, intent = Intent.Warning)
}

private fun Ui.gauges(s: GalleryState) = box("Gauges") {
    // Same label and value widths line the tracks up; thresholds color them green, yellow, red.
    val cpu = round(waveNow(s.tick, base = 45.0, amplitude = 25.0))
    gauge(cpu, label = "CPU", labelWidth = 5, valueWidth = 6)
    gauge(11.4, max = 16.0, label = "Mem", unit = "G", labelWidth = 5, valueWidth = 6)
    gauge(463.0, max = 512.0, label = "Disk", unit = "G", labelWidth = 5, valueWidth = 6)
    gauge(71.0, label = "Temp", unit = "C", labelWidth = 5, valueWidth = 6)
    gauge(38.0, label = "Fixed", labelWidth = 5, valueWidth = 6, intent = Intent.Info)
}

private fun Ui.sparklines(s: GalleryState) = box("Sparklines", gap = 1) {
    sparkRow("req/s", wave(s.tick, 60, phase = 0.0), Intent.Accent)
    sparkRow("p99 ms", wave(s.tick, 60, phase = 1.7, base = 40.0, amplitude = 25.0), Intent.Info)
    sparkRow("errors", wave(s.tick, 60, phase = 3.1, base = 20.0, amplitude = 15.0), Intent.Danger)
    sparkRow("queue", wave(s.tick, 60, phase = 4.4, base = 60.0, amplitude = 35.0), Intent.Success)
    sparkRow("cache", wave(s.tick, 60, phase = 5.9, base = 75.0, amplitude = 15.0), Intent.Warning)
}

private fun Ui.sparkRow(label: String, values: List<Double>, intent: Intent) = row(gap = 1) {
    text(label.padEnd(6), theme.muted)
    sparkline(values, min = 0.0, max = 100.0, intent = intent)
    text(values.last().toInt().toString().padStart(3))
}

private fun Ui.horizontalBars() = box("Bar charts", modifier = grow(), titleRight = "horizontal", gap = 1) {
    text("Requests per minute by region", theme.muted)
    barChart(
        listOf(
            "eu-west" to 1840.0, "us-east" to 1520.0, "eu-central" to 1210.0, "us-west" to 980.0,
            "ap-south" to 760.0, "ap-east" to 540.0, "sa-east" to 310.0, "af-south" to 95.0,
        ),
        intent = Intent.Info,
    )
    text("Repository languages", theme.muted)
    // format() controls the value labels; max fixes the scale.
    barChart(
        listOf("Kotlin" to 86.4, "Shell" to 6.1, "Markdown" to 4.9, "Other" to 2.6),
        max = 100.0,
        format = { "$it%" },
    )
    text("Open issues by label", theme.muted)
    barChart(
        listOf("bug" to 14.0, "feature" to 23.0, "docs" to 7.0, "perf" to 4.0),
        intent = Intent.Warning,
    )
}

private fun Ui.verticalBars() = box("Commits per day", modifier = grow(), titleRight = "vertical") {
    barChart(
        listOf("Mon" to 12.0, "Tue" to 30.0, "Wed" to 21.0, "Thu" to 27.0, "Fri" to 18.0, "Sat" to 4.0, "Sun" to 2.0),
        horizontal = false,
        barWidth = 4,
        // Tall enough to read on a big screen; at most 10 rows otherwise.
        modifier = grow(Modifier.height(8)),
    )
}

private fun Ui.statusIndicators() = box("Spinners & badges", modifier = grow()) {
    row(gap = 3) {
        spinner("Syncing mail")
        spinner("Indexing", style = SpinnerStyle.Line, intent = Intent.Warning)
    }
    divider("filled")
    row(gap = 1) {
        badge("v2.4", Intent.Neutral)
        badge("NEW")
        badge("beta", Intent.Info)
        badge("passing", Intent.Success)
    }
    row(gap = 1) {
        badge("3 warnings", Intent.Warning)
        badge("failed", Intent.Danger)
    }
    divider("outline")
    for (intents in Intent.entries.chunked(3)) {
        row(gap = 1) {
            for (intent in intents) badge(intent.name.lowercase(), intent, BadgeVariant.Outline)
        }
    }
}
