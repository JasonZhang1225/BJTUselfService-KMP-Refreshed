package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlin.test.*
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.domain.change.DataChangeKind
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeChangeDomain
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.home.toHomeChangeRecord
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignment
import team.bjtuss.bjtuselfservice.shared.domain.homework.ManualAssignmentChange
import team.bjtuss.bjtuselfservice.shared.feature.assignment.*
import team.bjtuss.bjtuselfservice.shared.feature.assignment.ManualAssignmentForm
import team.bjtuss.bjtuselfservice.shared.feature.assignment.aggregateAssignments
import team.bjtuss.bjtuselfservice.shared.feature.assignment.completionKey

class HomeManualAssignmentTest {
    private val zone = TimeZone.UTC
    private val now = LocalDateTime(2026, 12, 18, 10, 0)
    private val seconds = now.toInstant(zone).epochSeconds
    private var seq = 0
    private fun item(title: String, dueInHours: Long) =
        manualItem(title = title, due = seconds + dueInHours * 3600, id = "manual_item_" + (++seq).toString().padStart(4, '0'))

    @Test fun manualItemsJoinThe48HourWindowAndSortedByDeadline() {
        val agenda = buildHomeAgenda(emptyList(), emptyList(), now.date, now, zone, emptyList(), nowInstant = now.toInstant(zone),
            manualAssignments = listOf(item("过期", -1), item("刚好49小时", 49), item("48小时内", 47), item("即将", 1)))
        assertEquals(listOf("即将", "48小时内"), agenda.dueSoonManual.map { it.title })
        // 周日程按日期归入每一天，不受 48 小时窗口限制；00:00 截止归前一天。
        assertEquals(listOf("过期", "即将", "48小时内", "刚好49小时"),
            agenda.days.sortedBy { it.date }.flatMap { it.manualDue }.map { it.title })
        assertEquals(4, agenda.days.sumOf { it.eventCount })
    }

    @Test fun manualAgendaEntryOpensThatAssignmentInsteadOfTheAssignmentList() {
        val manual = item("阅读", 3)
        val agenda = buildHomeAgenda(emptyList(), emptyList(), now.date, now, zone, emptyList(),
            manualAssignments = listOf(manual), nowInstant = now.toInstant(zone))
        val day = agenda.days.single { it.manualDue.isNotEmpty() }
        var opened: ManualAssignment? = null
        val entries = homeDayEntries(
            day = day,
            timeZone = zone,
            completion = HomeAgendaCompletion(),
            schedule = HomeSchedulePresentation(),
            openHomework = {}, openExams = {}, openPhyVlab = {},
            openManual = { opened = it },
            openCourse = {},
        )
        val entry = entries.single { it.event?.kind == AgendaEventKind.MANUAL_DEADLINE }
        entry.event!!.open()
        assertEquals(manual, opened, "首页日程里的手动作业必须打开它自己的详情")
    }

    @Test fun manualReminderHidesOnceMarkedCompleted() {
        val manual = item("阅读", 3)
        val assignments = aggregateAssignments(emptyList(), emptyList(), emptyList(), zone, listOf(manual))
        val key = assignments.single().completionKey()!!
        assertEquals("manual:${manual.id}", assignments.single().key)
        assertEquals("手动添加", assignments.single().source.displayLabel)
        assertEquals("手动", assignments.single().source.label, "Agent 契约的来源名保持不变")
        val agenda: HomeAgenda = buildHomeAgenda(emptyList(), emptyList(), now.date, now, zone, emptyList(),
            manualAssignments = listOf(manual), nowInstant = now.toInstant(zone))
        assertEquals(1, filterHomeAssignmentReminders(agenda, assignments, emptySet()).dueSoonManual.size)
        assertEquals(0, filterHomeAssignmentReminders(agenda, assignments, setOf(key)).dueSoonManual.size)
    }

    @Test fun syncedCompletionRemovesReminderHidesUnderUnsubmittedFilterAndKeepsSearchAndAgenda() {
        val manual = item("阅读", 3).copy(completed = true, project = "第一行\n第二行")
        val assignments = aggregateAssignments(emptyList(), emptyList(), emptyList(), zone, listOf(manual))
        // 手动作业标记完成后等效于「已提交」：开启未提交筛选（hideSubmitted = true）时隐藏，关闭时仍可见。
        assertTrue(
            filterAggregateAssignments(assignments, AggregateAssignmentFilters(hideSubmitted = true), seconds).isEmpty(),
        )
        assertEquals(
            listOf(manual),
            filterAggregateAssignments(assignments, AggregateAssignmentFilters(hideSubmitted = false), seconds).map { it.manual },
        )
        assertEquals(assignments, searchAggregateAssignments(assignments, "第二行", sortOrder = 1))
        val entry = assignments.single()
        assertTrue(entry.submitted)
        assertFalse(entry.schoolSubmitted)
        val (visible, ignored) = partitionIgnoredAssignments(assignments, setOf(manual.completionKey()),
            { it.schoolSubmitted }, { it.completionKey() })
        assertTrue(visible.isEmpty())
        assertEquals(assignments, ignored)
        val agenda = buildHomeAgenda(emptyList(), emptyList(), now.date, now, zone, emptyList(),
            manualAssignments = listOf(manual), nowInstant = now.toInstant(zone))
        assertTrue(agenda.dueSoonManual.isEmpty())
        val day = agenda.days.single { it.manualDue.isNotEmpty() }
        assertEquals(listOf(manual), day.manualDue)
        assertTrue(team.bjtuss.bjtuselfservice.shared.domain.home.isHomeAgendaDayFullySubmitted(day))
    }

    @Test fun midnightManualAssignmentUsesSchoolDateEvenInAnotherTimeZone() {
        val manual = ManualAssignmentForm(title = "跨日", date = "2026-12-18", time = "24:00").build(null, 1)!!
        val deviceZone = TimeZone.of("Pacific/Auckland")
        val agenda = buildHomeAgenda(emptyList(), emptyList(), now.date, now, deviceZone, emptyList(),
            manualAssignments = listOf(manual), nowInstant = now.toInstant(zone))
        assertEquals(now.date, agenda.days.single { it.manualDue == listOf(manual) }.date)
        assertEquals(listOf(manual), agenda.dueSoonManual)
        val changed = ManualAssignmentChange(null, manual).toHomeChangeRecord()
        assertEquals("2026年12月18日 24:00 · 周五", changed.fields.single { it.label == "截止时间" }.after)
    }

    @Test fun changeRecordsShowAddEditDeleteAndConflict() {
        val before = item("阅读", 24)
        val added = ManualAssignmentChange(null, before).toHomeChangeRecord()
        assertEquals(HomeChangeDomain.MANUAL_ASSIGNMENT, added.domain)
        assertEquals(DataChangeKind.ADDED, added.kind)
        val edited = ManualAssignmentChange(before, before.copy(title = "阅读 -1")).toHomeChangeRecord()
        assertEquals(DataChangeKind.MODIFIED, edited.kind)
        assertEquals(listOf("标题"), edited.visibleFields().map { it.label })
        val removed = ManualAssignmentChange(before, null).toHomeChangeRecord()
        assertEquals(DataChangeKind.DELETED, removed.kind)
        val conflict = ManualAssignmentChange(before, before.copy(project = "云端内容"), conflictWithId = before.id).toHomeChangeRecord()
        assertTrue(conflict.visibleFields().any { it.label == "同步冲突" && it.after == "已保留冲突副本" })
    }

    @Test fun emptyCourseNamesSortTogetherInAssignmentFilters() {
        val other = manualItem(title = "其他课程作业", course = -1 to "", due = seconds + 3600)
        val filtered = filterAggregateAssignments(
            aggregateAssignments(emptyList(), emptyList(), emptyList(), zone, listOf(other)), AggregateAssignmentFilters(), seconds)
        assertEquals(listOf(other.title), filtered.map { it.manual?.title })
        assertTrue(assignmentMatchesSearch(filtered.single(), "手动添加"))
        assertTrue(assignmentMatchesSearch(filtered.single(), "其他课程作业"))
    }
}
