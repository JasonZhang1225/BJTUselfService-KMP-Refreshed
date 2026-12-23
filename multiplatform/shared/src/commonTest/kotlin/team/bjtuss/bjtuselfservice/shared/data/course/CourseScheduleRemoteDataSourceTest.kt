package team.bjtuss.bjtuselfservice.shared.data.course

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.data.homework.SmartPlatformEndpoint
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport

class CourseScheduleRemoteDataSourceTest {
    @Test
    fun requestsCompleteSnapshotInOrder() = runBlocking {
        val transport = QueueTransport(
            mutableListOf(
                response(teacherTable()),
                response(scheduleTable(0, 0, currentCourseChild())),
                response(scheduleTable(1, 1, selectionCourseChild())),
                response("", finalUrl = "https://aa.bjtu.edu.cn/classroom/timeholdresult/room_view/?zc=8"),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport,
            requestDelayMillis = 0,
        ).fetchSchedule()

        assertEquals(2, snapshot.courses.size)
        assertEquals(8, snapshot.currentWeek)
        assertEquals(4, transport.requests.size)
        assertTrue(transport.requests[0].url.contains("absent_list"))
        assertTrue(transport.requests[1].url.contains("stuschedule"))
        assertTrue(transport.requests[2].url.contains("courseselecttask"))
        assertTrue(transport.requests[3].url.contains("room_view"))
    }

    @Test
    fun anyRedirectAwayFromAcademicSystemExpiresWholeSnapshot() {
        val error = assertFailsWith<CourseScheduleRemoteException> {
            runBlocking {
                SchoolCourseScheduleRemoteDataSource(
                    QueueTransport(
                        mutableListOf(
                            response(teacherTable()).copy(
                                finalUrl = "https://cas.bjtu.edu.cn/auth/login/",
                            ),
                        ),
                    ),
                    requestDelayMillis = 0,
                ).fetchSchedule()
            }
        }

        assertEquals(CourseScheduleRemoteFailure.SESSION_EXPIRED, error.reason)
        assertTrue("程序设计" !in error.toString())
    }

    @Test
    fun teacherPage404DegradesToEmbeddedTeachersInsteadOfFailing() = runBlocking {
        // 2026-12-14 aa 节点 404：教师页挂了不能拖垮课表快照（格子内嵌教师仍在）。
        val transport = QueueTransport(
            mutableListOf(
                SchoolHttpResponse(
                    statusCode = 404,
                    finalUrl = "https://aa.bjtu.edu.cn/course_selection/courseselectabsent/absent_list/",
                    headers = emptyMap(),
                    body = ByteArray(0),
                ),
                response(scheduleTable(0, 0, currentCourseChild())),
                response(scheduleTable(1, 1, selectionCourseChild())),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport,
            requestDelayMillis = 0,
        ).fetchSchedule()

        assertEquals(2, snapshot.courses.size)
        // 教师映射缺失：内嵌教师（张老师）仍可用；选课课表格子无内嵌教师，回退占位符。
        assertTrue(snapshot.courses.any { it.courseTeacher == "张老师" })
        assertTrue(snapshot.courses.any { it.courseTeacher == "?" })
        // 4 个请求：教师页 + 本学期 + 选课课表 + room_view 周数回退。
        assertEquals(4, transport.requests.size)
    }

    @Test
    fun teacherPageSessionExpiryStillFailsWholeSnapshot() = runBlocking {
        // 降级只针对 404/解析失败；会话失效必须原样上抛，否则用户看不到“重新登录”提示。
        val error = assertFailsWith<CourseScheduleRemoteException> {
            runBlocking {
                SchoolCourseScheduleRemoteDataSource(
                    QueueTransport(
                        mutableListOf(
                            response(teacherTable()).copy(
                                finalUrl = "https://aa.bjtu.edu.cn/client/login/",
                            ),
                        ),
                    ),
                    requestDelayMillis = 0,
                ).fetchSchedule()
            }
        }
        assertEquals(CourseScheduleRemoteFailure.SESSION_EXPIRED, error.reason)
    }

    @Test
    fun prefersTimeListWeekCodeAndSkipsRoomView() = runBlocking {
        val transport = QueueTransport(
            mutableListOf(
                response(teacherTable()),
                response(scheduleTable(0, 0, currentCourseChild())),
                response(scheduleTable(1, 1, selectionCourseChild())),
                response("<html></html>", finalUrl = "https://mis.bjtu.edu.cn/module/module/28/"),
                response(
                    """{"weekCode":"25"}""",
                    finalUrl = "http://123.121.147.7:88/ve/back/coursePlatform/course.shtml?method=getTimeList",
                ),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
            endpoint = SmartPlatformEndpoint.LegacyHttp,
        ).fetchSchedule()

        assertEquals(25, snapshot.currentWeek)
        assertEquals(2, snapshot.courses.size)
        assertTrue(transport.requests.any { "getTimeList" in it.url })
        assertFalse(transport.requests.any { it.url.contains("room_view") })
    }

    @Test
    fun fallsBackToRoomViewWhenTimeListIsUnusable() = runBlocking {
        val transport = QueueTransport(
            mutableListOf(
                response(teacherTable()),
                response(scheduleTable(0, 0, currentCourseChild())),
                response(scheduleTable(1, 1, selectionCourseChild())),
                response("<html></html>", finalUrl = "https://mis.bjtu.edu.cn/module/module/28/"),
                response(
                    "<html>login</html>",
                    finalUrl = "http://123.121.147.7:88/ve/back/coursePlatform/course.shtml?method=getTimeList",
                ),
                response("", finalUrl = "https://aa.bjtu.edu.cn/classroom/timeholdresult/room_view/?zc=8"),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
            endpoint = SmartPlatformEndpoint.LegacyHttp,
        ).fetchSchedule()

        assertEquals(8, snapshot.currentWeek)
        assertTrue(transport.requests.any { "getTimeList" in it.url })
        assertTrue(transport.requests.any { it.url.contains("room_view") })
    }

    @Test
    fun timeListFailureDoesNotFailTheScheduleSnapshot() = runBlocking {
        val transport = QueueTransport(
            mutableListOf(
                response(teacherTable()),
                response(scheduleTable(0, 0, currentCourseChild())),
                response(scheduleTable(1, 1, selectionCourseChild())),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
            endpoint = SmartPlatformEndpoint.LegacyHttp,
        ).fetchSchedule()

        assertEquals(2, snapshot.courses.size)
        assertEquals(0, snapshot.currentWeek)
        assertTrue(snapshot.selectionSchedule != null)
        assertEquals(1, snapshot.selectionSchedule?.courses?.size)
    }

    @Test
    fun distinguishes401Session403Waf429RateLimitAndTimeout() = runBlocking {
        val unauthorized = assertFailsWith<CourseScheduleRemoteException> {
            SchoolCourseScheduleRemoteDataSource(
                QueueTransport(
                    mutableListOf(
                        SchoolHttpResponse(401, "https://aa.bjtu.edu.cn/course_selection/courseselectabsent/absent_list/"),
                    ),
                ),
                requestDelayMillis = 0,
            ).fetchSchedule()
        }
        assertEquals(CourseScheduleRemoteFailure.SESSION_EXPIRED, unauthorized.reason)

        val blocked = assertFailsWith<CourseScheduleRemoteException> {
            SchoolCourseScheduleRemoteDataSource(
                QueueTransport(
                    mutableListOf(
                        response(teacherTable()),
                        SchoolHttpResponse(
                            403,
                            "https://aa.bjtu.edu.cn/course_selection/courseselect/stuschedule/",
                            body = "<html><title>403 Forbidden</title></html>".encodeToByteArray(),
                        ),
                    ),
                ),
                requestDelayMillis = 0,
            ).fetchSchedule()
        }
        assertEquals(CourseScheduleRemoteFailure.ACCESS_BLOCKED, blocked.reason)

        val rateLimited = assertFailsWith<CourseScheduleRemoteException> {
            SchoolCourseScheduleRemoteDataSource(
                QueueTransport(
                    mutableListOf(
                        response(teacherTable()),
                        SchoolHttpResponse(429, "https://aa.bjtu.edu.cn/course_selection/courseselect/stuschedule/"),
                    ),
                ),
                requestDelayMillis = 0,
            ).fetchSchedule()
        }
        assertEquals(CourseScheduleRemoteFailure.RATE_LIMITED, rateLimited.reason)
    }

    @Test
    fun closedSelectionScheduleFallsBackToNextSemesterStuscheduleWithoutFailing() = runBlocking {
        val currentHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-1 学期",
            links = listOf(
                "?xnxq=2026-2027-2-2" to "2026-2027-2 学期",
                "?xnxq=2026-2027-1-2" to "2026-2027-1 学期",
            ),
            tableHtml = scheduleTable(0, 0, currentCourseChild(id = "C100 [01]", name = "离散数学")),
        )
        val nextSemesterHtml = scheduleTable(
            slot = 1,
            day = 2,
            children = currentCourseChild(id = "M302 [01]", name = "算法设计与分析"),
        )
        val transport = QueueTransport(
            mutableListOf(
                response("<html><body>冲突查询已关闭：请耐心等待~</body></html>"),
                response(currentHtml),
                response(closedSelectionScheduleHtml()),
                response(nextSemesterHtml),
                response("", finalUrl = "https://aa.bjtu.edu.cn/classroom/timeholdresult/room_view/?zc=15"),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
        ).fetchSchedule()

        assertEquals(15, snapshot.currentWeek)
        assertEquals(2, snapshot.courses.size)
        val currentCourse = snapshot.courses.single { !it.isCurrentSemester }
        val selectionCourse = snapshot.courses.single { it.isCurrentSemester }
        assertEquals("离散数学", currentCourse.courseName)
        assertEquals("算法设计与分析", selectionCourse.courseName)
        assertEquals("张老师", selectionCourse.courseTeacher)
        assertEquals(null, snapshot.selectionSchedule)
        assertTrue(transport.requests.any { it.url.endsWith("/stuschedule/?xnxq=2026-2027-2-2") })
    }

    @Test
    fun closedSelectionScheduleWithLayoutTableStillFallsBackInsteadOfMalformed() = runBlocking {
        val currentHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-1 学期",
            links = listOf("?xnxq=2026-2027-2-2" to "2026-2027-2 学期"),
            tableHtml = scheduleTable(0, 0, currentCourseChild(id = "C100 [01]", name = "离散数学")),
        )
        val nextSemesterHtml = scheduleTable(
            slot = 1,
            day = 2,
            children = currentCourseChild(id = "M302 [01]", name = "算法设计与分析"),
        )
        val transport = QueueTransport(
            mutableListOf(
                response(teacherTable()),
                response(currentHtml),
                response(closedSelectionScheduleHtml(layoutTable = true)),
                response(nextSemesterHtml),
                response("", finalUrl = "https://aa.bjtu.edu.cn/classroom/timeholdresult/room_view/?zc=15"),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
        ).fetchSchedule()

        assertEquals(15, snapshot.currentWeek)
        assertEquals(2, snapshot.courses.size)
        assertEquals("算法设计与分析", snapshot.courses.single { it.isCurrentSemester }.courseName)
        assertEquals(null, snapshot.selectionSchedule)
    }

    @Test
    fun closedSelectionScheduleWithoutNextSemesterDegradesToCurrentScheduleOnly() = runBlocking {
        val currentHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-2 学期",
            links = listOf(
                "?xnxq=2026-2027-2-2" to "2026-2027-2 学期",
                "?xnxq=2026-2027-1-2" to "2026-2027-1 学期",
            ),
        )
        val transport = QueueTransport(
            mutableListOf(
                response("<html><body>冲突查询已关闭：请耐心等待~</body></html>"),
                response(currentHtml),
                response(closedSelectionScheduleHtml()),
                response("", finalUrl = "https://aa.bjtu.edu.cn/classroom/timeholdresult/room_view/?zc=5"),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
        ).fetchSchedule()

        assertEquals(5, snapshot.currentWeek)
        assertEquals(1, snapshot.courses.size)
        assertFalse(snapshot.courses.single().isCurrentSemester)
        assertEquals(4, transport.requests.size)
    }

    @Test
    fun closedSelectionScheduleFallbackFailureStillKeepsCurrentSchedule() = runBlocking {
        val currentHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-1 学期",
            links = listOf("?xnxq=2026-2027-2-2" to "2026-2027-2 学期"),
        )
        val transport = QueueTransport(
            mutableListOf(
                response(teacherTable()),
                response(currentHtml),
                response(closedSelectionScheduleHtml()),
                SchoolHttpResponse(404, "https://aa.bjtu.edu.cn/course_selection/courseselect/stuschedule/?xnxq=2026-2027-2-2"),
                response("", finalUrl = "https://aa.bjtu.edu.cn/classroom/timeholdresult/room_view/?zc=15"),
            ),
        )

        val snapshot = SchoolCourseScheduleRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
        ).fetchSchedule()

        assertEquals(1, snapshot.courses.size)
        assertEquals(15, snapshot.currentWeek)
    }

    @Test
    fun closedSelectionScheduleFallbackSessionExpiryStillPropagates() {
        val currentHtml = stuscheduleWithDropdown(
            activeSemester = "2026-2027-1 学期",
            links = listOf("?xnxq=2026-2027-2-2" to "2026-2027-2 学期"),
        )
        val error = assertFailsWith<CourseScheduleRemoteException> {
            runBlocking {
                SchoolCourseScheduleRemoteDataSource(
                    QueueTransport(
                        mutableListOf(
                            response(teacherTable()),
                            response(currentHtml),
                            response(closedSelectionScheduleHtml()),
                            response("", finalUrl = "https://sso.bjtu.edu.cn/sso/login"),
                        ),
                    ),
                    requestDelayMillis = 0,
                ).fetchSchedule()
            }
        }
        assertEquals(CourseScheduleRemoteFailure.SESSION_EXPIRED, error.reason)
    }

    @Test
    fun unrecognizedMissingTableOnSelectionScheduleStillFailsAsMalformed() {
        val error = assertFailsWith<CourseScheduleRemoteException> {
            runBlocking {
                SchoolCourseScheduleRemoteDataSource(
                    QueueTransport(
                        mutableListOf(
                            response(teacherTable()),
                            response(scheduleTable(0, 0, currentCourseChild())),
                            response("<html><body><main>unexpected layout without table</main></body></html>"),
                        ),
                    ),
                    requestDelayMillis = 0,
                ).fetchSchedule()
            }
        }
        assertEquals(CourseScheduleRemoteFailure.MALFORMED_RESPONSE, error.reason)
    }

    private class QueueTransport(
        private val responses: MutableList<SchoolHttpResponse>,
    ) : SchoolHttpTransport {
        val requests = mutableListOf<SchoolHttpRequest>()

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
            requests += request
            return responses.removeAt(0)
        }

        override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse =
            execute(request)

        override fun clearSession() = Unit
    }

    private fun response(
        html: String,
        finalUrl: String = "https://aa.bjtu.edu.cn/course_selection/",
    ) = SchoolHttpResponse(
        statusCode = 200,
        finalUrl = finalUrl,
        body = html.encodeToByteArray(),
    )
}
