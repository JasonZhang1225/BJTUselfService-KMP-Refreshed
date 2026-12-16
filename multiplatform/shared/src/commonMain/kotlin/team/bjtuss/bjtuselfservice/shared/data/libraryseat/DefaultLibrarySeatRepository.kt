package team.bjtuss.bjtuselfservice.shared.data.libraryseat

import kotlinx.coroutines.CancellationException
import kotlinx.datetime.LocalDate

/**
 * 图书馆座位只读仓库：会话失效时自动经 SSO → opac CAS → wfw 恢复一次并重试。
 *
 * 与 [team.bjtuss.bjtuselfservice.shared.data.library.DefaultLibraryRepository] 保持一致：
 * 只有 [LibrarySeatFailureKind.SESSION_EXPIRED] 会触发重登，且最多重试 1 次，避免死循环。
 */
class DefaultLibrarySeatRepository(
    private val remote: LibrarySeatRemoteDataSource,
    private val authenticator: LibrarySeatAuthenticator,
) : LibrarySeatRepository {

    override suspend fun loadDaySnapshot(date: LocalDate): LibrarySeatDaySnapshot =
        retryOnSessionExpired { remote.fetchDaySnapshot(date) }

    override suspend fun loadRoomGrid(roomId: Long): LibrarySeatRoomGrid =
        retryOnSessionExpired { remote.fetchRoomGrid(roomId) }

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
