@file:OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerButtons
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.scene.ComposeScenePointer
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences

/**
 * 应用页编辑态交互证据：右上角隐藏按钮、鼠标拖拽与触控把手拖拽、松手前不落盘、
 * 拖拽中边缘自动滚动（计入悬浮底栏净空），以及顶栏「编辑↔完成 + 更多菜单」的可点性。
 */
class MoreWorkspaceEditingRenderTest {
    private class RecordingHaptics : HapticFeedback {
        val events = mutableListOf<HapticFeedbackType>()
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            events += hapticFeedbackType
        }
    }

    @Test fun nonEditModeClickStillNavigatesAndHasNoHideControls() = SwingUtilities.invokeAndWait {
        var opened: AppSection? = null
        val scene = workspaceScene(editMode = false, onOpenSection = { opened = it })
        try {
            pump(scene, 5)
            assertTrue(findByDescription(scene, "隐藏成绩").isEmpty(), "非编辑态不应出现隐藏按钮")
            val title = nodeWithText(scene, "成绩")
            val center = title.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, center)
            scene.sendPointerEvent(PointerEventType.Release, center)
            pump(scene, 4)
            assertEquals(AppSection.GRADES, opened, "非编辑态点击卡片仍保持原有跳转")
        } finally {
            scene.close()
        }
    }

    @Test fun editModeHidesCardWithSmoothExitAndPersistsOnce() = SwingUtilities.invokeAndWait {
        var opened: AppSection? = null
        val persisted = mutableListOf<Triple<List<String>, Set<String>, Boolean>>()
        val scene = workspaceScene(
            editMode = true,
            onOpenSection = { opened = it },
            onPersist = { order, hidden, orderChanged -> persisted += Triple(order, hidden, orderChanged) },
        )
        try {
            pump(scene, 5)
            assertNotNull(findByDescription(scene, "隐藏成绩").firstOrNull(), "编辑态每张卡片右上角应出现隐藏按钮")
            assertNotNull(findByDescription(scene, "拖动排序：成绩").firstOrNull(), "编辑态应显示明确的拖拽区")
            // 编辑态点击卡片正文不触发跳转。
            val titleCenter = nodeWithText(scene, "成绩").boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, titleCenter)
            scene.sendPointerEvent(PointerEventType.Release, titleCenter)
            pump(scene, 4)
            assertEquals(null, opened)

            val hide = findByDescription(scene, "隐藏成绩").first()
            val hideCenter = hide.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, hideCenter)
            scene.sendPointerEvent(PointerEventType.Release, hideCenter)
            pump(scene, 4)
            assertEquals(1, persisted.size, "点隐藏只应落盘一次")
            assertEquals(false, persisted.single().third, "只隐藏不改顺序")
            assertEquals(setOf("GRADES"), persisted.single().second)
            assertTrue(findByDescription(scene, "隐藏成绩").isEmpty())
            assertTrue(findAllText(scene, "成绩").isEmpty(), "被隐藏的卡片应从网格移出")
            assertNotNull(findAllText(scene, "课程表").firstOrNull(), "其余卡片保留，不丢项")
            // 退场与其余卡片让位动画播放过程中不再写存储。
            pump(scene, 20)
            assertEquals(1, persisted.size)
        } finally {
            scene.close()
        }
    }

    @Test fun mouseDragFollowsThenPersistsExactlyOnceOnRelease() = SwingUtilities.invokeAndWait {
        val persisted = mutableListOf<Triple<List<String>, Set<String>, Boolean>>()
        val haptics = RecordingHaptics()
        val scene = workspaceScene(
            editMode = true,
            haptics = haptics,
            onPersist = { order, hidden, orderChanged -> persisted += Triple(order, hidden, orderChanged) },
        )
        try {
            pump(scene, 5)
            val start = nodeWithText(scene, "成绩").boundsInRoot.center
            var timeMillis = 1_000L
            fun mouse(eventType: PointerEventType, position: Offset, pressed: Boolean) {
                scene.sendPointerEvent(
                    eventType = eventType,
                    position = position,
                    timeMillis = timeMillis,
                    type = PointerType.Mouse,
                    buttons = PointerButtons(isPrimaryPressed = pressed),
                )
                timeMillis += 16
            }
            mouse(PointerEventType.Press, start, pressed = true)
            pump(scene, 2)
            // 向右拖过第一列与第二列的中线并越过防抖阈值（约 108px）。
            for (dx in listOf(30f, 70f, 110f, 140f)) {
                mouse(PointerEventType.Move, Offset(start.x + dx, start.y), pressed = true)
                pump(scene, 3)
            }
            assertEquals(emptyList(), persisted, "拖拽过程中只改内存草稿，不能每帧写存储")
            assertTrue(HapticFeedbackType.LongPress in haptics.events, "拖拽开始应触发触觉反馈")
            assertTrue(HapticFeedbackType.TextHandleMove in haptics.events, "每次换位应触发触觉反馈")
            val swaps = haptics.events.count { it == HapticFeedbackType.TextHandleMove }
            assertEquals(1, swaps, "越过阈值只换位一次")

            mouse(PointerEventType.Release, Offset(start.x + 140f, start.y), pressed = false)
            pump(scene, 4)
            assertEquals(1, persisted.size, "松手才落盘一次")
            val (order, hidden, orderChanged) = persisted.single()
            assertTrue(orderChanged)
            assertEquals(listOf("SCHEDULE", "GRADES"), order.take(2), "成绩被拖到课程表之后")
            assertEquals(emptySet(), hidden)
            // 来回抖动死区内不反复换位；落定动画结束后也不再写存储。
            pump(scene, 30)
            assertEquals(1, persisted.size)
        } finally {
            scene.close()
        }
    }

    @Test fun draggingInsideDeadZoneNeverSwapsOrPersists() = SwingUtilities.invokeAndWait {
        val persisted = mutableListOf<Triple<List<String>, Set<String>, Boolean>>()
        val haptics = RecordingHaptics()
        val scene = workspaceScene(
            editMode = true,
            haptics = haptics,
            onPersist = { order, hidden, orderChanged -> persisted += Triple(order, hidden, orderChanged) },
        )
        try {
            pump(scene, 5)
            val start = nodeWithText(scene, "成绩").boundsInRoot.center
            var timeMillis = 2_000L
            fun mouse(eventType: PointerEventType, position: Offset, pressed: Boolean) {
                scene.sendPointerEvent(
                    eventType, position, timeMillis = timeMillis, type = PointerType.Mouse,
                    buttons = PointerButtons(isPrimaryPressed = pressed),
                )
                timeMillis += 16
            }
            mouse(PointerEventType.Press, start, pressed = true)
            // 在相邻两格中线附近来回抖动（60px < 阈值 108px）。
            for (dx in listOf(40f, 56f, 60f, 54f, 58f, 55f)) {
                mouse(PointerEventType.Move, Offset(start.x + dx, start.y), pressed = true)
                pump(scene, 2)
            }
            assertTrue(haptics.events.none { it == HapticFeedbackType.TextHandleMove }, "防抖死区内不得换位")
            assertEquals(emptyList(), persisted)
            mouse(PointerEventType.Release, Offset(start.x + 55f, start.y), pressed = false)
            pump(scene, 12)
            assertEquals(emptyList(), persisted, "没有产生顺序变化时松手不写存储")
        } finally {
            scene.close()
        }
    }

    @Test fun touchDragFromHandleWorksAndPersistsOnRelease() = SwingUtilities.invokeAndWait {
        val persisted = mutableListOf<Triple<List<String>, Set<String>, Boolean>>()
        val haptics = RecordingHaptics()
        val scene = workspaceScene(
            editMode = true,
            haptics = haptics,
            onPersist = { order, hidden, orderChanged -> persisted += Triple(order, hidden, orderChanged) },
        )
        try {
            pump(scene, 5)
            val handle = findByDescription(scene, "拖动排序：成绩").first().boundsInRoot.center
            val pointer = PointerId(7)
            val start = Offset(handle.x, handle.y)
            scene.sendPointerEvent(
                PointerEventType.Press,
                listOf(ComposeScenePointer(pointer, start, true, PointerType.Touch)),
            )
            pump(scene, 2)
            // 从把手向右拖到相邻卡片（越过两格中线的防抖阈值）。
            for (dx in listOf(30f, 70f, 110f, 140f)) {
                scene.sendPointerEvent(
                    PointerEventType.Move,
                    listOf(ComposeScenePointer(pointer, Offset(start.x + dx, start.y), true, PointerType.Touch)),
                )
                pump(scene, 3)
            }
            assertEquals(emptyList(), persisted, "触控拖拽过程不落盘")
            assertTrue(HapticFeedbackType.LongPress in haptics.events, "触控把手应启动拖拽：haptics=${haptics.events} handle=$handle")
            scene.sendPointerEvent(
                PointerEventType.Release,
                listOf(ComposeScenePointer(pointer, Offset(start.x + 140f, start.y), false, PointerType.Touch)),
            )
            pump(scene, 5)
            assertEquals(1, persisted.size, "触控把手拖拽松手落盘一次")
            assertTrue(persisted.single().third)
            assertEquals(listOf("SCHEDULE", "GRADES"), persisted.single().first.take(2))
        } finally {
            scene.close()
        }
    }

    @Test fun autoScrollNearBottomAccountsForFloatingBottomBarClearance() = SwingUtilities.invokeAndWait {
        val persisted = mutableListOf<Triple<List<String>, Set<String>, Boolean>>()
        val scene = workspaceScene(
            editMode = true,
            height = 460,
            bottomClearance = 160.dp,
            onPersist = { order, hidden, orderChanged -> persisted += Triple(order, hidden, orderChanged) },
        )
        try {
            pump(scene, 5)
            val anchorBefore = nodeWithText(scene, "课程表").boundsInRoot.top
            val trackedBefore = listOf("课程表", "作业", "考试", "课件", "教室", "空教室", "邮箱", "图书馆")
                .mapNotNull { label -> findAllText(scene, label).firstOrNull()?.let { label to it.boundsInRoot.top } }
                .toMap()
            val start = nodeWithText(scene, "成绩").boundsInRoot.center
            val dropY = 260f // 460 - 160(底栏净空) - 72(热区) = 228：落在此处只有计入底栏净空才会自动滚动
            var timeMillis = 3_000L
            fun mouse(eventType: PointerEventType, position: Offset, pressed: Boolean) {
                scene.sendPointerEvent(
                    eventType, position, timeMillis = timeMillis, type = PointerType.Mouse,
                    buttons = PointerButtons(isPrimaryPressed = pressed),
                )
                timeMillis += 16
            }
            mouse(PointerEventType.Press, start, pressed = true)
            mouse(PointerEventType.Move, Offset(start.x, dropY), pressed = true)
            pump(scene, 14)
            // macOS 字体行高与滚动步长可能把首行「课程表」完整滚出视口并被 LazyVerticalGrid 回收；
            // 同时校验「课程表」要么显著上移要么已滚出视口，且至少一个仍在视口内的参照卡片显著上移。
            val anchorAfterNode = findAllText(scene, "课程表").firstOrNull()
            val anchorMovedOrScrolledOut = anchorAfterNode == null || anchorAfterNode.boundsInRoot.top < anchorBefore - 5f
            val movedRefs = trackedBefore.mapNotNull { (label, beforeTop) ->
                findAllText(scene, label).firstOrNull()?.let { node ->
                    Triple(label, beforeTop, node.boundsInRoot.top)
                }
            }
            assertTrue(
                anchorMovedOrScrolledOut && movedRefs.any { (_, before, after) -> after < before - 5f },
                "靠近底边热区应平滑向上滚动内容：anchor=$anchorBefore->${anchorAfterNode?.boundsInRoot?.top}, refs=$movedRefs",
            )
            assertEquals(emptyList(), persisted, "自动滚动期间仍不写存储")
            mouse(PointerEventType.Release, Offset(start.x, dropY), pressed = false)
            pump(scene, 4)
            assertTrue(persisted.size <= 1)
        } finally {
            scene.close()
        }
    }

    @Test fun editModeTouchDragOnCardBodyScrollsListInsteadOfStartingDrag() = SwingUtilities.invokeAndWait {
        val persisted = mutableListOf<Triple<List<String>, Set<String>, Boolean>>()
        val haptics = RecordingHaptics()
        val scene = workspaceScene(
            editMode = true,
            height = 320,
            haptics = haptics,
            onPersist = { order, hidden, orderChanged -> persisted += Triple(order, hidden, orderChanged) },
        )
        try {
            pump(scene, 5)
            val anchorBefore = nodeWithText(scene, "课程表").boundsInRoot.top
            val start = nodeWithText(scene, "成绩").boundsInRoot.center
            val pointer = PointerId(11)
            scene.sendPointerEvent(
                PointerEventType.Press,
                listOf(ComposeScenePointer(pointer, start, true, PointerType.Touch)),
            )
            pump(scene, 1)
            // 非把手区域直接上下拖动：让位给列表滚动，不抢滚动也不启动拖拽排序。
            for (dy in listOf(-16f, -34f, -54f)) {
                scene.sendPointerEvent(
                    PointerEventType.Move,
                    listOf(ComposeScenePointer(pointer, Offset(start.x, start.y + dy), true, PointerType.Touch)),
                )
                pump(scene, 2)
            }
            val anchorAfter = nodeWithText(scene, "课程表").boundsInRoot.top
            assertTrue(anchorAfter < anchorBefore - 1f, "编辑态普通触摸拖动应滚动列表：$anchorBefore -> $anchorAfter")
            assertTrue(haptics.events.isEmpty(), "滚动列表时不应触发拖拽触觉反馈：${haptics.events}")
            assertEquals(emptyList(), persisted)
            scene.sendPointerEvent(
                PointerEventType.Release,
                listOf(ComposeScenePointer(pointer, Offset(start.x, start.y - 54f), false, PointerType.Touch)),
            )
            pump(scene, 8)
            assertEquals(emptyList(), persisted, "普通滚动不写顺序")
        } finally {
            scene.close()
        }
    }

    @Test fun topBarEditToggleAndOverflowMenuItemsAreClickable() = SwingUtilities.invokeAndWait {
        var label by androidx.compose.runtime.mutableStateOf("编辑")
        var editClicks = 0
        var hiddenClicks = 0
        var resetClicks = 0
        val scene = ImageComposeScene(420, 120, Density(1f), Dispatchers.Unconfined) {
            PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false) {
                Surface(Modifier.fillMaxSize()) {
                    CompactAppTopBar(
                        title = "应用",
                        isRefreshing = false,
                        primaryActionLabel = label,
                        onPrimaryActionClick = {
                            editClicks++
                            label = if (label == "编辑") "完成" else "编辑"
                        },
                        overflowMenuItems = listOf(
                            TopBarMenuItem(
                                title = "已隐藏",
                                subtitle = "查看并恢复已隐藏的应用",
                                glyph = TopBarMenuGlyph.HIDDEN,
                                onClick = { hiddenClicks++ },
                            ),
                            TopBarMenuItem(
                                title = "恢复默认",
                                subtitle = "还原默认显示顺序并显示全部应用",
                                glyph = TopBarMenuGlyph.RESTORE,
                                onClick = { resetClicks++ },
                            ),
                        ),
                    )
                }
            }
        }
        var time = 1_000_000_000L
        fun pump(times: Int = 4) = repeat(times) { scene.render(time).close(); time += 16_000_000L }
        try {
            pump(5)
            val edit = findByDescription(scene, "编辑").first()
            // 圆形玻璃按钮的视觉宽度只有 40dp（触区 48dp），而不是会被文字撑开的长胶囊。
            assertTrue(edit.boundsInRoot.width <= 48f, "编辑应是圆形图标按钮：${edit.boundsInRoot}")
            val center = edit.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, center, timeMillis = time / 1_000_000L)
            time += 16_000_000L
            scene.sendPointerEvent(PointerEventType.Release, center, timeMillis = time / 1_000_000L)
            pump(4)
            assertEquals(1, editClicks, "点编辑进入编辑态")
            assertTrue(findByDescription(scene, "编辑").isEmpty())
            assertNotNull(findByDescription(scene, "完成").firstOrNull(), "编辑后图标变为完成/勾")

            val more = findByDescription(scene, "更多操作").first()
            val moreCenter = more.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, moreCenter, timeMillis = time / 1_000_000L)
            time += 16_000_000L
            scene.sendPointerEvent(PointerEventType.Release, moreCenter, timeMillis = time / 1_000_000L)
            pump(8)
            val hiddenItem = nodeWithText(scene, "已隐藏")
            nodeWithText(scene, "恢复默认")
            val hiddenCenter = hiddenItem.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, hiddenCenter, timeMillis = time / 1_000_000L)
            time += 16_000_000L
            scene.sendPointerEvent(PointerEventType.Release, hiddenCenter, timeMillis = time / 1_000_000L)
            pump(8)
            assertEquals(1, hiddenClicks, "更多菜单里的「已隐藏」入口可点")
            // 恢复默认应在确认弹层后触发；这里仅确认菜单项存在且未误触。
            assertEquals(0, resetClicks)
        } finally {
            scene.close()
        }
    }

    private var frameTimeNanos = 1_000_000_000L

    private fun pump(scene: ImageComposeScene, frames: Int) {
        repeat(frames) {
            scene.render(frameTimeNanos).close()
            frameTimeNanos += 16_000_000L
        }
    }

    private fun workspaceScene(
        editMode: Boolean,
        width: Int = 400,
        height: Int = 800,
        bottomClearance: androidx.compose.ui.unit.Dp = 0.dp,
        haptics: RecordingHaptics = RecordingHaptics(),
        onOpenSection: (AppSection) -> Unit = {},
        onPersist: (List<String>, Set<String>, Boolean) -> Unit = { _, _, _ -> },
    ): ImageComposeScene = ImageComposeScene(width, height, Density(1f), Dispatchers.Unconfined) {
        PlatformAppTheme(useDarkTheme = false, dynamicColorEnabled = false) {
            Surface(Modifier.fillMaxSize()) {
                CompositionLocalProvider(
                    LocalBottomBarClearance provides bottomClearance,
                    androidx.compose.ui.platform.LocalHapticFeedback provides haptics,
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        MoreWorkspace(
                            preferences = AppPreferences(physicsLabEnabled = false),
                            onOpenSection = onOpenSection,
                            modifier = Modifier.fillMaxSize(),
                            showPhysicsLabTile = false,
                            editMode = editMode,
                            onPersistApplications = onPersist,
                        )
                    }
                }
            }
        }
    }

    private fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> =
        scene.semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }

    private fun findByDescription(scene: ImageComposeScene, description: String): List<SemanticsNode> =
        nodes(scene).filter { node ->
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it == description }
        }

    private fun nodeWithText(scene: ImageComposeScene, text: String): SemanticsNode =
        findAllText(scene, text).firstOrNull() ?: error("未找到文本节点：$text")

    private fun findAllText(scene: ImageComposeScene, text: String): List<SemanticsNode> =
        nodes(scene).filter { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        }
}
