package tessera.terminal

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fputs

public actual fun systemTerminal(): Terminal = PosixTerminal()

@OptIn(ExperimentalForeignApi::class)
public actual fun getEnv(name: String): String? = platform.posix.getenv(name)?.toKString()

@OptIn(ExperimentalForeignApi::class)
public actual fun writeTextFile(path: String, text: String) {
    val f = fopen(path, "w") ?: throw IllegalStateException("Cannot open $path for writing")
    try {
        if (fputs(text, f) < 0) throw IllegalStateException("Cannot write $path")
    } finally {
        fclose(f)
    }
}
