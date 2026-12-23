package tessera.terminal

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.wcstr
import platform.posix._wfopen
import platform.posix._wgetenv
import platform.posix.fclose
import platform.posix.fwrite

public actual fun systemTerminal(): Terminal = WindowsTerminal()

@OptIn(ExperimentalForeignApi::class)
public actual fun getEnv(name: String): String? = _wgetenv(name.wcstr)?.toKString()

@OptIn(ExperimentalForeignApi::class)
public actual fun writeTextFile(path: String, text: String) {
    // Binary mode: the file gets the same bytes as on macOS and Linux, without added carriage returns.
    val f = _wfopen(path.wcstr, "wb".wcstr) ?: throw IllegalStateException("Cannot open $path for writing")
    var written = true
    try {
        val bytes = text.encodeToByteArray()
        if (bytes.isNotEmpty()) {
            written = bytes.usePinned { fwrite(it.addressOf(0), 1u, bytes.size.convert(), f) }.toInt() == bytes.size
        }
    } finally {
        if (fclose(f) != 0) written = false
    }
    if (!written) throw IllegalStateException("Cannot write $path")
}
