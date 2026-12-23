package team.bjtuss.bjtuselfservice.shared.agent.remote

import team.bjtuss.bjtuselfservice.shared.AuthenticatedSession
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.cache.CacheStore
import team.bjtuss.bjtuselfservice.shared.security.AccountSecurityCoordinator

/** Only the four saved logins. Never read the MIS, Moodle session or API key vaults. */
internal class DevicePasswordAccounts(
    private val session: AuthenticatedSession,
    private val security: AccountSecurityCoordinator,
    private val cache: CacheStore,
) : PasswordAccounts {
    override val owner = session.profile.studentId
    override val work = session.accountWork

    override suspend fun read() = buildMap {
        for (site in PasswordSite.entries) {
            val (marker, vault) = when (site) {
                PasswordSite.ONLINE -> "phyvlab.configured" to security.phyVlabVault(owner)
                PasswordSite.LAB -> "physicslab.configured" to security.physicsLabVault(owner)
                PasswordSite.DEMO -> "phydemo.configured" to security.physicsDemoVault(owner)
                PasswordSite.CITEL -> "citel.remember" to security.citelVault(owner)
            }
            val configured = cache.metadata(owner, marker)
            if (configured == "false") continue
            val credentials = checkNotNull(vault).load()
            if (credentials == null && configured == "true") throw VaultProblem("有子账号暂时无法读取，请先检查本机安全存储。")
            if (credentials != null) {
                check(credentials.isValid)
                put(site, credentials)
            }
        }
    }

    override suspend fun restore(site: PasswordSite, expected: Credentials?, next: Credentials) {
        work?.checkActive()
        when (site) {
            PasswordSite.ONLINE -> checkNotNull(session.phyVlabAccountModel).restorePassword(expected, next)
            PasswordSite.LAB -> checkNotNull(session.physicsLabModel).restorePassword(expected, next)
            PasswordSite.DEMO -> checkNotNull(session.physicsDemoModel).restorePassword(expected, next)
            PasswordSite.CITEL -> checkNotNull(session.citelModel).restorePassword(expected, next)
        }
    }
}
