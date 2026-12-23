package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import team.bjtuss.bjtuselfservice.shared.agent.loadAgentSnapshot
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatBooking
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatTimeSlot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.loadLibrarySeatBookings
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

/** 图书馆座位：loadDay 成功读取个人预约后必须写入 agent.library.reservations 生产缓存。 */
class LibrarySeatReservationCacheSyncTest {
    private val studentId = "20990001"
    private val date = LocalDate(2026, 12, 16)
    private val slot = LibrarySeatTimeSlot("08:00", "14:00")

    @Test
    fun loadDayPersistsCurrentReservationsForAgentSnapshot() = runBlocking {
        val store = newCache()
        val repo = CacheSyncRepository()
        repo.indexSummary = LibrarySeatIndexSummary(currentReservations = listOf(sampleReservation()))
        val model = LibrarySeatModel(repo, clock = fixedClock(), cache = store, studentId = studentId)

        model.initialize()

        val expected = listOf(sampleBooking())
        assertEquals(expected, loadLibrarySeatBookings(store, studentId))
        assertEquals(expected, loadAgentSnapshot(store, studentId, date).libraryReservations)
    }

    @Test
    fun cancelSuccessRefreshSyncsCachedReservations() = runBlocking {
        val store = newCache()
        val repo = CacheSyncRepository()
        repo.indexSummary = LibrarySeatIndexSummary(currentReservations = listOf(sampleReservation()))
        val model = LibrarySeatModel(repo, clock = fixedClock(), cache = store, studentId = studentId)
        model.initialize()
        assertEquals(1, loadLibrarySeatBookings(store, studentId).size)

        repo.indexSummary = LibrarySeatIndexSummary()
        model.cancelReservation(9001L)

        assertTrue(model.state.value.resultDialog?.success == true)
        assertEquals(emptyList(), loadLibrarySeatBookings(store, studentId))
    }

    @Test
    fun signBackSuccessRefreshSyncsCachedReservations() = runBlocking {
        val store = newCache()
        val repo = CacheSyncRepository()
        repo.indexSummary = LibrarySeatIndexSummary(currentReservations = listOf(sampleReservation()))
        val model = LibrarySeatModel(repo, clock = fixedClock(), cache = store, studentId = studentId)
        model.initialize()
        assertEquals(1, loadLibrarySeatBookings(store, studentId).size)

        repo.indexSummary = LibrarySeatIndexSummary()
        model.signBackReservation(9001L)

        assertTrue(model.state.value.resultDialog?.success == true)
        assertEquals(emptyList(), loadLibrarySeatBookings(store, studentId))
    }

    private fun newCache(): CacheStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        return CacheStore(driver)
    }

    private fun fixedClock(): Clock = object : Clock {
        override fun now(): Instant = LocalDateTime(2026, 12, 16, 9, 0).toInstant(SchoolTimeZone)
    }

    private fun sampleReservation(): LibrarySeatReservation = LibrarySeatReservation(
        id = 9001L,
        roomId = 12L,
        roomName = "第一自习室（5层）",
        seatNum = "042",
        today = "2026-12-16",
        startTimeEpochMillis = LocalDateTime(2026, 12, 16, 10, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        endTimeEpochMillis = LocalDateTime(2026, 12, 16, 12, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        expireTimeEpochMillis = LocalDateTime(2026, 12, 16, 10, 20).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
        signDurationMinutes = 20,
    )

    private fun sampleBooking(): LibrarySeatBooking = LibrarySeatBooking(
        id = 9001L,
        roomName = "第一自习室（5层）",
        seatNum = "042",
        startEpochMillis = LocalDateTime(2026, 12, 16, 10, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        endEpochMillis = LocalDateTime(2026, 12, 16, 12, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        expireTimeEpochMillis = LocalDateTime(2026, 12, 16, 10, 20).toInstant(SchoolTimeZone).toEpochMilliseconds(),
        signDurationMinutes = 20,
        status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
    )

    private class CacheSyncRepository : LibrarySeatRepository {
        var indexSummary: LibrarySeatIndexSummary = LibrarySeatIndexSummary()

        override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
            val slot = LibrarySeatTimeSlot("08:00", "14:00")
            val stats = LibrarySeatSlotStats(slot = slot, capacity = 100, availableCount = 50)
            val room = LibrarySeatRoomOverview(
                id = 12L,
                name = "第一自习室（5层）",
                capacity = 100,
                curUsedCount = 50,
                slotStats = listOf(stats),
            )
            return LibrarySeatDaySnapshot(
                date = date,
                slots = listOf(slot),
                rooms = listOf(room),
                maxAdvanceDays = 1,
                fetchedAtEpochSeconds = 1_797_000_000L,
            )
        }

        override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid = LibrarySeatRoomGrid(roomId, emptyList())

        override suspend fun loadIndexSummary(): LibrarySeatIndexSummary = indexSummary

        override suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult =
            LibrarySeatActionResult(true, "已取消预约。")

        override suspend fun signBackReservation(reserveId: Long): LibrarySeatActionResult =
            LibrarySeatActionResult(true, "已成功退座。")
    }
}
