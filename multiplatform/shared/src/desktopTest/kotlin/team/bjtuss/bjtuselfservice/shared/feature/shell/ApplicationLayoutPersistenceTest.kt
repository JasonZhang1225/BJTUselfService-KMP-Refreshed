package team.bjtuss.bjtuselfservice.shared.feature.shell

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.PlaintextCacheValueProtector
import team.bjtuss.bjtuselfservice.shared.cache.decodeApplicationSetting
import team.bjtuss.bjtuselfservice.shared.cache.openDesktopCacheStore
import team.bjtuss.bjtuselfservice.shared.feature.settings.SettingsScreenModel
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

class ApplicationLayoutPersistenceTest {
    @Test fun applicationLayoutRoundTripsThroughLocalSettings() {
        val store = inMemoryStore()
        try {
            val initial = store.preferences()
            assertNull(initial.applicationOrder)
            assertEquals(emptySet(), initial.hiddenApplications)

            val order = listOf("MAILBOX", "GRADES", "SCHEDULE")
            val hidden = setOf("EXAMS", "LIBRARY_SEATS")
            store.savePreferences(AppPreferences(applicationOrder = order, hiddenApplications = hidden))
            val read = store.preferences()
            assertEquals(order, read.applicationOrder)
            assertEquals(hidden, read.hiddenApplications)

            // 只改隐藏集合时，已有自定义顺序原样保留。
            store.savePreferences(read.copy(hiddenApplications = setOf("EXAMS")))
            val restored = store.preferences()
            assertEquals(order, restored.applicationOrder)
            assertEquals(setOf("EXAMS"), restored.hiddenApplications)
        } finally {
            store.close()
        }
    }

    @Test fun applicationLayoutSurvivesDatabaseReopen() {
        val directory = Files.createTempDirectory("bjtu-application-layout-").toFile()
        try {
            val first = openDesktopCacheStore(directory, PlaintextCacheValueProtector).store
            try {
                first.savePreferences(
                    AppPreferences(
                        applicationOrder = listOf("SCHEDULE", "GRADES", "LIBRARY_SEATS"),
                        hiddenApplications = setOf("EXAMS"),
                    ),
                )
            } finally {
                first.close()
            }
            val reopened = openDesktopCacheStore(directory, PlaintextCacheValueProtector).store
            try {
                val preferences = reopened.preferences()
                assertEquals(listOf("SCHEDULE", "GRADES", "LIBRARY_SEATS"), preferences.applicationOrder)
                assertEquals(setOf("EXAMS"), preferences.hiddenApplications)
                // 重启后仍按保存顺序显示，并把当前版本新增的入口追加到末尾。
                val layout = resolveApplicationLayout(
                    availableIds = listOf("GRADES", "SCHEDULE", "EXAMS", "LIBRARY_SEATS", "NEW_FEATURE"),
                    savedOrder = preferences.applicationOrder,
                    savedHidden = preferences.hiddenApplications,
                )
                // 未出现在旧顺序里的 EXAMS（已隐藏）与版本新增项都追加到末尾；隐藏项不进可见列表。
                assertEquals(listOf("SCHEDULE", "GRADES", "LIBRARY_SEATS", "EXAMS", "NEW_FEATURE"), layout.order)
                assertEquals(listOf("SCHEDULE", "GRADES", "LIBRARY_SEATS", "NEW_FEATURE"), layout.visibleOrder)
                assertEquals(listOf("EXAMS"), layout.hiddenOrder)
            } finally {
                reopened.close()
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun corruptedStoredDataFallsBackToDefaultOrder() {
        val store = inMemoryStore()
        val available = listOf("GRADES", "SCHEDULE", "EXAMS", "MAILBOX")
        val corruptOrderValues = listOf(
            "",
            "*",
            "GRADES,,SCHEDULE",
            "GRADES,{bad",
            "BAD-ID",
            "gradess",
            "GRADES\nSCHEDULE",
            "A".repeat(4097),
            ",,",
        )
        try {
            for (raw in corruptOrderValues) {
                store.putSetting("application_order_items", raw)
                assertNull(store.preferences().applicationOrder, "损坏的顺序设置应视为未设置：${raw.take(24)}")
                val layout = resolveApplicationLayout(
                    availableIds = available,
                    savedOrder = store.preferences().applicationOrder,
                    savedHidden = null,
                )
                assertEquals(available, layout.order, "损坏数据回退默认顺序：${raw.take(24)}")
                assertEquals(available, layout.visibleOrder)
            }
            // 已隐藏集合损坏时清空隐藏集合，不能把任何入口误判成隐藏。
            for (raw in listOf("GRADES,,EXAMS", "BAD-ID", "@@@", "GRADES;EXAMS", "*")) {
                store.putSetting("hidden_application_items", raw)
                assertNull(decodeApplicationSetting(raw))
                assertEquals(emptySet(), store.preferences().hiddenApplications, "损坏的隐藏设置应回退为空：$raw")
                assertEquals(available, resolveApplicationLayout(available, null, store.preferences().hiddenApplications).visibleOrder)
            }
            // 结构合法但已不存在的旧 ID 由界面解析忽略，仍保留合法的隐藏项。
            store.putSetting("application_order_items", "GRADES,OLD_REMOVED,MAILBOX,GRADES")
            store.putSetting("hidden_application_items", "MAILBOX,OLD_REMOVED")
            val preferences = store.preferences()
            assertEquals(listOf("GRADES", "OLD_REMOVED", "MAILBOX"), preferences.applicationOrder)
            assertEquals(setOf("MAILBOX", "OLD_REMOVED"), preferences.hiddenApplications)
            val layout = resolveApplicationLayout(available, preferences.applicationOrder, preferences.hiddenApplications)
            assertEquals(listOf("GRADES", "MAILBOX", "SCHEDULE", "EXAMS"), layout.order)
            assertEquals(listOf("GRADES", "SCHEDULE", "EXAMS"), layout.visibleOrder)
            assertEquals(setOf("MAILBOX"), layout.hidden)
        } finally {
            store.close()
        }
    }

    @Test fun settingsModelPersistsApplicationLayoutOncePerAction() {
        var persisted = AppPreferences()
        val writes = mutableListOf<AppPreferences>()
        val model = SettingsScreenModel(
            initialPreferences = persisted,
            persistPreferences = {
                writes += it
                persisted = it
                true
            },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        model.setHiddenApplications(setOf("EXAMS"))
        assertEquals(1, writes.size)
        assertEquals(setOf("EXAMS"), persisted.hiddenApplications)
        assertNull(persisted.applicationOrder, "只隐藏入口时不应写死自定义顺序")

        model.setApplicationLayout(listOf("SCHEDULE", "GRADES"), setOf("EXAMS"))
        assertEquals(2, writes.size)
        assertEquals(listOf("SCHEDULE", "GRADES"), persisted.applicationOrder)
        assertEquals(setOf("EXAMS"), persisted.hiddenApplications)

        model.resetApplicationLayout()
        assertEquals(3, writes.size)
        assertNull(persisted.applicationOrder)
        assertEquals(emptySet(), persisted.hiddenApplications)
        assertFalse(model.state.value.saveFailed)
    }

    @Test fun failedApplicationSaveKeepsPreviousPreferences() {
        val initial = AppPreferences(applicationOrder = listOf("SCHEDULE", "GRADES"), hiddenApplications = setOf("EXAMS"))
        val model = SettingsScreenModel(
            initialPreferences = initial,
            persistPreferences = { false },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        assertFalse(model.setHiddenApplications(emptySet()))
        assertEquals(initial.applicationOrder, model.state.value.preferences.applicationOrder)
        assertEquals(initial.hiddenApplications, model.state.value.preferences.hiddenApplications)
        assertTrue(model.state.value.saveFailed)
        // 复位后下一次动作不能卡在失败态。
        val recovered = SettingsScreenModel(
            initialPreferences = initial,
            persistPreferences = { true },
            clearAccountCache = { true },
            wipeAllLocalData = { true },
            checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
        )
        assertTrue(recovered.resetApplicationLayout())
        assertNull(recovered.state.value.preferences.applicationOrder)
        assertEquals(emptySet(), recovered.state.value.preferences.hiddenApplications)
        assertFalse(recovered.state.value.saveFailed)
    }

    private fun inMemoryStore(): CacheStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver).value
        return CacheStore(driver)
    }
}
