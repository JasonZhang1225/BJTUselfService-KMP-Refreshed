package team.bjtuss.bjtuselfservice.shared.feature.home

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.cache.db.CacheDatabaseSql
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatBooking
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.saveLibrarySeatBookings
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault

/** 预约状态不进入模型请求，也不写进设备上共享的自定义词库。 */
class FlowerQuoteRepositoryV3Test {
    private val bj = TimeZone.of("Asia/Shanghai")
    private fun ms(text: String): Long = LocalDateTime.parse(text).toInstant(bj).toEpochMilliseconds()

    private class MemoryVault : CredentialVault {
        var stored: Credentials? = null
        override suspend fun save(credentials: Credentials) { stored = credentials }
        override suspend fun load(): Credentials? = stored
        override suspend fun clear() { stored = null }
    }

    @Test
    fun byokNeverSendsLibraryContextAndIgnoresProviderReservationClaims() = runBlocking {
        var requestBody = ""
        val aiBody = """{"choices":[{"message":{"content":"{\"version\":3,\"date\":\"2026-12-18\",\"updatedAt\":500,\"buckets\":{\"FREE_WEEKEND\":[\"测试周末很轻松\"]},\"libraryBuckets\":{\"LIBRARY_MORNING\":[\"模型伪造的提醒\"],\"LIBRARY_CHECKIN\":[\"签到{checkInAt}截止别忘了\"]}}"}}]}"""
        val engine = MockEngine { request ->
            requestBody = (request.body as io.ktor.http.content.TextContent).text
            respond(aiBody, HttpStatusCode.OK)
        }
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { CacheDatabaseSql.Schema.create(it) }
        val store = CacheStore(driver)
        saveLibrarySeatBookings(store, "student-a",
            bookings = listOf(
                LibrarySeatBooking(
                    id = 9001,
                    roomName = "第一自习室（5层）",
                    seatNum = "042",
                    startEpochMillis = ms("2026-12-19T08:00"),
                    endEpochMillis = ms("2026-12-19T10:00"),
                    createdAtEpochMillis = ms("2026-12-18T20:00"),
                    status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
                ),
            ),
        )
        val repository = FlowerQuoteRepository(
            cache = store,
            apiKeyVault = MemoryVault(),
            client = HttpClient(engine) { expectSuccess = false },
            remoteUrls = emptyList(),
            nowMillis = { ms("2026-12-18T22:30") },
            today = { LocalDate(2026, 12, 18) },
        )
        try {
            assertTrue(repository.saveApiKey("sk-local-test", "https://api.deepseek.com/v1"))
            val prefs = AppPreferences(
                flowerQuotesEnabled = true,
                flowerAiEnabled = true,
                flowerAiProvider = "DEEPSEEK",
                flowerAiBaseUrl = "https://api.deepseek.com/v1",
                flowerAiModel = "deepseek-chat",
            )
            assertIs<FlowerGenerationResult.Failure>(repository.generate(prefs.copy(flowerAiEnabled = false), manual = false))
            assertEquals("", requestBody)
            for (manual in listOf(false, true)) {
                requestBody = ""
                assertIs<FlowerGenerationResult.Success>(repository.generate(prefs, manual))
                assertTrue("deepseek-chat" in requestBody)
                for (text in listOf("图书馆座位预约语境", "今晚已无课", "2026-12-19", "08:00", "第一自习室", "042", "libraryBuckets")) {
                    assertFalse(text in requestBody, text)
                }
            }

            val storedText = store.setting("flower.quotes.custom.payload").orEmpty()
            val stored = Json.parseToJsonElement(storedText).jsonObject
            assertEquals("3", stored.getValue("version").jsonPrimitive.content)
            val payload = parseFlowerQuotePayload(storedText)
            assertEquals(3, payload?.version)
            assertTrue(flowerQuoteLibraryBuckets(payload!!).isEmpty())
            for (privateValue in listOf("LIBRARY_MORNING", "LIBRARY_CHECKIN", "第一自习室", "模型伪造的提醒")) {
                assertFalse(privateValue in storedText, privateValue)
            }
            assertEquals(listOf("测试周末很轻松"), repository.state.value.custom[HomeIdleBucket.FREE_WEEKEND])
        } finally {
            driver.close()
        }
    }
}
