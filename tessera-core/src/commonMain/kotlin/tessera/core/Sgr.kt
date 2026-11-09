package tessera.core

/** Select Graphic Rendition: the escape sequences that set colors and text attributes. */
public object Sgr {
    public const val ESC: String = "\u001b"
    public const val RESET: String = "\u001b[0m"

    /**
     * The full SGR sequence for [style]. It starts with a reset, so the result never depends on what was
     * active before. Colors are downsampled to [depth].
     */
    public fun sequence(style: Style, depth: ColorDepth): String {
        val sb = StringBuilder("\u001b[0")
        if (style.isBold) sb.append(";1")
        if (style.isDim) sb.append(";2")
        if (style.isItalic) sb.append(";3")
        if (style.isUnderline) sb.append(";4")
        if (style.isReverse) sb.append(";7")
        if (style.isStrikethrough) sb.append(";9")
        if (depth != ColorDepth.None) {
            appendColor(sb, style.fg, foreground = true, depth = depth)
            appendColor(sb, style.bg, foreground = false, depth = depth)
        }
        sb.append('m')
        return sb.toString()
    }

    private fun appendColor(sb: StringBuilder, color: Color?, foreground: Boolean, depth: ColorDepth) {
        when (val c = color?.downsample(depth)) {
            null, Color.Default -> Unit
            is Color.Ansi -> {
                val base = when {
                    c.index < 8 -> if (foreground) 30 else 40
                    else -> if (foreground) 90 - 8 else 100 - 8
                }
                sb.append(';').append(base + c.index)
            }
            is Color.Indexed -> sb.append(if (foreground) ";38;5;" else ";48;5;").append(c.index)
            is Color.Rgb -> sb.append(if (foreground) ";38;2;" else ";48;2;")
                .append(c.r).append(';').append(c.g).append(';').append(c.b)
        }
    }
}
