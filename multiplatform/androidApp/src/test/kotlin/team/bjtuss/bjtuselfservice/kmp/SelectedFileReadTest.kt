package team.bjtuss.bjtuselfservice.kmp

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SelectedFileReadTest {
    @Test
    fun exactLimitAndEmptyFileAreAllowed() {
        val bytes = ByteArray(65536) { it.toByte() }
        assertArrayEquals(bytes, bytes.inputStream().readSelectedBytes(bytes.size))
        assertArrayEquals(byteArrayOf(), byteArrayOf().inputStream().readSelectedBytes(0))
    }

    @Test
    fun nextFileStopsAtTheFirstByteBeyondTheRemainingBudget() {
        val first = byteArrayOf(1, 2).inputStream().readSelectedBytes(3)!!
        val second = byteArrayOf(3, 4, 5, 6).inputStream()
        assertNull(second.readSelectedBytes(3 - first.size))
        assertEquals(2, second.available())
    }
}
