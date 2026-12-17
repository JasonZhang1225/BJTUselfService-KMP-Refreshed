package team.bjtuss.bjtuselfservice.shared.feature.settings

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.PhyVlabAccountModel
import team.bjtuss.bjtuselfservice.shared.runtime.inAccount

internal enum class GuideSite(val id: String, val title: String, val description: String) {
    ONLINE("phyvlab", "物理在线", "登录后可同步作业、截止时间和作业详情。"),
    LAB("physicslab", "物理实验", "登录后可同步物理实验课程和实验安排。"),
    DEMO("phydemo", "演示实验", "登录后可查询演示实验预约和实验安排。"),
    CITEL("citel", "CITEL", "登录后可同步书面作业、编程练习和截止时间。"),
}

private const val NAVIGATION_GUIDE_SEEN = "accountGuide.navigation.seen"

/** 四站按原规则逐个询问，最后的导航引导按 MIS 账号只展示一次。 */
internal class IndependentAccountGuide(private val cache: CacheStore, private val accountScope: String) {
    private var pending by mutableStateOf<List<GuideSite>?>(null)
    private var navigationPending by mutableStateOf(false)
    val initialized get() = pending != null
    val current get() = pending?.firstOrNull()
    val showNavigation get() = pending?.isEmpty() == true && navigationPending
    val blocking get() = !initialized || current != null || showNavigation

    private fun key(site: GuideSite) = "accountGuide.hidden." + site.id

    suspend fun initialize(configured: suspend () -> Set<GuideSite>) {
        if (initialized) return
        val (sites, needsNavigation) = try {
            withContext(Dispatchers.Default) {
                val existing = configured()
                val sites = GuideSite.entries.filter { it !in existing && cache.metadata(accountScope, key(it)) != "true" }
                sites to (cache.metadata(accountScope, NAVIGATION_GUIDE_SEEN) != "true")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 无法判断是否已配置时不打扰用户，下次启动重新读取。
            emptyList<GuideSite>() to false
        }
        if (!initialized) {
            navigationPending = needsNavigation
            pending = sites
        }
    }

    fun advance(site: GuideSite, neverShow: Boolean = false): Boolean {
        if (site != current) return false
        if (neverShow) {
            try {
                cache.putMetadata(accountScope, key(site), "true")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                return false
            }
        }
        pending = pending.orEmpty().drop(1)
        return true
    }

    fun skipAll(site: GuideSite) {
        if (site != current) return
        navigationPending = false
        pending = emptyList()
    }

    fun finishNavigation() {
        if (!showNavigation) return
        try {
            cache.putMetadata(accountScope, NAVIGATION_GUIDE_SEEN, "true")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // 标记写入失败也允许进入首页，下次登录可重新提示。
        }
        navigationPending = false
    }
}

/** 只恢复本地配置，不依赖同步结果；已配置但手动关闭的功能也不再提示。 */
internal suspend fun AuthenticatedSession.configuredGuideSites(): Set<GuideSite> = accountWork.inAccount {
    phyVlabAccountModel?.initialize()
    physicsLabModel?.initialize()
    physicsDemoModel?.initialize()
    citelModel?.initialize()
    buildSet {
        if (phyVlabAccountModel?.state?.value?.configured != false) add(GuideSite.ONLINE)
        if (physicsLabModel?.state?.value?.configured != false) add(GuideSite.LAB)
        if (physicsDemoModel?.state?.value?.configured != false) add(GuideSite.DEMO)
        if (citelModel?.state?.value?.configured != false) add(GuideSite.CITEL)
    }
}

internal sealed interface GuideLoginResult {
    data object Saved : GuideLoginResult
    class Failed(val message: String?) : GuideLoginResult
    class Captcha(val account: Credentials) : GuideLoginResult
}

internal suspend fun AuthenticatedSession.loginFromGuide(site: GuideSite, account: Credentials): GuideLoginResult {
    fun result(saved: Boolean, error: String?) =
        if (saved) GuideLoginResult.Saved else GuideLoginResult.Failed(error)
    return when (site) {
        GuideSite.ONLINE -> with(checkNotNull(phyVlabAccountModel)) {
            when (val outcome = configureOrRequireCaptcha(account.username, account.password)) {
                PhyVlabAccountModel.ConfigureOutcome.Saved -> GuideLoginResult.Saved
                PhyVlabAccountModel.ConfigureOutcome.Failed -> GuideLoginResult.Failed(state.value.message)
                is PhyVlabAccountModel.ConfigureOutcome.CaptchaRequired -> GuideLoginResult.Captcha(outcome.credentials)
            }
        }
        GuideSite.LAB -> with(checkNotNull(physicsLabModel)) {
            result(configureFromGuide(account), state.value.message)
        }
        GuideSite.DEMO -> with(checkNotNull(physicsDemoModel)) {
            result(configure(account.username, account.password), state.value.message)
        }
        GuideSite.CITEL -> with(checkNotNull(citelModel)) {
            result(configureFromGuide(account), state.value.message)
        }
    }
}

internal fun AuthenticatedSession.enableGuideSite(site: GuideSite): Boolean {
    when (site) {
        GuideSite.ONLINE -> settingsModel.setPhyVlabEnabled(true)
        GuideSite.LAB -> settingsModel.setPhysicsLabEnabled(true)
        GuideSite.DEMO -> return true // 演示实验在 configure 中自行启用。
        GuideSite.CITEL -> settingsModel.setCitelEnabled(true)
    }
    return !settingsModel.state.value.saveFailed
}
