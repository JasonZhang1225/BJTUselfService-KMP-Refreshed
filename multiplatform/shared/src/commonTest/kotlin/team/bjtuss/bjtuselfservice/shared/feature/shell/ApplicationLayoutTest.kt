package team.bjtuss.bjtuselfservice.shared.feature.shell

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApplicationLayoutTest {
    @Test fun defaultOrderKeepsAllAvailableItemsAndHidesNothing() {
        val available = listOf("GRADES", "SCHEDULE", "EXAMS", "PHYSICS_LAB", ApplicationTileIds.PHYSICS_DEMO)
        val layout = resolveApplicationLayout(available, savedOrder = null, savedHidden = null)
        assertEquals(available, layout.order)
        assertEquals(available, layout.visibleOrder)
        assertEquals(emptySet(), layout.hidden)
    }

    @Test fun customOrderIsRestoredAndHiddenItemsAreFilteredOut() {
        val available = listOf("GRADES", "SCHEDULE", "EXAMS", "MAILBOX")
        val layout = resolveApplicationLayout(
            availableIds = available,
            savedOrder = listOf("MAILBOX", "EXAMS", "GRADES", "SCHEDULE"),
            savedHidden = setOf("EXAMS"),
        )
        assertEquals(listOf("MAILBOX", "EXAMS", "GRADES", "SCHEDULE"), layout.order)
        assertEquals(listOf("MAILBOX", "GRADES", "SCHEDULE"), layout.visibleOrder)
        assertEquals(listOf("EXAMS"), layout.hiddenOrder)
    }

    @Test fun newVersionItemsMissingFromSavedOrderAreAppendedToTheEnd() {
        // 旧版本只认识 GRADES/SCHEDULE，升级后新增 EXAMS 与「自习室座位」。
        val layout = resolveApplicationLayout(
            availableIds = listOf("GRADES", "SCHEDULE", "EXAMS", "LIBRARY_SEATS"),
            savedOrder = listOf("SCHEDULE", "GRADES"),
            savedHidden = emptySet(),
        )
        assertEquals(listOf("SCHEDULE", "GRADES", "EXAMS", "LIBRARY_SEATS"), layout.order)
        assertEquals(layout.order, layout.visibleOrder, "新版本新增的应用必须出现在末尾，不能消失")
    }

    @Test fun duplicateAndUnknownIdsAreIgnored() {
        val layout = resolveApplicationLayout(
            availableIds = listOf("GRADES", "SCHEDULE", "EXAMS"),
            savedOrder = listOf("EXAMS", "SCHEDULE", "EXAMS", "REMOVED_FEATURE"),
            savedHidden = setOf("GRADES", "UNKNOWN_TILE"),
        )
        assertEquals(listOf("EXAMS", "SCHEDULE", "GRADES"), layout.order)
        assertEquals(listOf("EXAMS", "SCHEDULE"), layout.visibleOrder)
        assertEquals(setOf("GRADES"), layout.hidden, "不存在的隐藏 ID 应被忽略")
    }

    @Test fun allInvalidSavedOrderFallsBackToDefaultOrderInsteadOfEmptyGrid() {
        val available = listOf("GRADES", "SCHEDULE", "EXAMS")
        val layout = resolveApplicationLayout(
            availableIds = available,
            savedOrder = listOf("OLD_A", "OLD_B"),
            savedHidden = setOf("OLD_A"),
        )
        assertEquals(available, layout.order)
        assertEquals(available, layout.visibleOrder)
        assertEquals(emptySet(), layout.hidden)
    }

    @Test fun defaultPairingOnlyAppliesToDefaultOrderAndNotCustomOrder() {
        val available = listOf("A", "B", "PHYSICS_LAB", "PHYSICS_DEMO", "CALENDAR")
        // 3 列时 PHYSICS_LAB 落在末列，把 CALENDAR 提前一格让两项同处下一行。
        assertEquals(
            listOf("A", "B", "CALENDAR", "PHYSICS_LAB", "PHYSICS_DEMO"),
            keepPhysicsTilesPaired(available, columns = 3),
        )
        // 自定义顺序不做列对齐微调，严格保留用户顺序。
        val custom = resolveApplicationLayout(
            availableIds = available,
            savedOrder = listOf("A", "B", "PHYSICS_LAB", "PHYSICS_DEMO", "CALENDAR"),
            savedHidden = null,
            columns = 3,
        )
        assertEquals(listOf("A", "B", "PHYSICS_LAB", "PHYSICS_DEMO", "CALENDAR"), custom.order)
    }

    @Test fun hidingKeepsSlotInOrderAndRestoringBringsItemBack() {
        val draft = ApplicationDraft(listOf("A", "B", "C", "D", "E"), hidden = emptySet())
        val hidden = draft.hide("B").hide("D")
        assertEquals(listOf("A", "C", "E"), hidden.visibleOrder)
        assertEquals(listOf("A", "B", "C", "D", "E"), hidden.order)
        val restored = hidden.restore("B")
        assertEquals(listOf("A", "B", "C", "E"), restored.visibleOrder)
        // 重复隐藏/恢复是幂等的。
        assertEquals(hidden, hidden.hide("B"))
        assertEquals(hidden, hidden.restore("B").hide("B"))
        // 全部隐藏后可恢复。
        val allHidden = draft.hide("A").hide("B").hide("C").hide("D").hide("E")
        assertTrue(allHidden.visibleOrder.isEmpty())
        assertEquals(listOf("A", "B", "C", "D", "E"), allHidden.restore("D").restore("A").order)
    }

    @Test fun draggingRebuildsVisibleOrderWhileHiddenItemsKeepTheirSlots() {
        val draft = ApplicationDraft(listOf("A", "B", "C", "D", "E"), hidden = setOf("A", "D"))
        assertEquals(listOf("B", "C", "E"), draft.visibleOrder)
        // 把 E 拖到最前：隐藏项 A/D 仍占原位，可见槽位依次填入新顺序 [E, B, C]。
        val moved = draft.moveVisible("E", 0)
        assertEquals(listOf("A", "E", "B", "D", "C"), moved.order)
        assertEquals(listOf("E", "B", "C"), moved.visibleOrder)
        assertEquals(listOf("A", "D"), moved.hiddenOrder)
        // 目标索引越界会收束到末尾。
        val clamped = ApplicationDraft(listOf("A", "B", "C", "D", "E"), setOf("A", "D")).moveVisible("B", 99)
        assertEquals(listOf("A", "C", "E", "D", "B"), clamped.order)
        assertEquals(listOf("C", "E", "B"), clamped.visibleOrder)
        // 拖动不存在或隐藏的项不改变草稿。
        assertEquals(draft, draft.moveVisible("A", 0))
        assertEquals(draft, draft.moveVisible("ZZZ", 1))
    }

    @Test fun swapRequiresCrossingThresholdWithHysteresisDeadZone() {
        val centers = mapOf(
            "A" to ApplicationDragPoint(0f, 0f),
            "B" to ApplicationDragPoint(100f, 0f),
            "C" to ApplicationDragPoint(200f, 0f),
        )
        val visible = listOf("A", "B", "C")
        // 中线附近（50px）以及尚未越过防抖阈值（60px）时不换位，避免相邻两格来回抖动。
        assertNull(applicationSwapTargetId("A", visible, ApplicationDragPoint(50f, 0f), centers, 22f))
        assertNull(applicationSwapTargetId("A", visible, ApplicationDragPoint(60f, 0f), centers, 22f))
        // 中心越过目标格阈值（>61px）才换到 B。
        assertEquals("B", applicationSwapTargetId("A", visible, ApplicationDragPoint(62f, 0f), centers, 22f))
        // 换位后 A 的槽位变成 B 的格子：退回死区时不会立刻换回，直到退过反向阈值。
        val afterSwap = mapOf(
            "A" to ApplicationDragPoint(100f, 0f),
            "B" to ApplicationDragPoint(0f, 0f),
            "C" to ApplicationDragPoint(200f, 0f),
        )
        assertNull(applicationSwapTargetId("A", visible, ApplicationDragPoint(56f, 0f), afterSwap, 22f))
        assertEquals("B", applicationSwapTargetId("A", visible, ApplicationDragPoint(38f, 0f), afterSwap, 22f))
    }

    @Test fun swapTargetsGridRowsAndColumnsByNearestSlotCenter() {
        val centers = mapOf(
            "A" to ApplicationDragPoint(0f, 0f),
            "B" to ApplicationDragPoint(100f, 0f),
            "C" to ApplicationDragPoint(0f, 120f),
            "D" to ApplicationDragPoint(100f, 120f),
        )
        val visible = listOf("A", "B", "C", "D")
        assertNull(applicationSwapTargetId("A", visible, ApplicationDragPoint(40f, 20f), centers, 24f))
        assertEquals("B", applicationSwapTargetId("A", visible, ApplicationDragPoint(78f, 16f), centers, 24f))
        assertEquals("D", applicationSwapTargetId("A", visible, ApplicationDragPoint(70f, 108f), centers, 24f))
        assertEquals("C", applicationSwapTargetId("A", visible, ApplicationDragPoint(26f, 92f), centers, 24f))
    }

    @Test fun autoScrollAccountsForTopAndFloatingBottomBarClearance() {
        fun velocity(y: Float, top: Float = 80f, bottom: Float = 96f) = applicationAutoScrollVelocity(
            pointerY = y,
            viewportHeight = 600f,
            topInset = top,
            bottomInset = bottom,
            edgeZone = 72f,
            maxVelocity = 780f,
        )
        // 中部既不靠近顶栏也不靠近底栏：不滚动。
        assertEquals(0f, velocity(300f))
        // 底部可见范围到 600 - 96 = 504；悬浮底栏净空参与后，指针移到 500 已进入底部热区。
        assertTrue(velocity(500f) > 0f)
        assertEquals(780f, velocity(560f), 0.01f, "越过底边后封顶到最大速度")
        assertTrue(velocity(450f) in 0f..780f)
        // 把底部净空设成 0 时，同一个 y=500 在底部热区外（600-72=528）。
        assertEquals(0f, velocity(500f, bottom = 0f))
        // 顶部热区从顶栏净空下方开始，越靠近顶边速度越大（负值）。
        assertTrue(velocity(100f) < 0f)
        assertEquals(-780f, velocity(20f), 0.01f)
        assertEquals(0f, applicationAutoScrollVelocity(300f, 600f, 80f, 96f, edgeZone = 0f, maxVelocity = 780f))
        assertEquals(0f, applicationAutoScrollVelocity(300f, 600f, 80f, 96f, edgeZone = 72f, maxVelocity = 0f))
    }

    @Test fun applicationTilesIdsAreStableForSectionsAndSpecialEntries() {
        val prefs = team.bjtuss.bjtuselfservice.shared.cache.AppPreferences(physicsLabEnabled = true)
        val specs = applicationTiles(
            preferences = prefs,
            showPhysicsLabTile = true,
            includePhysicsDemo = true,
            includeAgentPlugins = true,
            agentPluginTitle = "插件",
        )
        val ids = specs.map { it.id }
        assertTrue("PHYSICS_LAB" in ids)
        assertTrue(ApplicationTileIds.PHYSICS_DEMO in ids)
        assertTrue(ApplicationTileIds.AGENT_PLUGINS in ids)
        assertEquals(ids.size, ids.distinct().size, "每个入口必须有唯一稳定 ID")
        assertNotNull(specs.firstOrNull { it.id == ApplicationTileIds.PHYSICS_DEMO && it.title == "演示实验" })
        assertNotNull(specs.firstOrNull { it.id == ApplicationTileIds.AGENT_PLUGINS && it.title == "插件" })
        assertEquals("物理实验", specs.first { it.id == "PHYSICS_LAB" }.title)
    }
}
