package tessera.snapshot

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.convert
import platform.posix.errno
import platform.posix.mkdir

@OptIn(ExperimentalForeignApi::class)
internal actual fun createDirectory(path: String): Int = if (mkdir(path, 0x1FFu.convert()) == 0) 0 else errno
