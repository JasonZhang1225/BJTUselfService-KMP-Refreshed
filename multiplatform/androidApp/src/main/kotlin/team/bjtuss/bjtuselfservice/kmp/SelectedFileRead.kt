package team.bjtuss.bjtuselfservice.kmp

import java.io.ByteArrayOutputStream
import java.io.InputStream

// 与桌面端一致，限制整次选择的总字节数。DocumentsProvider 可能不报告大小。
internal const val MAX_SELECTION_BYTES = 200 * 1024 * 1024

internal fun InputStream.readSelectedBytes(remaining: Int): ByteArray? {
    require(remaining in 0..MAX_SELECTION_BYTES)
    val buffer = ByteArray(32 * 1024)
    val out = ByteArrayOutputStream(minOf(remaining, buffer.size))
    while (true) {
        val left = remaining - out.size()
        val count = read(buffer, 0, minOf(buffer.size, left + 1))
        if (count < 0) return out.toByteArray()
        if (count > left) return null
        if (count == 0) throw java.io.IOException("File stream made no progress")
        out.write(buffer, 0, count)
    }
}
