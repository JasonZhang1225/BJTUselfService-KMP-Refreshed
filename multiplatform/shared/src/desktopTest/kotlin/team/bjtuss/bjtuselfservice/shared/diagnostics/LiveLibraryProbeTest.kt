package team.bjtuss.bjtuselfservice.shared.diagnostics

import java.io.File
import kotlin.test.Test
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.data.library.DefaultLibraryRepository
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryLoginProtocol
import team.bjtuss.bjtuselfservice.shared.data.library.SchoolLibraryRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.network.KtorSchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.createSchoolHttpTransport

/**
 * 图书馆真实链路诊断（仅手动运行，默认跳过）：
 * ```
 * BJTU_LIVE_LIBRARY_PROBE=1 ./gradlew :shared:desktopTest --tests '*LiveLibraryProbeTest' --rerun
 * ```
 * 复用生产代码 `LibraryLoginProtocol` + `DefaultLibraryRepository`，只输出成功/失败分类、
 * 借阅条数与字段是否可解析；不输出凭据、Cookie、姓名或学号。
 */
class LiveLibraryProbeTest {

    @Test
    fun probeLibraryRepositoryOnRealServer() = runBlocking<Unit> {
        assumeTrue("设置 BJTU_LIVE_LIBRARY_PROBE=1 后运行", System.getenv("BJTU_LIVE_LIBRARY_PROBE") == "1")
        val credentials = loadCredentials()
        val transport = createSchoolHttpTransport()
        try {
            val protocol = LibraryLoginProtocol(transport, credentialsProvider = { credentials })
            val failure = protocol.ensureSession()
            println("[probe] ensureSession failure=${failure?.kind}")
            check(failure == null) { "图书馆登录失败，kind=${failure?.kind}" }
            val repository = DefaultLibraryRepository(SchoolLibraryRemoteDataSource(transport), protocol)
            runCatching { repository.loadUser() }
                .onSuccess {
                    println("[probe] user ok cardStatus=${it.cardStatus} group=${it.userGroupName} " +
                        "overdue=${it.expiredBookCount}")
                }
                .onFailure { println("[probe] user fail kind=${(it as? Exception)?.message}") }
            runCatching { repository.loadLoans() }
                .onSuccess { println("[probe] loans count=${it.loans.size} total=${it.total}") }
                .onFailure { println("[probe] loans fail ${it::class.simpleName}") }
            runCatching { repository.loadHistory() }
                .onSuccess { println("[probe] history count=${it.loans.size} total=${it.total}") }
                .onFailure { println("[probe] history fail ${it::class.simpleName}") }
        } finally {
            runCatching { transport.clearSession() }
            (transport as? KtorSchoolHttpTransport)?.close()
        }
    }

    private fun loadCredentials(): Credentials {
        val text = File(System.getenv("BJTU_MIS_SECRET") ?: "../../MisSecret.env").readText()
        fun field(name: String) = Regex("""(?m)^$name=(\S+)""").find(text)!!.groupValues[1].trim('"', '\'')
        return Credentials(field("MIS_USERNAME"), field("MIS_PASSWORD"))
    }
}
