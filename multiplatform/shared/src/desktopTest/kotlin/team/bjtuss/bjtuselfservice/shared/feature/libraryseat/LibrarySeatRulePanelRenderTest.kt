package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailure
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatFailureKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecord
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRuleRecordKind
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatViolationType
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.computeLibrarySeatRuleOverview
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.shell.CompactAppTopBar
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopBarMenuGlyph
import team.bjtuss.bjtuselfservice.shared.feature.shell.TopBarMenuItem

/**
 * 「违约与取消记录」面板与顶栏合并胶囊的离屏渲染验收：
 * - 窄屏二级 Sheet 浅/深色、宽屏居中弹窗浅/深色；
 * - 触发限制期、空记录、加载失败三种真实状态；
 * - 顶栏 `[ 刷新 | … ]` 合并胶囊与展开后的选单。
 */
class LibrarySeatRulePanelRenderTest {

    @Test
    fun rulePanelStatesRenderToReportImages() {
        val now = testNow()
        val full = computeLibrarySeatRuleOverview(LibrarySeatConfig(), sampleRecords(), now.toEpochMilliseconds())
        val restricted = computeLibrarySeatRuleOverview(
            LibrarySeatConfig(),
            restrictedRecords(),
            now.toEpochMilliseconds(),
        )
        assertTrue(restricted.violation.restricted, "测试样本应触发违约限制期")
        val empty = LibrarySeatRuleOverview.empty(now)

        // 375.dp 移动端窄屏（750px @2x）与桌面端宽屏（1180.dp 窗口）导出图。
        renderPanelImage(
            name = "seat-rules-375-light",
            width = 750,
            height = 2100,
            density = 2f,
            dark = false,
            pureBlack = false,
            paletteId = "sunflower",
            state = LibrarySeatRulePanelState(visible = true, overview = full),
            wideLayout = false,
        )
        renderPanelImage(
            name = "seat-rules-375-dark",
            width = 750,
            height = 2100,
            density = 2f,
            dark = true,
            pureBlack = false,
            paletteId = "bjtublue",
            state = LibrarySeatRulePanelState(visible = true, overview = full),
            wideLayout = false,
        )
        renderPanelImage(
            name = "seat-rules-desktop-light",
            width = 1770,
            height = 1140,
            density = 1.5f,
            dark = false,
            pureBlack = false,
            paletteId = "sunflower",
            state = LibrarySeatRulePanelState(visible = true, overview = full),
            wideLayout = true,
        )
        renderPanelImage(
            name = "seat-rules-desktop-dark",
            width = 1770,
            height = 1140,
            density = 1.5f,
            dark = true,
            pureBlack = false,
            paletteId = "bjtublue",
            state = LibrarySeatRulePanelState(visible = true, overview = full),
            wideLayout = true,
        )
        renderPanelImage(
            name = "seat-rules-restricted-375-light",
            width = 750,
            height = 2100,
            density = 2f,
            dark = false,
            pureBlack = false,
            paletteId = "sunrise",
            state = LibrarySeatRulePanelState(visible = true, overview = restricted),
            wideLayout = false,
        )
        renderPanelImage(
            name = "seat-rules-empty-375-light",
            width = 750,
            height = 1400,
            density = 2f,
            dark = false,
            pureBlack = false,
            paletteId = "japanesebridge",
            state = LibrarySeatRulePanelState(visible = true, overview = empty),
            wideLayout = false,
        )
        renderPanelImage(
            name = "seat-rules-failure-375-light",
            width = 750,
            height = 1200,
            density = 2f,
            dark = false,
            pureBlack = false,
            paletteId = "sunflower",
            state = LibrarySeatRulePanelState(
                visible = true,
                overview = null,
                loading = false,
                errorMessage = LibrarySeatFailure(LibrarySeatFailureKind.NETWORK).userMessage,
            ),
            wideLayout = false,
        )
    }

    @Test
    fun topBarRefreshOverflowCapsuleAndMenuRenderToReportImages() {
        val now = testNow()
        val model = LibrarySeatModel(
            TestRuleRepository { overview -> overview },
            clock = fixedClock(now),
        )
        renderTopBarImage(
            name = "seat-topbar-capsule-light",
            dark = false,
            paletteId = "sunflower",
            openMenu = false,
        )
        renderTopBarImage(
            name = "seat-topbar-menu-open-light",
            dark = false,
            paletteId = "sunflower",
            openMenu = true,
        )
        renderTopBarImage(
            name = "seat-topbar-menu-open-dark",
            dark = true,
            paletteId = "bjtublue",
            openMenu = true,
        )
        // 防止未使用导入触发工具的静态检查；同时确认测试模型可正常构造。
        assertTrue(model.state.value.rulePanel.overview == null)
    }

    private fun renderPanelImage(
        name: String,
        width: Int,
        height: Int,
        density: Float,
        dark: Boolean,
        pureBlack: Boolean,
        paletteId: String,
        state: LibrarySeatRulePanelState,
        wideLayout: Boolean,
    ) {
        renderScene(
            name = name,
            width = width,
            height = height,
            density = density,
            dark = dark,
            pureBlack = pureBlack,
            paletteId = paletteId,
        ) {
            LibrarySeatRulePanel(
                panel = state,
                wideLayout = wideLayout,
                onSelectFilter = {},
                onRefresh = {},
                onRetry = {},
                onDismiss = {},
            )
        }
    }

    private fun renderTopBarImage(
        name: String,
        dark: Boolean,
        paletteId: String,
        openMenu: Boolean,
    ) {
        renderScene(
            name = name,
            width = 900,
            height = if (openMenu) 600 else 220,
            density = 2f,
            dark = dark,
            pureBlack = false,
            paletteId = paletteId,
            interact = { scene ->
                if (openMenu) {
                    val more = scene.allNodes().firstOrNull { node ->
                        node.ownDescriptions().any { it == "更多操作" }
                    } ?: error("未找到合并胶囊内的更多操作按钮")
                    check(more.config[SemanticsActions.OnClick].action!!.invoke())
                    pumpFrames(scene, 24)
                }
            },
        ) {
            CompactAppTopBar(
                title = "自习室座位",
                isRefreshing = false,
                idleStatusText = "已更新",
                onRefresh = {},
                mergedStatusAndRefresh = false,
                overflowMenuItems = listOf(
                    TopBarMenuItem(
                        title = "违约与取消记录",
                        subtitle = "查看取消/违约次数、限制期与明细",
                        glyph = TopBarMenuGlyph.INFO,
                        onClick = {},
                    ),
                    TopBarMenuItem(
                        title = "在浏览器打开预约网页",
                        subtitle = "学校官方座位预约页面",
                        glyph = TopBarMenuGlyph.EXPORT,
                        onClick = {},
                    ),
                ),
            )
        }
    }

    private fun renderScene(
        name: String,
        width: Int,
        height: Int,
        density: Float,
        dark: Boolean,
        pureBlack: Boolean,
        paletteId: String,
        interact: (ImageComposeScene) -> Unit = {},
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(
            width = width,
            height = height,
            density = Density(density, 1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(
                useDarkTheme = dark,
                dynamicColorEnabled = false,
                paletteId = paletteId,
                pureBlack = pureBlack,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    content()
                }
            }
        }
        try {
            pumpFrames(scene, 24)
            interact(scene)
            pumpFrames(scene, 12)
            val image = scene.render(3_000_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)
                    ?: error("无法编码渲染图 $name")
                try {
                    val file = File("build/reports/library-seat-ui/$name.png")
                        .apply {
                            parentFile.mkdirs()
                            writeBytes(data.bytes)
                        }
                    assertTrue(file.length() > 10_000L, "渲染图 $name 过小，疑似空白：${file.length()} bytes")
                } finally {
                    data.close()
                }
            } finally {
                image.close()
            }
        } finally {
            scene.close()
        }
    }

    private fun pumpFrames(scene: ImageComposeScene, count: Int) {
        repeat(count) { index ->
            scene.render(1_000_000_000L + index * 20_000_000L).close()
        }
    }

    private fun ImageComposeScene.allNodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.ownDescriptions(): List<String> =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun fixedClock(instant: Instant): Clock = object : Clock {
        override fun now(): Instant = instant
    }

    private fun testNow(): Instant = LocalDateTime(2026, 12, 17, 10, 0)
        .toInstant(SchoolTimeZone)

    private fun bj(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime(year, month, day, hour, minute).toInstant(SchoolTimeZone).toEpochMilliseconds()

    private fun sampleRecords(): List<LibrarySeatRuleRecord> = listOf(
        rec(
            101L,
            LibrarySeatRuleRecordKind.CANCELLED,
            bj(2026, 12, 17, 9, 10),
            bj(2026, 12, 17, 8, 0),
            bj(2026, 12, 17, 14, 0),
            roomName = "第四自习室（2层）",
            seatNum = "187",
        ),
        rec(
            102L,
            LibrarySeatRuleRecordKind.CANCELLED,
            bj(2026, 12, 14, 11, 0),
            bj(2026, 12, 15, 8, 0),
            bj(2026, 12, 15, 14, 0),
            roomName = "中厅研讨室（5层）",
            seatNum = "042",
        ),
        rec(
            103L,
            LibrarySeatRuleRecordKind.CANCELLED,
            bj(2025, 12, 30, 12, 0),
            bj(2025, 12, 31, 8, 0),
            bj(2025, 12, 31, 14, 0),
            roomName = "第一自习室（5层）",
            seatNum = "103",
        ),
        rec(
            201L,
            LibrarySeatRuleRecordKind.VIOLATION,
            bj(2026, 12, 16, 8, 25),
            bj(2026, 12, 16, 8, 0),
            bj(2026, 12, 16, 14, 0),
            LibrarySeatViolationType.NO_CHECK_IN,
            detailLoaded = true,
            deadline = bj(2026, 12, 16, 8, 20),
        ),
        rec(
            202L,
            LibrarySeatRuleRecordKind.VIOLATION,
            bj(2026, 12, 10, 22, 0),
            bj(2026, 12, 10, 18, 0),
            bj(2026, 12, 10, 23, 55),
            LibrarySeatViolationType.NO_SIGN_BACK,
            detailLoaded = true,
            deadline = bj(2026, 12, 10, 23, 55),
        ),
    )

    private fun restrictedRecords(): List<LibrarySeatRuleRecord> = listOf(
        rec(301L, LibrarySeatRuleRecordKind.CANCELLED, bj(2026, 12, 17, 8, 30), bj(2026, 12, 17, 8, 0), bj(2026, 12, 17, 14, 0)),
        rec(
            401L,
            LibrarySeatRuleRecordKind.VIOLATION,
            bj(2026, 12, 15, 10, 0),
            bj(2026, 12, 15, 8, 0),
            bj(2026, 12, 15, 14, 0),
            LibrarySeatViolationType.NO_CHECK_IN,
            detailLoaded = true,
            deadline = bj(2026, 12, 15, 9, 55),
        ),
        rec(
            402L,
            LibrarySeatRuleRecordKind.VIOLATION,
            bj(2026, 12, 16, 22, 5),
            bj(2026, 12, 16, 18, 0),
            bj(2026, 12, 16, 23, 55),
            LibrarySeatViolationType.NO_SIGN_BACK,
            detailLoaded = true,
            deadline = bj(2026, 12, 16, 22, 0),
        ),
        rec(
            403L,
            LibrarySeatRuleRecordKind.VIOLATION,
            bj(2026, 12, 17, 9, 40),
            bj(2026, 12, 17, 8, 0),
            bj(2026, 12, 17, 14, 0),
            LibrarySeatViolationType.NO_RETURN_FROM_AWAY,
            detailLoaded = true,
            deadline = bj(2026, 12, 17, 9, 35),
            supervisionStart = bj(2026, 12, 17, 9, 5),
        ),
    )

    private fun rec(
        id: Long,
        kind: LibrarySeatRuleRecordKind,
        occurredAt: Long,
        start: Long,
        end: Long,
        violationType: LibrarySeatViolationType? = null,
        detailLoaded: Boolean = false,
        deadline: Long? = null,
        supervisionStart: Long? = null,
        roomName: String = "第一自习室（5层）",
        seatNum: String = id.toString().takeLast(2).padStart(3, '0'),
    ): LibrarySeatRuleRecord = LibrarySeatRuleRecord(
        id = id,
        kind = kind,
        roomId = 12L,
        roomName = roomName,
        seatNum = seatNum,
        reservationDate = LocalDate(2026, 12, 17),
        startTimeEpochMillis = start,
        endTimeEpochMillis = end,
        createdAtEpochMillis = start - 3_600_000L,
        updatedAtEpochMillis = occurredAt,
        occurredAtEpochMillis = occurredAt,
        originalStatus = 0,
        violationType = violationType,
        violationDeadlineEpochMillis = deadline,
        supervisionStartEpochMillis = supervisionStart,
        detailLoaded = detailLoaded,
    )

    private class TestRuleRepository(
        private val ruleProvider: (LibrarySeatRuleOverview) -> LibrarySeatRuleOverview,
    ) : LibrarySeatRepository {
        override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot = LibrarySeatDaySnapshot(
            date = date,
            slots = DEFAULT_BJTU_SEAT_SLOTS,
            rooms = emptyList(),
            maxAdvanceDays = 1,
            fetchedAtEpochSeconds = 1_800_000_000L,
        )

        override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
            LibrarySeatRoomGrid(roomId = roomId, seatNums = emptyList())

        override suspend fun loadIndexSummary(): LibrarySeatIndexSummary = LibrarySeatIndexSummary()

        override suspend fun loadRuleOverview(now: Instant): LibrarySeatRuleOverview =
            ruleProvider(LibrarySeatRuleOverview.empty(now))
    }
}
