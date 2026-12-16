package team.bjtuss.bjtuselfservice.shared.domain.homework

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.toLocalDateTime
import team.bjtuss.bjtuselfservice.shared.data.home.decodeHomeChangeFeed
import team.bjtuss.bjtuselfservice.shared.data.home.encodeHomeChangeFeed
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeKind
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeFeedSnapshot
import team.bjtuss.bjtuselfservice.shared.domain.home.agendaWeekMarks
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.home.isHomeAgendaDayFullySubmitted
import team.bjtuss.bjtuselfservice.shared.domain.home.toHomeChangeRecord
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AggregateAssignmentFilters
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AggregateCourseFilter
import team.bjtuss.bjtuselfservice.shared.feature.assignment.AssignmentSource
import team.bjtuss.bjtuselfservice.shared.feature.assignment.aggregateAssignments
import team.bjtuss.bjtuselfservice.shared.feature.assignment.completionKey
import team.bjtuss.bjtuselfservice.shared.feature.assignment.filterAggregateAssignments
import team.bjtuss.bjtuselfservice.shared.feature.assignment.searchAggregateAssignments

class ManualAssignmentTest {
    private val item = ManualAssignment("manual_demo_01", 42, "虚构课程", "阅读笔记", "小组项目", 1792944000,
        1792540800, 1792540800, "manual_rev_01", false)

    @Test
    fun aggregateUsesCourseFilterAndIdBasedCompletionAndSkipsTombstones() {
        val other = item.copy(id = "manual_demo_02", courseId = 43, title = "其他作业", project = "")
        val deleted = item.copy(id = "manual_demo_03", deleted = true)
        val items = aggregateAssignments(emptyList(), emptyList(), emptyList(), manual = listOf(item, other, deleted))
        assertEquals(setOf(item, other), items.map { it.manual }.toSet())
        val filters = AggregateAssignmentFilters().withSource(AssignmentSource.MANUAL, AggregateCourseFilter(false, setOf(42)))
        assertEquals(item, filterAggregateAssignments(items, filters, item.createdAt).single().manual)
        assertTrue(filterAggregateAssignments(items, filters.copy(untilEpoch = item.dueEpoch - 1), item.createdAt).isEmpty())
        assertEquals(item, searchAggregateAssignments(items, "项目", 1).single().manual)
        val modified = item.copy(courseId = 7, title = "更名", revision = "manual_rev_02")
        assertEquals(item.completionKey(), modified.completionKey())
        assertEquals(item.completionKey(), items.first().completionKey())
        assertNotEquals(item.completionKey(), other.completionKey())
    }

    @Test
    fun homeAgendaKeepsExistingWholeHourWindowAndRollsMidnightBack() {
        // Due at Shanghai Monday 00:00 belongs to Sunday; current time is Saturday 00:00.
        val now = Instant.fromEpochSeconds(item.dueEpoch - 48 * 3600)
        val local = now.toLocalDateTime(SchoolTimeZone)
        fun offset(id: Int, seconds: Long, deleted: Boolean = false) =
            item.copy(id = "manual_test_$id", dueEpoch = now.epochSeconds + seconds, deleted = deleted)
        val exactlyNow = offset(2, 0)
        val atEdge = offset(3, 49 * 3600 - 1)
        val agenda = buildHomeAgenda(emptyList(), emptyList(), local.date, local, SchoolTimeZone, nowInstant = now,
            manualAssignments = listOf(item, exactlyNow, atEdge, offset(4, 49 * 3600), offset(5, -1), offset(6, 42, true)))
        assertEquals(listOf(exactlyNow, item, atEdge), agenda.dueSoonManual)
        val sunday = agenda.days.last()
        assertEquals(listOf(item), sunday.manualDue)
        assertEquals(1, sunday.eventCount)
        assertEquals(1, agendaWeekMarks(sunday).pendingHomework)
        assertFalse(isHomeAgendaDayFullySubmitted(sunday))
    }

    @Test
    fun homeChangesCanRoundTripAddsEditsDeletesAndConflictCopies() {
        val modified = item.copy(title = "阅读笔记 -2", revision = "manual_rev_02")
        val records = listOf(ManualAssignmentChange(null, item), ManualAssignmentChange(item, modified, item.id),
            ManualAssignmentChange(modified, null)).map { it.toHomeChangeRecord() }
        assertEquals(listOf(DataChangeKind.ADDED, DataChangeKind.MODIFIED, DataChangeKind.DELETED), records.map { it.kind })
        assertTrue(records.all { it.domain == HomeChangeDomain.MANUAL_ASSIGNMENT })
        assertEquals(listOf("标题", "同步冲突"), records[1].visibleFields().map { it.label })
        val snapshot = HomeChangeFeedSnapshot(setOf(HomeChangeDomain.MANUAL_ASSIGNMENT), records)
        assertEquals(snapshot, decodeHomeChangeFeed(encodeHomeChangeFeed(snapshot)))
    }
}
