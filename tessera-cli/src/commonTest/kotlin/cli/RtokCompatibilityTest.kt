package cli

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class RtokCompatibilityTest {
    private val compatibility = command("tool") {
        version = "1.0"
        subcommandRequired = true
        helpOnMissingSubcommand = true
        implicitHelpCommand = true
        option("config") { global = true; allowRepeated = true }
        subcommand("wrap") {
            option("http") { optionalValue = ""; allowRepeated = true }
            option("output") { short = 'o'; allowRepeated = true }
            option("item") { multiple = true }
            flag("all") { allowRepeated = true }
            positional("tail") { multiple = true }
            subcommand("ping") { alias("p") }
        }
        subcommand("group") {
            subcommandRequired = true
            helpOnMissingSubcommand = true
            subcommand("leaf") { flag("check") {} }
        }
    }

    private fun parsed(vararg args: String): Parsed = parse(compatibility, args.toList(), Settings("tool"))
    private fun run(vararg args: String): Matches = assertIs<Parsed.Run>(parsed(*args)).matches
    private fun wrap(vararg args: String): Matches = run("wrap", *args).subcommand!!.matches

    @Test fun optionalValueAndChild() {
        assertEquals(null, wrap().value("http"))
        assertEquals("", wrap("--http").value("http"))
        assertEquals("https://example.org", wrap("--http=https://example.org").value("http"))
        assertEquals("one", wrap("--http", "one", "two").value("http"))
        assertEquals(listOf("two"), wrap("--http", "one", "two").values("tail"))
        assertEquals("", wrap("--http", "--item", "x").value("http"))
        val child = wrap("--http", "p")
        assertEquals("", child.value("http"))
        assertEquals("ping", child.subcommand!!.name)
        assertEquals("", wrap("--http", "--", "ping", "--foo").value("http"))
        assertEquals(listOf("ping", "--foo"), wrap("--http", "--", "ping", "--foo").values("tail"))
    }

    @Test fun repetitionsGlobalsAndLiteralTail() {
        val match = run("--config", "a", "wrap", "--config", "b", "--output", "x", "-o", "y", "--all", "--all", "--item", "one", "--item", "two", "--", "-x", "--", "value")
        assertEquals("b", match.value("config"))
        val leaf = match.subcommand!!.matches
        assertEquals("b", leaf.value("config"))
        assertEquals("y", leaf.value("output"))
        assertTrue(leaf.flag("all"))
        assertEquals(listOf("one", "two"), leaf.values("item"))
        assertEquals(listOf("-x", "--", "value"), leaf.values("tail"))
        assertFalse(leaf.declares("foreign"))
        assertFailsWith<IllegalArgumentException> { leaf.value("foreign") }
    }

    @Test fun helpPathVersionAndDefaults() {
        val missing = assertIs<Parsed.Exit>(parsed("group"))
        assertEquals(0, missing.code)
        assertFalse(missing.stderr)
        assertEquals(listOf("tool", "group"), missing.path)
        val implicit = assertIs<Parsed.Exit>(parsed("help", "group", "leaf"))
        assertEquals(0, implicit.code)
        assertFalse(implicit.stderr)
        assertEquals(listOf("tool", "group", "leaf"), implicit.path)
        assertEquals(2, assertIs<Parsed.Exit>(parsed("help", "missing")).code)
        val version = assertIs<Parsed.Exit>(parsed("--version"))
        assertEquals(0, version.code)
        assertEquals(listOf("tool"), version.path)
        assertEquals(2, assertIs<Parsed.Exit>(parsed("wrap", "--version")).code)
        val strict = command("strict") { flag("all") {}; subcommandRequired = true; subcommand("run") {} }
        val duplicate = assertIs<Parsed.Exit>(parse(strict, listOf("--all", "--all"), Settings("strict")))
        assertEquals(2, duplicate.code)
        assertTrue(duplicate.stderr)
        assertEquals(2, assertIs<Parsed.Exit>(parse(strict, emptyList(), Settings("strict"))).code)
    }
    @Test fun clinkOptionalValueAndAliases() {
        val script = completions(compatibility, CompletionShell.Clink, "tool")
        assertTrue(script.contains("clink.argmatcher(\"tool\")"))
        assertTrue(script.contains("\"ping\" .. clink.argmatcher()"))
        assertTrue(script.contains("\"p\" .. clink.argmatcher()"))
        assertTrue(script.contains("\"--http\", \"--http=\" .. clink.argmatcher()"))
        assertFalse(valueOptions(compatibility, "wrap").contains("--http"))
        assertTrue(script.contains("\"--output\" .. clink.argmatcher()"))
    }

}
