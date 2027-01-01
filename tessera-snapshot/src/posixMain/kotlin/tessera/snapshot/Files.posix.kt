package tessera.snapshot

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.EEXIST
import platform.posix.ENOENT
import platform.posix.errno
import platform.posix.fclose
import platform.posix.ferror
import platform.posix.fopen
import platform.posix.fread
import platform.posix.remove
import platform.posix.strerror
import tessera.terminal.writeTextFile

@OptIn(ExperimentalForeignApi::class)
internal actual fun readFile(path: String): String? {
    val file = fopen(path, "rb") ?: run {
        if (errno == ENOENT) return null
        throw IllegalStateException("Cannot open $path: ${strerror(errno)?.toKString()}")
    }
    try {
        var bytes = ByteArray(16 * 1024)
        var size = 0
        while (true) {
            if (size == bytes.size) bytes = bytes.copyOf(size * 2)
            val n = bytes.usePinned { fread(it.addressOf(size), 1.convert(), (bytes.size - size).convert(), file) }.toInt()
            if (n == 0) break
            size += n
        }
        if (ferror(file) != 0) throw IllegalStateException("Cannot read $path")
        return bytes.decodeToString(0, size)
    } finally {
        fclose(file)
    }
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun writeFile(path: String, text: String) {
    path.indices.filter { path[it] == '/' && it > 0 }.forEach { end ->
        val directory = path.substring(0, end)
        val error = createDirectory(directory)
        if (error != 0 && error != EEXIST) {
            throw IllegalStateException("Cannot create $directory: ${strerror(error)?.toKString()}")
        }
    }
    writeTextFile(path, text)
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun deleteFile(path: String) {
    remove(path)
}

/** Returns zero on success or the captured errno. The native mode_t ABI differs by POSIX family. */
internal expect fun createDirectory(path: String): Int
