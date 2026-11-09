import tessera.core.Style
import tessera.core.line
import tessera.ui.Intent
import tessera.ui.Ui
import tessera.widgets.ButtonVariant
import tessera.widgets.button
import tessera.widgets.checkbox
import tessera.widgets.divider
import tessera.widgets.radioGroup
import tessera.widgets.select
import tessera.widgets.slider
import tessera.widgets.switch
import tessera.widgets.textArea
import tessera.widgets.textField

/** Tab 1: everything you type into, click or toggle. Widgets don't keep values: the caller does. */
fun Ui.inputsTab(s: GalleryState) {
    panels {
        section {
            buttons(s)
            toggles(s)
            values(s)
        }
        section {
            textInputs(s)
        }
        section {
            choices(s)
            sliders(s)
        }
    }
}

private fun Ui.buttons(s: GalleryState) = box("Buttons", gap = 1) {
    // Four looks; the intent picks the color.
    row(gap = 1) {
        button("Filled", variant = ButtonVariant.Filled, intent = Intent.Accent) { s.record("Pressed Filled") }
        button("Outlined") { s.record("Pressed Outlined") }
        button("Ghost", variant = ButtonVariant.Ghost) { s.record("Pressed Ghost") }
    }
    row(gap = 1) {
        button("Boxed", variant = ButtonVariant.Boxed, intent = Intent.Info) { s.record("Pressed Boxed") }
        column {
            row(gap = 1) {
                button("Deploy", variant = ButtonVariant.Filled, intent = Intent.Success) {
                    s.deploys++
                    s.record("Deployed ${s.deploys} time(s)")
                }
                button("Delete", variant = ButtonVariant.Filled, intent = Intent.Danger) { s.record("Pressed Delete") }
            }
            row(gap = 1) {
                button("Retry", intent = Intent.Warning) { s.record("Pressed Retry") }
                button("Disabled", enabled = false) {}
            }
        }
    }
}

private fun Ui.toggles(s: GalleryState) = box("Checkboxes & switches") {
    checkbox(s.releaseNotes, "Email me release notes") { s.releaseNotes = it }
    checkbox(s.telemetry, "Share anonymous usage data") { s.telemetry = it }
    checkbox(true, "Accept license (required)", enabled = false) {}
    divider()
    row(gap = 2) {
        switch(s.wifi, "Wi-Fi") { s.wifi = it }
        switch(s.bluetooth, "Bluetooth") { s.bluetooth = it }
    }
    switch(false, "Airplane mode (disabled)", enabled = false) {}
}

private fun Ui.textInputs(s: GalleryState) = box("Text fields", modifier = grow()) {
    textField(s.name, placeholder = "First and last name", label = "Name")
    // validate() returns an error message (shown under the field once edited) or null.
    textField(
        s.email,
        placeholder = "you@example.com",
        label = "Email",
        validate = ::emailError,
        onSubmit = { s.record("Submitted $it") },
    )
    textField(s.password, label = "Password", password = true)
    textField(s.search, placeholder = "Search packages", compact = true, onSubmit = { s.record("Searching for \"$it\"") })
    // With a Fill height the text area takes the rest of the box.
    textArea(s.notes, modifier = grow(), label = "Release notes", minLines = 3, maxLines = 5)
}

private fun Ui.choices(s: GalleryState) = box("Radio groups & selects") {
    text("Shipping", theme.muted)
    radioGroup(SHIPPING, s.shipping, onSelect = { s.shipping = it })
    text("Size", theme.muted)
    radioGroup(SIZES, s.size, horizontal = true, onSelect = { s.size = it })
    select(REGIONS, s.region, onSelect = { s.region = it; s.record("Region: ${REGIONS[it]}") }, label = "Region")
    row(gap = 1) {
        text("Language", theme.muted)
        select(LANGUAGES, s.language, onSelect = { s.language = it }, compact = true)
    }
}

private fun Ui.sliders(s: GalleryState) = box("Sliders", modifier = grow(), gap = 1) {
    slider(s.volume, 0.0..100.0, step = 5.0, label = "Volume", onChange = { s.volume = it })
    slider(
        s.brightness, 0.0..1.0, step = 0.05, label = "Bright",
        format = { "${(it * 100).toInt()}%" },
        onChange = { s.brightness = it },
    )
    slider(s.temperature, 16.0..28.0, step = 0.5, label = "Heat", format = { "${it}C" }, onChange = { s.temperature = it })
    slider(30.0, 0.0..100.0, label = "Locked", enabled = false, onChange = {})
}

/** The values the widgets above edit: they live in [GalleryState], not in the widgets. */
private fun Ui.values(s: GalleryState) = box("State", modifier = grow(), titleRight = "updates as you edit") {
    val t = theme
    fun entry(name: String, value: String, style: Style = t.text) =
        text(line { span(name.padEnd(9), t.muted); span(value, style) }, wrap = false)
    entry("name", s.name.text.ifEmpty { "(empty)" })
    entry("email", s.email.text, if (emailError(s.email.text) == null) t.text else t.danger)
    entry("password", "${s.password.text.length} characters")
    entry("search", s.search.text.ifEmpty { "(empty)" }, if (s.search.text.isEmpty()) t.muted else t.text)
    entry("notes", "${s.notes.text.lines().size} lines, ${s.notes.text.length} chars")
    entry("options", listOfNotNull("notes".takeIf { s.releaseNotes }, "usage".takeIf { s.telemetry }).joinToString().ifEmpty { "none" })
    entry("radio", "${SHIPPING[s.shipping].substringBefore(' ')}, size ${SIZES[s.size]}")
    entry("selects", "${REGIONS[s.region].substringBefore(' ')}, ${LANGUAGES[s.language]}")
    entry("sliders", "${s.volume.toInt()}, ${(s.brightness * 100).toInt()}%, ${s.temperature}C")
    entry("switches", "Wi-Fi ${onOff(s.wifi)}, Bluetooth ${onOff(s.bluetooth)}")
}

/** The email field's check: an error message, or null when the text looks like an address. */
private fun emailError(text: String): String? =
    if ('@' in text && '.' in text.substringAfter('@')) null else "Enter an email address"

private fun onOff(on: Boolean) = if (on) "on" else "off"

private val SHIPPING = listOf("Standard (3-5 days)", "Express (1-2 days)", "Overnight")
private val SIZES = listOf("S", "M", "L", "XL")
private val REGIONS = listOf("eu-west-1 (Ireland)", "eu-central-1 (Frankfurt)", "us-east-1 (Virginia)", "ap-south-1 (Mumbai)")
private val LANGUAGES = listOf("English", "German", "French", "Japanese")
