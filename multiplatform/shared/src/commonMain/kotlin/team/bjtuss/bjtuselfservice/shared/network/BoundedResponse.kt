package team.bjtuss.bjtuselfservice.shared.network

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.io.Buffer
import kotlinx.io.readByteArray

/** 仅在 prepareRequest(...).execute { ... } 中使用，避免 Ktor 先缓存整个响应。
 * 按实际读取字节数限长，不依赖响应头。超限后由 execute 关闭剩余响应。
 */
internal suspend fun HttpResponse.boundedBody(maxBytes: Int): ByteArray? =
    bodyAsChannel().readBounded(maxBytes)

internal suspend fun ByteReadChannel.readBounded(maxBytes: Int): ByteArray? {
    require(maxBytes in 0 until Int.MAX_VALUE)
    val result = Buffer()
    val chunk = ByteArray(minOf(maxBytes + 1, 32 * 1024))
    while (true) {
        val remaining = maxBytes - result.size.toInt()
        val count = readAvailable(chunk, 0, minOf(remaining + 1, chunk.size))
        if (count == -1) return result.readByteArray()
        if (count > remaining) return null
        if (count > 0) result.write(chunk, 0, count)
    }
}
