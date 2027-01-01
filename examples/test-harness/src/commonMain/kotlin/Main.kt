import tessera.test.TerminalTester
import tessera.terminal.getEnv
import kotlin.system.exitProcess

/** Small native fixture, not a released CLI. The host adapter drives it through real streams. */
fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "cli" -> {
            println("input=${readlnOrNull()}; marker=${getEnv("TESSERA_TEST_MARKER")}; arg=${args.getOrNull(1)}")
            fixtureStderr("fixture diagnostic")
            exitProcess(7)
        }
        "screen" -> {
            val tester = TerminalTester(args[1].toInt(), args[2].toInt())
            val encoded = readln()
            require(encoded.length % 2 == 0 && encoded.all { it in "0123456789abcdefABCDEF" })
            val bytes = encoded.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            tester.feedUtf8(bytes)
            tester.assertReviewedSnapshot(args[3], args[4], args[5])
            println("snapshot matched")
        }
        else -> error("expected cli or screen")
    }
}

internal expect fun fixtureStderr(text: String)
