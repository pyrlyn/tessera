import cli.Parsed
import cli.command
import cli.parse
import cli.terminalSettings
import cli.write
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val tree = command("maven-cli-proof") {
        about = "Independent Maven consumer proof."
        version = "0.1.0-rc.4"
        option("name") {
            required = true
            doc("Name to print")
        }
    }
    when (val result = parse(tree, args.toList(), terminalSettings("maven-cli-proof"))) {
        is Parsed.Run -> println("hello:${checkNotNull(result.matches.value("name"))}")
        is Parsed.Exit -> {
            result.write()
            exitProcess(result.code)
        }
    }
}
