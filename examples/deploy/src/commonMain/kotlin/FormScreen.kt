import tessera.ui.Intent
import tessera.ui.Justify
import tessera.ui.Modifier
import tessera.ui.ScrollState
import tessera.ui.TextAlign
import tessera.ui.Ui
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.setValue
import tessera.widgets.ButtonVariant
import tessera.widgets.ToastState
import tessera.widgets.button
import tessera.widgets.checkbox
import tessera.widgets.confirmDialog
import tessera.widgets.divider
import tessera.widgets.radioGroup
import tessera.widgets.select
import tessera.widgets.slider
import tessera.widgets.switch
import tessera.widgets.textArea
import tessera.widgets.textField

// Focus keys: a Modifier.key gives a widget a stable identity, so code (and clickable summary rows) can move
// focus to it with requestFocus.
const val KEY_NAME = "name"
const val KEY_ENV = "environment"
const val KEY_HEALTH = "health"
const val KEY_REPLICAS = "replicas"
const val KEY_ROLLBACK = "rollback"
const val KEY_NOTES = "notes"

/** The first screen: the form on the left, a live summary of what will be deployed on the right. */
fun Ui.formScreen(form: DeployForm, toasts: ToastState, onReset: () -> Unit, onDeploy: (DeployConfig) -> Unit) {
    var confirming by remember { mutableStateOf(false) }

    // Deploy validates first: an invalid name is marked "touched" so the field shows its error, and gets focus.
    val requestDeploy = {
        val nameError = validateServiceName(form.name.text)
        val healthError = validateHealthPath(form.healthPath.text)
        when {
            nameError != null -> {
                form.name.touched = true
                requestFocus(KEY_NAME)
                toasts.show("Check the service name: $nameError", Intent.Danger)
            }
            healthError != null -> {
                form.healthPath.touched = true
                requestFocus(KEY_HEALTH)
                toasts.show("Check the health check: $healthError", Intent.Danger)
            }
            else -> confirming = true
        }
    }

    // `screen` is the terminal size; reading it while building makes the layout adapt on every resize.
    val wide = screen.width >= 100
    row(Modifier.fillHeight(), gap = 1) {
        // Fill weights split the width: 3:2 when the fields sit side by side, 1:1 when they are stacked.
        box("New release", Modifier.fillWidth(if (wide) 3 else 1).fillHeight()) {
            formFields(form, wide)
            row(justify = Justify.End, gap = 2) {
                // Outlined, not Ghost: a focused Ghost button is drawn filled and would look like Deploy.
                button("Reset") { onReset() }
                button("Deploy", variant = ButtonVariant.Filled, intent = Intent.Accent) { requestDeploy() }
            }
        }
        column(Modifier.fillWidth(if (wide) 2 else 1).fillHeight()) {
            val config = form.toConfig()
            box("Summary") {
                releaseSummary(config)
                divider("Pre-flight")
                checkList(preflight(config))
            }
            // The manifest takes the rest of the column; on short screens it is simply cut off.
            box("deploy.yaml", Modifier.fillHeight()) { manifestPreview(config) }
        }
    }

    // ctrl+s works anywhere outside modal overlays; text fields don't use it.
    onKey("ctrl+s", "deploy") { requestDeploy() }

    // A dialog is built only while it is shown. It is modal: it takes focus and gives it back on close.
    if (confirming) {
        val c = form.toConfig()
        confirmDialog(
            title = "Deploy to ${c.environment.name}?",
            message = "${c.service} $NEW_VERSION goes to ${c.region.code} with ${replicas(c.replicas)}" +
                (if (c.migrations) ", after running database migrations." else ".") +
                (if (c.isProduction) " Production traffic will be affected." else ""),
            confirmLabel = "Deploy",
            intent = if (c.isProduction) Intent.Danger else Intent.Accent,
            onConfirm = {
                confirming = false
                onDeploy(c)
            },
            onDismiss = { confirming = false },
        )
    }
}

/** The form itself, in a scroll area so it still works on short terminals (focus scrolls into view). */
private fun Ui.formFields(form: DeployForm, wide: Boolean) {
    val scrollState = remember { ScrollState() }
    // Fixed widths for the side fields on wide screens; stacked full-width fields on narrow ones.
    fun side(cells: Int) = if (wide) Modifier.width(cells) else Modifier.fillWidth()
    scroll(scrollState, gap = 1) {
        adaptiveRow(wide, gap = 1) {
            textField(
                form.name,
                placeholder = "e.g. checkout-api",
                label = "Service name",
                modifier = Modifier.key(KEY_NAME),
                validate = ::validateServiceName,
                // Enter in the name field moves on to the next field.
                onSubmit = { requestFocus(KEY_ENV) },
            )
            select(
                environments.map { it.name },
                form.environment,
                onSelect = { form.environment = it },
                label = "Environment",
                modifier = side(19).key(KEY_ENV),
            )
        }
        adaptiveRow(wide, gap = 6) {
            column(Modifier.wrapContent()) { regionPicker(form) }
            column(Modifier.wrapContent()) { optionFlags(form) }
        }
        adaptiveRow(wide, gap = 1) {
            select(
                instanceSizes.map { it.label },
                form.size,
                onSelect = { form.size = it },
                label = "Instance size",
                modifier = side(30),
            )
            textField(
                form.healthPath,
                label = "Health check",
                placeholder = "/healthz",
                modifier = Modifier.key(KEY_HEALTH),
                validate = ::validateHealthPath,
            )
        }
        slider(
            form.replicas,
            1.0..12.0,
            step = 1.0,
            onChange = { form.replicas = it },
            label = "Replicas",
            format = { "${it.toInt()}" },
            modifier = Modifier.key(KEY_REPLICAS),
        )
        textArea(
            form.notes,
            placeholder = "What's in this release?",
            label = "Change notes",
            // Taller terminals get a taller editor.
            minLines = (screen.height - 28).coerceIn(3, 8),
            maxLines = 8,
            modifier = Modifier.key(KEY_NOTES),
        )
    }
}

/** A row on wide screens, a column (with [gap] between the children) on narrow ones. */
private fun Ui.adaptiveRow(wide: Boolean, gap: Int, content: Ui.() -> Unit) {
    if (wide) row(gap = gap, content = content) else column(gap = 1, content = content)
}

private fun Ui.regionPicker(form: DeployForm) {
    text("Region", theme.title)
    radioGroup(
        regions.map { it.code.padEnd(16) + it.city },
        form.region,
        onSelect = { form.region = it },
    )
}

private fun Ui.optionFlags(form: DeployForm) {
    text("Options", theme.title)
    checkbox(form.migrations, "Run database migrations") { form.migrations = it }
    checkbox(form.canary, "Canary release (10% first)") { form.canary = it }
    checkbox(form.notify, "Announce in #deploys") { form.notify = it }
    switch(form.autoRollback, "Auto-rollback on failure", Modifier.key(KEY_ROLLBACK)) { form.autoRollback = it }
}

/** The line at the top of every screen: the app's name, a [title] and muted [detail] on the right. */
fun Ui.header(detail: String, title: Ui.() -> Unit) {
    row(gap = 1) {
        text(" ${theme.glyphs.diamond} acme deploy ", theme.onAccent, wrap = false)
        title()
        text(detail, theme.muted, wrap = false, align = TextAlign.End)
    }
}
