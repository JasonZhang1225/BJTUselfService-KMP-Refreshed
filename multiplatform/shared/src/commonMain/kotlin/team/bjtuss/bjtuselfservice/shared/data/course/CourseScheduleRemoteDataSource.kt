package team.bjtuss.bjtuselfservice.shared.data.course

import team.bjtuss.bjtuselfservice.shared.network.SchoolEndpoints

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import team.bjtuss.bjtuselfservice.shared.data.homework.SmartPlatformEndpoint
import team.bjtuss.bjtuselfservice.shared.data.homework.openSmartPlatform
import team.bjtuss.bjtuselfservice.shared.domain.calendar.ParsedSelectionSchedule
import team.bjtuss.bjtuselfservice.shared.domain.course.Course
import team.bjtuss.bjtuselfservice.shared.logging.AppLog
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpFailureKind
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.classifyFailure
import team.bjtuss.bjtuselfservice.shared.network.classifyNetworkFailure
import team.bjtuss.bjtuselfservice.shared.network.logClassifiedFailure
import team.bjtuss.bjtuselfservice.shared.network.parseOffMain

private const val TEACHER_URL =
    "https://aa.bjtu.edu.cn/course_selection/courseselectabsent/absent_list/"
private const val CURRENT_SCHEDULE_URL =
    "https://aa.bjtu.edu.cn/course_selection/courseselect/stuschedule/"
private const val SELECTION_SCHEDULE_URL =
    "https://aa.bjtu.edu.cn/course_selection/courseselecttask/schedule/"
private const val TIME_LIST_PATH = "/ve/back/coursePlatform/course.shtml"

data class RemoteCourseScheduleSnapshot(
    val courses: List<Course>,
    val currentWeek: Int,
    val selectionSchedule: ParsedSelectionSchedule? = null,
)

enum class CourseScheduleRemoteFailure {
    NETWORK,
    TIMEOUT,
    RATE_LIMITED,
    ACCESS_BLOCKED,
    SESSION_EXPIRED,
    MALFORMED_RESPONSE,
}

class CourseScheduleRemoteException(
    val reason: CourseScheduleRemoteFailure,
) : Exception("Unable to refresh course schedule: ${reason.name}")

interface CourseScheduleRemoteDataSource {
    suspend fun fetchSchedule(): RemoteCourseScheduleSnapshot
}

class SchoolCourseScheduleRemoteDataSource(
    private val transport: SchoolHttpTransport,
    private val requestDelayMillis: Long = 100,
    private val endpoint: SmartPlatformEndpoint? = null,
) : CourseScheduleRemoteDataSource {
    override suspend fun fetchSchedule(): RemoteCourseScheduleSnapshot {
        // 2026-12-14：aa 部分节点把课表路径 404（闸门已带 404 退避，此处处理残余失败）。
        // 教师映射页失败可降级——课表格子内嵌教师（i 节点）通常仍在，缺映射只回退“?”；
        // 两张课表页都失败才让整张快照失败。
        val teachers = fetchTeacherMapOrNull()

        val currentResponse = request(CURRENT_SCHEDULE_URL)
        val currentHtml = currentResponse.bodyText()
        val currentCourses = parseOffMain {
            parseSchedule(
                html = currentHtml,
                isSelectionSchedule = false,
                teachers = teachers,
            )
        }
        val selectionResponse = request(SELECTION_SCHEDULE_URL)
        val selectionHtml = selectionResponse.bodyText()
        val (selectionCourses, selectionSchedule) = parseSelectionOrFallback(
            currentHtml = currentHtml,
            selectionHtml = selectionHtml,
            teachers = teachers,
        )

        return RemoteCourseScheduleSnapshot(
            courses = (currentCourses + selectionCourses).distinctBy { course ->
                listOf(
                    course.courseId,
                    course.courseLocationIndex.toString(),
                    course.courseTime,
                    course.coursePlace,
                    course.isCurrentSemester.toString(),
                ).joinToString("\u0000")
            },
            currentWeek = resolveCurrentWeek(),
            selectionSchedule = selectionSchedule,
        )
    }

    /**
     * 教师映射尽力而为：404（节点故障）或解析失败返回空映射，不拦快照；
     * 只有会话失效仍按原样上抛（降级不能掩盖需要重新登录的事实）。
     */
    private suspend fun fetchTeacherMapOrNull(): Map<String, String> = try {
        val teacherResponse = request(TEACHER_URL)
        when (val parsed = parseOffMain { parseTeacherTable(teacherResponse.bodyText()) }) {
            is TeacherTableParseResult.Failure -> emptyMap()
            is TeacherTableParseResult.Success -> parsed.teachersByCourse
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: CourseScheduleRemoteException) {
        if (error.reason == CourseScheduleRemoteFailure.SESSION_EXPIRED) throw error
        emptyMap()
    } catch (_: Exception) {
        emptyMap()
    }

    /**
     * 与 1.7.0 对齐：优先智慧教学 `getTimeList.weekCode`；失败再回退教务
     * `room_view?zc=`。取周失败不得让整张课表快照失败。
     */
    private suspend fun resolveCurrentWeek(): Int {
        val fromTimeList = fetchTimeListWeek()
        if (fromTimeList in TEACHING_WEEK_RANGE) return fromTimeList
        return fetchRoomViewWeek()
    }

    private suspend fun fetchTimeListWeek(): Int {
        val smart = endpoint ?: return 0
        return try {
            landOnSmartPlatform(smart)
            val response = executeSoft(
                SchoolHttpRequest(
                    method = SchoolHttpMethod.GET,
                    url = smart.apiUrl(
                        TIME_LIST_PATH,
                        linkedMapOf("method" to "getTimeList"),
                    ),
                    headers = mapOf(
                        "Accept" to "application/json, text/javascript, */*; q=0.01",
                        "Referer" to smart.apiOrigin,
                        "X-Requested-With" to "XMLHttpRequest",
                    ),
                ),
            ) ?: return 0
            if (response.statusCode !in 200..299) return 0
            if (!smart.acceptsApiUrl(response.finalUrl)) return 0
            parseCurrentWeekFromTimeList(response.bodyText())
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            0
        }
    }

    private suspend fun landOnSmartPlatform(smart: SmartPlatformEndpoint) {
        try {
            smart.openSmartPlatform(allowUnparsedModulePage = true) { request ->
                executeHandshakeSoft(request) ?: throw IllegalStateException("Smart-platform handshake unavailable")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // 当前周仍保留教务 room_view 回退。
        }
    }

    private suspend fun fetchRoomViewWeek(): Int = try {
        parseCurrentWeekFromUrl(request(SchoolEndpoints.ROOM_VIEW_URL).finalUrl)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        0
    }

    private suspend fun request(url: String) = try {
        if (requestDelayMillis > 0) delay(requestDelayMillis)
        transport.execute(
            SchoolHttpRequest(
                method = SchoolHttpMethod.GET,
                url = url,
                headers = mapOf(
                    "Host" to "aa.bjtu.edu.cn",
                    "Referer" to SchoolEndpoints.AA_HOME_URL,
                ),
            ),
        ).also { response ->
            val failureKind = parseOffMain {
                response.classifyFailure(expectedOriginPrefix = SchoolEndpoints.AA_ORIGIN)
            }
            if (failureKind != null) {
                logClassifiedFailure("CourseSchedule", url, response, failureKind)
                throw CourseScheduleRemoteException(failureKind.toCourseScheduleRemoteFailure())
            }
        }
    } catch (error: CancellationException) {
        throw error
    } catch (error: CourseScheduleRemoteException) {
        throw error
    } catch (error: Exception) {
        val kind = error.classifyNetworkFailure()
        logClassifiedFailure("CourseSchedule", url, null, kind, error)
        throw CourseScheduleRemoteException(kind.toCourseScheduleRemoteFailure())
    }

    private suspend fun executeSoft(request: SchoolHttpRequest) = try {
        if (requestDelayMillis > 0) delay(requestDelayMillis)
        transport.execute(request)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    private suspend fun executeHandshakeSoft(request: SchoolHttpRequest) = try {
        if (requestDelayMillis > 0) delay(requestDelayMillis)
        transport.executeWithoutRedirects(request)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    /**
     * 选课课表在选课轮次关闭期间会返回 HTTP 200 的「选课课表已关闭：请耐心等待~」（无表格）。
     * 该状态不是页面结构变化：优先从本学期课表页头下拉读取下一学期 `?xnxq=` 课表作为选课课表兜底，
     * 尚无下一学期或兜底非会话失败时优雅降级为空列表，不阻断本学期课表与当前周同步。
     */
    private suspend fun parseSelectionOrFallback(
        currentHtml: String,
        selectionHtml: String,
        teachers: Map<String, String>,
    ): Pair<List<Course>, ParsedSelectionSchedule?> {
        val parsed = parseOffMain {
            parseCourseScheduleTable(
                html = selectionHtml,
                isSelectionSchedule = true,
                teachersByCourse = teachers,
            )
        }
        return when (parsed) {
            is CourseScheduleTableParseResult.Success -> {
                val selectionSchedule = parseOffMain {
                    parseSelectionScheduleDocument(
                        html = selectionHtml,
                        teachersByCourse = teachers,
                        sourceUrl = SELECTION_SCHEDULE_URL,
                    )
                }
                parsed.courses to selectionSchedule
            }
            is CourseScheduleTableParseResult.Failure -> {
                // 关闭页可能带导航/页头等布局 table，导致解析先报 MALFORMED_GRID；文本判定对任意 Failure 都生效。
                val closed = parseOffMain { isSelectionScheduleClosedPage(selectionHtml) }
                if (!closed) malformed()
                AppLog.d("CourseSchedule", "Selection schedule is closed; attempting next-semester stuschedule fallback")
                val fallbackCourses = fetchNextSemesterFallbackCourses(currentHtml, teachers)
                fallbackCourses to null
            }
        }
    }

    private suspend fun fetchNextSemesterFallbackCourses(
        currentHtml: String,
        teachers: Map<String, String>,
    ): List<Course> {
        val nextXnxq = parseOffMain { parseNextSemesterScheduleXnxq(currentHtml) } ?: return emptyList()
        return try {
            val response = request("$CURRENT_SCHEDULE_URL?xnxq=$nextXnxq")
            val nextHtml = response.bodyText()
            when (
                val parsed = parseOffMain {
                    parseCourseScheduleTable(
                        html = nextHtml,
                        isSelectionSchedule = true,
                        teachersByCourse = teachers,
                        useSelectionCellLayout = false,
                    )
                }
            ) {
                is CourseScheduleTableParseResult.Success -> parsed.courses
                is CourseScheduleTableParseResult.Failure -> emptyList()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: CourseScheduleRemoteException) {
            if (error.reason == CourseScheduleRemoteFailure.SESSION_EXPIRED) throw error
            emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseSchedule(
        html: String,
        isSelectionSchedule: Boolean,
        teachers: Map<String, String>,
    ): List<Course> = when (
        val parsed = parseCourseScheduleTable(html, isSelectionSchedule, teachers)
    ) {
        is CourseScheduleTableParseResult.Failure -> malformed()
        is CourseScheduleTableParseResult.Success -> parsed.courses
    }

    private fun malformed(): Nothing =
        throw CourseScheduleRemoteException(CourseScheduleRemoteFailure.MALFORMED_RESPONSE)
}

private fun SchoolHttpFailureKind.toCourseScheduleRemoteFailure(): CourseScheduleRemoteFailure = when (this) {
    SchoolHttpFailureKind.NETWORK -> CourseScheduleRemoteFailure.NETWORK
    SchoolHttpFailureKind.TIMEOUT -> CourseScheduleRemoteFailure.TIMEOUT
    SchoolHttpFailureKind.RATE_LIMITED -> CourseScheduleRemoteFailure.RATE_LIMITED
    SchoolHttpFailureKind.ACCESS_BLOCKED -> CourseScheduleRemoteFailure.ACCESS_BLOCKED
    SchoolHttpFailureKind.SESSION_EXPIRED -> CourseScheduleRemoteFailure.SESSION_EXPIRED
    SchoolHttpFailureKind.MALFORMED_RESPONSE -> CourseScheduleRemoteFailure.MALFORMED_RESPONSE
}
