package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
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
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetVariant
import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import team.bjtuss.bjtuselfservice.shared.feature.theme.contrastRatio
import team.bjtuss.bjtuselfservice.shared.feature.theme.hctFromArgb
import team.bjtuss.bjtuselfservice.shared.feature.theme.isDarkSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.nestedSurface
import team.bjtuss.bjtuselfservice.shared.feature.theme.relativeLuminance

/**
 * 自习室座位页面多色系对比度 + 离屏渲染验收：
 * - 穷举全部 15 套莫奈色卡 × 3 种配方 ×（浅色 / 深色 / 纯黑）= 135 套真实 ColorScheme，
 *   断言图例、数字胶囊、占比条、平面图座号在所有表面上的对比度与极性严格合规；
 * - 覆盖暖金（向阳金）、绿系（日本桥）、红橙系（日出）、交大蓝深色、纯黑 OLED 与详情选座弹层渲染。
 */
class LibrarySeatScreenRenderTest {

    @Test
    fun allMonetPalettesLightDarkAndPureBlackSatisfySeatPaletteContrast() {
        val modes = listOf(
            Triple("light", false, false),
            Triple("dark", true, false),
            Triple("pureBlack", true, true),
        )
        for (paletteDef in MonetPalettes.all) {
            for (variant in MonetVariant.entries) {
                for ((modeName, dark, pureBlack) in modes) {
                    val scheme = paletteDef.scheme(darkTheme = dark, pureBlack = pureBlack, variant = variant)
                    val seatPalette = seatStatusPaletteFor(scheme)
                    val tag = "${paletteDef.id}/${variant.name}/$modeName"

                    assertTrue(seatPalette.selectedSlotBg.alpha == 1f, "$tag selectedSlotBg must be opaque")
                    assertTrue(
                        (seatPalette.selectedSlotBg.relativeLuminance() < 0.18) == scheme.isDarkSurface,
                        "$tag selectedSlotBg must keep same light/dark polarity as scheme",
                    )

                    val surfaces = listOf(scheme.contentCard, scheme.nestedSurface, seatPalette.selectedSlotBg)
                    val swatches = listOf(
                        "available" to seatPalette.available,
                        "waitCheckIn" to seatPalette.waitCheckIn,
                        "checkedIn" to seatPalette.checkedIn,
                        "supervised" to seatPalette.supervised,
                    )
                    for ((roleName, swatch) in swatches) {
                        val fgContrast = contrastRatio(swatch.capsuleFg, swatch.capsuleBg)
                        assertTrue(fgContrast >= 4.5, "$tag $roleName capsuleFg/capsuleBg=$fgContrast < 4.5")
                        val onBarContrast = contrastRatio(swatch.onBar, swatch.bar)
                        assertTrue(onBarContrast >= 4.5, "$tag $roleName onBar/bar=$onBarContrast < 4.5")
                        surfaces.forEachIndexed { idx, surface ->
                            val barContrast = contrastRatio(swatch.bar, surface)
                            assertTrue(barContrast >= 3.0, "$tag $roleName bar/surface[$idx]=$barContrast < 3.0")
                            val bgContrast = contrastRatio(swatch.capsuleBg, surface)
                            assertTrue(bgContrast >= 1.12, "$tag $roleName capsuleBg/surface[$idx]=$bgContrast < 1.12")
                        }
                    }
                    val grayChroma = hctFromArgb(seatPalette.supervised.capsuleBg.toArgb()).chroma
                    assertTrue(grayChroma <= 8.0, "$tag supervised capsule should stay neutral grey, chroma=$grayChroma")

                    // 已选座位固定语义蓝：不随粉色/绿色等主题色变化，蓝底座号统一白色。
                    val picked = seatPalette.pickedSeat
                    val expectedFill = if (scheme.isDarkSurface) Color(0xFF3B82F6) else Color(0xFF2563EB)
                    val expectedRing = if (scheme.isDarkSurface) Color(0xFF4DA3FF) else Color(0xFF007AFF)
                    assertEquals(expectedFill, picked.fill, "$tag picked seat fill must stay fixed semantic blue")
                    assertEquals(expectedRing, picked.ring, "$tag picked seat ring must stay fixed semantic blue")
                    assertEquals(if (scheme.isDarkSurface) expectedRing else expectedFill, picked.text, "$tag picked hint must use the fixed semantic blue")
                    assertEquals(Color.White, picked.onFill, "$tag picked seat number must stay white")
                    assertTrue(contrastRatio(picked.onFill, picked.fill) >= 3.0, "$tag picked onFill/fill contrast too low")
                    assertTrue(contrastRatio(picked.fill, scheme.nestedSurface) >= 3.0, "$tag picked fill must stand out on nestedSurface")
                    assertTrue(contrastRatio(picked.text, scheme.nestedSurface) >= 3.0, "$tag picked hint must stand out on nestedSurface")
                    assertTrue(picked.ring != picked.fill, "$tag picked ring must remain distinct from fill")
                }
            }
        }
    }

    @Test
    fun renderLibrarySeatLayoutsAndDetailSheetWithoutCrash() = SwingUtilities.invokeAndWait {
        val cases = listOf(
            RenderCase("seat-palette-sunflower-light", createModel(20, 10, withReservations = true), 750, 1620, 2f, 1f, dark = false, pureBlack = false, expanded = false, paletteId = "sunflower"),
            RenderCase("seat-palette-japanesebridge-light", createModel(20, 10, withReservations = false), 750, 1520, 2f, 1f, dark = false, pureBlack = false, expanded = false, paletteId = "japanesebridge"),
            RenderCase("seat-palette-sunrise-light", createModel(20, 10, withReservations = false), 750, 1520, 2f, 1f, dark = false, pureBlack = false, expanded = false, paletteId = "sunrise"),
            RenderCase("seat-palette-bjtublue-dark", createModel(19, 0, morningEnded = true, afternoonEnded = true, withReservations = true), 750, 1620, 2f, 1f, dark = true, pureBlack = false, expanded = false, paletteId = "bjtublue"),
            RenderCase("seat-palette-pureblack", createModel(20, 10, withReservations = false), 750, 1520, 2f, 1f, dark = true, pureBlack = true, expanded = false, paletteId = "sunflower"),
            RenderCase("seat-compact-room-detail-sheet", createModel(20, 10, openRoomId = 12L), 750, 1620, 2f, 1f, dark = false, pureBlack = false, expanded = false, paletteId = "sunflower"),
            RenderCase("seat-portrait-detail-sheet-light", createModel(20, 10, openRoomId = 12L), 750, 1620, 2f, 1f, dark = false, pureBlack = false, expanded = false, paletteId = "sunflower"),
            RenderCase("seat-portrait-detail-sheet-dark", createModel(20, 10, openRoomId = 12L), 750, 1620, 2f, 1f, dark = true, pureBlack = false, expanded = false, paletteId = "bjtublue"),
            RenderCase("seat-wide-split-dialog-light", createModel(20, 10, openRoomId = 12L), 1770, 1140, 1.5f, 1f, dark = false, pureBlack = false, expanded = true, paletteId = "sunflower"),
            RenderCase("seat-wide-split-dialog-dark", createModel(20, 10, openRoomId = 12L), 1770, 1140, 1.5f, 1f, dark = true, pureBlack = false, expanded = false, paletteId = "bjtublue"),
            RenderCase("seat-landscape-phone-split-dialog-light", createModel(20, 10, openRoomId = 12L), 1688, 780, 2f, 1f, dark = false, pureBlack = false, expanded = false, paletteId = "sunflower"),
            RenderCase("seat-portrait-detail-unselected-hint-light", createModel(20, 10, openRoomId = 12L, pickSeat = false), 750, 1620, 2f, 1f, dark = false, pureBlack = false, expanded = false, paletteId = "sunflower"),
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
                    pureBlack = cfg.pureBlack,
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
        val pureBlack: Boolean,
        val expanded: Boolean,
        val paletteId: String?,
    )

    private fun createModel(
        hour: Int,
        minute: Int,
        morningEnded: Boolean = false,
        afternoonEnded: Boolean = false,
        withReservations: Boolean = false,
        openRoomId: Long? = null,
        pickSeat: Boolean = true,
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
                    LibrarySeatRoomOverview(12, "第一自习室（5层）", 207, 160, slotStats = listOf(s0(207, 120, 32, 48, sup = 7), s1(207, 86, 44, 70, sup = 7), s2(207, 65, 29, 108, sup = 5))),
                    LibrarySeatRoomOverview(13, "第二自习室（5层）", 217, 175, slotStats = listOf(s0(217, 110, 40, 61, sup = 6), s1(217, 72, 55, 84, sup = 6), s2(217, 50, 38, 124, sup = 5))),
                    LibrarySeatRoomOverview(14, "第三自习室（2层）", 201, 195, slotStats = listOf(s0(201, 95, 30, 72, sup = 4), s1(201, 60, 42, 95, sup = 4), s2(201, 44, 26, 128, sup = 3))),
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
                    if (pickSeat) it.pickSeat("001")
                }
            }
        }
    }
}
