package team.bjtuss.bjtuselfservice.shared.feature.libraryseat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.toInstant
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.DEFAULT_BJTU_SEAT_SLOTS
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatActionResult
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatConfig
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatDaySnapshot
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatIndexSummary
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRepository
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservation
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatReservationStatus
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomGrid
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatRoomOverview
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotAvailability
import team.bjtuss.bjtuselfservice.shared.data.libraryseat.LibrarySeatSlotStats
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

/**
 * 主页面写操作结果居中弹窗（AppleAlert 回退外观）的离屏渲染验收：
 * 预约/签到/暂离/退座/取消的成功与失败结果统一使用同一个 [LibrarySeatResultDialog]，
 * 这里用真实的「不可再次签到」失败场景产出浅色与深色渲染图。
 */
class LibrarySeatFeedbackRenderTest {

    @Test
    fun resultDialogRendersCenteredForLightAndDark() {
        listOf(
            Triple("seat-result-dialog-light", false, "sunflower"),
            Triple("seat-result-dialog-dark", true, "bjtublue"),
        ).forEach { (name, dark, paletteId) ->
            val failureMessage = "您存在未签退座位，不可再次签到。"
            val model = buildFailureModel(failureMessage)
            renderScene(name, dark, paletteId) {
                LibrarySeatWorkspace(
                    model = model,
                    expanded = false,
                    onOpenExternalUrl = {},
                )
            }
        }
    }

    private fun buildFailureModel(failureMessage: String): LibrarySeatModel {
        val now = LocalDateTime(2026, 12, 17, 9, 0).toInstant(SchoolTimeZone)
        val clock = object : Clock { override fun now(): Instant = now }
        val slots = DEFAULT_BJTU_SEAT_SLOTS
        val reservation = LibrarySeatReservation(
            id = 9001L,
            roomId = 12L,
            roomName = "第一自习室（5层）",
            seatNum = "096",
            today = "2026-12-17",
            startTimeEpochMillis = LocalDateTime(2026, 12, 17, 8, 0).toInstant(SchoolTimeZone).toEpochMilliseconds(),
            endTimeEpochMillis = LocalDateTime(2026, 12, 17, 23, 55).toInstant(SchoolTimeZone).toEpochMilliseconds(),
            expireTimeEpochMillis = LocalDateTime(2026, 12, 17, 8, 20).toInstant(SchoolTimeZone).toEpochMilliseconds(),
            status = LibrarySeatReservationStatus.WAIT_CHECK_IN,
        )
        val repo = object : LibrarySeatRepository {
            override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot {
                fun stats(available: Int, wait: Int, inUse: Int) = LibrarySeatSlotStats(
                    slot = slots[0],
                    capacity = 207,
                    availability = LibrarySeatSlotAvailability.OPEN,
                    availableCount = available,
                    waitCheckInCount = wait,
                    checkedInCount = inUse,
                )
                val room = LibrarySeatRoomOverview(
                    id = 12L,
                    name = "第一自习室（5层）",
                    capacity = 207,
                    curUsedCount = 87,
                    slotStats = listOf(stats(120, 32, 48), stats(86, 44, 70), stats(65, 29, 108)),
                )
                return LibrarySeatDaySnapshot(
                    date = date,
                    slots = slots,
                    rooms = listOf(room),
                    maxAdvanceDays = 1,
                    fetchedAtEpochSeconds = now.epochSeconds,
                )
            }

            override suspend fun loadIndexSummary(): LibrarySeatIndexSummary = LibrarySeatIndexSummary(
                currentReservations = listOf(reservation),
                seatConfig = LibrarySeatConfig(),
            )

            override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
                LibrarySeatRoomGrid(roomId = roomId, seatNums = emptyList())

            override suspend fun signInReservation(reservation: LibrarySeatReservation): LibrarySeatActionResult =
                LibrarySeatActionResult(false, failureMessage)
        }
        val model = LibrarySeatModel(repo, clock = clock)
        runBlocking {
            model.initialize()
            model.signInReservation(reservation)
        }
        return model
    }

    private fun renderScene(
        name: String,
        dark: Boolean,
        paletteId: String,
        content: @androidx.compose.runtime.Composable () -> Unit,
    ) = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(
            width = 780,
            height = 1620,
            density = Density(2f, 1f),
            coroutineContext = Dispatchers.Unconfined,
        ) {
            PlatformAppTheme(
                useDarkTheme = dark,
                dynamicColorEnabled = false,
                paletteId = paletteId,
                pureBlack = false,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background),
                ) {
                    content()
                }
            }
        }
        try {
            repeat(30) { index ->
                scene.render(1_000_000_000L + index * 20_000_000L).close()
            }
            val image = scene.render(3_000_000_000L)
            try {
                val data = image.encodeToData(EncodedImageFormat.PNG)
                    ?: error("无法编码反馈弹窗渲染图 $name")
                try {
                    val file = File("build/reports/library-seat-ui/$name.png")
                        .apply {
                            parentFile.mkdirs()
                            writeBytes(data.bytes)
                        }
                    assertTrue(file.length() > 10_000L, "反馈弹窗渲染图 $name 过小：${file.length()} bytes")
                } finally {
                    data.close()
                }
            } finally {
                image.close()
            }
        } finally {
            scene.close()
        }
    }
}
