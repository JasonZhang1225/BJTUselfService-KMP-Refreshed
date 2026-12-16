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
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatGridPoint
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatMapElement
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatMapElementType
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

/**
 * 自习室座位页面离屏渲染验收：
 * - 覆盖暖金莫奈色卡（验证选中时段绝不反色）、浅/深色、宽屏、个人有效预约、切换日期加载中（顶部今明切换保留）
 *   以及非 iOS `AppleSheet(fitContentHeight = true)` 详情选座弹层（防止 Android 双层 verticalScroll 崩溃回归）。
 */
class LibrarySeatScreenRenderTest {

    @Test
    fun renderLibrarySeatLayoutsAndDetailSheetWithoutCrash() = SwingUtilities.invokeAndWait {
        val cases = listOf(
            RenderCase("seat-compact-morning-sunflower", createModel(20, 10, withReservations = true), 750, 1620, 2f, 1f, dark = false, expanded = false, paletteId = "sunflower"),
            RenderCase("seat-wide-sunflower", createModel(20, 10, withReservations = true), 1620, 1080, 1.5f, 1f, dark = false, expanded = true, paletteId = "sunflower"),
            RenderCase("seat-compact-evening-dark", createModel(19, 0, morningEnded = true, afternoonEnded = true), 750, 1520, 2f, 1f, dark = true, expanded = false, paletteId = null),
            RenderCase("seat-compact-loading-keeps-switcher", createUnloadedModel(20, 10), 750, 1520, 2f, 1f, dark = false, expanded = false, paletteId = "sunflower"),
            RenderCase("seat-compact-room-detail-sheet", createModel(20, 10, openRoomId = 12L), 750, 1620, 2f, 1f, dark = false, expanded = false, paletteId = "sunflower"),
        )
        cases.forEach { cfg ->
            val scene = ImageComposeScene(
                width = cfg.width,
                height = cfg.height,
                density = Density(cfg.density, cfg.fontScale),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(
                    useDarkTheme = cfg.dark,
                    dynamicColorEnabled = false,
                    paletteId = cfg.paletteId,
                ) {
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
        val paletteId: String?,
    )

    private fun createUnloadedModel(hour: Int, minute: Int): LibrarySeatModel {
        val instant = LocalDateTime(2026, 12, 16, hour, minute).toInstant(SchoolTimeZone)
        val clock = object : Clock { override fun now(): Instant = instant }
        val repo = object : LibrarySeatRepository {
            override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot = error("holdNetwork=true")
            override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid = LibrarySeatRoomGrid(roomId, emptyList())
        }
        return LibrarySeatModel(repo, clock = clock)
    }

    private fun createModel(
        hour: Int,
        minute: Int,
        morningEnded: Boolean = false,
        afternoonEnded: Boolean = false,
        withReservations: Boolean = false,
        openRoomId: Long? = null,
    ): LibrarySeatModel {
        val instant = LocalDateTime(2026, 12, 16, hour, minute).toInstant(SchoolTimeZone)
        val clock = object : Clock { override fun now(): Instant = instant }
        val slots = DEFAULT_BJTU_SEAT_SLOTS
        val occupiedSample = mapOf("002" to 0, "003" to 1, "004" to 3, "005" to 5)
        fun s0(cap: Int, avail: Int, wait: Int, inUse: Int, away: Int = 0, sup: Int = 0) =
            if (morningEnded) LibrarySeatSlotStats(slots[0], cap, LibrarySeatSlotAvailability.ENDED)
            else LibrarySeatSlotStats(slots[0], cap, LibrarySeatSlotAvailability.OPEN, avail, wait, inUse, awayCount = away, supervisedCount = sup, occupiedSeatNums = occupiedSample.keys, seatStatusByNum = occupiedSample)
        fun s1(cap: Int, avail: Int, wait: Int, inUse: Int, away: Int = 0, sup: Int = 0) =
            if (afternoonEnded) LibrarySeatSlotStats(slots[1], cap, LibrarySeatSlotAvailability.ENDED)
            else LibrarySeatSlotStats(slots[1], cap, LibrarySeatSlotAvailability.OPEN, avail, wait, inUse, awayCount = away, supervisedCount = sup, occupiedSeatNums = occupiedSample.keys, seatStatusByNum = occupiedSample)
        fun s2(cap: Int, avail: Int, wait: Int, inUse: Int, away: Int = 0, sup: Int = 0) =
            LibrarySeatSlotStats(slots[2], cap, LibrarySeatSlotAvailability.OPEN, avail, wait, inUse, awayCount = away, supervisedCount = sup, occupiedSeatNums = occupiedSample.keys, seatStatusByNum = occupiedSample)

        val sampleReservations = if (withReservations) {
            listOf(
                LibrarySeatReservation(
                    id = 1001L,
                    roomId = 13L,
                    roomName = "第二自习室（5层）",
                    seatNum = "088",
                    today = "2026-12-16",
                    startTimeEpochMillis = LocalDateTime(2026, 12, 16, 18, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
                    endTimeEpochMillis = LocalDateTime(2026, 12, 16, 23, 55).toInstant(SchoolTimeZone).toEpochMilliseconds(),
                    expireTimeEpochMillis = LocalDateTime(2026, 12, 16, 23, 55).toInstant(SchoolTimeZone).toEpochMilliseconds(),
                    durationHours = "5.9",
                    status = LibrarySeatReservationStatus.IN_USE,
                ),
                LibrarySeatReservation(
                    id = 1002L,
                    roomId = 12L,
                    roomName = "第一自习室（5层）",
                    seatNum = "012",
                    today = "2026-12-17",
                    startTimeEpochMillis = LocalDateTime(2026, 12, 17, 8, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
                    endTimeEpochMillis = LocalDateTime(2026, 12, 17, 23, 55).toInstant(SchoolTimeZone).toEpochMilliseconds(),
                    expireTimeEpochMillis = LocalDateTime(2026, 12, 17, 8, 20).toInstant(SchoolTimeZone).toEpochMilliseconds(),
                    durationHours = "15.9",
                    status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
                ),
            )
        } else {
            emptyList()
        }

        val repo = object : LibrarySeatRepository {
            override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
                val rooms = listOf(
                    LibrarySeatRoomOverview(12, "第一自习室（5层）", 207, 160, slotStats = listOf(s0(207, 197, 10, 0), s1(207, 179, 28, 0), s2(207, 178, 29, 0))),
                    LibrarySeatRoomOverview(13, "第二自习室（5层）", 217, 175, slotStats = listOf(s0(217, 190, 27, 0), s1(217, 160, 57, 0), s2(217, 158, 59, 0))),
                    LibrarySeatRoomOverview(14, "第三自习室（2层）", 201, 195, slotStats = listOf(s0(201, 180, 21, 0), s1(201, 165, 36, 0), s2(201, 166, 35, 0))),
                )
                return LibrarySeatDaySnapshot(date, slots, rooms, maxAdvanceDays = 1, fetchedAtEpochSeconds = instant.epochSeconds)
            }

            override suspend fun loadIndexSummary(): LibrarySeatIndexSummary =
                LibrarySeatIndexSummary(currentReservations = sampleReservations)

            override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid {
                val points = (1..24).map { idx ->
                    LibrarySeatGridPoint(
                        seatNum = idx.toString().padStart(3, '0'),
                        x = 2 + ((idx - 1) % 6) * 2,
                        y = 2 + ((idx - 1) / 6) * 2,
                        reservable = true,
                    )
                }
                val elements = listOf(
                    LibrarySeatMapElement(1, 1, LibrarySeatMapElementType.DOOR),
                    LibrarySeatMapElement(7, 5, LibrarySeatMapElementType.COLUMN),
                    LibrarySeatMapElement(14, 2, LibrarySeatMapElementType.WINDOW),
                )
                return LibrarySeatRoomGrid(
                    roomId = roomId,
                    seatNums = points.map { it.seatNum },
                    gridWidth = 15,
                    gridHeight = 10,
                    seats = points,
                    elements = elements,
                )
            }
        }
        return LibrarySeatModel(repo, clock = clock).also {
            runBlocking {
                it.initialize()
                if (openRoomId != null) {
                    it.openRoomDetail(openRoomId)
                    it.toggleBookingSlot("14:00-18:00")
                    it.pickSeat("001")
                }
            }
        }
    }
}
