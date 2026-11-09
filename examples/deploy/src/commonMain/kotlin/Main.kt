import tessera.terminal.MouseMode
import tessera.ui.AppConfig
import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.runApp
import tessera.ui.setValue
import tessera.widgets.ToastState
import tessera.widgets.keyHints
import tessera.widgets.toasts

/**
 * A deployment wizard: fill in the form, review the live summary, confirm, and watch the rollout.
 *
 * Try: `deploy --snapshot=deploy.svg --size=120x36 --key=ctrl+s,right,enter --wait=13500`
 * (Ctrl+S asks to deploy, Right and Enter confirm, and the snapshot shows the rollout during the canary step).
 */
fun main(args: Array<String>) = runApp(args, AppConfig(title = "deploy", mouse = MouseMode.Motion)) {
    // State that outlives both screens lives at the top: the form (so "Back" returns to it unchanged),
    // the current rollout (null while editing) and the toast queue.
    var form by remember { mutableStateOf(DeployForm()) }
    var rollout by remember { mutableStateOf<Rollout?>(null) }
    val toasts = remember { ToastState() }

    column(Modifier.fill()) {
        val current = rollout
        if (current == null) {
            header("cluster ${form.toConfig().environment.cluster} ${theme.glyphs.dot} main @ $COMMIT") {
                text("New deployment", theme.strong)
            }
            formScreen(
                form,
                toasts,
                onReset = {
                    form = DeployForm()
                    toasts.show("Form reset to defaults", Intent.Info)
                },
                onDeploy = { config ->
                    rollout = Rollout(config, theme) { done ->
                        toasts.show("${done.config.service} $NEW_VERSION is live in ${done.config.environment.name}", Intent.Success)
                        if (done.config.notify) toasts.show("Release notes posted to #deploys", Intent.Info)
                        requestFocus(KEY_BACK)
                    }
                },
            )
        } else {
            rolloutHeader(current)
            rolloutScreen(current, toasts, onBack = { rollout = null })
        }
        // Hints of the focused widget and its containers, plus bindings made with a description.
        keyHints()
    }

    // Toasts float above everything in a corner and disappear on their own. A margin of 2 keeps them inside
    // the boxes, clear of the borders and the key hints.
    toasts(toasts, width = (screen.width - 38).coerceIn(20, 40), margin = 2)
    onKey("ctrl+q", "quit") { quit() }
}
