package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Application
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

internal object HotfixSource {
    suspend fun initialRelease(@Suppress("UNUSED_PARAMETER") app: Application): AppUpdateChecker.Release? = null

    fun testPrefix(@Suppress("UNUSED_PARAMETER") release: AppUpdateChecker.Release): String? = null

    private val http = HotfixHttp(
        setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com", "gitee.com", "gitee.com.cn"),
    )

    fun read(@Suppress("UNUSED_PARAMETER") app: Application, location: String, limit: Int) =
        http.read(location, limit)
}
