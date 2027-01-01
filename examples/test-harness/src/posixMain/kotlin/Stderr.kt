@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

import platform.posix.fputs
import platform.posix.stderr

internal actual fun fixtureStderr(text: String) {
    check(fputs(text + "\n", stderr) >= 0) { "fixture stderr write failed" }
}
