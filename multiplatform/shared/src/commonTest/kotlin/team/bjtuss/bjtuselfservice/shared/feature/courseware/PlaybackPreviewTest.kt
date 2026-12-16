package team.bjtuss.bjtuselfservice.shared.feature.courseware

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import team.bjtuss.bjtuselfservice.shared.data.courseware.HlsMediaPlaylist

class PlaybackPreviewTest {
    @Test
    fun cacheKeyDropsVolatileQueryButKeepsTargetTime() {
        val first = playbackPreviewCacheKey(
            "https://lmt6.bjtu.edu.cn:8880/vod/a.m3u8?token=one#fragment",
            600_000,
        )
        val second = playbackPreviewCacheKey(
            "https://lmt6.bjtu.edu.cn:8880/vod/a.m3u8?token=two",
            600_000,
        )
        assertEquals(first, second, "同一路径不同 token 必须命中同一张预览")
        assertEquals("https://lmt6.bjtu.edu.cn:8880/vod/a.m3u8#600", first)
        assertNotEquals(first, playbackPreviewCacheKey("https://lmt6.bjtu.edu.cn:8880/vod/a.m3u8", 300_000))
    }

    @Test
    fun segmentIndexUsesTenMinutesAndFallsBackToMidpoint() {
        fun playlist(seconds: Double, count: Int) = HlsMediaPlaylist(List(count) { "segment-$it.ts" }, seconds)
        assertEquals(60, playbackPreviewSegmentIndex(playlist(7200.0, 720)))
        assertEquals(4, playbackPreviewSegmentIndex(playlist(80.0, 8)))
        assertEquals(0, playbackPreviewSegmentIndex(playlist(2.0, 1)))
    }
}
