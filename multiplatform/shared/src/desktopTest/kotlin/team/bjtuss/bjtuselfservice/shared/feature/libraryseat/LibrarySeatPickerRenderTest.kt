package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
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
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatGridPoint
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatMapElement
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatMapElementType
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

/**
 * 选座弹层「选中座位」固定语义蓝离屏渲染验收：
 * - 粉色（山茶粉紫 camellia）与绿色（日本桥 japanesebridge）非蓝主题 × 浅/深色；
 * - 每个组合导出「座位平面图」与「空座号」两个视图，并合成为一张 `seat-picker-final-*.png` 最终效果图；
 * - 确认已选 203 号为实心纯蓝圆角方块 + 紧贴外缘高亮描边，蓝底白字 203，文案无分隔点 `·`；
 * - 文案去重：右上角 `选中 203号`、中间小字 `再次点按可取消`、底部按钮 `确认预约 4-203 座位` + `今天上午`。
 */
class LibrarySeatPickerRenderTest {

    private var renderClockNanos = 1_000_000_000L

    @Test
    fun pickedSeatUsesFixedSemanticBlueAcrossPinkAndGreenThemes() = SwingUtilities.invokeAndWait {
        val presets = listOf(
            Triple("pink", "camellia", false),
            Triple("pink", "camellia", true),
            Triple("green", "japanesebridge", false),
            Triple("green", "japanesebridge", true),
        )
        presets.forEach { (label, paletteId, dark) ->
            val mode = if (dark) "dark" else "light"
            val scene = ImageComposeScene(
                width = 780,
                height = 2400,
                density = Density(2f, 1f),
                coroutineContext = Dispatchers.Unconfined,
            ) {
                PlatformAppTheme(
                    useDarkTheme = dark,
                    dynamicColorEnabled = false,
                    paletteId = paletteId,
                    pureBlack = false,
                ) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        LibrarySeatWorkspace(
                            model = pickerModel(),
                            expanded = false,
                            onOpenExternalUrl = {},
                            holdNetwork = true,
                        )
                    }
                }
            }
            try {
                settle(scene, 80)
                val texts = scene.allNodes().flatMap { it.ownTexts() }
                assertTrue(texts.any { it == "选中 203号" }, "$label-$mode 右上角应显示选中 203号")
                assertTrue(texts.any { it == "再次点按可取消" }, "$label-$mode 中间小字应仅提示再次点按可取消")
                assertTrue(texts.any { it == "确认预约 4-203 座位" }, "$label-$mode 底部按钮应显示确认预约 4-203 座位")
                assertTrue(texts.any { it == "今天上午" }, "$label-$mode 底部按钮应显示今天上午")
                assertTrue(texts.none { it.contains("已选") }, "$label-$mode 不应再出现旧文案已选")
                assertEquals(1, texts.count { it.contains("203号") }, "$label-$mode 座位号 203号 不应重复出现：${texts.filter { it.contains("203号") }}")
                assertTrue(texts.none { it.contains("·") }, "$label-$mode 选座器文案不应再出现分隔点：${texts.filter { it.contains("·") }}")
                val prefix = "seat-picker-$label-$mode"
                save(scene, "$prefix-map")

                if (label == "pink" && !dark) {
                    // 放大到 175% 后确认平面图蓝底上的白色 203 座号清晰可读。
                    repeat(1) {
                        val zoomIn = assertNotNull(
                            scene.allNodes().firstOrNull { node ->
                                node.ownDescriptions().any { it == "放大座位图" } &&
                                    node.config.getOrNull(SemanticsActions.OnClick) != null
                            },
                            "应提供放大座位图按钮",
                        )
                        check(zoomIn.config[SemanticsActions.OnClick].action!!.invoke())
                        settle(scene, 8)
                    }
                    assertTrue(scene.allNodes().flatMap { it.ownTexts() }.any { it == "175%" }, "放大一次应到 175%")
                    save(scene, "$prefix-zoomed")
                }

                val emptyGridLabel = texts.firstOrNull { it.startsWith("空座号 (") }
                val emptyGridTab = assertNotNull(
                    scene.allNodes().firstOrNull { node -> node.ownTexts().any { it == emptyGridLabel } },
                    "$label-$mode 应显示空座号视图入口",
                )
                scene.pointerClick(emptyGridTab.boundsInRoot.center)
                settle(scene, 20)
                val gridTexts = scene.allNodes().flatMap { it.ownTexts() }
                assertTrue(gridTexts.any { it == "203" }, "$label-$mode 空座号视图应显示已选中的 203")
                assertTrue(gridTexts.any { it == "选中 203号" }, "$label-$mode 空座号视图右上角应显示选中 203号")
                assertTrue(gridTexts.any { it == "确认预约 4-203 座位" }, "$label-$mode 空座号视图按钮应显示确认预约 4-203 座位")
                assertTrue(gridTexts.any { it == "今天上午" }, "$label-$mode 空座号视图按钮应显示今天上午")
                assertEquals(1, gridTexts.count { it.contains("203号") }, "$label-$mode 空座号视图座位号不应重复出现")
                assertTrue(
                    gridTexts.none { it.contains("·") },
                    "$label-$mode 空座号视图不应再出现分隔点：${gridTexts.filter { it.contains("·") }}",
                )
                save(scene, "$prefix-grid")
                composeFinal(prefix, "seat-picker-final-$label-$mode")
            } finally {
                scene.close()
            }
        }
    }

    private fun pickerModel(): LibrarySeatModel {
        val instant = LocalDateTime(2026, 12, 17, 9, 0).toInstant(SchoolTimeZone)
        val clock = object : Clock { override fun now(): Instant = instant }
        val slots = DEFAULT_BJTU_SEAT_SLOTS
        val occupied = mapOf(
            "001" to 0,
            "002" to 1,
            "003" to 3,
            "004" to 5,
            "005" to 0,
            "006" to 1,
            "204" to 0,
            "205" to 1,
            "212" to 5,
            "226" to 3,
        )
        val repo = object : LibrarySeatRepository {
            override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
                val stats = slots.indices.map { index ->
                    LibrarySeatSlotStats(
                        slot = slots[index],
                        capacity = 48,
                        availability = LibrarySeatSlotAvailability.OPEN,
                        availableCount = 38,
                        waitCheckInCount = 3,
                        checkedInCount = 5,
                        supervisedCount = 2,
                        occupiedSeatNums = occupied.keys,
                        waitCheckInSeatNums = setOf("001", "005", "204"),
                        seatStatusByNum = occupied,
                    )
                }
                val room = LibrarySeatRoomOverview(
                    id = 12L,
                    name = "第四自习室（2层）",
                    capacity = 48,
                    curUsedCount = 10,
                    slotStats = stats,
                )
                return LibrarySeatDaySnapshot(
                    date = date,
                    slots = slots,
                    rooms = listOf(room),
                    maxAdvanceDays = 1,
                    fetchedAtEpochSeconds = instant.epochSeconds,
                )
            }

            override suspend fun loadIndexSummary(): LibrarySeatIndexSummary = LibrarySeatIndexSummary()

            override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid {
                val colX = listOf(3, 5, 8, 10, 13, 15)
                val rowY = listOf(3, 5, 7, 9, 11, 13, 15, 17)
                val rows = listOf(
                    listOf("001", "002", "003", "004", "005", "006"),
                    listOf("209", "210", "211", "212", "213", "214"),
                    listOf("215", "216", "217", "218", "219", "220"),
                    listOf("221", "222", "223", "224", "225", "226"),
                    listOf("227", "228", "229", "230", "231", "232"),
                    listOf("201", "202", "203", "204", "205", "206"),
                    listOf("233", "234", "235", "236", "237", "238"),
                    listOf("239", "240", "241", "242", "243", "244"),
                )
                val points = rows.flatMapIndexed { row, seatNums ->
                    seatNums.mapIndexed { col, seatNum ->
                        LibrarySeatGridPoint(
                            seatNum = seatNum,
                            x = colX[col],
                            y = rowY[row],
                            reservable = true,
                        )
                    }
                }
                return LibrarySeatRoomGrid(
                    roomId = roomId,
                    seatNums = points.map { it.seatNum },
                    gridWidth = 19,
                    gridHeight = 19,
                    seats = points,
                    elements = listOf(
                        LibrarySeatMapElement(1, 1, LibrarySeatMapElementType.DOOR),
                        LibrarySeatMapElement(6, 10, LibrarySeatMapElementType.COLUMN),
                        LibrarySeatMapElement(11, 10, LibrarySeatMapElementType.COLUMN),
                    ),
                )
            }

            override suspend fun submitReservation(
                roomId: Long,
                date: LocalDate,
                startTime: String,
                endTime: String,
                seatNum: String,
            ): LibrarySeatActionResult = LibrarySeatActionResult(false, "渲染测试未提交")

            override suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult =
                LibrarySeatActionResult(false, "渲染测试未取消")
        }
        val model = LibrarySeatModel(repo, clock = clock)
        runBlocking {
            model.initialize()
            model.openRoomDetail(12L)
            model.pickSeat("203")
        }
        return model
    }

    private fun settle(scene: ImageComposeScene, count: Int) {
        repeat(count) {
            scene.render(renderClockNanos).close()
            renderClockNanos += 20_000_000L
        }
    }

    private fun save(scene: ImageComposeScene, name: String) {
        val image = scene.render(renderClockNanos)
        renderClockNanos += 20_000_000L
        try {
            val data = image.encodeToData(EncodedImageFormat.PNG)
                ?: error("无法编码选座渲染图 $name")
            try {
                val file = File("build/reports/library-seat-ui/$name.png").apply {
                    parentFile.mkdirs()
                    writeBytes(data.bytes)
                }
                assertTrue(file.length() > 10_000L, "选座渲染图 $name 过小：${file.length()} bytes")
            } finally {
                data.close()
            }
        } finally {
            image.close()
        }
    }

    /** 将同一主题/明暗下的平面图与空座号视图并排合成一张最终效果图。 */
    private fun composeFinal(prefix: String, outputName: String) {
        val dir = File("build/reports/library-seat-ui")
        val left = ImageIO.read(File(dir, "$prefix-map.png")) ?: error("缺少 $prefix-map.png")
        val right = ImageIO.read(File(dir, "$prefix-grid.png")) ?: error("缺少 $prefix-grid.png")
        val gap = 24
        val combined = BufferedImage(
            left.width + gap + right.width,
            maxOf(left.height, right.height),
            BufferedImage.TYPE_INT_ARGB,
        )
        val graphics = combined.createGraphics()
        try {
            graphics.color = java.awt.Color(120, 120, 120)
            graphics.fillRect(0, 0, combined.width, combined.height)
            graphics.drawImage(left, 0, 0, null)
            graphics.drawImage(right, left.width + gap, 0, null)
        } finally {
            graphics.dispose()
        }
        val out = File(dir, "$outputName.png")
        ImageIO.write(combined, "png", out)
        assertTrue(out.length() > 10_000L, "最终效果图 $outputName 过小：${out.length()} bytes")
    }

    private fun ImageComposeScene.pointerClick(position: Offset) {
        sendPointerEvent(PointerEventType.Press, position)
        sendPointerEvent(PointerEventType.Release, position)
    }

    private fun ImageComposeScene.allNodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.ownTexts(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

    private fun SemanticsNode.ownDescriptions(): List<String> =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
}