package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

/**
 * 图书馆座位查询页面离屏渲染验收：覆盖早/午/晚不同开放态、未放座态、浅/深色与宽屏。
 */
class LibrarySeatScreenRenderTest {

    @Test
    fun renderLibrarySeatLayouts() = SwingUtilities.invokeAndWait {
        val cases = listOf(
            RenderCase("seat-compact-morning-light", createModel(8, 30), 750, 1520, 2f, 1f, dark = false, expanded = false),
            RenderCase("seat-compact-afternoon-light", createModel(15, 0, morningEnded = true), 750, 1520, 2f, 1f, dark = false, expanded = false),
            RenderCase("seat-compact-evening-dark", createModel(19, 0, morningEnded = true, afternoonEnded = true), 750, 1520, 2f, 1f, dark = true, expanded = false),
            RenderCase("seat-compact-after20-light", createModel(20, 15, morningEnded = true, afternoonEnded = true), 750, 1520, 2f, 1f, dark = false, expanded = false),
            RenderCase("seat-wide-light", createModel(15, 0, morningEnded = true), 1620, 1080, 1.5f, 1f, dark = false, expanded = true),
        )
        cases.forEach { cfg ->
            val scene = ImageComposeScene(
                width = cfg.width,
                height = cfg.height,
                density = Density(cfg.density, cfg.fontScale),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(useDarkTheme = cfg.dark, dynamicColorEnabled = false) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        LibrarySeatWorkspace(
                            model = cfg.model,
                            expanded = cfg.expanded,
                            onOpenExternalUrl = {},
                            holdNetwork = true,
                        )
                    }
                }
            }
            try {
                repeat(4) { scene.render(1_000_000_000L + it * 100_000_000L).close() }
                val image = scene.render(2_000_000_000L)
                try {
                    val data = image.encodeToData(EncodedImageFormat.PNG)!!
                    File("build/reports/library-seat-ui/${cfg.name}.png")
                        .apply { parentFile.mkdirs(); writeBytes(data.bytes) }
                    data.close()
                } finally {
                    image.close()
                }
            } finally {
                scene.close()
            }
        }
    }

    private data class RenderCase(
        val name: String,
        val model: LibrarySeatModel,
        val width: Int,
        val height: Int,
        val density: Float,
        val fontScale: Float,
        val dark: Boolean,
        val expanded: Boolean,
    )

    private fun createModel(
        hour: Int,
        minute: Int,
        morningEnded: Boolean = false,
        afternoonEnded: Boolean = false,
    ): LibrarySeatModel {
        val instant = LocalDateTime(2026, 12, 16, hour, minute).toInstant(SchoolTimeZone)
        val clock = object : Clock { override fun now(): Instant = instant }
        val slots = DEFAULT_BJTU_SEAT_SLOTS
        fun s0(cap: Int, avail: Int, wait: Int, inUse: Int, away: Int = 0, sup: Int = 0) =
            if (morningEnded) LibrarySeatSlotStats(slots[0], cap, LibrarySeatSlotAvailability.ENDED)
            else LibrarySeatSlotStats(slots[0], cap, LibrarySeatSlotAvailability.OPEN, avail, wait, inUse, awayCount = away, supervisedCount = sup)
        fun s1(cap: Int, avail: Int, wait: Int, inUse: Int, away: Int = 0, sup: Int = 0) =
            if (afternoonEnded) LibrarySeatSlotStats(slots[1], cap, LibrarySeatSlotAvailability.ENDED)
            else LibrarySeatSlotStats(slots[1], cap, LibrarySeatSlotAvailability.OPEN, avail, wait, inUse, awayCount = away, supervisedCount = sup)
        fun s2(cap: Int, avail: Int, wait: Int, inUse: Int, away: Int = 0, sup: Int = 0) =
            LibrarySeatSlotStats(slots[2], cap, LibrarySeatSlotAvailability.OPEN, avail, wait, inUse, awayCount = away, supervisedCount = sup)

        val repo = object : LibrarySeatRepository {
            override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
                val rooms = listOf(
                    LibrarySeatRoomOverview(12, "第一自习室（5层）", 207, 160, slotStats = listOf(s0(207, 47, 26, 120, away = 8, sup = 6), s1(207, 19, 31, 145, away = 7, sup = 5), s2(207, 6, 14, 180, away = 4, sup = 3))),
                    LibrarySeatRoomOverview(13, "第二自习室（5层）", 217, 175, slotStats = listOf(s0(217, 42, 34, 130, away = 6, sup = 5), s1(217, 11, 22, 176, away = 4, sup = 4), s2(217, 0, 19, 192, away = 3, sup = 3))),
                    LibrarySeatRoomOverview(14, "第三自习室（2层）", 201, 195, slotStats = listOf(s0(201, 6, 18, 170, away = 4, sup = 3), s1(201, 0, 9, 186, away = 3, sup = 3), s2(201, 4, 2, 190, away = 3, sup = 2))),
                    LibrarySeatRoomOverview(17, "中厅研讨室（5层）", 24, 24, slotStats = listOf(s0(24, 0, 3, 20, sup = 1), s1(24, 2, 1, 20, sup = 1), s2(24, 0, 2, 22))),
                )
                return LibrarySeatDaySnapshot(date, slots, rooms, maxAdvanceDays = 1, fetchedAtEpochSeconds = instant.epochSeconds)
            }
            override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
                LibrarySeatRoomGrid(roomId, listOf("001", "005", "012", "033", "096", "107"))
        }
        return LibrarySeatModel(repo, clock = clock).also { runBlocking { it.initialize() } }
    }

    private fun createNotOpenTomorrowModel(): LibrarySeatModel {
        val instant = LocalDateTime(2026, 12, 16, 19, 0).toInstant(SchoolTimeZone)
        val openAt = LocalDateTime(2026, 12, 16, 20, 0).toInstant(SchoolTimeZone).toEpochMilliseconds()
        val clock = object : Clock { override fun now(): Instant = instant }
        val slots = DEFAULT_BJTU_SEAT_SLOTS
        val repo = object : LibrarySeatRepository {
            override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
                val rooms = listOf(
                    LibrarySeatRoomOverview(12, "第一自习室（5层）", 207, 0, beforeOpenEpochMillis = openAt, slotStats = slots.map { LibrarySeatSlotStats(it, 207, LibrarySeatSlotAvailability.NOT_OPEN_YET) }),
                    LibrarySeatRoomOverview(13, "第二自习室（5层）", 217, 0, beforeOpenEpochMillis = openAt, slotStats = slots.map { LibrarySeatSlotStats(it, 217, LibrarySeatSlotAvailability.NOT_OPEN_YET) }),
                )
                return LibrarySeatDaySnapshot(date, slots, rooms, maxAdvanceDays = 1, fetchedAtEpochSeconds = instant.epochSeconds, openAtEpochMillis = openAt)
            }
            override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid = LibrarySeatRoomGrid(roomId, emptyList())
        }
        return LibrarySeatModel(repo, clock = clock).also {
            runBlocking {
                it.initialize()
                it.selectDay(LibrarySeatDayOption.TOMORROW)
            }
        }
    }
}
