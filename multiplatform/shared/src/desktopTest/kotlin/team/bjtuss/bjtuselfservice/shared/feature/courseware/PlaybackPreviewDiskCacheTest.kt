package team.bjtuss.bjtuselfservice.shared.feature.courseware

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path

class PlaybackPreviewDiskCacheTest {
    @Test
    fun writesReadsExpiresAndTrims() = runBlocking {
        val root = Files.createTempDirectory("bjtu-preview-cache-").toFile()
        try {
            var now = 1_000L
            val cache = PlaybackPreviewDiskCache(
                root = Path(root.absolutePath),
                maxFiles = 2,
                maxBytes = 1_024,
                maxAgeSeconds = 10,
                nowSeconds = { now },
            )
            cache.write("first", byteArrayOf(1, 2, 3))
            assertContentEquals(byteArrayOf(1, 2, 3), cache.read("first"))

            now += 20
            assertNull(cache.read("first"), "过期缓存必须删除并视为未命中")

            now = 2_000L
            cache.write("a", ByteArray(400))
            cache.write("b", ByteArray(400))
            cache.write("c", ByteArray(400))
            val jpg = root.listFiles().orEmpty().filter { it.name.endsWith(".jpg") }
            assertEquals(2, jpg.size, "超过 maxFiles 时必须从最旧开始清理")
            assertTrue(jpg.sumOf { it.length() } <= 1_024, "总大小不能超过 maxBytes")
        } finally {
            root.deleteRecursively()
        }
    }
}
