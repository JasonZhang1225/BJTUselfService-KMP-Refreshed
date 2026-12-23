package team.bjtuss.bjtuselfservice.shared.feature.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoan
import team.bjtuss.bjtuselfservice.shared.data.library.libraryReminder
import team.bjtuss.bjtuselfservice.shared.domain.home.agendaWeekMarks
import team.bjtuss.bjtuselfservice.shared.domain.home.buildHomeAgenda
import team.bjtuss.bjtuselfservice.shared.domain.home.isHomeAgendaDayFullySubmitted
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

class HomeBookReturnTest {
    private val now = LocalDateTime(2026, 12, 13, 10, 0) // 周日
    private val loan = LibraryLoan(1, title = "示例图书", dueDate = "2026-12-13")

    private fun agenda(vararg loans: LibraryLoan, week: LocalDate? = null, at: LocalDateTime = now) =
        buildHomeAgenda(
            emptyList(), emptyList(), at.date, at, SchoolTimeZone, weekStartDate = week,
            bookReturns = libraryReminder(loans.toList(), at.date).homeBookReturns(),
        )

    @Test
    fun onlyCurrentLoansWithValidDatesCountAndRenewalMovesTheDayBeyondSevenDays() {
        val current = agenda(
            loan, loan.copy(loanId = 2, returnDate = "2026-12-12"),
            loan.copy(loanId = 3, dueDate = ""), loan.copy(loanId = 4, dueDate = "2026-02-30"),
        )
        val day = current.days.last()
        assertEquals(1, day.eventCount)
        assertEquals(1, agendaWeekMarks(day).pendingHomework)
        assertFalse(isHomeAgendaDayFullySubmitted(day))
        assertEquals(listOf(1L), current.dueSoonBooks.map { it.loanId })

        val renewed = loan.copy(dueDate = "2026-12-28")
        assertTrue(agenda(renewed).dueSoonBooks.isEmpty())
        assertEquals(0, agenda(renewed).days.last().eventCount)
        val later = agenda(renewed, week = LocalDate(2026, 12, 28))
        assertEquals(1L, later.days.first().bookReturns.single().loanId)
    }

    @Test
    fun nonTenDigitUnparseableDueDateFallsBackToWholeDayInsteadOfDroppingTheLoan() {
        val withOffset = loan.copy(dueDate = "2026-12-13T10:00:00+08:00")
        val returns = libraryReminder(listOf(withOffset), now.date).homeBookReturns()
        assertEquals(listOf(1L), returns.map { it.loanId })
        assertEquals(null, returns.single().time)
        assertTrue(agenda(withOffset).dueSoonBooks.any { it.loanId == 1L })
        assertEquals(1, agenda(withOffset).days.last().bookReturns.size)
    }

    @Test
    fun wholeHourWindowCrossesWeekAndKeepsDateOnlyLoansThroughTheirDueDay() {
        val current = agenda(
            loan, loan.copy(loanId = 2, dueDate = "2026-12-14"),
            loan.copy(loanId = 3, dueDate = "2026-12-15 10:00:00"),
            loan.copy(loanId = 4, dueDate = "2026-12-15 10:00:01"),
            loan.copy(loanId = 5, dueDate = "2026-12-12"),
            loan.copy(loanId = 6, dueDate = "2026-12-13 09:59:59"),
        )
        assertEquals(listOf(1L, 2L, 3L, 4L), current.dueSoonBooks.map { it.loanId })
        assertTrue(agenda(loan, at = LocalDateTime(2026, 12, 13, 23, 59, 59)).dueSoonBooks.isNotEmpty())
        assertTrue(agenda(loan, at = LocalDateTime(2026, 12, 14, 0, 0)).dueSoonBooks.isNotEmpty())
        assertTrue(agenda(loan, at = LocalDateTime(2026, 12, 14, 0, 0, 1)).dueSoonBooks.isEmpty())
        val overseas = buildHomeAgenda(
            emptyList(), emptyList(), LocalDate(2026, 12, 12), LocalDateTime(2026, 12, 12, 16, 0), TimeZone.UTC,
            bookReturns = current.dueSoonBooks,
        )
        assertEquals(listOf(1L, 2L), overseas.dueSoonBooks.map { it.loanId })
    }

    @Test
    fun dueSoonBooksUseSameWholeHourWindowAsHomeworkIncludingDeadlineAtNow() {
        val at = LocalDateTime(2026, 12, 13, 10, 0)
        // 作业口径的 inWholeHours 向下取整：48 小时 59 分 59 秒仍是「48 小时」，49 小时整才退出。
        assertTrue(agenda(loan.copy(dueDate = "2026-12-15 10:59:59"), at = at).dueSoonBooks.isNotEmpty())
        assertTrue(agenda(loan.copy(dueDate = "2026-12-15 11:00:00"), at = at).dueSoonBooks.isEmpty())
        // 与 isHomeworkDueSoon 一致：deadline == now 仍计入，过 1 秒才退出。
        assertTrue(agenda(loan.copy(dueDate = "2026-12-13 10:00:00"), at = at).dueSoonBooks.isNotEmpty())
        assertTrue(agenda(loan.copy(dueDate = "2026-12-13 09:59:59"), at = at).dueSoonBooks.isEmpty())
    }

    @Test
    fun sameTitleCopiesKeepSeparateKeysAndSortWithOtherDeadlines() {
        val current = agenda(loan, loan.copy(loanId = 2, dueDate = "2026-12-13 12:00"))
        val event = PhyVlabEvent("activity-1-due", "练习", "", current.dueSoonBooks.first().deadline.epochSeconds - 3600)
        val items = dueSoonSummaryItems(emptyList(), listOf(event), 2026, books = current.dueSoonBooks)
        assertEquals(listOf("示例图书", "练习", "示例图书"), items.map { it.title })
        assertEquals("12月13日 12:00 · 周日", items.first().dueText)
        assertEquals("12月13日 · 周日", items.last().dueText)
        assertEquals(DueSoonTarget.Library, items.first().target)
        val entries = homeDayEntries(
            day = current.days.last().copy(phyVlabEvents = listOf(event)),
            timeZone = SchoolTimeZone, completion = HomeAgendaCompletion(), schedule = HomeSchedulePresentation(),
            openHomework = {}, openExams = {}, openPhyVlab = {}, openManual = {}, openCourse = {},
        )
        assertEquals(3, entries.map { it.key }.distinct().size)
        assertEquals(items.map { it.title }, entries.map { it.event?.title })
    }
}
