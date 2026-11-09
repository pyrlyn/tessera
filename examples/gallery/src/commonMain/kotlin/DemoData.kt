import kotlin.math.sin
import tessera.ui.Intent
import tessera.widgets.LogLevel
import tessera.widgets.LogState

// Plausible, deterministic demo data. "Live" values are functions of the tick counter, never random.

class Service(val name: String, val port: String, val health: Intent)

val SERVICES = listOf(
    Service("api-gateway", ":8080", Intent.Success),
    Service("auth-service", ":8081", Intent.Success),
    Service("billing-worker", "queue", Intent.Warning),
    Service("search-indexer", ":9200", Intent.Success),
    Service("mail-relay", ":2525", Intent.Danger),
    Service("metrics-exporter", ":9100", Intent.Success),
    Service("image-resizer", ":8090", Intent.Success),
    Service("scheduler", "cron", Intent.Success),
    Service("redis-cache", ":6379", Intent.Success),
    Service("rabbitmq", ":5672", Intent.Warning),
)

class Process(val pid: Int, val command: String, val cpu: Double, val memMb: Int, val user: String)

val PROCESSES = listOf(
    Process(412, "postgres: checkpointer", 12.4, 1210, "postgres"),
    Process(1033, "java GradleDaemon", 38.1, 2450, "ada"),
    Process(1290, "node server.js", 7.9, 312, "ada"),
    Process(2201, "nginx: worker", 0.8, 24, "www"),
    Process(2716, "redis-server", 1.6, 88, "redis"),
    Process(3104, "kotlin-daemon", 22.3, 1130, "ada"),
    Process(3550, "sshd", 0.0, 8, "root"),
    Process(4012, "gallery.kexe", 2.1, 18, "ada"),
    Process(4420, "cron", 0.0, 4, "root"),
    Process(5108, "prometheus", 4.4, 540, "prom"),
)

/** Megabytes as `540M` or `1.2G`. */
fun formatMem(mb: Int): String =
    if (mb >= 1000) "${(mb / 100) / 10.0}G" else "${mb}M"

private val LOG_LINES = listOf(
    LogLevel.Info to "GET /api/orders 200 in 12 ms",
    LogLevel.Debug to "cache hit ratio 0.93 (redis-cache)",
    LogLevel.Ok to "deploy #418 finished on eu-west-1",
    LogLevel.Info to "POST /api/login 201 in 48 ms",
    LogLevel.Warn to "slow query on orders: 812 ms",
    LogLevel.Info to "GET /health 200 in 1 ms",
    LogLevel.Error to "mail-relay: connection refused (smtp:2525)",
    LogLevel.Info to "worker 3 picked job 7f2c from billing",
    LogLevel.Debug to "gc pause 4 ms, heap 212/512 MB",
    LogLevel.Info to "GET /api/products?page=2 200 in 31 ms",
)

const val LOG_PREFILL = 9

/** Appends the [n]th line of an endless, repeating server log; line n is logged 3 s after line n - 1. */
fun appendLogLine(log: LogState, n: Int) {
    val (level, message) = LOG_LINES[n % LOG_LINES.size]
    log.append(level, "${clock(LOG_START_SECONDS + n * 3)} $message")
}

/** 10:42:05, in seconds since midnight. */
private const val LOG_START_SECONDS = (10 * 60 + 42) * 60 + 5

/** Seconds since midnight as `hh:mm:ss`. */
private fun clock(seconds: Int): String =
    listOf(seconds / 3600 % 24, seconds / 60 % 60, seconds % 60).joinToString(":") { it.toString().padStart(2, '0') }

/** A smooth, wavy series of [count] values in about 0..100, scrolling left as [tick] grows. */
fun wave(tick: Long, count: Int, phase: Double = 0.0, base: Double = 50.0, amplitude: Double = 30.0): List<Double> =
    List(count) { i ->
        val x = (i + tick).toDouble()
        base + amplitude * (0.7 * sin(x * 0.45 + phase) + 0.3 * sin(x * 1.3 + 2 * phase))
    }

/** The value of [wave] at [tick] alone, for single readings such as a gauge. */
fun waveNow(tick: Long, phase: Double = 0.0, base: Double = 50.0, amplitude: Double = 30.0): Double =
    wave(tick, 1, phase, base, amplitude).first()
