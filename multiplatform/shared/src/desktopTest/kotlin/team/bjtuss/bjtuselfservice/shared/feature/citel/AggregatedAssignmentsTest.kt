package team.bjtuss.bjtuselfservice.shared.feature.citel

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.*
import team.bjtuss.bjtuselfservice.shared.cache.*
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.feature.assignment.*
import team.bjtuss.bjtuselfservice.shared.feature.shell.*
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabActivity

class AggregatedAssignmentsTest {
    @Test fun aggregationReplacesThreeEntrancesAndPreservesTheirSavedBottomBarChoices() {
        val prefs = AppPreferences(citelEnabled = true, bottomNavigationItems = listOf("HOMEWORK", "PHYVLAB", "CITEL"))
        val merged = prefs.copy(aggregateAssignments = true)
        assertEquals(listOf(AppSection.HOME, AppSection.ASSIGNMENTS, AppSection.MORE, AppSection.SETTINGS), bottomNavSections(merged))
        assertTrue(applicationSections(merged).none { it in setOf(AppSection.HOMEWORK, AppSection.PHYVLAB, AppSection.CITEL) })
        // 聚合开启时手动作业在「作业」内；关闭后才作为「应用」里的独立入口出现。
        assertTrue(applicationSections(merged).none { it == AppSection.MANUAL_ASSIGNMENTS })
        assertTrue(applicationSections(merged.copy(aggregateAssignments = false)).contains(AppSection.MANUAL_ASSIGNMENTS))
        assertTrue(applicationSections(merged.copy(aggregateAssignments = false)).none { it == AppSection.ASSIGNMENTS })
        assertEquals(listOf(AppSection.HOME, AppSection.HOMEWORK, AppSection.PHYVLAB, AppSection.MORE, AppSection.SETTINGS), bottomNavSections(merged.copy(aggregateAssignments = false)))
        assertEquals(listOf(AppSection.HOME, AppSection.HOMEWORK, AppSection.PHYVLAB, AppSection.CITEL, AppSection.MORE), bottomNavSections(merged.copy(aggregateAssignments = false, pinSettingsInNavigation = false)))
        assertEquals("课程平台作业", AppSection.HOMEWORK.title)
        assertEquals("作业", AppSection.ASSIGNMENTS.title)
        assertTrue(team.bjtuss.bjtuselfservice.shared.isNativeDetailRoute("ASSIGNMENTS"))
    }

    @Test fun allChipCanDeselectAndReselectWhileCourseIdsStayScopedToEachPlatform() {
        val options = setOf(1, 2)
        val none = AggregateCourseFilter().toggleAll(options)
        assertFalse(none.matches(1))
        assertFalse(none.matches(3))
        val all = none.toggleAll(options)
        assertTrue(all.matches(3))
        assertEquals(setOf(2), all.toggleCourse(1, options).courses)
        val items = listOf(
            AggregatedAssignment(AssignmentSource.COURSE_PLATFORM, "course:1", 1, "A", 150, false),
            AggregatedAssignment(AssignmentSource.PHYVLAB, "phy:1", 1, "A", 160, false),
            AggregatedAssignment(AssignmentSource.CITEL, "citel:1", 1, "A", 170, true),
        )
        val filters = AggregateAssignmentFilters().withSource(AssignmentSource.PHYVLAB, none)
        assertEquals(listOf("course:1", "citel:1"), filterAggregateAssignments(items, filters, 100).map { it.key })
        assertEquals(listOf("course:1"), filterAggregateAssignments(items, filters.copy(hideSubmitted = true), 100).map { it.key })
        assertTrue(filterAggregateAssignments(items, filters.copy(hideExpired = true), 200).isEmpty())
        // 搜索不受筛选影响：物理在线已被筛掉，仍能按来源名搜出来；未输入时没有结果，交给搜索层提示。
        assertEquals(listOf("phy:1"), searchAggregateAssignments(items, "物理", filters.sortOrder).map { it.key })
        assertEquals(listOf("citel:1"), searchAggregateAssignments(items, " citel ", filters.sortOrder).map { it.key })
        assertEquals(listOf("citel:1", "phy:1", "course:1"), searchAggregateAssignments(items, "A", 2).map { it.key })
        assertTrue(searchAggregateAssignments(items, "  ", 0).isEmpty())
    }

    @Test fun filtersAndAggregationSwitchPersistWithoutSavingVisibleResults() {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val cache = CacheStore(driver)
        try {
            cache.savePreferences(AppPreferences(aggregateAssignments = true))
            assertTrue(cache.preferences().aggregateAssignments)
            val filter = AggregateAssignmentFilters().withSource(AssignmentSource.CITEL, AggregateCourseFilter(false, setOf(5)))
            AggregateAssignmentFilterStore(cache, "fixture").save(filter)
            assertEquals(filter, AggregateAssignmentFilterStore(cache, "fixture").load())
            assertEquals(AggregateAssignmentFilters(), AggregateAssignmentFilterStore(cache, "other-account").load())
            val saved = cache.metadata("fixture", "assignment.aggregate.filters").orEmpty()
            assertFalse(saved.contains("dueTime"))
            assertFalse(saved.contains("submitted"))
        } finally { cache.close() }
    }

    @Test fun syncStatesRemainIndependentAndWaitingNeverBecomesSuccess() {
        val complete = AssignmentSourceSync(AssignmentSource.COURSE_PLATFORM, false, false, true)
        val failure = AssignmentSourceSync(AssignmentSource.PHYVLAB, false, true, false, true, "需要校园网")
        val waiting = AssignmentSourceSync(AssignmentSource.CITEL, false, false, false, true)
        assertEquals("已同步", complete.status)
        assertEquals("同步失败·正显示缓存", failure.status)
        assertEquals("等待同步·正显示缓存", waiting.status)
        assertEquals("部分同步失败", aggregateAssignmentSyncStatus(listOf(complete, failure, waiting)))
        assertEquals("等待同步", aggregateAssignmentSyncStatus(listOf(complete, waiting)))
        assertEquals("同步中", aggregateAssignmentSyncStatus(listOf(complete, failure.copy(busy = true))))
    }

    @Test fun programmingCompletionAndBothFiltersRequireAcEvenWithStaleCachedFlags() {
        val template = CitelTask(1, 1, "课程", "编程题", "", true, dueTime = 150)
        val tasks = listOf(
            template.copy(id = 1, status = "AC: Accepted", submitted = false),
            template.copy(id = 2, status = "WA: Wrong Answer", submitted = true),
            template.copy(id = 3, status = "RJ: Running", submitted = true),
            template.copy(id = 4, status = "已提交", submitted = true),
            template.copy(id = 5, status = "", submitted = true),
            template.copy(id = 6, programming = false, status = "Submitted for grading", submitted = true),
        )
        assertEquals(listOf(true, false, false, false, false, true), tasks.map { it.completed })
        assertEquals(listOf("AC", "未提交", "未提交", "未提交", "未提交", "已提交"), tasks.map { it.cardStatusText })
        assertEquals(listOf(2, 3, 4, 5), filteredCitelTasks(tasks, true, false, null, 0, 100).map { it.id })
        val aggregate = aggregateAssignments(emptyList(), emptyList(), tasks)
        assertEquals(listOf(2, 3, 4, 5), filterAggregateAssignments(aggregate,
            AggregateAssignmentFilters(hideSubmitted = true, sortOrder = 0), 100).map { it.citel!!.id })
        assertEquals(listOf(true, false, false, false, false, true), citelAgendaEvents(tasks).map { it.submitted })
    }

    @Test fun sameIdsOnDifferentPlatformsDoNotCollide() {
        val physical = PhyVlabActivity(1, 1, "课程", "作业", "作业", "", dueTimestamp = 150)
        val citel = CitelTask(1, 1, "课程", "作业", "", false, dueTime = 150)
        val merged = aggregateAssignments(emptyList(), listOf(physical), listOf(citel))
        assertEquals(2, merged.map { it.key }.distinct().size)
        assertEquals(listOf(AssignmentSource.PHYVLAB, AssignmentSource.CITEL), merged.map { it.source })
    }

    @Test fun ascendingSortTieBreaksEqualDeadlineAcrossPlatformsByCourseNameThenTitle() {
        val hw = listOf("10-2", "10-1", "09-2", "09-1").mapIndexed { index, title ->
            team.bjtuss.bjtuselfservice.shared.domain.homework.Homework(
                id = index + 1, upId = index + 1, idSnId = null, score = "", userId = 0, courseId = 1,
                courseName = "面向对象程序设计（C++）", title = title, content = "", createDate = "",
                endTime = "2026-12-28 00:00", openDate = "", status = 0, submitCount = 0, allCount = 1,
                subStatus = "未提交", scoreId = 0, homeworkType = 2,
            )
        }
        val midnight = 1_798_387_200L
        val earlierByOneMinute = PhyVlabActivity(2, 9, "面向对象程序设计（C++）", "ZZ-9 提前1分钟", "测验", "", dueTimestamp = midnight - 60)
        val physical = PhyVlabActivity(1, 2, "大学物理", "Chap31", "测验", "", dueTimestamp = midnight)
        val citel = CitelTask(1, 3, "数据结构", "第10章", "", false, dueTime = midnight)
        val merged = aggregateAssignments(hw, listOf(physical, earlierByOneMinute), listOf(citel))
        val sorted = filterAggregateAssignments(merged, AggregateAssignmentFilters(sortOrder = 1), 0)
        assertEquals(
            listOf("ZZ-9 提前1分钟", "Chap31", "第10章", "09-1", "09-2", "10-1", "10-2"),
            sorted.map { it.homework?.title ?: it.physical?.title ?: it.citel?.title },
        )
    }
}
