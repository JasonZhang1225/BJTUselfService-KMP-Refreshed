@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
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
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.*
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertAction
import team.bjtuss.bjtuselfservice.shared.feature.shell.AppleAlertRole
import team.bjtuss.bjtuselfservice.shared.feature.shell.LocalNativeSheetPresenter
import team.bjtuss.bjtuselfservice.shared.feature.shell.NativeAlertPresentation
import team.bjtuss.bjtuselfservice.shared.feature.shell.NativeSheetPresenter

class LibrarySeatDetailInteractionTest {

    @Test
    fun transformStateClampsZoomKeepsFocalPointAndResetsPanAtOne() {
        val state = SeatMapTransformState()
        state.updateViewport(400f, 300f)
        assertEquals(1f, state.zoom)

        state.applyPinch(scaleChange = 2f, panChange = Offset.Zero, focalPoint = Offset(300f, 150f))
        assertEquals(2f, state.zoom, absoluteTolerance = 0.0001f)
        assertEquals(-100f, state.panX, absoluteTolerance = 0.0001f)
        assertEquals(0f, state.panY, absoluteTolerance = 0.0001f)
        val focalScreenXAfter = 200f + state.panX + ((300f - 200f - 0f) / 1f) * state.zoom
        assertEquals(300f, focalScreenXAfter, absoluteTolerance = 0.0001f)

        state.panBy(Offset(10_000f, 10_000f))
        assertTrue(state.panX <= 400f * (2f - 1f) * 0.65f + 0.001f)
        assertTrue(state.panY <= 300f * (2f - 1f) * 0.65f + 0.001f)

        state.applyPinch(scaleChange = 0.4f, panChange = Offset.Zero, focalPoint = Offset(200f, 150f))
        assertEquals(1f, state.zoom)
        assertEquals(0f, state.panX)
        assertEquals(0f, state.panY)

        state.zoomIn()
        assertEquals(1.75f, state.zoom, absoluteTolerance = 0.0001f)
        state.zoomIn()
        assertEquals(2.5f, state.zoom, absoluteTolerance = 0.0001f)
        state.zoomIn()
        assertEquals(3.25f, state.zoom, absoluteTolerance = 0.0001f)
        state.zoomIn()
        assertEquals(3.5f, state.zoom, absoluteTolerance = 0.0001f)
        state.zoomIn()
        assertEquals(3.5f, state.zoom, absoluteTolerance = 0.0001f)

        state.reset()
        assertEquals(1f, state.zoom)
        state.applyDoubleTap(Offset(300f, 150f))
        assertEquals(2.5f, state.zoom, absoluteTolerance = 0.0001f)
        state.applyDoubleTap(Offset(300f, 150f))
        assertEquals(1f, state.zoom)
        assertEquals(0f, state.panX)
    }

    @Test
    fun seatMapHintTextMatchesTouchAndDesktopAndChangesWhenZoomed() {
        assertEquals("双指缩放或双击放大，点绿色选座", seatMapStatusText(null, null, zoomed = false, mobileHints = true))
        assertEquals("拖动查看，双击复位，点绿色选座", seatMapStatusText(null, null, zoomed = true, mobileHints = true))
        assertEquals("滚轮或按钮缩放，点绿色选座", seatMapStatusText(null, null, zoomed = false, mobileHints = false))
        assertEquals("再次点按可取消", seatMapStatusText("001", null, zoomed = false, mobileHints = true))
        assertEquals("003号，已被占用（不可选）", seatMapStatusText(null, "003号，已被占用（不可选）", zoomed = false, mobileHints = false))
    }

    @Test
    fun wideSplitDialogShowsTwoColumnsAtEightyEightPercentWithFixedButtonAndTallMap() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(1180, 760, null) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(12)
            val dialog = assertNotNull(scene.findDialogRoot(), "宽屏应出现左右分栏居中弹窗")
            val panel = dialog.boundsInRoot
            assertEquals(1180f * 0.88f, panel.width, absoluteTolerance = 2f)
            assertEquals(760f * 0.86f, panel.height, absoluteTolerance = 2f)
            assertTrue(panel.left > 0f && panel.right < 1180f && panel.top > 0f && panel.bottom < 760f)
            assertEquals(590f, panel.center.x, absoluteTolerance = 2f)
            assertEquals(380f, panel.center.y, absoluteTolerance = 2f)
            val texts = dialog.subtreeTexts()
            assertTrue(texts.contains("第一自习室（5层）"))
            listOf("总数", "可选", "待签", "已签", "监督", "上午 08:00–14:00", "下午 14:00–18:00", "晚间 18:00–23:55", "座位平面图", "空座号 (24)", "100%", "关闭").forEach {
                assertTrue(texts.contains(it), "弹窗缺少：$it")
            }
            assertFalse(texts.contains("复位"))
            val button = scene.clickableForText(dialog, "请先点选绿色空座")
            assertNotNull(button)
            assertTrue(SemanticsProperties.Disabled in button!!.config)
            val buttonBounds = button.boundsInRoot
            val leftRight = panel.left + panel.width * 0.36f
            assertTrue(buttonBounds.right <= leftRight + 1f)
            assertTrue(buttonBounds.bottom <= panel.bottom && buttonBounds.bottom > panel.top + panel.height * 0.75f)
            val map = assertNotNull(scene.findByDescription(dialog, "可缩放座位平面图"))
            val mapBounds = map.boundsInRoot
            assertTrue(mapBounds.left >= leftRight)
            assertTrue(mapBounds.right <= panel.right + 1f && mapBounds.bottom <= panel.bottom + 1f)
            assertTrue(mapBounds.height > panel.height * 0.55f)
            assertTrue(mapBounds.width > panel.width * 0.4f)
        } finally {
            scene.close()
        }
    }

    @Test
    fun wideSplitDialogGridSelectionUpdatesFixedButtonAndConfirmationFlow() = onUiThread {
        val repo = SeatTestRepository()
        val model = createModel(repo = repo, openRoomId = 12L, pickSeat = false)
        val host = RecordingAlertHost()
        val scene = seatScene(1180, 760, host) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(12)
            fun dialog(): SemanticsNode = assertNotNull(scene.findDialogRoot())
            scene.pointerClick(assertNotNull(scene.findTextNode(dialog(), "空座号 (24)")).boundsInRoot.center)
            Frames(scene).settle(8)
            assertTrue(dialog().subtreeTexts().contains("024"))
            scene.pointerClick(assertNotNull(scene.findTextNode(dialog(), "001")).boundsInRoot.center)
            Frames(scene).settle(8)
            assertEquals("001", model.state.value.pickedSeatNum)
            assertTrue(dialog().subtreeTexts().contains("确认预约 1-1 座位"))
            assertTrue(dialog().subtreeTexts().contains("今天晚上"))
            val button = assertNotNull(scene.clickableForText(dialog(), "确认预约 1-1 座位"))
            assertFalse(SemanticsProperties.Disabled in button.config)
            scene.pointerClick(assertNotNull(scene.findTextNode(dialog(), "座位平面图")).boundsInRoot.center)
            Frames(scene).settle(8)
            assertNotNull(scene.findByDescription(dialog(), "可缩放座位平面图"))
            assertTrue(dialog().subtreeTexts().any { it == "选中 001号" })
            assertTrue(dialog().subtreeTexts().contains("再次点按可取消"))
            assertTrue(dialog().subtreeTexts().count { it.contains("001号") } == 1, "选座弹层中座位号不应重复出现")
            scene.pointerClick(assertNotNull(scene.findTextNode(dialog(), "下午 14:00–18:00")).boundsInRoot.center)
            Frames(scene).settle(8)
            assertEquals(setOf("14:00-18:00", "18:00-23:55"), model.state.value.bookingSlotKeys)
            assertTrue(dialog().subtreeTexts().contains("今天下午到晚上"))
            val confirm = assertNotNull(scene.clickableForText(dialog(), "确认预约 1-1 座位"))
            assertTrue(confirm.config[SemanticsActions.OnClick]!!.action!!.invoke())
            Frames(scene).settle(8)
            val alert = assertNotNull(host.activeAlert)
            assertEquals("确认预约座位", alert.title)
            assertTrue(alert.message.orEmpty().contains("001号"))
            assertEquals(0, repo.submitCalls)
            alert.actions.first { it.role == AppleAlertRole.Cancel }.onClick()
            Frames(scene).settle(6)
            assertNull(host.activeAlert)
            assertEquals(0, repo.submitCalls)
        } finally {
            scene.close()
        }
    }

    @Test
    fun narrowPortraitSheetOnlyHeaderDragCanDismissWhileContentDragDoesNot() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(390, 844, null) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(80)
            assertEquals(12L, model.state.value.selectedRoomId)
            assertNull(scene.findDialogRoot(), "竖屏手机不应出现宽屏弹窗")
            val title = assertNotNull(scene.findTextInOwnerWithDescription("可缩放座位平面图", "第一自习室（5层）"))
            val titleTopBefore = title.boundsInRoot.top
            val map = assertNotNull(scene.findByDescriptionAny("可缩放座位平面图"))
            val mapBefore = map.boundsInRoot
            val start = Offset(mapBefore.center.x, mapBefore.center.y + 50f)
            scene.drag(start, Offset(start.x, start.y + 160f))
            Frames(scene).settle(60)
            assertEquals(12L, model.state.value.selectedRoomId, "内容区拖动不得误关底部 Sheet")
            assertNotNull(scene.findByDescriptionAny("可缩放座位平面图"))
            val titleTopAfter = assertNotNull(scene.findTextInOwnerWithDescription("可缩放座位平面图", "第一自习室（5层）")).boundsInRoot.top
            assertEquals(titleTopBefore, titleTopAfter, absoluteTolerance = 1f, message = "内容区拖动不能让底部 Sheet 整体下移")
            val headerStart = Offset(assertNotNull(scene.findTextInOwnerWithDescription("可缩放座位平面图", "第一自习室（5层）")).boundsInRoot.left + 24f, titleTopBefore + 12f)
            scene.drag(headerStart, Offset(headerStart.x, headerStart.y + 140f))
            Frames(scene).settle(16)
            assertNull(model.state.value.selectedRoomId, "仅顶部标题/抓手区下拉可关闭竖屏 Sheet")
        } finally {
            scene.close()
        }
    }

    @OptIn(InternalComposeUiApi::class)
    @Test
    fun wideDialogDismissesByCloseEscAndScrim() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(1180, 760, null) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(12)
            val dialog = assertNotNull(scene.findDialogRoot())
            scene.pointerClick(assertNotNull(scene.findTextNode(dialog, "第一自习室（5层）")).boundsInRoot.center)
            Frames(scene).settle(6)
            assertEquals(12L, model.state.value.selectedRoomId, "点击弹窗内部不得触发遮罩关闭")
            val close = assertNotNull(scene.clickableForText(dialog, "关闭"))
            assertTrue(close.config[SemanticsActions.OnClick]!!.action!!.invoke())
            Frames(scene).settle(8)
            assertNull(model.state.value.selectedRoomId, "关闭按钮应关闭分栏弹窗")
            assertNull(scene.findDialogRoot())

            runBlocking { model.openRoomDetail(12L) }
            Frames(scene).settle(12)
            assertNotNull(scene.findDialogRoot())
            val esc = KeyEvent(Key.Escape, type = KeyEventType.KeyDown)
            scene.sendKeyEvent(esc)
            Frames(scene).settle(8)
            assertNull(model.state.value.selectedRoomId, "Esc 应关闭分栏弹窗")

            runBlocking { model.openRoomDetail(12L) }
            Frames(scene).settle(12)
            assertNotNull(scene.findDialogRoot())
            scene.pointerClick(Offset(10f, 10f))
            Frames(scene).settle(8)
            assertNull(model.state.value.selectedRoomId, "点击遮罩应关闭分栏弹窗")
        } finally {
            scene.close()
        }
    }

    @Test
    fun mapWheelButtonsDoubleTapAndTapSeatStayInSyncAndZoomedDragIsConsumed() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(1180, 760, null) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(12)
            fun dialog() = assertNotNull(scene.findDialogRoot())
            fun texts() = dialog().subtreeTexts()
            fun hasPercent(percent: String) = texts().any { it == percent }
            val map = assertNotNull(scene.findByDescription(dialog(), "可缩放座位平面图"))
            val center = map.boundsInRoot.center

            scene.sendPointerEvent(PointerEventType.Scroll, center, scrollDelta = Offset(0f, -1f))
            Frames(scene).settle(6)
            assertFalse(hasPercent("100%"), "滚轮向上应放大平面图并同步百分比")
            assertNotNull(scene.clickableForDescription(dialog(), "重置座位图缩放"))

            val reset = assertNotNull(scene.clickableForDescription(dialog(), "重置座位图缩放"))
            assertTrue(reset.config[SemanticsActions.OnClick]!!.action!!.invoke())
            Frames(scene).settle(6)
            assertTrue(hasPercent("100%"))
            scene.sendPointerEvent(PointerEventType.Scroll, center, scrollDelta = Offset(0f, 1f))
            Frames(scene).settle(6)
            assertTrue(hasPercent("100%"), "100% 时滚轮向下不缩放，留给外层滚动")

            val plus = assertNotNull(scene.clickableForDescription(dialog(), "放大座位图"))
            assertTrue(plus.config[SemanticsActions.OnClick]!!.action!!.invoke())
            Frames(scene).settle(6)
            assertTrue(hasPercent("175%"), "按钮缩放应与百分比双向同步")
            assertTrue(texts().contains("复位"))

            val minus = assertNotNull(scene.clickableForDescription(dialog(), "缩小座位图"))
            assertTrue(minus.config[SemanticsActions.OnClick]!!.action!!.invoke())
            Frames(scene).settle(6)
            assertTrue(hasPercent("100%"), "缩小回 100% 应复位平移")

            scene.pointerClick(center)
            scene.pointerClick(center)
            Frames(scene).settle(8)
            assertTrue(hasPercent("250%"), "双击应居中放大到 250%：${texts().filter { it.endsWith("%") }}")
            scene.pointerClick(center)
            scene.pointerClick(center)
            Frames(scene).settle(8)
            assertTrue(hasPercent("100%"), "再次双击应复位：${texts().filter { it.endsWith("%") }}")

            val mapBounds = assertNotNull(scene.findByDescription(dialog(), "可缩放座位平面图")).boundsInRoot
            val cell = minOf((mapBounds.width - 24f) / 16f, (mapBounds.height - 24f) / 11f)
            val seatX = mapBounds.left + (mapBounds.width - 16f * cell) / 2f + 2f * cell
            val seatY = mapBounds.top + (mapBounds.height - 11f * cell) / 2f + 2f * cell
            scene.pointerClick(Offset(seatX, seatY))
            val deadline = System.nanoTime() + 2_000_000_000L
            while (model.state.value.pickedSeatNum != "001" && System.nanoTime() < deadline) {
                Frames(scene).settle(2)
                Thread.sleep(10)
            }
            assertEquals("001", model.state.value.pickedSeatNum, "单指轻点绿色座位应正常选座")
        } finally {
            scene.close()
        }
    }

    @Test
    fun mapPinchZoomAndZoomedDragPan() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(1180, 760, null) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(12)
            fun dialog() = assertNotNull(scene.findDialogRoot())
            fun texts() = dialog().subtreeTexts()
            val map = assertNotNull(scene.findByDescription(dialog(), "可缩放座位平面图"))
            val center = map.boundsInRoot.center
            val id1 = PointerId(1)
            val id2 = PointerId(2)
            val p1Start = Offset(center.x - 40f, center.y)
            val p2Start = Offset(center.x + 40f, center.y)
            scene.sendPointerEvent(PointerEventType.Press, listOf(ComposeScenePointer(id1, p1Start, true, PointerType.Touch)))
            scene.sendPointerEvent(PointerEventType.Press, listOf(
                ComposeScenePointer(id1, p1Start, true, PointerType.Touch),
                ComposeScenePointer(id2, p2Start, true, PointerType.Touch),
            ))
            for (step in 1..5) {
                val spread = 40f + step * 16f
                scene.sendPointerEvent(PointerEventType.Move, listOf(
                    ComposeScenePointer(id1, Offset(center.x - spread, center.y), true, PointerType.Touch),
                    ComposeScenePointer(id2, Offset(center.x + spread, center.y), true, PointerType.Touch),
                ))
                Frames(scene).settle(1)
            }
            scene.sendPointerEvent(PointerEventType.Release, listOf(
                ComposeScenePointer(id1, Offset(center.x - 120f, center.y), false, PointerType.Touch),
                ComposeScenePointer(id2, Offset(center.x + 120f, center.y), false, PointerType.Touch),
            ))
            Frames(scene).settle(8)
            val percentages = texts().filter { it.endsWith("%") }
            assertTrue(percentages.any { it != "100%" }, "双指捏合应放大并同步百分比：$percentages")
            assertNull(model.state.value.pickedSeatNum, "双指捏合不得误触座位选择")
            val zoomedPercent = percentages.first()
            val before = scene.render(10_000_000_000L).encodeToData()!!.bytes.copyOf()
            scene.drag(center, Offset(center.x + 70f, center.y + 40f))
            Frames(scene).settle(6)
            val after = scene.render(10_100_000_000L).encodeToData()!!.bytes.copyOf()
            assertFalse(before.contentEquals(after), "放大后单指拖动应平移座位图")
            assertTrue(texts().any { it == zoomedPercent }, "平移不应改变缩放比例")
            assertEquals(12L, model.state.value.selectedRoomId, "平面图拖动不得关闭弹窗")
        } finally {
            scene.close()
        }
    }

    @Test
    fun narrowZoomedMapDragConsumesGestureAndDoesNotScrollOrDismissSheet() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(390, 844, null) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(80)
            val title = assertNotNull(scene.findTextInOwnerWithDescription("可缩放座位平面图", "第一自习室（5层）"))
            val titleTop = title.boundsInRoot.top
            val plus = assertNotNull(scene.findByDescriptionAny("放大座位图"))
            assertTrue(plus.config[SemanticsActions.OnClick]!!.action!!.invoke())
            Frames(scene).settle(4)
            val plusAgain = assertNotNull(scene.findByDescriptionAny("放大座位图"))
            assertTrue(plusAgain.config[SemanticsActions.OnClick]!!.action!!.invoke())
            Frames(scene).settle(6)
            val map = assertNotNull(scene.findByDescriptionAny("可缩放座位平面图"))
            val mapTop = map.boundsInRoot.top
            assertTrue(scene.allNodes().any { it.ownTexts().contains("250%") }, "两次放大应到 250%")
            val center = map.boundsInRoot.center
            scene.drag(Offset(center.x, center.y - 60f), Offset(center.x, center.y + 120f))
            Frames(scene).settle(60)
            assertEquals(12L, model.state.value.selectedRoomId, "放大后拖动座位图不得误关底部 Sheet")
            assertEquals(titleTop, assertNotNull(scene.findTextInOwnerWithDescription("可缩放座位平面图", "第一自习室（5层）")).boundsInRoot.top, absoluteTolerance = 1f, message = "放大后拖动不得拖走 Sheet")
            assertEquals(mapTop, assertNotNull(scene.findByDescriptionAny("可缩放座位平面图")).boundsInRoot.top, absoluteTolerance = 1f, message = "放大后拖动不得滚动外层内容")
            assertTrue(scene.allNodes().any { it.ownTexts().contains("250%") }, "缩放比例应保持 250%")
        } finally {
            scene.close()
        }
    }

    @Test
    fun narrowPinchOnMapZoomsWithoutClosingSheetPickingSeatOrScrolling() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(390, 844, null) {
            LibrarySeatWorkspace(model = model, expanded = false, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(80)
            val title = assertNotNull(scene.findTextInOwnerWithDescription("可缩放座位平面图", "第一自习室（5层）"))
            val titleTop = title.boundsInRoot.top
            val map = assertNotNull(scene.findByDescriptionAny("可缩放座位平面图"))
            val mapTop = map.boundsInRoot.top
            val center = map.boundsInRoot.center
            val id1 = PointerId(11)
            val id2 = PointerId(12)
            val p1 = Offset(center.x - 30f, center.y)
            val p2 = Offset(center.x + 30f, center.y)
            scene.sendPointerEvent(PointerEventType.Press, listOf(ComposeScenePointer(id1, p1, true, PointerType.Touch)))
            scene.sendPointerEvent(PointerEventType.Press, listOf(
                ComposeScenePointer(id1, p1, true, PointerType.Touch),
                ComposeScenePointer(id2, p2, true, PointerType.Touch),
            ))
            for (step in 1..4) {
                val spread = 30f + step * 12f
                scene.sendPointerEvent(PointerEventType.Move, listOf(
                    ComposeScenePointer(id1, Offset(center.x - spread, center.y), true, PointerType.Touch),
                    ComposeScenePointer(id2, Offset(center.x + spread, center.y), true, PointerType.Touch),
                ))
                Frames(scene).settle(1)
            }
            scene.sendPointerEvent(PointerEventType.Release, listOf(
                ComposeScenePointer(id1, Offset(center.x - 78f, center.y), false, PointerType.Touch),
                ComposeScenePointer(id2, Offset(center.x + 78f, center.y), false, PointerType.Touch),
            ))
            Frames(scene).settle(20)
            assertTrue(scene.allNodes().any { node -> node.ownTexts().any { it.endsWith("%") && it != "100%" } }, "竖屏双指捏合应放大")
            assertNull(model.state.value.pickedSeatNum, "双指捏合不得误选座位")
            assertEquals(12L, model.state.value.selectedRoomId, "双指捏合不得误关竖屏 Sheet")
            assertEquals(titleTop, assertNotNull(scene.findTextInOwnerWithDescription("可缩放座位平面图", "第一自习室（5层）")).boundsInRoot.top, absoluteTolerance = 1f)
            assertEquals(mapTop, assertNotNull(scene.findByDescriptionAny("可缩放座位平面图")).boundsInRoot.top, absoluteTolerance = 1f)
        } finally {
            scene.close()
        }
    }

    @Test
    fun expandedHostSignalUsesSplitDialogEvenBeforeWidthThreshold() = onUiThread {
        val model = createModel(openRoomId = 12L, pickSeat = false)
        val scene = seatScene(600, 760, null) {
            LibrarySeatWorkspace(model = model, expanded = true, onOpenExternalUrl = {})
        }
        try {
            Frames(scene).settle(12)
            val dialog = assertNotNull(scene.findDialogRoot(), "宽屏宿主信号应启用分栏弹窗")
            assertTrue(dialog.subtreeTexts().contains("座位平面图"))
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.clickableForDescription(root: SemanticsNode, description: String): SemanticsNode? =
        root.subtree().firstOrNull { node ->
            node.ownDescriptions().any { it == description } && node.config.getOrNull(SemanticsActions.OnClick) != null
        }

    private fun ImageComposeScene.findTextInOwnerWithDescription(description: String, text: String): SemanticsNode? {
        val ownerNodes = semanticsOwners.map { owner ->
            fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
            collect(owner.unmergedRootSemanticsNode)
        }
        val target = ownerNodes.firstOrNull { nodes -> nodes.any { it.ownDescriptions().any { d -> d == description } } } ?: return null
        return target.firstOrNull { it.ownTexts().any { t -> t == text } }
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
        host: RecordingAlertHost?,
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

    private fun createModel(
        repo: SeatTestRepository = SeatTestRepository(),
        openRoomId: Long? = null,
        pickSeat: Boolean = false,
    ): LibrarySeatModel {
        val model = LibrarySeatModel(repo, clock = fixedClock(2026, 12, 16, 20, 10))
        runBlocking {
            model.initialize()
            if (openRoomId != null) {
                model.openRoomDetail(openRoomId)
                if (pickSeat) model.pickSeat("001")
            }
        }
        return model
    }

    private class SeatTestRepository : LibrarySeatRepository {
        var submitCalls = 0
        var cancelCalls = 0

        override suspend fun loadDaySnapshot(date : LocalDate): LibrarySeatDaySnapshot {
            val slots = DEFAULT_BJTU_SEAT_SLOTS
            val rooms = listOf(
                LibrarySeatRoomOverview(
                    id = 12L,
                    name = "第一自习室（5层）",
                    capacity = 207,
                    curUsedCount = 160,
                    slotStats = slots.map { slot ->
                        LibrarySeatSlotStats(
                            slot = slot,
                            capacity = 207,
                            availability = LibrarySeatSlotAvailability.OPEN,
                            availableCount = 120,
                            waitCheckInCount = 32,
                            checkedInCount = 48,
                            supervisedCount = 7,
                            occupiedSeatNums = emptySet(),
                            seatStatusByNum = emptyMap(),
                        )
                    },
                ),
                LibrarySeatRoomOverview(
                    id = 13L,
                    name = "第二自习室（5层）",
                    capacity = 217,
                    curUsedCount = 170,
                    slotStats = slots.map { slot ->
                        LibrarySeatSlotStats(
                            slot = slot,
                            capacity = 217,
                            availability = LibrarySeatSlotAvailability.OPEN,
                            availableCount = 110,
                            waitCheckInCount = 40,
                            checkedInCount = 61,
                            supervisedCount = 6,
                            occupiedSeatNums = emptySet(),
                            seatStatusByNum = emptyMap(),
                        )
                    },
                ),
            )
            return LibrarySeatDaySnapshot(
                date = date,
                slots = slots,
                rooms = rooms,
                maxAdvanceDays = 1,
                fetchedAtEpochSeconds = 1_797_400_000L,
            )
        }

        override suspend fun loadIndexSummary(): LibrarySeatIndexSummary = LibrarySeatIndexSummary()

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

        override suspend fun submitReservation(
            roomId: Long,
            date: LocalDate,
            startTime: String,
            endTime: String,
            seatNum: String,
        ): LibrarySeatActionResult {
            submitCalls++
            return LibrarySeatActionResult(true, "预约成功")
        }

        override suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult {
            cancelCalls++
            return LibrarySeatActionResult(true, "已取消预约。")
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

    private fun ImageComposeScene.allNodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun SemanticsNode.subtree(): List<SemanticsNode> = listOf(this) + children.flatMap { it.subtree() }

    private fun SemanticsNode.ownTexts(): List<String> =
        config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()

    private fun SemanticsNode.subtreeTexts(): List<String> = subtree().flatMap { it.ownTexts() }

    private fun SemanticsNode.ownDescriptions(): List<String> =
        config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()

    private fun ImageComposeScene.findDialogRoot(): SemanticsNode? = allNodes().firstOrNull { node ->
        node.ownDescriptions().any { it == "自习室选座分栏弹窗" }
    }

    private fun ImageComposeScene.findByDescription(root: SemanticsNode, description: String): SemanticsNode? =
        root.subtree().firstOrNull { node -> node.ownDescriptions().any { it == description } }

    private fun ImageComposeScene.findByDescriptionAny(description: String): SemanticsNode? =
        allNodes().firstOrNull { node -> node.ownDescriptions().any { it == description } }

    private fun ImageComposeScene.findTextNode(root: SemanticsNode, text: String): SemanticsNode? =
        root.subtree().firstOrNull { node -> node.ownTexts().any { it == text } }

    private fun ImageComposeScene.findTextNodeAny(text: String): SemanticsNode? =
        allNodes().firstOrNull { node -> node.ownTexts().any { it == text } }

    private fun ImageComposeScene.clickableForText(root: SemanticsNode, text: String): SemanticsNode? {
        val textNode = findTextNode(root, text) ?: return null
        return generateSequence(textNode) { it.parent }.firstOrNull { it.config.getOrNull(SemanticsActions.OnClick) != null }
    }

    private fun ImageComposeScene.pointerClick(position: Offset) {
        sendPointerEvent(PointerEventType.Press, position)
        sendPointerEvent(PointerEventType.Release, position)
    }

    private fun ImageComposeScene.drag(start: Offset, end: Offset, steps: Int = 10) {
        sendPointerEvent(
            eventType = PointerEventType.Press,
            position = start,
            buttons = PointerButtons(isPrimaryPressed = true),
            button = PointerButton.Primary,
        )
        for (step in 1..steps) {
            val fraction = step.toFloat() / steps
            val x = start.x + (end.x - start.x) * fraction
            val y = start.y + (end.y - start.y) * fraction
            sendPointerEvent(
                eventType = PointerEventType.Move,
                position = Offset(x, y),
                buttons = PointerButtons(isPrimaryPressed = true),
            )
        }
        sendPointerEvent(
            eventType = PointerEventType.Release,
            position = end,
            buttons = PointerButtons(),
            button = PointerButton.Primary,
        )
    }
}
