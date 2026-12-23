package team.bjtuss.bjtuselfservice.shared.data.grade

import team.bjtuss.bjtuselfservice.shared.network.SchoolEndpoints

import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import team.bjtuss.bjtuselfservice.shared.domain.grade.Grade
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpFailureKind
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.classifyFailure
import team.bjtuss.bjtuselfservice.shared.network.classifyNetworkFailure
import team.bjtuss.bjtuselfservice.shared.network.logClassifiedFailure
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain

private const val AA_GRADE_URL =
    "https://aa.bjtu.edu.cn/score/scores/stu/view/?page=1&perpage=500&ctype="

enum class GradeRemoteFailure {
    NETWORK,
    TIMEOUT,
    RATE_LIMITED,
    ACCESS_BLOCKED,
    SESSION_EXPIRED,
    MALFORMED_RESPONSE,
}

class GradeRemoteException(
    val reason: GradeRemoteFailure,
) : Exception("Unable to refresh grades: ${reason.name}")

interface GradeRemoteDataSource {
    suspend fun fetchGrades(): List<Grade>
}

/**
 * 复用登录 transport 的 Cookie 会话。两类成绩必须全部成功，避免半份快照覆盖完整缓存。
 */
class SchoolGradeRemoteDataSource(
    private val transport: SchoolHttpTransport,
    private val requestDelayMillis: Long = 100,
) : GradeRemoteDataSource {
    override suspend fun fetchGrades(): List<Grade> {
        val allGrades = mutableListOf<Grade>()
        listOf("ln", "lr").forEach { courseType ->
            if (requestDelayMillis > 0) delay(requestDelayMillis)
            val url = AA_GRADE_URL + courseType
            val response = try {
                transport.execute(
                    SchoolHttpRequest(
                        method = SchoolHttpMethod.GET,
                        url = url,
                        headers = mapOf(
                            "Host" to "aa.bjtu.edu.cn",
                            "Referer" to SchoolEndpoints.AA_HOME_URL,
                        ),
                    ),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val kind = error.classifyNetworkFailure()
                logClassifiedFailure("Grade", url, null, kind, error)
                throw GradeRemoteException(kind.toGradeRemoteFailure())
            }
            val failureKind = parseOffMain {
                response.classifyFailure(expectedOriginPrefix = SchoolEndpoints.AA_ORIGIN)
            }
            if (failureKind != null) {
                logClassifiedFailure("Grade", url, response, failureKind)
                throw GradeRemoteException(failureKind.toGradeRemoteFailure())
            }
            when (val parsed = parseOffMain { parseGradeTable(response.bodyText()) }) {
                is GradeTableParseResult.Failure -> {
                    logClassifiedFailure("Grade", url, response, SchoolHttpFailureKind.MALFORMED_RESPONSE)
                    throw GradeRemoteException(GradeRemoteFailure.MALFORMED_RESPONSE)
                }
                is GradeTableParseResult.Success -> allGrades += parsed.grades
            }
        }
        return allGrades.distinctBy { grade ->
            Triple(grade.courseName, grade.courseScore, grade.courseCredits)
        }
    }
}

internal fun SchoolHttpFailureKind.toGradeRemoteFailure(): GradeRemoteFailure = when (this) {
    SchoolHttpFailureKind.NETWORK -> GradeRemoteFailure.NETWORK
    SchoolHttpFailureKind.TIMEOUT -> GradeRemoteFailure.TIMEOUT
    SchoolHttpFailureKind.RATE_LIMITED -> GradeRemoteFailure.RATE_LIMITED
    SchoolHttpFailureKind.ACCESS_BLOCKED -> GradeRemoteFailure.ACCESS_BLOCKED
    SchoolHttpFailureKind.SESSION_EXPIRED -> GradeRemoteFailure.SESSION_EXPIRED
    SchoolHttpFailureKind.MALFORMED_RESPONSE -> GradeRemoteFailure.MALFORMED_RESPONSE
}
