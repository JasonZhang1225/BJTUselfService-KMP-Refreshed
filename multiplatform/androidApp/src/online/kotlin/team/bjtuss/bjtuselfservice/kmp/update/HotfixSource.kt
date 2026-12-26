package team.bjtuss.bjtuselfservice.kmp.update

import android.app.Application
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker

internal object HotfixSource {
    suspend fun initialRelease(@Suppress("UNUSED_PARAMETER") app: Application): AppUpdateChecker.Release? = null

    fun testPrefix(@Suppress("UNUSED_PARAMETER") release: AppUpdateChecker.Release): String? = null

    private val github = HotfixHttp(
        setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com"),
    )
    private val gitee = HotfixHttp(setOf("gitee.com", "gitee.com.cn", "foruda.gitee.com"))

    fun read(@Suppress("UNUSED_PARAMETER") app: Application, location: String, limit: Int): ByteArray {
        val http = when {
            location.startsWith("https://github.com/${AppUpdateChecker.REPO}/releases/download/") -> github
            location.startsWith("https://gitee.com/${AppUpdateChecker.GITEE_REPO}/releases/download/") -> gitee
            else -> throw IllegalArgumentException("Unexpected repository")
        }
        return http.read(location, limit)
    }
}
