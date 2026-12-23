package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalNativeSheetPresenter
import team.bjtuss.bjtuselfservice.shared.feature.shell.NativeAlertPresentation
import team.bjtuss.bjtuselfservice.shared.feature.shell.NativeSheetPresenter

/**
 * 自习室主列表的回归测试：
 * - 首帧先渲染日期切换器、异步加载完成后才出现「我的预约」，验证列表不会把预约卡挤出顶栏上方；
 * - 手动滚动后刷新保持当前位置，不被强行拉回顶部；切换日期时顶部日期选择器持续可见；
 * - 操作结果使用居中 AppleAlert（与签到二次确认一致），不再出现顶部内联提示条，且取消二次确认不会误触发写操作。
 */
class LibrarySeatWorkspaceRegressionTest {

    @Test
    fun asyncReservationLoadKeepsReservationCardAndDaySwitcherVisibleAtTop() = onUiThread {
        val gate = CompletableDeferred<Unit>()
        val repo = TestSeatRepository(reservations = listOf(testReservation()), firstLoadGate = gate)
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        val scene = seatScene {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(6)
            // 模拟真实首屏：第一次加载仍挂起时，「我的预约」还不存在，只有日期切换器与加载卡。
            assertNull(model.state.value.activeSnapshot)

            gate.complete(Unit)
            frames.settle(10)
            val state = model.state.value
            assertNotNull(state.activeSnapshot)
            assertEquals(1, state.currentReservations.size)

            val nodes = scene.allSemanticsNodes()
            val reservationsTitle = nodes.firstNotNullOfOrNull { it.ownText("我的预约") }
            val dayLabel = nodes.firstNotNullOfOrNull { node ->
                node.ownTexts().firstOrNull { it.startsWith("今天 12月16日") }
            }
            val overviewTitle = nodes.firstNotNullOfOrNull { it.ownText("全馆概览") }
            assertNotNull(reservationsTitle, "加载完成后「我的预约」必须出现在首屏语义树中")
            assertNotNull(dayLabel, "日期切换器必须留在顶部")
            assertNotNull(overviewTitle, "全馆概览应位于预约卡与日期切换器之后")

            val screenHeight = 844f
            assertTrue(
                reservationsTitle.boundsInRoot.top >= 0f,
                "「我的预约」不能被挤到视口上方，实际 top=${reservationsTitle.boundsInRoot.top}",
            )
            assertTrue(
                reservationsTitle.boundsInRoot.bottom <= screenHeight,
                "「我的预约」应完整出现在首屏，实际 bottom=${reservationsTitle.boundsInRoot.bottom}",
            )
            val dayTop = nodes.first { it.ownTexts().any { it.startsWith("今天 12月16日") } }.boundsInRoot.top
            assertTrue(dayTop > reservationsTitle.boundsInRoot.top, "日期切换器应排在「我的预约」下方")
            assertTrue(dayTop < screenHeight, "日期切换器应位于首屏内，实际 top=$dayTop")
            assertTrue(
                overviewTitle.boundsInRoot.top > dayTop,
                "全馆概览应排在日期切换器之后，实际 overview=${overviewTitle.boundsInRoot.top} day=$dayTop",
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun cleanMainListHasNoWebBookingOrAvailableOnlyFilter() = onUiThread {
        val repo = TestSeatRepository(reservations = emptyList(), roomCount = 3)
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        val scene = seatScene(width = 390, height = 1500) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(8)
            val nodes = scene.allSemanticsNodes()
            val texts = nodes.flatMap { it.ownTexts() }
            assertTrue(texts.any { it == "全馆概览" })
            assertTrue(texts.any { it.contains("第1自习室") })
            assertTrue(texts.none { it == "仅看有空座" }, "多余筛选栏必须移除")
            assertTrue(texts.none { it == "去网页预约" }, "顶部网页预约按钮必须移除")
            assertTrue(texts.any { it.contains("3 间") }, "默认显示全部自习室")
        } finally {
            scene.close()
        }
    }

    @Test
    fun switchingDayKeepsTopDaySwitcherVisible() = onUiThread {
        val repo = TestSeatRepository(reservations = listOf(testReservation()))
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 20, 30))
        val scene = seatScene {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(8)
            val tomorrowButton = scene.allSemanticsNodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null &&
                    node.subtreeTexts().any { it.startsWith("明天 12月17日") }
            }
            assertNotNull(tomorrowButton, "到达 20:00 后「明天」应可点击")
            check(tomorrowButton.config[SemanticsActions.OnClick].action!!.invoke())
            frames.settle(10)

            assertEquals(LibrarySeatDayOption.TOMORROW, model.state.value.dayOption)
            val nodes = scene.allSemanticsNodes()
            val reservationsTitle = nodes.firstNotNullOfOrNull { it.ownText("我的预约") }
            val tomorrowLabel = nodes.firstOrNull { node -> node.ownTexts().any { it.startsWith("明天 12月17日") } }
            assertNotNull(reservationsTitle)
            assertNotNull(tomorrowLabel, "切换日期后顶部日期选择器必须保留")
            assertTrue(reservationsTitle.boundsInRoot.top >= 0f)
            assertTrue(tomorrowLabel.boundsInRoot.top > reservationsTitle.boundsInRoot.top)
            assertTrue(tomorrowLabel.boundsInRoot.top < 844f)
        } finally {
            scene.close()
        }
    }

    @Test
    fun manualScrollThenRefreshKeepsScrollPosition() = onUiThread {
        val repo = TestSeatRepository(reservations = listOf(testReservation()), roomCount = 4)
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        val scene = seatScene(height = 560) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(8)
            fun overviewTop(): Float {
                val node = scene.allSemanticsNodes().firstOrNull { node -> node.ownTexts().any { it == "全馆概览" } }
                assertNotNull(node, "全馆概览应处于列表可见区域")
                return node.boundsInRoot.top
            }
            val initialTop = overviewTop()
            repeat(3) {
                scene.sendPointerEvent(
                    PointerEventType.Scroll,
                    Offset(195f, 280f),
                    scrollDelta = Offset(0f, 4f),
                )
                frames.settle(8)
            }
            val scrolledTop = overviewTop()
            assertTrue(scrolledTop < initialTop - 40f, "滚轮应能向下滚动列表：initial=$initialTop scrolled=$scrolledTop")

            runBlocking { model.refresh() }
            frames.settle(10)
            val refreshedTop = overviewTop()
            assertTrue(
                refreshedTop < initialTop - 40f,
                "用户手动滚动后刷新不应被强行拉回顶部：initial=$initialTop refreshed=$refreshedTop",
            )
            assertTrue(
                kotlin.math.abs(refreshedTop - scrolledTop) < 24f,
                "刷新后应保持当前位置：scrolled=$scrolledTop refreshed=$refreshedTop",
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun roomCardsDoNotKeepFocusOrOverlapAfterClosingDetailAndScrolling() = onUiThread {
        val repo = TestSeatRepository(reservations = emptyList(), roomCount = 6)
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        val scene = seatScene(width = 390, height = 900) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(8)
            fun roomClickable(name: String): SemanticsNode? = scene.allSemanticsNodes().firstOrNull { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null &&
                    node.subtreeTexts().any { it == name }
            }
            fun visibleRoomTitles(): List<SemanticsNode> = scene.allSemanticsNodes().filter { node ->
                val bounds = node.boundsInRoot
                bounds.height > 0f && bounds.top >= 0f && bounds.bottom <= 900f &&
                    node.ownTexts().any { Regex("第\\d自习室（5层）").matches(it) }
            }

            val firstRoom = roomClickable("第1自习室（5层）")
            assertNotNull(firstRoom, "首屏应出现第1自习室卡片")
            val center = firstRoom.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, center)
            scene.sendPointerEvent(PointerEventType.Release, center)
            frames.settle(10)
            assertNotNull(model.state.value.selectedRoom, "点击自习室卡片应打开选座弹层")

            model.closeRoomDetail()
            frames.settle(10)
            assertNull(model.state.value.selectedRoom)
            val focusedAfterClose = scene.allSemanticsNodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.Focused) == true
            }
            assertTrue(
                focusedAfterClose.isEmpty(),
                "关闭选座后自习室卡片不应保留焦点，避免蓝色焦点框滞留",
            )

            // 回到顶部后再高速下滑，检查可见自习室卡片始终保持原有顺序且不互相重叠。
            repeat(12) {
                scene.sendPointerEvent(
                    PointerEventType.Scroll,
                    Offset(195f, 300f),
                    scrollDelta = Offset(0f, -80f),
                )
            }
            frames.settle(10)
            repeat(16) {
                scene.sendPointerEvent(
                    PointerEventType.Scroll,
                    Offset(195f, 300f),
                    scrollDelta = Offset(0f, 160f),
                )
            }
            repeat(3) { frame ->
                frames.settle(1)
                val visible = visibleRoomTitles().sortedBy { it.boundsInRoot.top }
                visible.zipWithNext().forEach { (upper, lower) ->
                    assertTrue(
                        lower.boundsInRoot.top >= upper.boundsInRoot.bottom - 1f,
                        "高速滚动第 ${frame + 1} 帧时自习室卡片不应重叠：upper=${upper.boundsInRoot} lower=${lower.boundsInRoot}",
                    )
                }
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun actionResultUsesCenteredAlertInsteadOfInlineBanner() = onUiThread {
        val repo = TestSeatRepository(
            reservations = listOf(testReservation()),
            signInResult = LibrarySeatActionResult(false, "您存在未签退座位，不可再次签到。"),
        )
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        runBlocking {
            model.initialize()
            model.signInReservation(testReservation())
        }
        assertNotNull(model.state.value.resultDialog)
        assertFalse(model.state.value.actionInProgress)

        val host = RecordingAlertHost()
        val scene = seatScene(host = host) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(6)

            val alert = assertNotNull(host.activeAlert)
            assertEquals("签到失败", alert.title)
            assertEquals("您存在未签退座位，不可再次签到。", alert.message)
            assertEquals(listOf("知道了"), alert.actions.map { it.label })
            assertEquals(AppleAlertRole.Default, alert.actions.single().role)

            // 顶部内联提示条已移除：页面正文不再渲染结果文案或「知道了」按钮。
            val pageTexts = scene.allSemanticsNodes().flatMap { it.ownTexts() }
            assertTrue(pageTexts.none { it.contains("不可再次签到") }, "失败原因只应出现在居中弹窗中")
            assertTrue(pageTexts.none { it == "知道了" }, "页面正文不应再有内联「知道了」按钮")

            alert.actions.single().onClick()
            frames.settle(6)
            assertNull(model.state.value.resultDialog)
            assertNull(host.activeAlert)
            // 「我的预约」继续显示且按钮恢复可用（加载态复位）。
            val nodes = scene.allSemanticsNodes()
            assertTrue(nodes.any { it.ownText("我的预约") != null })
            val cancelButton = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null &&
                    node.subtreeTexts().any { it == "取消预约" }
            }
            assertNotNull(cancelButton, "关闭结果弹窗后操作按钮必须恢复可点击")
        } finally {
            scene.close()
        }
    }

    @Test
    fun cancelConfirmationCanBeDeclinedAndConfirmedActionShowsResultAlert() = onUiThread {
        val repo = TestSeatRepository(
            reservations = listOf(testReservation()),
            cancelResult = LibrarySeatActionResult(false, "今日取消次数已达上限。"),
        )
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        val host = RecordingAlertHost()
        val scene = seatScene(host = host) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(8)

            fun clickButton(label: String) {
                val button = scene.allSemanticsNodes().firstOrNull { node ->
                    node.config.getOrNull(SemanticsActions.OnClick) != null &&
                        node.subtreeTexts().any { it == label }
                }
                assertNotNull(button, "找不到按钮：$label")
                check(button.config[SemanticsActions.OnClick].action!!.invoke())
                frames.settle(6)
            }

            // 签到二次确认弹窗流程保持不变，点「返回」不触发任何写操作。
            clickButton("签到")
            val signInConfirm = assertNotNull(host.activeAlert)
            assertEquals("座位签到", signInConfirm.title)
            assertEquals(listOf("返回", "确认签到"), signInConfirm.actions.map { it.label })
            signInConfirm.actions.first { it.role == AppleAlertRole.Cancel }.onClick()
            frames.settle(6)
            assertTrue(repo.actionCalls.isEmpty())

            // 取消预约：先弹确认，选择「返回」不会调用取消接口。
            clickButton("取消预约")
            val cancelConfirm = assertNotNull(host.activeAlert)
            assertEquals("取消预约", cancelConfirm.title)
            assertEquals(listOf("返回", "取消预约"), cancelConfirm.actions.map { it.label })
            assertEquals(AppleAlertRole.Destructive, cancelConfirm.actions.last().role)
            cancelConfirm.actions.first { it.role == AppleAlertRole.Cancel }.onClick()
            frames.settle(6)
            assertTrue(repo.actionCalls.isEmpty(), "取消二次确认的「返回」不得触发写操作")
            assertNull(model.state.value.resultDialog)

            // 再次点击并在确认弹窗中确认，才会调用仓库接口；失败原因以居中结果弹窗展示。
            clickButton("取消预约")
            val confirmAgain = assertNotNull(host.activeAlert)
            confirmAgain.actions.last().onClick()
            frames.settle(8)

            assertEquals(listOf("cancel:1001"), repo.actionCalls)
            val resultAlert = assertNotNull(host.activeAlert)
            assertEquals("取消预约失败", resultAlert.title)
            assertEquals("今日取消次数已达上限。", resultAlert.message)
            assertEquals(listOf("知道了"), resultAlert.actions.map { it.label })
            assertEquals(AppleAlertRole.Default, resultAlert.actions.single().role)
            assertFalse(model.state.value.actionInProgress)

            resultAlert.actions.single().onClick()
            frames.settle(6)
            assertNull(model.state.value.resultDialog)
            assertNull(host.activeAlert)
        } finally {
            scene.close()
        }
    }

    @Test
    fun bookingMultiSlotAfterScrollingDownShowsSingleSuccessAlertAndScrollsToTopWithNewReservation() = onUiThread {
        val repo = TestSeatRepository(reservations = emptyList(), roomCount = 6)
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        val host = RecordingAlertHost()
        val scene = seatScene(width = 390, height = 560, host = host) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(8)

            // 模拟用户先向下滚动到下面的自习室卡片，再选座并连选上午到晚间三个时段预约。
            repeat(6) {
                scene.sendPointerEvent(
                    PointerEventType.Scroll,
                    Offset(195f, 300f),
                    scrollDelta = Offset(0f, 8f),
                )
                frames.settle(4)
            }
            val dayBeforeBook = scene.allSemanticsNodes().firstOrNull { node ->
                node.ownTexts().any { it.startsWith("今天 12月16日") }
            }
            assertTrue(
                dayBeforeBook == null || dayBeforeBook.boundsInRoot.top < 0f,
                "预约前列表应已向下滚动离开顶部：dayTop=${dayBeforeBook?.boundsInRoot?.top}",
            )

            runBlocking {
                model.openRoomDetail(12L)
                model.toggleBookingSlot(DEFAULT_BJTU_SEAT_SLOTS.last().key)
                model.pickSeat("001")
                repo.reservations = listOf(testReservation())
                model.bookPickedSeat()
            }
            frames.settle(12)

            val successAlerts = host.alerts.filter { it.title == "预约成功" }
            assertEquals(1, successAlerts.size, "连选 3 个时段提交预约只应弹出 1 次成功弹窗")
            assertEquals(1, successAlerts.single().presentCalls)
            successAlerts.single().actions.single().onClick()
            frames.settle(8)
            assertNull(model.state.value.resultDialog)

            val nodes = scene.allSemanticsNodes()
            val reservationsTitle = assertNotNull(
                nodes.firstNotNullOfOrNull { it.ownText("我的预约") },
                "预约成功后应自动回顶并展示新插入的「我的预约」卡片",
            )
            val dayAfterBook = assertNotNull(
                nodes.firstOrNull { node -> node.ownTexts().any { it.startsWith("今天 12月16日") } },
                "预约成功后日期切换器应完整位于视口内",
            )
            assertTrue(
                reservationsTitle.boundsInRoot.top >= 0f,
                "「我的预约」不能卡在顶栏上方：top=${reservationsTitle.boundsInRoot.top}",
            )
            assertTrue(
                dayAfterBook.boundsInRoot.top > reservationsTitle.boundsInRoot.top,
                "日期切换器应位于「我的预约」下方：day=${dayAfterBook.boundsInRoot.top} res=${reservationsTitle.boundsInRoot.top}",
            )
        } finally {
            scene.close()
        }
    }

    @Test
    fun overviewCardDoesNotRenderLinearProgressIndicatorWhileRefreshing() = onUiThread {
        val gate = CompletableDeferred<Unit>()
        val repo = TestSeatRepository(reservations = emptyList(), roomCount = 2)
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 9, 0))
        val scene = seatScene {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            val frames = Frames(scene)
            frames.settle(8)
            repo.nextRefreshGate = gate
            val refreshThread = Thread {
                runBlocking { model.refresh(silent = false) }
            }
            refreshThread.start()
            repeat(20) {
                frames.settle(2)
                if (model.state.value.refreshing) return@repeat
                Thread.sleep(15)
            }
            assertTrue(model.state.value.refreshing, "刷新应处于进行中")
            val progressNodes = scene.allSemanticsNodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.ProgressBarRangeInfo) != null
            }
            assertTrue(
                progressNodes.isEmpty(),
                "图书馆主页面刷新期间不应在卡片内渲染横向进度条，仅保留顶栏旋转指示：found=${progressNodes.size}",
            )
            gate.complete(Unit)
            refreshThread.join(3_000)
            frames.settle(8)
            assertFalse(model.state.value.refreshing)
        } finally {
            gate.complete(Unit)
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
        width: Int = 390,
        height: Int = 844,
        host: RecordingAlertHost? = null,
        content: @Composable () -> Unit,
    ): ImageComposeScene = ImageComposeScene(
        width = width,
        height = height,
        density = Density(1f),
        coroutineContext = Dispatchers.Unconfined,
    ) {
        SeatTheme {
            if (host == null) {
                content()
            } else {
                CompositionLocalProvider(LocalNativeSheetPresenter provides host) { content() }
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

    private fun fixedClock(year: Int, month: Int, day: Int, hour: Int, minute: Int): Clock {
        val instant = LocalDateTime(year, month, day, hour, minute).toInstant(SchoolTimeZone)
        return object : Clock {
            override fun now(): Instant = instant
        }
    }

    private fun testReservation(id: Long = 1001L): LibrarySeatReservation = LibrarySeatReservation(
        id = id,
        roomId = 12L,
        roomName = "第一自习室（5层）",
        seatNum = "001",
        today = "2026-12-16",
        startTimeEpochMillis = LocalDateTime(2026, 12, 16, 8, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        endTimeEpochMillis = LocalDateTime(2026, 12, 16, 14, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        expireTimeEpochMillis = LocalDateTime(2026, 12, 16, 8, 20).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
    )

    private class TestSeatRepository(
        var reservations: List<LibrarySeatReservation>,
        val roomCount: Int = 2,
        val firstLoadGate: CompletableDeferred<Unit>? = null,
        var nextRefreshGate: CompletableDeferred<Unit>? = null,
        var signInResult: LibrarySeatActionResult = LibrarySeatActionResult(true, "签到成功。"),
        var cancelResult: LibrarySeatActionResult = LibrarySeatActionResult(true, "已取消预约。"),
    ) : LibrarySeatRepository {
        val actionCalls = mutableListOf<String>()
        private var snapshotLoads = 0

        override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
            val callIndex = snapshotLoads++
            if (callIndex == 0) {
                firstLoadGate?.await()
            } else {
                nextRefreshGate?.await()
            }
            val slots = DEFAULT_BJTU_SEAT_SLOTS
            val rooms = (1..roomCount).map { idx ->
                LibrarySeatRoomOverview(
                    id = 11L + idx,
                    name = "第${idx}自习室（5层）",
                    capacity = 200,
                    curUsedCount = 100,
                    slotStats = slots.mapIndexed { slotIndex, slot ->
                        LibrarySeatSlotStats(
                            slot = slot,
                            capacity = 200,
                            availability = LibrarySeatSlotAvailability.OPEN,
                            availableCount = 20 + idx * 3 + slotIndex * 5,
                            waitCheckInCount = 15,
                            checkedInCount = 120,
                            supervisedCount = 4,
                        )
                    },
                )
            }
            return LibrarySeatDaySnapshot(
                date = date,
                slots = slots,
                rooms = rooms,
                maxAdvanceDays = 2,
                fetchedAtEpochSeconds = 1_797_400_000L,
            )
        }

        override suspend fun loadIndexSummary(): LibrarySeatIndexSummary =
            LibrarySeatIndexSummary(currentReservations = reservations)

        override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
            LibrarySeatRoomGrid(roomId = roomId, seatNums = listOf("001"))

        override suspend fun submitReservation(
            roomId: Long,
            date: LocalDate,
            startTime: String,
            endTime: String,
            seatNum: String,
        ): LibrarySeatActionResult = LibrarySeatActionResult(true, "预约成功")

        override suspend fun signInReservation(reservation: LibrarySeatReservation): LibrarySeatActionResult {
            actionCalls.add("signIn:${reservation.id}")
            return signInResult
        }

        override suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult {
            actionCalls.add("cancel:$reserveId")
            return cancelResult
        }
    }

    private class RecordingAlertHost : NativeSheetPresenter {
        val alerts = mutableListOf<RecordingAlert>()
        var activeAlert: RecordingAlert? = null

        override fun createAlert(): NativeAlertPresentation =
            RecordingAlert(this).also { alerts.add(it) }

        override fun update(
            content: @Composable () -> Unit,
            onDismissRequest: () -> Unit,
            title: String?,
            confirmLabel: String?,
            confirmEnabled: Boolean,
            onConfirm: (() -> Unit)?,
            todayLabel: String?,
            todayEnabled: Boolean,
            onToday: (() -> Unit)?,
            dismissLabel: String?,
            dismissEnabled: Boolean,
            showDismissButton: Boolean,
        ) = Unit

        override fun present(needsFullHeight: Boolean) = Unit
        override fun dismiss() = Unit
    }

    private class RecordingAlert(private val host: RecordingAlertHost) : NativeAlertPresentation {
        var title = ""
        var message: String? = null
        var actions: List<AppleAlertAction> = emptyList()
        var presentCalls = 0
        var dismissCalls = 0

        override fun update(title: String, message: String?, actions: List<AppleAlertAction>) {
            this.title = title
            this.message = message
            this.actions = actions
        }

        override fun present() {
            presentCalls++
            host.activeAlert = this
        }

        override fun dismiss() {
            dismissCalls++
            if (host.activeAlert === this) host.activeAlert = null
        }
    }

    private fun ImageComposeScene.allSemanticsNodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.ownTexts(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

    private fun SemanticsNode.ownText(expected: String): SemanticsNode? =
        takeIf { ownTexts().any { it == expected } }

    private fun SemanticsNode.subtreeTexts(): List<String> =
        ownTexts() + children.flatMap { it.subtreeTexts() }
}
