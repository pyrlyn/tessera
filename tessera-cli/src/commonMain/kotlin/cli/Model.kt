package cli

/*
 * A command tree with clap 4's semantics, declared through a small builder:
 *
 *     val tree = command("tool") {
 *         version = "1.0.0"
 *         flag("verbose") { short = 'v'; global = true; doc("Say more") }
 *         subcommand("run") { doc("Run it"); positional("name") { required = true } }
 *     }
 *
 * [parse] reads arguments against it and answers with help, a version line or an error exactly as a clap binary
 * built from the same tree would, so a port of a clap program keeps its command line byte for byte.
 */

/** One value an argument accepts, as clap's `PossibleValue`. */
public class PossibleValue(
    public val name: String,
    public val help: String? = null,
    public val hidden: Boolean = false,
)

/** How an argument's value is read, with clap's own wording for a value that fails. */
public sealed interface ValueKind {
    /** Any text, the empty string included (clap's `String`). */
    public data object Text : ValueKind

    /** Any text but the empty string, which reads as no value at all (clap's `PathBuf`). */
    public data object NonEmpty : ValueKind

    /** A whole number as clap reads `u32` and its kin: a 64-bit signed number, then checked against [min]..[max]. */
    public data class Ranged(
        public val min: Long,
        public val max: Long,
    ) : ValueKind

    /** An unsigned machine-sized number, read as Rust's `usize::from_str`, with no range of its own to check. */
    public data object Size : ValueKind

    /** One of [values] (clap's `ValueEnum`). */
    public data class OneOf(
        public val values: List<PossibleValue>,
    ) : ValueKind
}

/** What an argument does when it is given; [Help] and [Version] are the two clap adds itself. */
internal enum class Action { Set, Help, Version }

/** One argument: a flag, an option that takes a value, or a positional. */
public class Arg internal constructor(
    b: ArgBuilder,
) {
    public val id: String = b.id
    public val long: String? = if (b.positional) null else b.long ?: b.id.replace('_', '-')
    public val short: Char? = b.short
    public val positional: Boolean = b.positional
    public val takesValue: Boolean = b.takesValue
    public val multiple: Boolean = b.multiple
    public val valueName: String = b.valueName ?: b.id.uppercase()
    public val value: ValueKind = b.value
    public val help: String? = b.help
    public val longHelp: String? = b.longHelp
    public val required: Boolean = b.required
    public val requiredUnlessPresent: List<String> = b.requiredUnlessPresent.toList()
    public val conflictsWith: List<String> = b.conflictsWith.toList()
    public val requires: List<String> = b.requires.toList()
    public val global: Boolean = b.global
    public val hidden: Boolean = b.hidden
    public val default: String? = b.default
    public val allowHyphenValues: Boolean = b.allowHyphenValues
    public val optionalValue: String? = b.optionalValue
    public val allowRepeated: Boolean = b.allowRepeated
    internal val action = b.action

    init {
        require(optionalValue == null || (takesValue && !positional)) { "optionalValue is only for options" }
        require(!allowRepeated || !positional) { "allowRepeated is only for options and flags" }
    }

    internal val possibleValues: List<PossibleValue> get() = (value as? ValueKind.OneOf)?.values.orEmpty()
}

/** A command: its own arguments and, when it has them, its subcommands. */
public class Command internal constructor(
    b: CommandBuilder,
) {
    public val name: String = b.name
    public val about: String? = b.about
    public val longAbout: String? = b.longAbout
    public val version: String? = b.version
    public val aliases: List<String> = b.aliases.toList()
    public val hidden: Boolean = b.hidden
    public val args: List<Arg> = b.args.toList()
    public val subcommands: List<Command> = b.subcommands.toList()

    /** clap's derive sets `subcommand_required` and `arg_required_else_help` together for a required subcommand enum. */
    public val subcommandRequired: Boolean = b.subcommandRequired

    /** Opt into Clikt-compatible help on a missing child, rather than clap usage errors. */
    public val helpOnMissingSubcommand: Boolean = b.helpOnMissingSubcommand

    /** Add an explicit root `help [command ...]` spelling. */
    public val implicitHelpCommand: Boolean = b.implicitHelpCommand

    /** Every subcommand shows the root's version, as clap's `propagate_version`. */
    public val propagateVersion: Boolean = b.propagateVersion

    /** No `-h`/`--help` of its own, as clap's `disable_help_flag`; its errors then point at no help either. */
    public val disableHelpFlag: Boolean = b.disableHelpFlag
}

@DslMarker
public annotation class CliDsl

@CliDsl
public class ArgBuilder internal constructor(
    internal val id: String,
    internal val positional: Boolean,
    internal val takesValue: Boolean,
) {
    public var long: String? = null
    public var short: Char? = null
    public var valueName: String? = null
    public var value: ValueKind = ValueKind.Text
    public var help: String? = null
    public var longHelp: String? = null

    /** A positional that takes every remaining value, or an option that may be given again (clap's `Append`). */
    public var multiple: Boolean = false
    public var required: Boolean = false
    public var global: Boolean = false
    public var hidden: Boolean = false

    /** Shown in help as `[default: …]` and read when the argument is absent; never counts as given. */
    public var default: String? = null

    /** A word that looks like a flag this command does not have is taken as a value, as clap's `allow_hyphen_values`. */
    public var allowHyphenValues: Boolean = false

    /** A value for a bare option; null keeps the usual required-value behavior. */
    public var optionalValue: String? = null

    /** Opt into repeated non-multiple flags/options; the last occurrence wins. */
    public var allowRepeated: Boolean = false
    internal val requiredUnlessPresent = mutableListOf<String>()
    internal val conflictsWith = mutableListOf<String>()
    internal val requires = mutableListOf<String>()
    internal var action = Action.Set

    /** The help from a doc comment, as clap's derive reads one (see [docText]). */
    public fun doc(text: String): Unit {
        val (short, long) = docText(text)
        help = short
        longHelp = long
    }

    public fun requiredUnlessPresent(vararg ids: String): Unit {
        requiredUnlessPresent += ids
    }

    public fun conflictsWith(vararg ids: String): Unit {
        conflictsWith += ids
    }

    public fun requires(vararg ids: String): Unit {
        requires += ids
    }
}

@CliDsl
public class CommandBuilder internal constructor(
    internal val name: String,
) {
    public var about: String? = null
    public var longAbout: String? = null
    public var version: String? = null
    public var hidden: Boolean = false
    public var subcommandRequired: Boolean = false
    public var helpOnMissingSubcommand: Boolean = false
    public var implicitHelpCommand: Boolean = false
    public var propagateVersion: Boolean = false
    public var disableHelpFlag: Boolean = false
    internal val aliases = mutableListOf<String>()
    internal val args = mutableListOf<Arg>()
    internal val subcommands = mutableListOf<Command>()

    /** The about text from a doc comment, as clap's derive reads one (see [docText]). */
    public fun doc(text: String): Unit {
        val (short, long) = docText(text)
        about = short
        longAbout = long
    }

    /** Names that also select this command, listed in help as `[aliases: …]`. */
    public fun alias(vararg names: String): Unit {
        aliases += names
    }

    /** A boolean switch: present or not, given at most once. */
    public fun flag(
        id: String,
        block: ArgBuilder.() -> Unit = {},
    ): Unit {
        args += Arg(ArgBuilder(id, positional = false, takesValue = false).apply(block))
    }

    /** A `--name <VALUE>` option. */
    public fun option(
        id: String,
        block: ArgBuilder.() -> Unit = {},
    ): Unit {
        args += Arg(ArgBuilder(id, positional = false, takesValue = true).apply(block))
    }

    /** A value given by position, in declaration order. */
    public fun positional(
        id: String,
        block: ArgBuilder.() -> Unit = {},
    ): Unit {
        args += Arg(ArgBuilder(id, positional = true, takesValue = true).apply(block))
    }

    public fun subcommand(
        name: String,
        block: CommandBuilder.() -> Unit,
    ): Unit {
        subcommands += command(name, block)
    }
}

public fun command(
    name: String,
    block: CommandBuilder.() -> Unit,
): Command = Command(CommandBuilder(name).apply(block))

/**
 * Split a doc comment as clap's derive does.
 *
 * Paragraphs are separated by blank lines and each one's lines are joined with a space. The short text is the first
 * paragraph without its final period; the long text is every paragraph, and only exists when there are several.
 */
public fun docText(text: String): Pair<String, String?> {
    val paragraphs = mutableListOf<String>()
    val current = mutableListOf<String>()
    for (line in text.lines() + "") {
        if (line.isBlank()) {
            if (current.isNotEmpty()) paragraphs += current.joinToString(" ")
            current.clear()
        } else {
            current += line.trim()
        }
    }
    val first = paragraphs.firstOrNull().orEmpty()
    val short = if (first.endsWith('.') && !first.endsWith("..")) first.dropLast(1) else first
    return short to if (paragraphs.size > 1) paragraphs.joinToString("\n\n") else null
}
