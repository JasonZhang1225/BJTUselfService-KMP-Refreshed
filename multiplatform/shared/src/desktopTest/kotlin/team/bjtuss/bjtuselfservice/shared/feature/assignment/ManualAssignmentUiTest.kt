package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import javax.swing.SwingUtilities
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.home.CacheStoreHomeChangeFeedRepository

class ManualAssignmentUiTest {
    @Test fun manualDeadlineTimeDialogDefaultsToDialOnAndroidAndInputOnDesktop() {
        assertEquals(TimePickerDisplayMode.Picker, defaultTimeDisplayMode(PlatformFamily.Android, dialAvailable = true))
        assertEquals(TimePickerDisplayMode.Input, defaultTimeDisplayMode(PlatformFamily.MacOS, dialAvailable = true))
        assertEquals(TimePickerDisplayMode.Input, defaultTimeDisplayMode(PlatformFamily.Android, dialAvailable = false))
    }

    @Test fun desktopEditorSwitchesCourseAndSavesNewAndExistingDrafts() = SwingUtilities.invokeAndWait {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val cache = CacheStore(driver)
        val account = "fixture"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val course = listOf(manualCourse("CS101", "数据结构"))
        val model = ManualAssignmentModel(cache, account, CacheStoreHomeChangeFeedRepository(account, cache), scope)
        val scene = ImageComposeScene(540, 1050, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                val actions = requireNotNull(rememberManualAssignmentActions(model, course))
                Column {
                    Button(onClick = actions.add) { Text("新增测试作业") }
                    Button(onClick = { actions.edit(cache.manualAssignments(account).single()) }) { Text("编辑测试作业") }
                }
            }
        }
        try {
            for ((trigger, courseName) in listOf("新增测试作业" to "数据结构", "编辑测试作业" to "其他")) {
                val title = "$trigger 的标题"
                val body = "$trigger 第一行\n第二行"
                scene.await { scene.clickLabel(trigger) }
                scene.await { scene.fields().size >= 2 }
                val (titleField, bodyField) = scene.fields().takeLast(2)
                assertTrue(titleField.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(title)))
                assertTrue(bodyField.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(body)))
                scene.await {
                    val picker = scene.nodes().firstOrNull {
                        it.config.getOrNull(SemanticsProperties.ContentDescription)?.any { text -> text.startsWith("当前课程 ") } == true
                    }
                    picker?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
                }
                scene.await { scene.clickLabel(courseName) }
                scene.await {
                    scene.fields().takeLast(2).map { it.config.getOrNull(SemanticsProperties.EditableText)?.text } ==
                        listOf(title, body)
                }
                scene.await { scene.clickLabel("保存") }
                scene.await { cache.manualAssignments(account).singleOrNull()?.title == title }
                val saved = cache.manualAssignments(account).single()
                assertEquals(body, saved.project)
                assertEquals(courseName.takeUnless { it == "其他" }.orEmpty(), saved.courseName)
                scene.await { scene.fields().isEmpty() }
            }
        } finally {
            scene.close()
            scope.cancel()
            cache.close()
        }
    }

    @Test fun desktopDeadlinePickerAppliesEndOfDayWithoutOpeningDialogs() = SwingUtilities.invokeAndWait {
        val initial = ManualAssignmentForm(date = "2026-12-31", time = "21:18")
        var form by mutableStateOf(initial)
        val scene = ImageComposeScene(390, 840, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                Column {
                    ManualAssignmentDeadlinePicker(form, requireNotNull(initial.dueEpoch), enabled = true) { date, time ->
                        form = form.copy(date = date, time = time)
                    }
                }
            }
        }
        try {
            scene.await { "日期 2026-12-31" in scene.labels() }
            scene.await { "时间 21:18" in scene.labels() }
            // 表内不再内联展开日历/表盘，日期与时间胶囊只负责打开独立弹窗。
            assertTrue("使用此日期" !in scene.labels())
            assertTrue("使用钟面时间" !in scene.labels())
            scene.await { scene.clickLabel("设为 24:00") }
            scene.await { "时间 24:00" in scene.labels() }
            assertEquals("2026-12-31", form.date)
            assertEquals("24:00", form.time)
        } finally {
            scene.close()
        }
    }

    @Test fun desktopDeadlinePickerDateDialogAppliesSelectionAndCancelKeepsForm() = SwingUtilities.invokeAndWait {
        val previousLocale = Locale.getDefault()
        Locale.setDefault(Locale.SIMPLIFIED_CHINESE)
        val initial = ManualAssignmentForm(date = "2026-12-31", time = "21:18")
        var form by mutableStateOf(initial)
        val scene = ImageComposeScene(390, 480, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                Column {
                    ManualAssignmentDeadlinePicker(form, requireNotNull(initial.dueEpoch), enabled = true) { date, time ->
                        form = form.copy(date = date, time = time)
                    }
                }
            }
        }
        try {
            scene.await { scene.clickLabel("日期 2026-12-31") }
            scene.await { "确定" in scene.labels() }
            // 底部按钮固定在弹窗里，矮窗口也不能被挤出去。
            assertTrue(scene.labelBounds("确定").bottom <= 480f, "确定按钮超出窗口：${scene.labelBounds("确定")}")
            assertTrue(scene.clickDateCell(25))
            scene.await { scene.clickLabel("确定") }
            scene.await { form.date == "2026-12-25" }
            scene.await { "确定" !in scene.labels() }

            scene.await { scene.clickLabel("日期 2026-12-25") }
            scene.await { scene.clickLabel("取消") }
            scene.await { "确定" !in scene.labels() }
            assertEquals("2026-12-25", form.date)
        } finally {
            scene.close()
            Locale.setDefault(previousLocale)
        }
    }

    @Test fun desktopDeadlinePickerTimeDialogIsModalAndKeepsConfirmVisible() = SwingUtilities.invokeAndWait {
        val initial = ManualAssignmentForm(date = "2026-12-31", time = "21:18")
        var form by mutableStateOf(initial)
        val scene = ImageComposeScene(390, 520, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                Column {
                    ManualAssignmentDeadlinePicker(form, requireNotNull(initial.dueEpoch), enabled = true) { date, time ->
                        form = form.copy(date = date, time = time)
                    }
                }
            }
        }
        try {
            scene.await { scene.clickLabel("时间 21:18") }
            scene.await { "确定" in scene.labels() }
            assertTrue("取消" in scene.labels())
            // 「设为 24:00」只留在弹窗外的表单里，弹窗底部不再重复。
            assertEquals(1, scene.labels().count { it == "设为 24:00" })
            assertTrue(scene.labelBounds("取消").top > scene.labelBounds("设为 24:00").top)
            // 桌面默认数字输入，并可在弹窗内切到圆形表盘；切换按钮与标题同一行。
            assertTrue("表盘" in scene.labels())
            val titleBounds = scene.labelBounds("截止时间")
            val toggleBounds = scene.labelBounds("表盘")
            assertTrue(
                titleBounds.bottom > toggleBounds.top && toggleBounds.bottom > titleBounds.top,
                "切换按钮未与标题同排：title=$titleBounds toggle=$toggleBounds",
            )
            // 两个底部按钮都是单行，且高度一致（文字折行会让其中一个变高）。
            assertEquals(scene.labelBounds("取消").height, scene.labelBounds("确定").height, 1f)
            assertTrue(scene.labelBounds("确定").bottom <= 520f)

            scene.await { scene.clickLabel("表盘") }
            scene.await { "数字输入" in scene.labels() }
            assertTrue(scene.labelBounds("确定").bottom <= 520f, "表盘模式确认按钮超出窗口：${scene.labelBounds("确定")}")
            scene.await { scene.clickLabel("数字输入") }
            scene.await { "表盘" in scene.labels() }
            scene.await { scene.clickLabel("取消") }
            scene.await { "确定" !in scene.labels() }
            assertEquals(initial, form)

            scene.await { scene.clickLabel("时间 21:18") }
            assertEquals(1, scene.labels().count { it == "设为 24:00" })
            scene.await { scene.clickLabel("取消") }
            scene.await { "确定" !in scene.labels() }
            scene.await { scene.clickLabel("设为 24:00") }
            scene.await { form.time == "24:00" }
            scene.await { "确定" !in scene.labels() }
            scene.await { "时间 24:00" in scene.labels() }
        } finally {
            scene.close()
        }
    }

    @Test fun desktopDeadlinePickerShortWindowKeepsTimeActionsVisibleWhenSwitchingToDial() = SwingUtilities.invokeAndWait {
        val initial = ManualAssignmentForm(date = "2026-12-31", time = "21:18")
        var form by mutableStateOf(initial)
        val scene = ImageComposeScene(390, 480, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                Column {
                    ManualAssignmentDeadlinePicker(form, requireNotNull(initial.dueEpoch), enabled = true) { date, time ->
                        form = form.copy(date = date, time = time)
                    }
                }
            }
        }
        try {
            scene.await { scene.clickLabel("时间 21:18") }
            scene.await { "确定" in scene.labels() }
            // 矮窗口默认数字输入；表盘仍可切换，但会在弹窗内滚动，底部按钮固定可见。
            assertTrue("表盘" in scene.labels())
            assertTrue(scene.labelBounds("确定").bottom <= 480f, "确定按钮超出窗口：${scene.labelBounds("确定")}")
            scene.await { scene.clickLabel("表盘") }
            scene.await { "数字输入" in scene.labels() }
            assertTrue(scene.labelBounds("确定").bottom <= 480f, "表盘模式确认按钮超出窗口：${scene.labelBounds("确定")}")
            assertTrue(scene.labelBounds("取消").top >= 0f)
            assertTrue(scene.clickLabel("确定"))
            scene.await { "确定" !in scene.labels() }
            assertEquals(initial, form)
        } finally {
            scene.close()
        }
    }

    @Test fun manualCardOpensDetailWithoutExposingTheBodyInTheList() = SwingUtilities.invokeAndWait {
        val assignment = manualItem(project = "一段正文\n另一行内容").copy(completed = true)
        var opened by mutableStateOf(false)
        val scene = ImageComposeScene(400, 800, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                if (opened) ManualAssignmentDetailWorkspace(assignment, model = null, actions = null)
                else ManualAssignmentCard(assignment, onOpen = { opened = true })
            }
        }
        try {
            scene.await { "已完成" in scene.labels() }
            assertFalse(assignment.project in scene.labels())
            assertTrue("手动添加" in scene.labels())
            assertTrue(scene.clickLabel(assignment.title))
            scene.await { assignment.project in scene.labels() }
            // 来源与状态严格解耦：两个独立胶囊。
            assertTrue("手动添加" in scene.labels())
            assertTrue("已完成" in scene.labels())
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun ImageComposeScene.fields() = nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }
    private fun ImageComposeScene.labels() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }

    private fun ImageComposeScene.labelBounds(label: String) = nodes()
        .first { node -> node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == label } == true }
        .boundsInRoot

    private fun ImageComposeScene.clickLabel(label: String): Boolean {
        val node = nodes().firstOrNull { it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true }
        return generateSequence(node) { it.parent }
            .firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }?.invoke() == true
    }

    private fun ImageComposeScene.clickDateCell(day: Int): Boolean {
        val node = nodes().firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { text ->
                text.text.contains("12月${day}日") || text.text.contains("December $day") || text.text.contains("$day December")
            } == true
        }
        return generateSequence(node) { it.parent }
            .firstNotNullOfOrNull { it.config.getOrNull(SemanticsActions.OnClick)?.action }?.invoke() == true
    }

    private fun ImageComposeScene.await(condition: () -> Boolean) {
        val timeout = System.nanoTime() + 3_000_000_000L
        do {
            render(System.nanoTime()).close()
            if (condition()) return
            Thread.sleep(16)
        } while (System.nanoTime() < timeout)
        error("等待 Compose 状态超时")
    }
}
