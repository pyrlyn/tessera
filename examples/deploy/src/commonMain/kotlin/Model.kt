import tessera.ui.Intent
import tessera.widgets.TextAreaState
import tessera.widgets.TextFieldState

// The data behind the wizard. Nothing here knows about the UI: the screens read it on every frame and the
// widgets' callbacks write to it, which is all the "binding" a Tessera app needs.

const val CURRENT_VERSION = "v2.13.4"
const val NEW_VERSION = "v2.14.0"
const val COMMIT = "a3f9c21"

/** A deployment target; [intent] colors its badge. */
data class Environment(val name: String, val intent: Intent, val cluster: String)

val environments = listOf(
    Environment("development", Intent.Info, "dev-shared-1"),
    Environment("staging", Intent.Warning, "stage-1"),
    Environment("production", Intent.Danger, "prod-1"),
)

/** Resources of one replica. [monthly] is the price per replica in US dollars. */
data class InstanceSize(val name: String, val cpu: String, val memory: String, val monthly: Int) {
    val label: String get() = "$name ($cpu vCPU, $memory)"
}

val instanceSizes = listOf(
    InstanceSize("small", "0.5", "1 GiB", 14),
    InstanceSize("medium", "1", "2 GiB", 28),
    InstanceSize("large", "2", "4 GiB", 56),
    InstanceSize("xlarge", "4", "8 GiB", 112),
)

data class Region(val code: String, val city: String)

val regions = listOf(
    Region("us-east-1", "N. Virginia"),
    Region("us-west-2", "Oregon"),
    Region("eu-west-1", "Ireland"),
    Region("ap-southeast-1", "Singapore"),
)

/**
 * The editable form. Text widgets keep their text in state objects ([TextFieldState], [TextAreaState]);
 * everything else is a plain `var`, because the UI is rebuilt after every event anyway.
 */
class DeployForm {
    val name = TextFieldState("checkout-api", maxLength = 32)
    var environment = 2
    var region = 2
    var size = 1
    val healthPath = TextFieldState("/healthz", maxLength = 40)
    var replicas = 4.0
    var migrations = true
    var canary = true
    var notify = true
    var autoRollback = true
    val notes = TextAreaState("Adds Apple Pay to the checkout flow.\nFixes rounding of tax totals (PAY-1432).")

    fun toConfig() = DeployConfig(
        service = name.text,
        environment = environments[environment],
        region = regions[region],
        size = instanceSizes[size],
        healthPath = healthPath.text,
        replicas = replicas.toInt(),
        migrations = migrations,
        canary = canary,
        notify = notify,
        autoRollback = autoRollback,
        notes = notes.text.trim(),
    )
}

/** A snapshot of the form: what the summary shows and what a rollout deploys. */
data class DeployConfig(
    val service: String,
    val environment: Environment,
    val region: Region,
    val size: InstanceSize,
    val healthPath: String,
    val replicas: Int,
    val migrations: Boolean,
    val canary: Boolean,
    val notify: Boolean,
    val autoRollback: Boolean,
    val notes: String,
) {
    val isProduction: Boolean get() = environment.name == "production"
    val monthlyCost: Int get() = replicas * size.monthly
    val strategy: String get() = if (canary) "Canary, 10% first" else "Rolling update"
}

/** Returns an error message for an invalid service name, or null. Used by the text field and the summary. */
fun validateServiceName(name: String): String? = when {
    name.isEmpty() -> "A service name is required"
    name.length < 3 -> "Use at least 3 characters"
    name.first() !in 'a'..'z' -> "Start with a lowercase letter"
    name.any { it !in 'a'..'z' && it !in '0'..'9' && it != '-' } -> "Use only a-z, 0-9 and '-'"
    name.endsWith("-") -> "Don't end with '-'"
    else -> null
}

fun validateHealthPath(path: String): String? = when {
    !path.startsWith("/") -> "The path must start with '/'"
    ' ' in path -> "The path can't contain spaces"
    else -> null
}

/** Simulated seconds as `m:ss`. */
fun clock(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/** Simulated seconds as `2m 05s` (or `45s`). */
fun duration(seconds: Int): String =
    if (seconds < 60) "${seconds}s" else "${seconds / 60}m ${(seconds % 60).toString().padStart(2, '0')}s"

/** `1 replica`, `4 replicas`. */
fun replicas(n: Int): String = if (n == 1) "1 replica" else "$n replicas"

/** 1284 as `1,284`. */
fun thousands(n: Int): String = n.toString().reversed().chunked(3).joinToString(",").reversed()
