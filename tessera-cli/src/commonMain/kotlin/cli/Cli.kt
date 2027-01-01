package cli

/** clap's width when neither the terminal nor `COLUMNS` gives one. */
public const val DEFAULT_WIDTH: Int = 100

/**
 * How [parse] writes.
 *
 * [binName] is what usage calls the program (clap takes it from `argv[0]`); [width] is the terminal's columns, which
 * clap with `wrap_help` uses uncapped; [color] paints help and errors with clap's default styles, which [plain] can
 * take back out for a stream that shows no colour, as anstream does.
 */
public class Settings(
    public val binName: String,
    public val width: Int = DEFAULT_WIDTH,
    public val color: Boolean = false,
)

/** What [parse] found: arguments to run with, or a text to print and an exit code. */
public sealed interface Parsed {
    public class Run(
        public val matches: Matches,
    ) : Parsed

    /** Help or a version line on stdout with code 0, or an error (or help, when nothing was given) on stderr with 2. */
    public class Exit(
        public val text: String,
        public val stderr: Boolean,
        public val code: Int,
        /** Canonical command path, beginning at the root. */
        public val path: List<String> = emptyList(),
    ) : Parsed
}

/** The subcommand a level ran, by its canonical name even when an alias selected it. */
public class Subcommand(
    public val name: String,
    public val matches: Matches,
)

/**
 * The arguments one command level ended up with: given here or, for a global, at any level of the line, the deepest
 * one winning.
 *
 * Asking for an id the command does not declare is a programming error and throws, as clap panics on one.
 */
public class Matches internal constructor(
    private val node: Node,
    private val given: Map<String, List<String>>,
    public val subcommand: Subcommand?,
) {
    private fun arg(id: String): Arg = node.find(id) ?: throw IllegalArgumentException("'${node.usageName}' has no argument '$id'")

    /** Whether this command declares the id, including inherited globals. */
    public fun declares(id: String): Boolean = node.find(id) != null

    /** Whether the argument was given; its default does not count. */
    public fun present(id: String): Boolean = arg(id).let { id in given }

    public fun flag(id: String): Boolean = present(id)

    /** The value given, else the default, else null. */
    public fun value(id: String): String? = values(id).firstOrNull()

    public fun values(id: String): List<String> = given[id] ?: listOfNotNull(arg(id).default)

    /** The value of a [ValueKind.Ranged] argument. */
    public fun long(id: String): Long? = value(id)?.toLong()
}

/** Read [args] (without the program name) against [root], answering exactly as a clap 4.6 program would. */
public fun parse(
    root: Command,
    args: List<String>,
    settings: Settings,
): Parsed {
    val ctx = Ctx(Style(settings.color), settings.width)
    return try {
        val node = Node(root, null, settings.binName)
        if (root.implicitHelpCommand && args.firstOrNull() == "help" && node.child("help") == null) {
            var selected = node
            for (name in args.drop(1)) {
                selected = selected.child(name) ?: throw Errors(selected, ctx.style).unrecognizedSubcommand(name, didYouMean(name, selected.subcommandNames))
            }
            Parsed.Exit(Help(selected, ctx.style, ctx.width, long = false).render(), stderr = false, code = 0, path = selected.path)
        } else {
            Parsed.Run(matches(Parser(node, args, 0, ctx).parse()))
        }
    } catch (stop: Stop) {
        Parsed.Exit(stop.text, stop.stderr, stop.code, stop.path)
    }
}

/** The help `-h` (or, with [long], `--help`) prints for the command at [path] below [root]. */
public fun help(
    root: Command,
    path: List<String>,
    settings: Settings,
    long: Boolean = false,
): String {
    var node = Node(root, null, settings.binName)
    for (name in path) node = node.child(name) ?: throw IllegalArgumentException("'${node.usageName}' has no subcommand '$name'")
    return Help(node, Style(settings.color), settings.width, long).render()
}

/** Give every level the deepest explicit value of each global it knows, as clap's `propagate_globals` does. */
private fun matches(root: Level): Matches {
    val chain = generateSequence(root) { it.sub }.toList()
    val globals =
        chain
            .flatMap { level ->
                level.node.args
                    .filter { it.global }
                    .map { it.id }
            }.distinct()
    for (id in globals) {
        val winner = chain.lastOrNull { id in it.values }?.values?.get(id) ?: continue
        chain.filter { it.node.find(id) != null }.forEach { it.values[id] = winner }
    }
    return build(root)
}

private fun build(level: Level): Matches = Matches(level.node, level.values, level.sub?.let { Subcommand(it.node.cmd.name, build(it)) })
