@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.windows.DWORDVar
import platform.windows.GetStdHandle
import platform.windows.STD_ERROR_HANDLE
import platform.windows.WriteFile

internal actual fun fixtureStderr(text: String) {
    val bytes = (text + "\n").encodeToByteArray()
    memScoped {
        val written = alloc<DWORDVar>()
        val success = bytes.usePinned {
            WriteFile(GetStdHandle(STD_ERROR_HANDLE), it.addressOf(0), bytes.size.toUInt(), written.ptr, null)
        }
        check(success != 0 && written.value == bytes.size.toUInt()) { "fixture stderr write failed" }
    }
}
