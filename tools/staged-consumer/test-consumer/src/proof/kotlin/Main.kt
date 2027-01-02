import tessera.test.TerminalTester
import tessera.test.testUi
import tessera.ui.getValue
import tessera.ui.mutableStateOf
import tessera.ui.setValue

fun main(args: Array<String>) {
    require(args.size == 3) { "usage: test-consumer <goldens> <failure-directory> <positive|missing|changed>" }
    val (goldens, failures, mode) = args
    // Resolve UI and snapshot types transitively from the external tessera-test artifact.
    val ui = testUi(20, 4) {
        var n by remember { mutableStateOf(0) }
        onKey("enter", "increment") { n++ }
        text("count=$n")
    }
    ui.press("enter")
    ui.resize(24, 6)
    ui.advance(100)
    check("count=1" in ui.text && ui.now == 100L && ui.render().width == 24)

    val screen = TerminalTester(8, 2)
    val text = if (mode == "changed") "\u001b[32mOK\u001b[0m" else "\u001b[31mOK\u001b[0m"
    screen.feedUtf8(text.encodeToByteArray())
    when (mode) {
        "positive", "changed" -> screen.assertReviewedSnapshot("red-ok", goldens, failures)
        "missing" -> screen.assertReviewedSnapshot("missing", goldens, failures)
        else -> error("unknown mode")
    }
    // The failure modes above must not reach this marker.
    println("TESSERA_TEST_CONSUMER_OK")
}
