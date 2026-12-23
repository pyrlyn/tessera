package tessera.terminal

/** The escape sequences that apply [TerminalOptions] at [Terminal.start]. */
internal fun enterSequence(o: TerminalOptions): String = buildString {
    if (o.alternateScreen) append("\u001b[?1049h")
    append("\u001b[?25l")
    if (o.bracketedPaste) append("\u001b[?2004h")
    mouseMode(o.mouse)?.let { append("\u001b[?${it}h\u001b[?1006h") }
    if (o.focusEvents) append("\u001b[?1004h")
}

/** Undoes [enterSequence] in reverse order; also handed to the C exit hooks. */
internal fun leaveSequence(o: TerminalOptions): String = buildString {
    if (o.focusEvents) append("\u001b[?1004l")
    mouseMode(o.mouse)?.let { append("\u001b[?1006l\u001b[?${it}l") }
    if (o.bracketedPaste) append("\u001b[?2004l")
    append("\u001b[0m\u001b[?25h")
    if (o.alternateScreen) append("\u001b[?1049l")
}

private fun mouseMode(mode: MouseMode): Int? = when (mode) {
    MouseMode.Off -> null
    MouseMode.Buttons -> 1000
    MouseMode.Drag -> 1002
    MouseMode.Motion -> 1003
}
