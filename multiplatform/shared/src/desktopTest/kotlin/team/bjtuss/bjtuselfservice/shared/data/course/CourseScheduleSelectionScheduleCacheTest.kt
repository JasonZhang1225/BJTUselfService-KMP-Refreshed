package team.bjtuss.bjtuselfservice.shared.data.course

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.domain.calendar.ParsedSelectionSchedule
import team.bjtuss.bjtuselfservice.shared.domain.calendar.SelectionCourseEntry
import team.bjtuss.bjtuselfservice.shared.domain.course.Course

class CourseScheduleSelectionScheduleCacheTest {
    @Test
    fun replaceWithNullSelectionScheduleClearsStaleMetadata() {
        val store = inMemoryStore()
        try {
            val local = CacheStoreCourseScheduleLocalDataSource(store)
            val stale = ParsedSelectionSchedule(
                semester = "2025-2026-2",
                courses = listOf(
                    SelectionCourseEntry(seq = 1, code = "OLD001", section = "01", name = "旧选课"),
                ),
            )
            local.replace(
                "student-a",
                CourseScheduleSnapshot(courses = listOf(course("旧课")), currentWeek = 2, selectionSchedule = stale),
            )
            assertEquals(stale, local.load("student-a").selectionSchedule)

            local.replace(
                "student-a",
                CourseScheduleSnapshot(courses = listOf(course("新课")), currentWeek = 9, selectionSchedule = null),
            )

            val loaded = local.load("student-a")
            assertNull(loaded.selectionSchedule)
            assertNull(store.metadata("student-a", SELECTION_SCHEDULE_CACHE_KEY))
            assertEquals("新课", loaded.courses.single().courseName)
        } finally {
            store.close()
        }
    }

    private fun inMemoryStore(): CacheStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver).value
        return CacheStore(driver)
    }

    private fun course(name: String) = Course(
        id = 1,
        courseId = "course-1",
        courseName = name,
        courseTeacher = "教师",
        courseLocationIndex = 1,
        courseTime = "第1-16周",
        coursePlace = "教室",
        isCurrentSemester = false,
    )
}
