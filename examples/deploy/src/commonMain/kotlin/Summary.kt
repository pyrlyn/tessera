import tessera.core.Line
import tessera.core.Style
import tessera.core.line
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.widgets.badge

// Read-only views of a DeployConfig, shared by the form (live preview) and the rollout screen.

/** A `Label    value` row; the value is a styled [Line]. */
fun Ui.field(label: String, value: Line) {
    text(Line(label.padEnd(9), theme.muted) + value, wrap = false)
}

fun Ui.field(label: String, value: String, style: Style = Style.Default) = field(label, Line(value, style))

/** Service name with the environment as a colored badge, then the key facts of the release. */
fun Ui.releaseSummary(c: DeployConfig) {
    row(gap = 1) {
        text(c.service.ifEmpty { "(unnamed)" }, theme.strong, wrap = false)
        badge(c.environment.name.uppercase(), c.environment.intent)
    }
    val g = theme.glyphs
    field("Version", line { span(CURRENT_VERSION, theme.muted); span(" ${g.arrowRight} "); span(NEW_VERSION, theme.strong) })
    field("Region", line { span(c.region.code); span(" (${c.region.city})", theme.muted) })
    field("Replicas", line { span("${c.replicas}"); span(" x ${c.size.name}"); span(" (${c.size.cpu} vCPU, ${c.size.memory})", theme.muted) })
    field("Strategy", c.strategy)
    val est = planFor(c).sumOf { it.ticks }
    field("Estimate", line { span("~${duration(est)}"); span("  ${g.dot}  ", theme.muted); span("$${c.monthlyCost}/mo") })
}

/** A pre-flight finding; clicking it focuses the field it is about. */
class Check(val intent: Intent, val text: String, val fieldKey: String? = null)

/** The findings of the summary's pre-flight list for [c]. */
fun preflight(c: DeployConfig): List<Check> = buildList {
    // Failed checks stay short; the field itself shows the full validation message.
    if (validateServiceName(c.service) == null) {
        add(Check(Intent.Success, "Service name is valid"))
    } else {
        add(Check(Intent.Danger, "Service name is invalid", KEY_NAME))
    }
    if (validateHealthPath(c.healthPath) != null) add(Check(Intent.Danger, "Health check path is invalid", KEY_HEALTH))
    add(Check(Intent.Success, "Image $NEW_VERSION found in registry"))
    if (c.isProduction && c.notes.isEmpty()) add(Check(Intent.Warning, "Add change notes for production", KEY_NOTES))
    if (c.replicas == 1) add(Check(Intent.Warning, "1 replica: no redundancy", KEY_REPLICAS))
    if (c.isProduction && !c.autoRollback) add(Check(Intent.Warning, "Auto-rollback is off", KEY_ROLLBACK))
    if (c.migrations) add(Check(Intent.Info, "Migrations run before rollout"))
}

fun Ui.checkList(checks: List<Check>) {
    val g = theme.glyphs
    for (check in checks) {
        val icon = when (check.intent) {
            Intent.Success -> g.check
            Intent.Danger -> g.cross
            Intent.Warning -> "!" // Glyphs has no warning sign; "!" reads well in Unicode and ASCII mode
            else -> g.bullet
        }
        // Modifier.onClick makes any node clickable; requestFocus moves keyboard focus to a keyed node.
        val key = check.fieldKey
        val modifier = if (key != null) Modifier.onClick { requestFocus(key) } else Modifier
        text(line { span(icon, theme.intent(check.intent) + theme.strong); span(" ${check.text}") }, modifier = modifier, wrap = false)
    }
}

/** The manifest the deploy would apply, with YAML keys in the accent color. */
fun Ui.manifestPreview(c: DeployConfig) {
    val key = theme.accent
    val str = theme.success
    fun entry(indent: Int, k: String, v: String = "", vs: Style = Style.Default) =
        line { span(" ".repeat(indent)); span("$k:", key); if (v.isNotEmpty()) span(" $v", vs) }
    val lines = buildList {
        add(Line("# generated from the form", theme.muted))
        add(entry(0, "service", c.service, str))
        add(entry(0, "image", "${c.service}:$NEW_VERSION", str))
        add(entry(0, "environment", c.environment.name, str))
        add(entry(0, "region", c.region.code, str))
        add(entry(0, "replicas", "${c.replicas}", theme.info))
        add(entry(0, "resources"))
        add(entry(2, "cpu", "\"${c.size.cpu}\"", str))
        add(entry(2, "memory", c.size.memory.replace(" ", ""), str))
        add(entry(0, "healthCheck", c.healthPath, str))
        add(entry(0, "rollout"))
        add(entry(2, "strategy", if (c.canary) "canary" else "rolling", str))
        if (c.canary) add(entry(2, "steps", "[10, 100]", theme.info))
        add(entry(2, "autoRollback", "${c.autoRollback}", theme.info))
        add(entry(0, "hooks"))
        add(entry(2, "preDeploy", if (c.migrations) "migrate" else "none", str))
        add(entry(2, "notify", if (c.notify) "\"#deploys\"" else "none", str))
    }
    text(lines, wrap = false)
}
