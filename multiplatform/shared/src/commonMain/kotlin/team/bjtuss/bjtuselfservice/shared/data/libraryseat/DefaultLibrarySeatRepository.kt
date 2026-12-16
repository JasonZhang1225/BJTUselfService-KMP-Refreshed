package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate
import kotlin.time.Instant

/**
 * 自习室座位仓库：会话失效时自动经 SSO → opac CAS → wfw 恢复一次并重试。
 *
 * 与 [team.bjtuss.bjtuselfservice.shared.data.library.DefaultLibraryRepository] 保持一致：
 * 只有 [LibrarySeatFailureKind.SESSION_EXPIRED] 会触发重登，且最多重试 1 次，避免死循环；
 * 网络超时等模糊异常不会重放写操作。
 */
class DefaultLibrarySeatRepository(
    private val remote: LibrarySeatRemoteDataSource,
    private val authenticator: LibrarySeatAuthenticator,
) : LibrarySeatRepository {

    override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot =
        retryOnSessionExpired { remote.fetchDaySnapshot(date) }

    override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
        retryOnSessionExpired { remote.fetchRoomGrid(roomId) }

    override suspend fun loadIndexSummary(): LibrarySeatIndexSummary =
        retryOnSessionExpired { remote.fetchIndexSummary() }

    override suspend fun loadRuleOverview(now: Instant): LibrarySeatRuleOverview =
        retryOnSessionExpired { remote.fetchRuleOverview(now) }

    override suspend fun submitReservation(
        roomId: Long,
        date: LocalDate,
        startTime: String,
        endTime: String,
        seatNum: String,
    ): LibrarySeatActionResult = retryOnSessionExpired {
        remote.submitReservation(roomId, date, startTime, endTime, seatNum)
    }

    override suspend fun cancelReservation(reserveId: Long): LibrarySeatActionResult =
        retryOnSessionExpired { remote.cancelReservation(reserveId) }

    override suspend fun leaveReservation(reserveId: Long): LibrarySeatActionResult =
        retryOnSessionExpired { remote.leaveReservation(reserveId) }

    override suspend fun signBackReservation(reserveId: Long): LibrarySeatActionResult =
        retryOnSessionExpired { remote.signBackReservation(reserveId) }

    override suspend fun signInReservation(reservation: LibrarySeatReservation): LibrarySeatActionResult =
        retryOnSessionExpired { remote.signInReservation(reservation) }

    private suspend fun <T> retryOnSessionExpired(block: suspend () -> T): T = try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: LibrarySeatException) {
        if (error.failure.kind != LibrarySeatFailureKind.SESSION_EXPIRED) throw error
        val loginFailure = authenticator.ensureSession()
        if (loginFailure != null) {
            throw LibrarySeatException(loginFailure, error)
        }
        block()
    }
}
