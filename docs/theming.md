# Theming

## The default look

Tessera's default theme uses only the terminal's **default colors** and the **16 ANSI colors**. Those 16
are the colors the user picked in their terminal settings, so an app looks native in every terminal and
stays readable on dark and light backgrounds alike. Nothing assumes a black background.

A few rules keep this working everywhere:

- Plain text uses the terminal's default foreground, secondary text `BrightBlack`.
- A colored background always comes with an explicit foreground (black on magenta, never "default on
  magenta"), so contrast does not depend on the user's scheme.
- Raised surfaces such as the status bar use **reverse video**, which works with every scheme and even
  without colors.
- Widgets never draw meaning with color alone: a checkbox shows `✓`, a focused list row is highlighted,
  a log entry has a `WRN` tag. The UI stays usable in monochrome.

## Theme fields

Every widget draws with the styles of `theme` (available in any `Ui` function and as `ctx.theme` in a
node). `Theme` is a data class; these are its fields and defaults:

| Field | Default | Used for |
|-------|---------|----------|
| `text` | default colors | Normal text |
| `muted` | `BrightBlack` | Hints, labels, units, placeholders, disabled widgets |
| `strong` | bold | Emphasis |
| `accent` | `Magenta` | Highlights: focused controls, links, the active tab |
| `accentStrong` | `Magenta`, bold | Stronger highlights |
| `onAccent` | `Black` on `Magenta` | Text on an accent background: filled buttons |
| `info`, `success`, `warning`, `danger` | `Cyan`, `Green`, `Yellow`, `Red` | Status colors (see intents) |
| `border` | `BrightBlack` | Box borders |
| `borderFocused` | `Magenta` | The border of a box that contains the focus |
| `title` | bold | Box and dialog titles |
| `selection` | `Black` on `Magenta` | The cursor row of a focused list, table, tree or menu |
| `selectionInactive` | `Magenta`, bold | The cursor row while the widget has no focus |
| `surface` | reverse video | Status bars and other raised areas |
| `glyphs` | `Glyphs.Unicode` | Symbols: check marks, arrows, bar segments, spinners |
| `borderStyle` | `BorderStyle.Rounded` | Default border of boxes, dialogs, fields |

`Theme.Default` is `Theme()`. `Theme.Mono` uses no color at all, only bold, underline and reverse video.

## Intents

Widgets that carry a meaning (buttons, badges, progress bars, toasts, dialogs) take an `Intent` instead of
a color: `Neutral`, `Accent`, `Info`, `Success`, `Warning` or `Danger`. The theme maps it to a style:

- `theme.intent(Intent.Warning)` is the foreground style (`warning`, here yellow text);
- `theme.intentFilled(Intent.Warning)` is a solid block: black bold text on the intent's color, or bold
  reverse video when the intent has no color (`Neutral`, or anything in `Theme.Mono`).

Use them in your own text too:

```kotlin
fun Ui.statusLine() {
    row(gap = 1) {
        text("Build #1842", theme.strong)
        badge("passed", Intent.Success)
        text("3 warnings", theme.intent(Intent.Warning))
        text(" deployed ", theme.intentFilled(Intent.Info))
    }
}
```

```
Build #1842  passed  3 warnings  deployed
```

## Styled text

`Style` holds an optional foreground and background `Color` and optional attributes (`bold`, `dim`,
`italic`, `underline`, `reverse`, `strikethrough`). Unset properties are inherited, and `a + b` layers `b`
over `a`: `theme.danger + Style.Bold` is red and bold.

Shortcuts: `Style.Default`, `Style.Bold`, `Style.Underline`, `Style.Reverse`, `Style.fg(color)`,
`Style.bg(color)`.

A `Line` is a row of `Span`s, each a piece of text with a style. Build one with `line { … }`, where
`+"text"` adds plain text and `span(text, style)` or `+"text".styled(style)` a styled piece:

```kotlin
fun Ui.styledLine() {
    text(
        line {
            +"Deployed "
            span("v2.4.1", theme.accentStrong)
            +" to "
            +"production".styled(theme.danger + Style.Bold)
        },
    )
}
```

`text(line, style)` draws the line with `style` as the base, so spans only need to set what differs. Lists,
tables, status bars and log views accept `Line`s as well. `Line` also offers `plainText`, `width` (in
terminal cells), `truncate(maxWidth)` and `withBase(style)`.

## Colors

| Color | Meaning |
|-------|---------|
| `Color.Default` | The terminal's own foreground or background |
| `Color.Black` … `Color.White`, `Color.BrightBlack` … `Color.BrightWhite` (or `Color.ansi(0..15)`) | The user's 16-color palette: **prefer these** |
| `Color.indexed(0..255)` | The xterm 256-color palette |
| `Color.rgb(r, g, b)`, `Color.hex("#ff8700")` (also `"ff8700"` and `"#f80"`) | 24-bit color |

You can use 256-color and RGB values anywhere. Tessera **downsamples** them to what the terminal supports
when it writes the frame: RGB becomes the nearest entry of the 256-color palette, and with 16 colors the
nearest ANSI color (by a perceptual distance against xterm's reference palette). Without color support,
all colors are dropped and only the attributes remain.

```kotlin
fun Ui.brandTitle() {
    text("Acme Cloud", Style(fg = Color.rgb(255, 135, 0), bold = true))
    text("Also orange", Style.fg(Color.hex("#ff8700")))
}
```

A brand color like this is exact on a truecolor terminal and the nearest palette color elsewhere. Keep in
mind that an RGB color is the same on every background, while ANSI colors follow the user's scheme, so a
fixed color may be hard to read on some backgrounds. `Color.downsample(depth)` does the conversion
yourself, for example `Color.rgb(220, 20, 20).downsample(ColorDepth.Ansi16)` is `Color.Red`.

## Terminal capabilities

At startup Tessera reads the environment to find out what the terminal can show:

| Variable | Effect |
|----------|--------|
| `NO_COLOR` (any non-empty value) | No colors: the theme becomes `Theme.Mono` (see [no-color.org](https://no-color.org)) |
| `TERM=dumb` | No colors and ASCII symbols |
| `COLORTERM=truecolor` or `24bit` | 24-bit color |
| `TERM` ending in `-direct` | 24-bit color |
| `TERM` containing `256color` | 256 colors |
| otherwise | 16 colors |
| `LC_ALL`, `LC_CTYPE`, `LANG` (first non-empty one) | Unicode symbols when it mentions UTF-8, ASCII otherwise |
| `TESSERA_COLOR` | Overrides the color detection, `NO_COLOR` included: `none` (or `0`, `mono`), `16` (or `ansi`), `256`, `truecolor` (or `24bit`, `rgb`) |
| `TESSERA_UNICODE` | Overrides the symbol detection: `1`/`true`/`yes` or `0`/`false`/`no` |

The result is a `Capabilities(colorDepth, unicode)` value (`Capabilities.fromEnvironment()`), and the
theme is adapted with `Theme.forCapabilities(capabilities, AppConfig.theme)`:

- **No colors** (`ColorDepth.None`): `Theme.Mono` replaces the theme. Focus and selection use reverse
  video and underline, accents use bold.
- **No Unicode**: `glyphs` becomes `Glyphs.Ascii` and `borderStyle` becomes `BorderStyle.Ascii`. Boxes are
  drawn with `+-|`, check marks become `v`, bullets `*`, arrows `^v<>`, bars `#` and `=`.

In snapshot mode `--mono` and `--ascii` apply the same adaptations, so both fallbacks are easy to check
(see [Testing](testing.md#snapshot-cli)). Two things stay your responsibility:

- Draw symbols through `theme.glyphs` rather than literal `✓` or `●`, so they have an ASCII form.
- Don't pass `border = BorderStyle.Single` (or another fixed style) to `box` unless you mean it; the
  theme's `borderStyle` is what turns into ASCII.

The glyph set has these fields:

| Field | Unicode | ASCII |
|-------|---------|-------|
| `check`, `cross` | `✓` `✗` | `v` `x` |
| `bullet`, `bulletEmpty` | `●` `○` | `*` `o` |
| `pointer`, `prompt`, `diamond`, `dot`, `ellipsis` | `▸` `›` `◆` `·` `…` | `>` `>` `*` `.` `...` |
| `arrowUp`, `arrowDown`, `arrowLeft`, `arrowRight`, `enter` | `↑` `↓` `←` `→` `↵` | `^` `v` `<` `>` `<-` |
| `triangleUp`, `triangleDown`, `triangleRight` | `▴` `▾` `▸` | `^` `v` `>` |
| `barFull`, `barEmpty` | `━` `─` | `=` `-` |
| `verticalEighths`, `horizontalEighths` (partial blocks for charts) | `▁`…`█`, `▏`…`█` | `.` `_` `=` `#` |
| `block`, `shadeLight`, `shadeMedium` | `█` `░` `▒` | `#` `.` `:` |
| `scrollTrack`, `scrollThumb` | `│` `┃` | `\|` `#` |

Border styles are `Rounded`, `Single`, `Double`, `Heavy`, `Ascii` and `None`.

## Custom themes

Copy the default and change what you need, then pass it in `AppConfig`:

```kotlin
/** A cyan theme with square borders, still built only from the 16 ANSI colors. */
val Ocean: Theme = Theme(
    accent = Style.fg(Color.Cyan),
    accentStrong = Style(fg = Color.Cyan, bold = true),
    onAccent = Style(fg = Color.Black, bg = Color.Cyan),
    borderFocused = Style.fg(Color.Cyan),
    selection = Style(fg = Color.Black, bg = Color.Cyan),
    selectionInactive = Style(fg = Color.Cyan, bold = true),
    borderStyle = BorderStyle.Single,
)

fun themedApp(args: Array<String>) = runApp(args, AppConfig(title = "Ocean", theme = Ocean)) {
    statusLine()
}
```

(`Theme.Default.copy(accent = …)` works the same way.) Guidelines:

- Change related fields together: `accent`, `accentStrong`, `onAccent`, `borderFocused` and the two
  selection styles all express "the accent color".
- Stick to the 16 ANSI colors where you can, for the reasons above. If you use RGB colors, set both
  foreground and background wherever you set either.
- Keep `surface` and `selection` readable without color: reverse video is a good base.
- The theme you pass is still adapted to the terminal. Without colors it is replaced by `Theme.Mono`
  as a whole; without Unicode its glyphs and border style become ASCII.
- Check your theme with `--snapshot=out.svg`, `--mono` and `--ascii`, and on a light terminal scheme.
