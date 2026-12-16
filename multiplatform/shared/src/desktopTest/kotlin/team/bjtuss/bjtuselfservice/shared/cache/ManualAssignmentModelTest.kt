package team.bjtuss.bjtuselfservice.shared.cache

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.home.CacheStoreHomeChangeFeedRepository
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeKind
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentForm
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentModel
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentWrite
import team.bjtuss.bjtuselfservice.shared.feature.assignment.manualCourse
import team.bjtuss.bjtuselfservice.shared.feature.assignment.manualCourseOptions

class ManualAssignmentModelTest {
    private val account = "fixture-account"
    private var now = 1_800_000_000L
    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
    private val store = CacheStore(driver)
    private val feed = CacheStoreHomeChangeFeedRepository(account, store)
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val model = ManualAssignmentModel(store, account, feed, scope, now = { now })
    private val course = manualCourseOptions(listOf(manualCourse("CS101", "数据结构"))).single()
    private val form = ManualAssignmentForm(title = "阅读笔记", date = "2027-01-15", time = "09:00", project = "第三章")

    @Test fun saveEditAndDeletePublishStateAndHomeChanges() = runBlocking {
        // 订阅在构造时即读取缓存：打开页面时已有本地数据，不等网络。
        model.state.value.let { assertFalse(it.loading); assertTrue(it.items.isEmpty()); assertFalse(it.loadFailed) }

        assertEquals(ManualAssignmentWrite.Applied, model.save(form.selectCourse(course), null))
        val created = await { model.state.value.items.singleOrNull() }
        assertEquals("数据结构", created.courseName)
        assertEquals(course.id, created.courseId)
        assertEquals(now, created.createdAt)
        val added = feed.records.value.filter { it.domain == HomeChangeDomain.MANUAL_ASSIGNMENT }.single()
        assertEquals(DataChangeKind.ADDED, added.kind)
        assertEquals("阅读笔记", added.title)

        // 不改任何字段：不算一次新的变动。
        assertEquals(ManualAssignmentWrite.Applied, model.save(ManualAssignmentForm.from(created), created))
        assertEquals(1, feed.records.value.size)

        now += 60
        assertEquals(ManualAssignmentWrite.Applied,
            model.save(ManualAssignmentForm.from(created).selectCourse(null).copy(courseName = "自习"), created))
        val edited = await { model.state.value.items.singleOrNull()?.takeIf { it.revision != created.revision } }!!
        assertEquals(-1, edited.courseId)
        assertEquals("自习", edited.courseName)
        assertEquals(created.id, edited.id)
        assertEquals(2, feed.records.value.size)

        // 旧修订已被覆盖：拒绝写入，不产生假变动。
        assertEquals(ManualAssignmentWrite.Stale, model.save(ManualAssignmentForm.from(created).copy(title = "过期"), created))
        assertEquals(ManualAssignmentWrite.Stale, model.delete(created))
        assertEquals(2, feed.records.value.size)

        assertEquals(ManualAssignmentWrite.Applied, model.delete(edited))
        await { Unit.takeIf { model.state.value.items.isEmpty() } }
        assertTrue(store.manualAssignments(account).isEmpty())
        val tombstone = store.manualAssignmentStates(account).single().item
        assertTrue(tombstone.deleted)
        assertEquals(DataChangeKind.DELETED, feed.records.value.last().kind)
    }

    @Test fun completeEditAndReopenUseRevisionCasAndUpdateTheCache() = runBlocking {
        assertEquals(ManualAssignmentWrite.Applied, model.save(form, null))
        val original = store.manualAssignments(account).single()
        assertFalse(original.completed)
        assertEquals(ManualAssignmentWrite.Applied, model.setCompleted(original, true))
        val completed = store.manualAssignments(account).single()
        assertTrue(completed.completed)
        assertFalse(completed.deleted)
        assertEquals(original.id, completed.id)
        assertNotEquals(original.revision, completed.revision)
        assertEquals(listOf("完成状态"), feed.records.value.last().visibleFields().map { it.label })
        assertEquals(ManualAssignmentWrite.Stale, model.delete(original))
        assertEquals(ManualAssignmentWrite.Applied,
            model.save(ManualAssignmentForm.from(completed).copy(project = "新正文"), completed))
        val edited = store.manualAssignments(account).single()
        assertTrue(edited.completed)
        assertEquals(ManualAssignmentWrite.Applied, model.setCompleted(edited, false))
        val reopened = await { model.state.value.items.singleOrNull()?.takeIf { it.revision != edited.revision && !it.completed } }
        assertEquals("新正文", reopened.project)
        assertEquals(listOf(reopened), store.manualAssignments(account))
    }

    @Test fun invalidFormAndStorageFailureAreReportedWithoutChanges() = runBlocking {
        assertEquals(ManualAssignmentWrite.Invalid, model.save(form.copy(title = "  "), null))
        assertTrue(feed.records.value.isEmpty())
        store.close()
        assertEquals(ManualAssignmentWrite.Failed, model.save(form, null))
        assertTrue(feed.records.value.isEmpty())
    }

    @Test fun optionsForOtherCourseRoundTripWithEmptyName() = runBlocking {
        assertEquals(ManualAssignmentWrite.Applied, model.save(form, null))
        val item = await { model.state.value.items.singleOrNull() }!!
        assertEquals(-1, item.courseId)
        assertEquals("", item.courseName)
        assertEquals(listOf(item), store.manualAssignments(account))
        // 协议层的序列化字段名与规则不变，-1 与空串按原样编解码。
        assertEquals(item, team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson.decodeFromString(
            team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment.serializer(),
            team.bjtuss.bjtuselfservice.shared.agent.remote.remoteJson.encodeToString(
                team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment.serializer(), item)))
    }

    /** 轮询直到条件给出非空值；返回该值。 */
    private suspend fun <T : Any> await(condition: () -> T?): T = withTimeout(5_000) {
        var value = condition()
        while (value == null) { delay(20); value = condition() }
        value
    }
}
