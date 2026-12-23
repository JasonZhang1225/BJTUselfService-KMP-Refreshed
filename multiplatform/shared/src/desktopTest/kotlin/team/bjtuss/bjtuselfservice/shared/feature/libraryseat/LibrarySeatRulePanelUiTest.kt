package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import java.util.concurrent.atomic.AtomicLong
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatException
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

class LibrarySeatRulePanelUiTest {

    @Test
    fun narrowRulePanelShowsSummaryRecordsAndFilters() = onUiThread {
        val repo = TestSeatRepository { now -> baseOverview(now) }
        val model = seatModel(repo)
        val scene = seatScene(390, 844) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(10)
            val texts = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(texts.any { it == "违约与取消记录" })
            assertTrue(texts.any { it == "今日取消" })
            assertTrue(texts.any { it == "本周取消" })
            assertTrue(texts.any { it == "违约统计" })
            assertTrue(texts.any { it == "更新于 12-17 10:00" })
            assertTrue(texts.any { it == "1 / 3" })
            assertTrue(texts.any { it == "2 / 10" })
            assertTrue(texts.any { it == "2 / 3" })
            assertTrue(texts.any { it == "剩余 2 次" })
            assertTrue(texts.any { it == "剩余 8 次" })
            assertTrue(texts.any { it == "剩余 1 次" })
            assertTrue(texts.any { it == "未受限" })
            assertFalse(texts.any { it == "当前未触发限制期" })
            assertTrue(texts.any { it == "每日限取消 3 次、每周 10 次；近 15 日违约满 3 次暂停预约 7 天" })
            assertTrue(texts.none { it == "规则说明" })
            assertTrue(texts.none { it == "记录明细" })
            assertTrue(texts.none { it.startsWith("共 ") && it.contains("按时间倒序") })
            assertTrue(texts.none { it.contains("北京时间") || it.contains("UTC+8") })
            assertTrue(texts.none { it == "事件时间（北京时间）" })
            assertTrue(texts.any { it == "全部 (5)" })
            assertTrue(texts.any { it == "违约 (2)" })
            assertTrue(texts.any { it == "取消 (3)" })
            assertTrue(texts.any { it == "当日 09:10" })
            assertTrue(texts.any { it == "当日 08:25" })
            assertTrue(texts.any { it == "第一自习室" })
            assertTrue(texts.any { it == "001号" })
            assertTrue(texts.none { it.contains("（5层）") })
            assertTrue(texts.none { it.contains(" · ") })
            assertTrue(texts.any { it == "未在规定时间内签到" })
            assertTrue(texts.none { it == "违约原因：未在规定时间内签到" })
            assertTrue(texts.none { it == "应签到时间 2026-12-16 08:20" })
            assertTrue(texts.none { it == "状态：已取消" })
            assertTrue(texts.any { it == "预约  12-17 08:00–14:00" })

            fun nodeTop(text: String): Float {
                val node = scene.allNodes().firstOrNull { it.ownTexts().any { own -> own == text } }
                assertNotNull(node, "缺少文本节点：$text")
                return node.boundsInRoot.top
            }
            val titleTop = nodeTop("今日取消")
            assertEquals(titleTop, nodeTop("本周取消"), absoluteTolerance = 0.5f, "三张统计卡标题应齐平")
            assertEquals(titleTop, nodeTop("违约统计"), absoluteTolerance = 0.5f, "违约统计标题应与其他两张卡齐平")
            val valueTop = nodeTop("1 / 3")
            assertEquals(valueTop, nodeTop("2 / 10"), absoluteTolerance = 0.5f, "三张统计卡大数字基线应齐平")
            assertEquals(valueTop, nodeTop("2 / 3"), absoluteTolerance = 0.5f, "违约统计大数字基线应与其他两张卡齐平")
            val hintTop = nodeTop("剩余 2 次")
            assertEquals(hintTop, nodeTop("剩余 8 次"), absoluteTolerance = 0.5f, "三张统计卡底部提示应齐平")
            assertEquals(hintTop, nodeTop("剩余 1 次"), absoluteTolerance = 0.5f, "违约统计底部提示应与其他两张卡齐平")

            clickText(scene, frames, "违约 (2)")
            assertEquals(LibrarySeatRuleRecordFilter.VIOLATION, model.state.value.rulePanel.filter)
            val violationOnly = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(violationOnly.any { it == "未在规定时间内签到" })
            assertTrue(violationOnly.any { it == "当日 08:25" })
            assertTrue(violationOnly.none { it == "当日 09:10" })

            clickText(scene, frames, "取消 (3)")
            assertEquals(LibrarySeatRuleRecordFilter.CANCELLATION, model.state.value.rulePanel.filter)
            val cancelOnly = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(cancelOnly.none { it == "状态：已取消" })
            assertTrue(cancelOnly.any { it == "当日 09:10" })
            assertTrue(cancelOnly.none { it == "未在规定时间内签到" })

            clickText(scene, frames, "全部 (5)")
            assertEquals(LibrarySeatRuleRecordFilter.ALL, model.state.value.rulePanel.filter)
            assertTrue(scene.allNodes().flatMap { it.ownTexts() }.any { it == "未在规定时间内签到" })

            val before = model.state.value.rulePanel.overview
            clickText(scene, frames, "刷新")
            assertEquals(2, repo.ruleCalls.size)
            assertEquals(before, model.state.value.rulePanel.overview)
            assertFalse(model.state.value.rulePanel.loading)
            assertFalse(model.state.value.rulePanel.refreshing)
        } finally {
            scene.close()
        }
    }

    @Test
    fun emptyOverviewShowsExplicitEmptyState() = onUiThread {
        val repo = TestSeatRepository { now -> LibrarySeatRuleOverview.empty(now) }
        val model = seatModel(repo)
        val scene = seatScene(390, 844) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(10)
            val texts = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(texts.any { it == "暂无违约与取消记录" })
            assertTrue(texts.any { it == "当前账号暂无违约或取消预约记录。" })
            assertTrue(texts.any { it == "全部 (0)" })
            assertFalse(texts.any { it == "记录未能完整加载" })
        } finally {
            scene.close()
        }
    }

    @Test
    fun failureAllowsRetryFromPanel() = onUiThread {
        val repo = TestSeatRepository { now ->
            throw LibrarySeatException(LibrarySeatFailure(LibrarySeatFailureKind.NETWORK))
        }
        val model = seatModel(repo)
        val scene = seatScene(390, 844) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(10)
            val failed = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(failed.any { it == "无法加载违约与取消记录" })
            assertTrue(failed.any { it == LibrarySeatFailure(LibrarySeatFailureKind.NETWORK).userMessage })
            assertNotNull(scene.clickableForText("重试"))

            repo.ruleProvider = { now -> baseOverview(now) }
            clickText(scene, frames, "重试")
            val success = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(success.none { it == "无法加载违约与取消记录" })
            assertTrue(success.any { it == "1 / 3" })
        } finally {
            scene.close()
        }
    }

    @Test
    fun degradedPartialFailureShowsWarningInsteadOfZeroRecords() = onUiThread {
        val repo = TestSeatRepository { now ->
            val full = baseOverview(now)
            full.copy(
                records = full.violationRecords,
                cancellationsLoadFailed = true,
                cancellationsComplete = false,
                violationDetailsDegraded = true,
            )
        }
        val model = seatModel(repo)
        val scene = seatScene(390, 844) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(10)
            val texts = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(texts.any { it == "部分数据加载失败" })
            assertTrue(texts.any { it.contains("取消记录加载失败") && it.contains("不会按 0 条展示") })
            assertTrue(texts.any { it == "加载失败" })
            assertFalse(texts.any { it == "0 / 3" })
            assertTrue(texts.any { it == "加载失败" })
            assertTrue(texts.any { it == "全部 (—)" })
            assertTrue(texts.any { it == "取消 (—)" })
            assertTrue(texts.any { it == "违约 (2)" })
            assertTrue(texts.any { it.contains("记录可能不完整") })

            clickText(scene, frames, "取消 (—)")
            val cancelTexts = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(cancelTexts.any { it == "记录未能完整加载" })
            assertTrue(cancelTexts.any { it == "取消记录加载失败，暂无法展示取消明细。" })
            assertTrue(cancelTexts.none { it == "暂无取消记录" })
        } finally {
            scene.close()
        }
    }


    @Test
    fun restrictedPanelShowsRestrictedPillAndCompactEndBanner() = onUiThread {
        val repo = TestSeatRepository { now ->
            val records = sampleRecords() + rec(
                id = 203L,
                kind = LibrarySeatRuleRecordKind.VIOLATION,
                occurredAt = bj(2026, 12, 17, 9, 40),
                start = bj(2026, 12, 17, 8, 0),
                end = bj(2026, 12, 17, 14, 0),
                violationType = LibrarySeatViolationType.NO_RETURN_FROM_AWAY,
                detailLoaded = true,
                deadline = bj(2026, 12, 17, 9, 35),
            )
            computeLibrarySeatRuleOverview(LibrarySeatConfig(), records, now.toEpochMilliseconds())
        }
        val model = seatModel(repo)
        val scene = seatScene(390, 844) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(10)
            val texts = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(texts.any { it == "3 / 3" })
            assertTrue(texts.any { it == "受限中" })
            assertTrue(texts.none { it == "未受限" })
            assertTrue(texts.none { it == "当前未触发限制期" })
            assertTrue(texts.any { it.contains("限制期至") && it.contains("结束，期间暂停预约") })
            assertTrue(texts.none { it == "状态：已取消" })
        } finally {
            scene.close()
        }
    }

    @Test
    fun wideRulePanelUsesCenteredWideDialogWithSummaryAndRecords() = onUiThread {
        val repo = TestSeatRepository { now -> baseOverview(now) }
        val model = seatModel(repo)
        val scene = seatScene(1180, 760) {
            LibrarySeatWorkspace(model = model, expanded = true, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(12)
            val dialogRoot = scene.allNodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it == "违约与取消记录弹窗" } == true
            }
            assertNotNull(dialogRoot, "宽屏应呈现 AppleWideDialog 居中宽弹窗")
            val bounds = dialogRoot.boundsInRoot
            assertEquals(1180f * 0.88f, bounds.width, absoluteTolerance = 2f)
            assertEquals(760f * 0.86f, bounds.height, absoluteTolerance = 2f)
            assertTrue(bounds.left > 0f && bounds.right < 1180f && bounds.top > 0f && bounds.bottom < 760f)
            val texts = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(texts.any { it == "违约与取消记录" })
            assertTrue(texts.any { it == "更新于 12-17 10:00" })
            assertTrue(texts.any { it == "1 / 3" })
            assertTrue(texts.any { it == "未在规定时间内签到" })
            assertTrue(texts.any { it == "全部 (5)" })
            assertTrue(texts.any { it == "未受限" })
            assertTrue(texts.none { it == "当前未触发限制期" })
            assertTrue(texts.none { it.contains("北京时间") || it.contains("UTC+8") })
            assertTrue(texts.none { it == "状态：已取消" })
        } finally {
            scene.close()
        }
    }

    @Test
    fun mergedTopBarCapsuleAndOverflowMenuWorkWithRefresh() = onUiThread {
        var refreshClicks = 0
        var recordClicks = 0
        var browserClicks = 0
        val scene = seatScene(390, 260, topBar = {
            CompactAppTopBar(
                title = "自习室座位",
                isRefreshing = false,
                idleStatusText = "已更新",
                onRefresh = { refreshClicks++ },
                mergedStatusAndRefresh = false,
                overflowMenuItems = listOf(
                    TopBarMenuItem(
                        title = "违约与取消记录",
                        subtitle = "查看取消/违约次数、限制期与明细",
                        glyph = TopBarMenuGlyph.INFO,
                        onClick = { recordClicks++ },
                    ),
                    TopBarMenuItem(
                        title = "在浏览器打开预约网页",
                        subtitle = "学校官方座位预约页面",
                        glyph = TopBarMenuGlyph.EXPORT,
                        onClick = { browserClicks++ },
                    ),
                ),
            )
        }) {
            Unit
        }
        try {
            val frames = Frames(scene)
            frames.settle(8)
            val nodes = scene.allNodes()
            val refreshNode = nodes.firstOrNull { node -> node.ownDescriptions().any { it == "刷新" } }
            val moreNode = nodes.firstOrNull { node -> node.ownDescriptions().any { it == "更多操作" } }
            assertNotNull(refreshNode, "合并胶囊内应有刷新按钮")
            assertNotNull(moreNode, "合并胶囊内应有更多操作按钮")
            val refreshBounds = refreshNode.boundsInRoot
            val moreBounds = moreNode.boundsInRoot
            assertEquals(refreshBounds.top, moreBounds.top, absoluteTolerance = 2f)
            assertEquals(refreshBounds.height, moreBounds.height, absoluteTolerance = 2f)
            assertTrue(refreshBounds.width > 24f && moreBounds.width > 24f)
            assertTrue(
                moreBounds.left >= refreshBounds.right - 2f && moreBounds.left <= refreshBounds.right + 8f,
                "刷新与更多操作必须紧邻在同一合并胶囊内",
            )
            check(refreshNode.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(1, refreshClicks)

            check(moreNode.config[SemanticsActions.OnClick].action!!.invoke())
            frames.settle(8)
            val menuTexts = scene.allNodes().flatMap { it.ownTexts() }
            assertTrue(menuTexts.any { it == "违约与取消记录" })
            assertTrue(menuTexts.any { it == "在浏览器打开预约网页" })

            val recordItem = scene.clickableForText("违约与取消记录")
            assertNotNull(recordItem, "菜单项应可点击")
            check(recordItem.config[SemanticsActions.OnClick].action!!.invoke())
            frames.settle(24)
            assertEquals(1, recordClicks)
            assertTrue(scene.allNodes().flatMap { it.ownTexts() }.none { it == "违约与取消记录" })
            assertEquals(0, browserClicks)
        } finally {
            scene.close()
        }
    }

    @Test
    fun overflowMenuClosesOnOutsideClickAndBrowserEntryInvokesCallback() = onUiThread {
        var recordClicks = 0
        var browserClicks = 0
        val scene = seatScene(390, 260, topBar = {
            CompactAppTopBar(
                title = "自习室座位",
                isRefreshing = false,
                idleStatusText = "已更新",
                onRefresh = {},
                mergedStatusAndRefresh = false,
                overflowMenuItems = listOf(
                    TopBarMenuItem(
                        title = "违约与取消记录",
                        glyph = TopBarMenuGlyph.INFO,
                        onClick = { recordClicks++ },
                    ),
                    TopBarMenuItem(
                        title = "在浏览器打开预约网页",
                        glyph = TopBarMenuGlyph.EXPORT,
                        onClick = { browserClicks++ },
                    ),
                ),
            )
        }) { Unit }
        try {
            val frames = Frames(scene)
            frames.settle(8)

            fun openMenu() {
                val node = scene.allNodes().first { it.ownDescriptions().any { d -> d == "更多操作" } }
                check(node.config[SemanticsActions.OnClick].action!!.invoke())
                frames.settle(8)
                assertTrue(scene.allNodes().flatMap { it.ownTexts() }.any { it == "在浏览器打开预约网页" })
            }

            openMenu()
            val browserItem = scene.clickableForText("在浏览器打开预约网页")
            assertNotNull(browserItem)
            check(browserItem.config[SemanticsActions.OnClick].action!!.invoke())
            frames.settle(24)
            assertEquals(1, browserClicks)
            assertEquals(0, recordClicks)
            assertTrue(scene.allNodes().flatMap { it.ownTexts() }.none { it == "在浏览器打开预约网页" })

            openMenu()
            scene.sendPointerEvent(PointerEventType.Press, Offset(8f, 250f))
            scene.sendPointerEvent(PointerEventType.Release, Offset(8f, 250f))
            frames.settle(24)
            assertTrue(
                scene.allNodes().flatMap { it.ownTexts() }.none { it == "在浏览器打开预约网页" },
                "点击菜单外部应关闭菜单",
            )
            assertEquals(1, browserClicks)
            assertEquals(0, recordClicks)
        } finally {
            scene.close()
        }
    }

    private fun onUiThread(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    @Composable
    private fun SeatTheme(content: @Composable () -> Unit) {
        PlatformAppTheme(
            useDarkTheme = false,
            dynamicColorEnabled = false,
            paletteId = "sunflower",
            pureBlack = false,
        ) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
        }
    }

    private fun seatScene(
        width: Int,
        height: Int,
        topBar: @Composable () -> Unit = {},
        content: @Composable () -> Unit,
    ): ImageComposeScene = ImageComposeScene(
        width = width,
        height = height,
        density = Density(1f),
        coroutineContext = Dispatchers.Unconfined,
    ) {
        SeatTheme {
            Box(Modifier.fillMaxSize()) {
                topBar()
                content()
            }
        }
    }

    private class Frames(private val scene: ImageComposeScene) {
        private val frame = AtomicLong(0L)
        fun settle(count: Int = 8) {
            repeat(count) {
                scene.render(frame.addAndGet(1L) * 16_000_000L).close()
            }
        }
    }

    private fun ImageComposeScene.allNodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.ownTexts(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

    private fun SemanticsNode.ownDescriptions(): List<String> =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun SemanticsNode.subtreeTexts(): List<String> =
        ownTexts() + children.flatMap { it.subtreeTexts() }

    private fun ImageComposeScene.clickableForText(text: String): SemanticsNode? =
        allNodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null &&
                (node.ownTexts().any { it == text } || node.subtreeTexts().any { it == text })
        }

    private fun clickText(scene: ImageComposeScene, frames: Frames, text: String) {
        val node = assertNotNull(scene.clickableForText(text), "lookup clickable text: $text")
        check(node.config[SemanticsActions.OnClick].action!!.invoke())
        frames.settle(8)
    }

    private fun seatModel(repo: TestSeatRepository): LibrarySeatModel {
        val now = Instant.fromEpochMilliseconds(bj(2026, 12, 17, 10, 0))
        val model = LibrarySeatModel(repo, clock = fixedClock(now))
        runBlocking {
            model.initialize()
            model.openRulePanel()
        }
        return model
    }

    private fun fixedClock(instant: Instant): Clock = object : Clock {
        override fun now(): Instant = instant
    }

    private fun testNow(): Instant = Instant.fromEpochMilliseconds(bj(2026, 12, 17, 10, 0))

    private fun baseOverview(now: Instant): LibrarySeatRuleOverview =
        computeLibrarySeatRuleOverview(LibrarySeatConfig(), sampleRecords(), now.toEpochMilliseconds())

    private fun bj(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime(year, month, day, hour, minute).toInstant(SchoolTimeZone).toEpochMilliseconds()

    private fun sampleRecords(): List<LibrarySeatRuleRecord> = listOf(
        rec(101L, LibrarySeatRuleRecordKind.CANCELLED, bj(2026, 12, 17, 9, 10), bj(2026, 12, 17, 8, 0), bj(2026, 12, 17, 14, 0)),
        rec(102L, LibrarySeatRuleRecordKind.CANCELLED, bj(2026, 12, 15, 11, 0), bj(2026, 12, 15, 8, 0), bj(2026, 12, 15, 14, 0)),
        rec(103L, LibrarySeatRuleRecordKind.CANCELLED, bj(2026, 12, 13, 12, 0), bj(2026, 12, 13, 8, 0), bj(2026, 12, 13, 14, 0)),
        rec(201L, LibrarySeatRuleRecordKind.VIOLATION, bj(2026, 12, 16, 8, 25), bj(2026, 12, 16, 8, 0), bj(2026, 12, 16, 14, 0), LibrarySeatViolationType.NO_CHECK_IN, detailLoaded = true, deadline = bj(2026, 12, 16, 8, 20)),
        rec(202L, LibrarySeatRuleRecordKind.VIOLATION, bj(2026, 12, 10, 22, 0), bj(2026, 12, 10, 18, 0), bj(2026, 12, 10, 23, 55), LibrarySeatViolationType.NO_SIGN_BACK, detailLoaded = true, deadline = bj(2026, 12, 10, 23, 55)),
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
    ): LibrarySeatRuleRecord = LibrarySeatRuleRecord(
        id = id,
        kind = kind,
        roomId = 12L,
        roomName = "第一自习室（5层）",
        seatNum = id.toString().takeLast(2).padStart(3, '0'),
        reservationDate = LocalDate(2026, 12, 16),
        startTimeEpochMillis = start,
        endTimeEpochMillis = end,
        createdAtEpochMillis = start - 3_600_000L,
        updatedAtEpochMillis = occurredAt,
        occurredAtEpochMillis = occurredAt,
        originalStatus = 0,
        violationType = violationType,
        violationDeadlineEpochMillis = deadline,
        detailLoaded = detailLoaded,
    )

    private class TestSeatRepository(
        var ruleProvider: (Instant) -> LibrarySeatRuleOverview,
    ) : LibrarySeatRepository {
        val ruleCalls = mutableListOf<Instant>()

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

        override suspend fun loadRuleOverview(now: Instant): LibrarySeatRuleOverview {
            ruleCalls.add(now)
            return ruleProvider(now)
        }
    }
}
