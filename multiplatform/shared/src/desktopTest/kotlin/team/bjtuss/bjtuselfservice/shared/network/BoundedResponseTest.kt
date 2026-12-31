package team.bjtuss.bjtuselfservice.shared.network

import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking

class BoundedResponseTest {
    @Test
    fun acceptsEmptyAndExactLimitAcrossChunks() = runBlocking {
        assertContentEquals(byteArrayOf(), ByteReadChannel(byteArrayOf()).readBounded(0))
        val payload = ByteArray(65_537) { it.toByte() }
        assertContentEquals(payload, ByteReadChannel(payload).readBounded(payload.size))
    }

    @Test
    fun stopsReadingAfterTheFirstExcessByteWithoutAContentLength() = runBlocking {
        val channel = ByteReadChannel(ByteArray(65_537))
        assertNull(channel.readBounded(32_768))
        assertEquals(32_768, channel.readBounded(32_768)?.size)
        assertNull(ByteReadChannel(byteArrayOf(1)).readBounded(0))
    }
}
