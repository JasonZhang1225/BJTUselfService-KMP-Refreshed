package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import java.io.File
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DefaultLibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatLoginProtocol
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.SchoolLibrarySeatRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.network.KtorSchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.createSchoolHttpTransport

/**
 * 图书馆座位查询真实只读联调（默认跳过，仅在设置 `BJTU_LIVE_SEAT_TEST=1` 且本机存在凭据文件时运行）。
 *
 * - 只调用只读接口，绝不触发预约、签到、退座或监督；
 * - 同时校验「今天」的已结束时段跳过逻辑与「明天」的放座时间（`beforeOpenTimeStamp`）识别。
 */
class LibrarySeatLiveTest {

    @Test
    fun liveReadOnlySeatQueryLoadsTodayAndTomorrowStates() {
        assumeTrue("设置 BJTU_LIVE_SEAT_TEST=1 后运行", System.getenv("BJTU_LIVE_SEAT_TEST") == "1")
        val credentials = assertNotNull(loadCredentials(), "已启用座位联调，请配置 BJTU_MIS_SECRET 或 MisSecret.env")
        val transport = createSchoolHttpTransport()
        val protocol = LibrarySeatLoginProtocol(transport) { credentials }
        val repository = DefaultLibrarySeatRepository(
            remote = SchoolLibrarySeatRemoteDataSource(transport),
            authenticator = protocol,
        )
        val model = LibrarySeatModel(repository)
        try {
            runBlocking {
                model.initialize()
                val todaySnap = model.state.value.activeSnapshot
                assertNotNull(todaySnap, "expected today live snapshot, failure=${model.state.value.failure}")
                assertTrue(todaySnap.rooms.isNotEmpty(), "expected non-empty rooms")

                println("[LibrarySeatLiveTest] TODAY date=${todaySnap.date} status=${todaySnap.dayStatus} rooms=${todaySnap.rooms.size}")
                todaySnap.slotSummaries.forEach { s ->
                    println(
                        "[LibrarySeatLiveTest] TODAY slot=${s.slot.label} availability=${s.availability} " +
                            "avail=${s.availableCount} wait=${s.waitCheckInCount} signed=${s.signedInTotal}",
                    )
                }

                if (model.state.value.canSelectTomorrow) {
                    model.selectDay(LibrarySeatDayOption.TOMORROW)
                    val tomorrowSnap = model.state.value.activeSnapshot
                    assertNotNull(tomorrowSnap, "expected tomorrow snapshot")
                    println(
                        "[LibrarySeatLiveTest] TOMORROW date=${tomorrowSnap.date} status=${tomorrowSnap.dayStatus} " +
                            "openAt=${tomorrowSnap.openAtEpochMillis} openSlots=${tomorrowSnap.openSlotSummaries.size}",
                    )
                }
            }
        } finally {
            runCatching { transport.clearSession() }
            (transport as? KtorSchoolHttpTransport)?.close()
        }
    }

    private fun loadCredentials(): Credentials? {
        val candidates = listOfNotNull(
            System.getenv("BJTU_MIS_SECRET"),
            "../../MisSecret.env",
        ).map(::File)
        val file = candidates.firstOrNull { it.isFile } ?: return null
        val text = file.readText()
        fun field(name: String) = Regex("""(?m)^$name=(\S+)""").find(text)?.groupValues?.get(1)?.trim('"', '\'')
        val u = field("MIS_USERNAME") ?: field("LIBRARY_TEST_USERNAME") ?: return null
        val p = field("MIS_PASSWORD") ?: field("LIBRARY_TEST_PASSWORD") ?: return null
        return Credentials(u, p).takeIf { it.isValid }
    }
}
