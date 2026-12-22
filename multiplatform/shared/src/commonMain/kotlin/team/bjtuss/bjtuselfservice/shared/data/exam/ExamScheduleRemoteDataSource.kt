package team.bjtuss.bjtuselfservice.shared.data.exam

import team.bjtuss.bjtuselfservice.shared.network.SchoolEndpoints

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import team.bjtuss.bjtuselfservice.shared.domain.exam.ExamSchedule
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpFailureKind
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.classifyFailure
import team.bjtuss.bjtuselfservice.shared.network.classifyNetworkFailure
import team.bjtuss.bjtuselfservice.shared.network.logClassifiedFailure
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain

private const val EXAM_URL = "https://aa.bjtu.edu.cn/examine/examplanstudent/stulist/"

enum class ExamScheduleRemoteFailure {
    NETWORK,
    TIMEOUT,
    RATE_LIMITED,
    ACCESS_BLOCKED,
    SESSION_EXPIRED,
    MALFORMED_RESPONSE,
}

class ExamScheduleRemoteException(
    val reason: ExamScheduleRemoteFailure,
) : Exception("Unable to refresh exams: ${reason.name}")

interface ExamScheduleRemoteDataSource {
    suspend fun fetchExams(): List<ExamSchedule>
}

class SchoolExamScheduleRemoteDataSource(
    private val transport: SchoolHttpTransport,
    private val requestDelayMillis: Long = 100,
) : ExamScheduleRemoteDataSource {
    override suspend fun fetchExams(): List<ExamSchedule> {
        val response = try {
            if (requestDelayMillis > 0) delay(requestDelayMillis)
            transport.execute(
                SchoolHttpRequest(
                    method = SchoolHttpMethod.GET,
                    url = EXAM_URL,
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
            logClassifiedFailure("ExamSchedule", EXAM_URL, null, kind, error)
            throw ExamScheduleRemoteException(kind.toExamScheduleRemoteFailure())
        }
        val failureKind = parseOffMain {
            response.classifyFailure(expectedOriginPrefix = SchoolEndpoints.AA_ORIGIN)
        }
        if (failureKind != null) {
            logClassifiedFailure("ExamSchedule", EXAM_URL, response, failureKind)
            throw ExamScheduleRemoteException(failureKind.toExamScheduleRemoteFailure())
        }
        return when (val parsed = parseOffMain { parseExamScheduleTable(response.bodyText()) }) {
            is ExamScheduleParseResult.Failure -> {
                logClassifiedFailure("ExamSchedule", EXAM_URL, response, SchoolHttpFailureKind.MALFORMED_RESPONSE)
                throw ExamScheduleRemoteException(ExamScheduleRemoteFailure.MALFORMED_RESPONSE)
            }
            is ExamScheduleParseResult.Success -> parsed.exams
        }
    }
}

private fun SchoolHttpFailureKind.toExamScheduleRemoteFailure(): ExamScheduleRemoteFailure = when (this) {
    SchoolHttpFailureKind.NETWORK -> ExamScheduleRemoteFailure.NETWORK
    SchoolHttpFailureKind.TIMEOUT -> ExamScheduleRemoteFailure.TIMEOUT
    SchoolHttpFailureKind.RATE_LIMITED -> ExamScheduleRemoteFailure.RATE_LIMITED
    SchoolHttpFailureKind.ACCESS_BLOCKED -> ExamScheduleRemoteFailure.ACCESS_BLOCKED
    SchoolHttpFailureKind.SESSION_EXPIRED -> ExamScheduleRemoteFailure.SESSION_EXPIRED
    SchoolHttpFailureKind.MALFORMED_RESPONSE -> ExamScheduleRemoteFailure.MALFORMED_RESPONSE
}
