package team.bjtuss.bjtuselfservice.shared.agent

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatBooking
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.saveLibrarySeatBookings

/** 图书馆座位预约 CLI / Agent 链路：JSON 与 Markdown 都输出预约与签到窗口。 */
class LibrarySeatAgentCommandTest {
    private val student = "20990001"
    private val bj = TimeZone.of("Asia/Shanghai")
    /** 2026-12-18（周五）13:00 北京时间。 */
    private val now = Instant.parse("2026-12-18T05:00:00Z")

    private fun ms(text: String): Long = LocalDateTime.parse(text).toInstant(bj).toEpochMilliseconds()

    private fun fixtureStore(): CacheStore {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        CacheDatabaseSql.Schema.create(driver)
        val store = CacheStore(driver)
        saveLibrarySeatBookings(
            store,
            student,
            listOf(
                LibrarySeatBooking(
                    id = 9001,
                    roomName = "第一自习室（5层）",
                    seatNum = "042",
                    startEpochMillis = ms("2026-12-18T14:00"),
                    endEpochMillis = ms("2026-12-18T16:00"),
                    createdAtEpochMillis = ms("2026-12-18T08:05"),
                    status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
                ),
                LibrarySeatBooking(
                    id = 9002,
                    roomName = "第二自习室",
                    seatNum = "007",
                    startEpochMillis = ms("2026-12-18T08:00"),
                    endEpochMillis = ms("2026-12-18T10:00"),
                    createdAtEpochMillis = ms("2026-12-18T08:05"),
                    status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
                ),
                LibrarySeatBooking(
                    id = 9003,
                    roomName = "第一自习室（5层）",
                    seatNum = "088",
                    startEpochMillis = ms("2026-12-18T16:00"),
                    endEpochMillis = ms("2026-12-18T18:00"),
                    createdAtEpochMillis = ms("2026-12-18T08:05"),
                    expireTimeEpochMillis = ms("2026-12-18T16:15"),
                    status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
                ),
                LibrarySeatBooking(
                    id = 9004,
                    roomName = "第一自习室（5层）",
                    seatNum = "101",
                    startEpochMillis = ms("2026-12-19T00:10"),
                    endEpochMillis = ms("2026-12-19T02:10"),
                    createdAtEpochMillis = ms("2026-12-18T20:00"),
                    status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
                ),
                LibrarySeatBooking(
                    id = 9005,
                    roomName = "第二自习室",
                    seatNum = "009",
                    startEpochMillis = ms("2026-12-19T09:00"),
                    endEpochMillis = ms("2026-12-19T11:00"),
                    createdAtEpochMillis = ms("2026-12-18T08:05"),
                    status = LibrarySeatReservationStatus.IN_USE,
                ),
            ),
        )
        return store
    }

    private fun run(vararg args: String): AgentOutput {
        val store = fixtureStore()
        return runAgentCommand(args.toList(), { today ->
            AgentSnapshotResult.Ready(loadAgentSnapshot(store, student, today), false, "test")
        }, now)
    }

    private fun parse(output: AgentOutput): JsonObject = Json.parseToJsonElement(output.stdout).jsonObject

    private fun JsonObject.str(key: String): String = getValue(key).jsonPrimitive.content
    private fun JsonObject.items(): List<JsonObject> = getValue("items").jsonArray.map { it.jsonObject }

    @Test
    fun jsonOutputsReservationAndCheckInWindowsForTodayAndTomorrow() {
        val output = run("library", "--json")
        assertEquals(AgentExit.OK, output.exitCode, output.stderr)
        val result = parse(output)
        assertEquals("local_cache", result.str("origin"))
        assertEquals("library", result.str("command"))
        assertEquals("2026-12-18", result.str("today"))
        val query = result.getValue("query").jsonObject
        assertEquals("2026-12-18", query.str("from"))
        assertEquals("2026-12-19", query.str("to"))
        assertEquals("今明两天", query.str("rangeLabel"))
        val summary = result.getValue("summary").jsonObject
        assertEquals("5", summary.str("shown"))
        assertEquals("4", summary.str("waitCheckIn"))

        val items = result.items()
        assertEquals(listOf("9002", "9001", "9003", "9004", "9005"), items.map { it.str("id") })
        val advance = items.single { it.str("id") == "9001" }
        assertEquals("2026-12-18", advance.str("date"))
        assertEquals("14:00", advance.str("start"))
        assertEquals("16:00", advance.str("end"))
        assertEquals("advance", advance.str("timing"))
        assertEquals("提前预约", advance.str("timingLabel"))
        assertEquals("2026-12-18（周五）13:40", advance.str("checkInStart"))
        assertEquals("2026-12-18（周五）14:20", advance.str("checkInEnd"))
        assertEquals("13:40–14:20", advance.str("checkInWindow"))
        assertEquals("advance_rule", advance.str("checkInSource"))
        assertEquals("upcoming", advance.str("checkInState"))
        assertEquals("还剩 1 小时 20 分钟", advance.str("checkInRemaining"))

        val immediate = items.single { it.str("id") == "9002" }
        assertEquals("immediate", immediate.str("timing"))
        assertEquals("现约", immediate.str("timingLabel"))
        assertEquals("2026-12-18（周五）08:05", immediate.str("checkInStart"))
        assertEquals("2026-12-18（周五）08:25", immediate.str("checkInEnd"))
        assertEquals("immediate_rule", immediate.str("checkInSource"))
        assertEquals("closed", immediate.str("checkInState"))

        val systemPriority = items.single { it.str("id") == "9003" }
        assertEquals("2026-12-18（周五）15:40", systemPriority.str("checkInStart"))
        assertEquals("2026-12-18（周五）16:15", systemPriority.str("checkInEnd"))
        assertEquals("system_expire", systemPriority.str("checkInSource"))

        val crossMidnight = items.single { it.str("id") == "9004" }
        assertEquals("2026-12-19", crossMidnight.str("date"))
        assertEquals("2026-12-18（周五）23:50", crossMidnight.str("checkInStart"))
        assertEquals("2026-12-19（周六）00:30", crossMidnight.str("checkInEnd"))
        assertFalse("checkInStart" in items.single { it.str("id") == "9005" }, "使用中预约不需要签到窗口")
        val tomorrow = parse(run("library", "--tomorrow", "--json")).items()
        assertEquals(listOf("9004", "9005"), tomorrow.map { it.str("id") })
        assertEquals("使用中", tomorrow.single { it.str("id") == "9005" }.str("statusLabel"))
        assertFalse("checkInStart" in tomorrow.single { it.str("id") == "9005" })
    }

    @Test
    fun markdownShowsCheckInWindowsAndDeadlines() {
        val output = run("library", "--today")
        assertEquals(AgentExit.OK, output.exitCode, output.stderr)
        assertTrue(output.stdout.startsWith("# 图书馆座位预约（显示 3 条，待签到 3 条）"))
        assertTrue("范围：2026-12-18 ~ 2026-12-18" in output.stdout)
        assertTrue("2026-12-18（周五）13:40 至 2026-12-18（周五）14:20" in output.stdout)
        assertTrue("2026-12-18（周五）08:05 至 2026-12-18（周五）08:25" in output.stdout)
        assertTrue("16:15" in output.stdout)
        assertFalse("9004" in output.stdout)
    }

    @Test
    fun calendarAndStatusExposeLibraryReservations() {
        val calendar = parse(run("calendar", "--today", "--kinds", "library", "--json"))
        val items = calendar.getValue("days").jsonArray.single().jsonObject.getValue("items").jsonArray.map { it.jsonObject }
        assertEquals(3, items.size)
        val advance = items.single { it.str("title") == "第一自习室（5层） 042" }
        assertEquals("library", advance.str("kind"))
        assertEquals("图书馆座位", advance.str("kindLabel"))
        assertEquals("2026-12-18（周五）13:40", advance.str("checkInStart"))
        assertEquals("2026-12-18（周五）14:20", advance.str("checkInEnd"))
        val status = parse(run("status", "--json")).getValue("summary").jsonObject.getValue("library").jsonObject
        assertEquals("true", status.str("available"))
        assertEquals("5", status.str("total"))
        assertEquals("4", status.str("waitCheckIn"))
        assertEquals(AgentExit.USAGE, run("library", "--week", "3").exitCode)
    }
}
