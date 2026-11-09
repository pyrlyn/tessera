import tessera.ui.Intent
import tessera.ui.Modifier
import tessera.ui.Ui
import tessera.widgets.ButtonVariant
import tessera.widgets.DialogButton
import tessera.widgets.LogLevel
import tessera.widgets.MenuItem
import tessera.widgets.button
import tessera.widgets.confirmDialog
import tessera.widgets.dialog
import tessera.widgets.divider
import tessera.widgets.logView
import tessera.widgets.menu
import tessera.widgets.select
import tessera.widgets.switch

/**
 * Tab 4: dialogs, popup menus, toasts. An overlay is just a node built while it should be visible: build
 * it conditionally and it appears above the rest of the UI. Modal ones take focus and give it back.
 */
fun Ui.overlaysTab(s: GalleryState) {
    panels {
        section {
            dialogs(s)
            events(s)
        }
        section { menus(s) }
        section { toastButtons(s) }
    }
}

private fun Ui.dialogs(s: GalleryState) = box("Dialogs", gap = 1) {
    text("Modal: they dim the screen and keep focus until closed (Esc or a click outside).", theme.muted)
    row(gap = 2) {
        button("About", variant = ButtonVariant.Filled, intent = Intent.Accent) { s.aboutOpen = true }
        button("Delete branch", intent = Intent.Danger, enabled = s.branch != null) { s.confirmOpen = true }
    }

    // The dialog itself: built only while it is open, centered on the screen wherever it is built.
    val branch = s.branch
    if (s.confirmOpen && branch != null) {
        confirmDialog(
            title = "Delete branch?",
            message = "$branch has 3 unmerged commits. Deleting it cannot be undone.",
            confirmLabel = "Delete",
            intent = Intent.Danger,
            onConfirm = {
                s.confirmOpen = false
                s.branch = null
                s.toast("Deleted $branch", Intent.Success)
            },
            onDismiss = {
                s.confirmOpen = false
                s.record("Kept $branch")
            },
        )
    }
}

/** Opened from the About button and from Help > About; built at the top level of the app. */
fun Ui.aboutDialog(s: GalleryState) = dialog(
    title = "About Tessera",
    onDismiss = { s.aboutOpen = false },
    buttons = listOf(
        DialogButton("Docs") { s.toast("Docs live in the docs/ folder", Intent.Info) },
        DialogButton("Close", Intent.Accent) { s.aboutOpen = false },
    ),
) {
    text("Terminal UIs in Kotlin/Native that look right in any terminal: 16 colors, ASCII fallback, or no colors at all.")
    // Dialogs can hold any widget.
    switch(s.releaseNotes, "Email me release notes") {
        s.releaseNotes = it
        s.record("Release notes ${if (it) "on" else "off"}")
    }
}

/** What the overlays did: callbacks run in your code, so they can update any state. */
private fun Ui.events(s: GalleryState) = box("Events", modifier = grow()) {
    logView(s.events)
}

private fun Ui.menus(s: GalleryState) = box("Menus", modifier = grow(), gap = 1) {
    text("A menu opens below the node built just before it, or above it when there is no room.", theme.muted)
    button("Branch ${theme.glyphs.triangleDown}", variant = ButtonVariant.Boxed) { s.actions.toggle() }
    menu(s.actions, branchMenu(s))
    divider("select")
    text("A select's dropdown is an overlay too:", theme.muted)
    select(
        BRANCHES, s.baseBranch,
        onSelect = { s.baseBranch = it; s.record("Base branch: ${BRANCHES[it]}") },
        modifier = Modifier.fillWidth(),
        label = "Base branch",
    )
    divider("menu bar")
    text("The bar in the header: click it, press F10, or Alt + the underlined letter.", theme.muted)
}

private fun branchMenu(s: GalleryState): List<MenuItem> {
    val branch = s.branch ?: "(no branch)"
    val exists = s.branch != null
    return listOf(
        // Shortcuts are only displayed; bind them with onKey() if they should work.
        MenuItem("Checkout $branch", enabled = exists) { s.record("Switched to $branch") },
        MenuItem("Rename", "F2", enabled = exists) { s.record("Renaming $branch") },
        MenuItem("Merge into ${BRANCHES[s.baseBranch]}", enabled = exists) {
            s.toast("Merged $branch into ${BRANCHES[s.baseBranch]}", Intent.Success)
        },
        MenuItem("Push --force", enabled = false),
        MenuItem.separator(),
        MenuItem("Delete...", "Del", enabled = exists) { s.confirmOpen = true },
        MenuItem("Restore feature/gallery", enabled = !exists) {
            s.branch = "feature/gallery"
            s.record("Restored feature/gallery", LogLevel.Ok)
        },
    )
}

private val BRANCHES = listOf("main", "develop", "release/2.4")

private fun Ui.toastButtons(s: GalleryState) = box("Toasts", modifier = grow(), gap = 1) {
    text("Non-modal notes in a corner. They expire after 4 s; a click dismisses one.", theme.muted)
    row(gap = 1) {
        button("Info", intent = Intent.Info) { s.toast("Backup scheduled for 02:00", Intent.Info) }
        button("Success", intent = Intent.Success) { s.toast("Saved 3 files", Intent.Success) }
    }
    row(gap = 1) {
        button("Warning", intent = Intent.Warning) { s.toast("Disk 90% full on /var", Intent.Warning) }
        // 0 or less keeps a toast until it is clicked or cleared.
        button("Error", intent = Intent.Danger) { s.toast("Upload failed: connection reset by peer", Intent.Danger, 0) }
    }
    row(gap = 1) {
        button("Clear all", variant = ButtonVariant.Ghost) { s.toasts.clear() }
        text("${s.toasts.toasts.size} on screen", theme.muted)
    }
}
