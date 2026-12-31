package team.bjtuss.bjtuselfservice.shared.data.homework

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.SchoolNetworkException
import team.bjtuss.bjtuselfservice.shared.domain.homework.Homework
import team.bjtuss.bjtuselfservice.shared.domain.homework.HomeworkAttachment
import team.bjtuss.bjtuselfservice.shared.files.FileContent

class HomeworkRemoteDataSourceTest {
    @Test
    fun boundsListAndScoreConcurrencyAtTwoWithoutChangingResultOrder() = runBlocking {
        val transport = ConcurrentHomeworkTransport()
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)

        val homework = remote.fetchHomework()

        assertEquals(
            listOf(
                "17-0", "17-1", "17-2",
                "18-0", "18-1", "18-2",
            ),
            homework.map(Homework::title),
        )
        assertEquals(2, transport.maxActiveListRequests)
        assertEquals(2, transport.maxActiveScoreRequests)
    }

    @Test
    fun initializesHttpsSessionAndFetchesThreeTaskTypes() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            smartResponse(homeworkList(101, "平时作业")),
            smartResponse(homeworkList(102, "课程设计")),
            smartResponse(homeworkList(103, "实验报告")),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)

        val homework = remote.fetchHomework()

        assertEquals(listOf(0, 1, 2), homework.map { it.homeworkType })
        assertTrue(transport.requests.all { it.url.startsWith("https://") })
        assertTrue(transport.requests.none { "123.121.147.7" in it.url })
        assertTrue(transport.requests.drop(2).any { it.headers["sessionid"] == "session-value" })
        val download = remote.attachmentDownloadUrl(101, 8)
        assertTrue(download.startsWith("https://bksycenter.bjtu.edu.cn/"))
        assertTrue("noteId=101" in download)
    }

    @Test
    fun macLegacyEndpointUsesOnlyAuthorizedHttpOriginAfterHttpsModule() = runBlocking {
        val transport = QueueTransport(
            legacyResponse("<html></html>"),
            legacyResponse("""{"sessionId":"session-value"}"""),
            legacyResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            legacyResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            legacyResponse(homeworkList(101, "平时作业")),
            legacyResponse(homeworkList(102, "课程设计")),
            legacyResponse(homeworkList(103, "实验报告")),
        )
        val remote = SchoolHomeworkRemoteDataSource(
            transport = transport,
            requestDelayMillis = 0,
            endpoint = SmartPlatformEndpoint.LegacyHttp,
        )

        assertEquals(3, remote.fetchHomework().size)
        assertEquals("https://mis.bjtu.edu.cn/module/module/28/", transport.requests.first().url)
        assertTrue(
            transport.requests.drop(1).all { request ->
                request.url.startsWith("http://123.121.147.7:88/ve/")
            },
        )
        assertTrue(transport.requests.drop(2).any { it.headers["sessionid"] == "session-value" })
        assertFalse(transport.requests.any { "123.121.147.7:1936" in it.url })
    }

    @Test
    fun expiredPortalStopsBeforeUploadAndFreshSessionCanSubmitOnce() = runBlocking {
        val transport = QueueTransport(
            // 主入口 403 后走本科平台备用入口，遇到登录页仍应触发会话恢复。
            SchoolHttpResponse(403, "https://mis.bjtu.edu.cn/module/module/28/"),
            SchoolHttpResponse(200, "https://bksy.bjtu.edu.cn/login_introduce_t.html"),
            SchoolHttpResponse(
                302,
                "https://bksycenter.bjtu.edu.cn/NoMasterJumpPage.aspx?URL=jwcZhjx&FPC=page:jwcZhjx",
                mapOf("Location" to listOf("https://bksycenter.bjtu.edu.cn/CommonLogin.aspx")),
            ),
            legacyResponse("<html></html>"),
            legacyResponse("""{"sessionId":"fresh"}"""),
            legacyResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            legacyResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            legacyResponse("""{"STATUS":"0","fileNameNoExt":"answer","fileExtName":"pdf","fileSize":"1","visitName":"visit"}"""),
            legacyResponse("""{"flag":"success"}"""),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, endpoint = SmartPlatformEndpoint.LegacyHttp)
        val files = listOf(FileContent("扫描件 22.54.pdf", "application/pdf", byteArrayOf(1)))

        val error = assertFailsWith<HomeworkRemoteException> { remote.submitHomework(homework(), "", files) }
        assertEquals(HomeworkRemoteFailure.SESSION_EXPIRED, error.reason)
        assertEquals(3, transport.requests.size)
        assertTrue("NoMasterJumpPage.aspx" in transport.requests.last().url)
        assertTrue(transport.requests.all { it.method == SchoolHttpMethod.GET })

        remote.submitHomework(homework(), "", files)
        assertEquals(1, transport.requests.count { it.multipartFiles.isNotEmpty() })
        assertEquals(1, transport.requests.count { "sendStuHomeWorks" in it.url })
        assertTrue(transport.requests.takeLast(2).all { it.headers["sessionid"] == "fresh" })
    }

    @Test
    fun refusesLegacyHttpRedirectBeforeSendingSecondRequest() {
        val transport = QueueTransport(
            SchoolHttpResponse(
                statusCode = 200,
                finalUrl = "https://mis.bjtu.edu.cn/module/module/28/",
                body = """<form id="redirect" action="http://123.121.147.7:88/ve/"></form>"""
                    .encodeToByteArray(),
            ),
        )

        val error = assertFailsWith<HomeworkRemoteException> {
            runBlocking {
                SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0).fetchHomework()
            }
        }

        assertEquals(HomeworkRemoteFailure.SECURE_CHANNEL_UNAVAILABLE, error.reason)
        assertEquals(1, transport.requests.size)
        assertFalse("123.121.147.7" in error.toString())
    }

    @Test
    fun stopsHandshakeAtPlainHttpRedirectAndReportsSecureChannelUnavailable() {
        val transport = QueueTransport(
            SchoolHttpResponse(
                statusCode = 302,
                finalUrl = "https://mis.bjtu.edu.cn/module/module/28/",
                headers = mapOf("Location" to listOf("http://123.121.147.7:88/oauth/api/user/thirdLogin")),
            ),
        )

        val error = assertFailsWith<HomeworkRemoteException> {
            runBlocking {
                SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0).fetchHomework()
            }
        }

        assertEquals(HomeworkRemoteFailure.SECURE_CHANNEL_UNAVAILABLE, error.reason)
        assertEquals(1, transport.requests.size)
        assertFalse(transport.requests.any { "123.121.147.7" in it.url })
    }

    @Test
    fun reportsMissingHttpsArticleEndpointAsSecureChannelUnavailable() {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            SchoolHttpResponse(
                statusCode = 404,
                finalUrl = "https://bksycenter.bjtu.edu.cn/ve/back/coursePlatform/message.shtml",
            ),
        )

        val error = assertFailsWith<HomeworkRemoteException> {
            runBlocking {
                SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0).fetchHomework()
            }
        }

        assertEquals(HomeworkRemoteFailure.SECURE_CHANNEL_UNAVAILABLE, error.reason)
        assertEquals(2, transport.requests.size)
    }

    @Test
    fun downloadsBothAttachmentKindsAndSubmitsMultipartWithoutLoggingFileData() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            smartBytes("teacher-file".encodeToByteArray(), "application/pdf"),
            smartResponse(
                """<div class="homeworkContent" onclick="download('/private/submitted','我的+作业.pdf','81')"></div>""",
            ),
            smartBytes("submitted-file".encodeToByteArray(), "application/pdf"),
            smartResponse(
                """{"STATUS":"0","fileNameNoExt":"answer","fileExtName":"pdf","fileSize":"11","visitName":"server-visit"}""",
            ),
            // 网页端提交成功回执是 {"flag":"success"}；只在 HTTP 200 上判成功是历史缺陷。
            smartResponse("""{"flag":"success"}"""),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)
        val homework = homework()
        val teacher = HomeworkAttachment(7, "教师模板.pdf", 12, "/private/teacher")

        val teacherFile = remote.downloadTeacherAttachment(homework.upId, teacher)
        val submitted = remote.fetchSubmittedAttachments(homework).single()
        val submittedFile = remote.downloadSubmittedAttachment(submitted)
        remote.submitHomework(
            homework = homework,
            content = "提交说明",
            files = listOf(FileContent("我的答案.pdf", "application/pdf", "answer-body".encodeToByteArray())),
        )

        assertEquals("teacher-file", teacherFile.bytes.decodeToString())
        assertEquals("submitted-file", submittedFile.bytes.decodeToString())
        val uploadRequest = transport.requests[7]
        assertEquals("POST", uploadRequest.method.name)
        // 学生走 homeworkUpload.shtml?noteId=<upId>；rpUpload.shtml 是老师端点，
        // 学生调用会得到「学生角色无权限上传」。
        assertTrue("homeworkUpload.shtml" in uploadRequest.url)
        assertFalse("rpUpload" in uploadRequest.url)
        assertTrue("noteId=101" in uploadRequest.url)
        assertEquals("file", uploadRequest.multipartFiles.single().fieldName)
        assertEquals("我的答案.pdf", uploadRequest.multipartFiles.single().fileName)
        assertEquals("application/pdf", uploadRequest.multipartFiles.single().contentType)
        assertEquals(mapOf("sessionid" to "session-value"), uploadRequest.headers)
        assertFalse("我的答案.pdf" in uploadRequest.toString())
        val submitRequest = transport.requests[8]
        assertEquals("%E6%8F%90%E4%BA%A4%E8%AF%B4%E6%98%8E", submitRequest.formFields["content"])
        assertTrue("sendStuHomeWorks" in submitRequest.url)
        // 服务端把 return_num 当整数解析，网页表单未初始化的 `{}` 会让提交失败并清掉旧记录。
        assertEquals("0", submitRequest.formFields["return_num"])
        assertEquals(mapOf("sessionid" to "session-value"), submitRequest.headers)
        assertFalse("提交说明" in submitRequest.toString())
        assertFalse("%E6%8F%90" in submitRequest.toString())
    }

    private fun initializedTransport(vararg receipts: SchoolHttpResponse) = QueueTransport(
        smartResponse("<html></html>"),
        smartResponse("""{"sessionId":"session-value"}"""),
        smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
        smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
        *receipts,
    )

    private fun successfulUpload() = smartResponse(
        """{"STATUS":"0","fileNameNoExt":"answer","fileExtName":"pdf","fileSize":"4","visitName":"server-visit"}""",
    )

    private suspend fun submitFailure(transport: SchoolHttpTransport): HomeworkRemoteException =
        assertFailsWith<HomeworkRemoteException> {
            SchoolHomeworkRemoteDataSource(transport).submitHomework(
                homework(), "提交说明", listOf(FileContent("答案.pdf", "application/pdf", byteArrayOf(1, 2, 3, 4))),
            )
        }

    @Test
    fun postRedirectIsAnUnconfirmedReceiptRatherThanAReasonToReplay() = runBlocking {
        for (code in listOf(301, 302, 303, 307, 308)) {
            val redirect = SchoolHttpResponse(
                statusCode = code,
                finalUrl = "https://bksycenter.bjtu.edu.cn/ve/",
                headers = mapOf("Location" to listOf("/ve/confirmation?private=hidden")),
            )
            for (upload in listOf(true, false)) {
                val transport = if (upload) initializedTransport(redirect) else initializedTransport(successfulUpload(), redirect)
                val failure = submitFailure(transport)
                assertEquals(HomeworkRemoteFailure.MALFORMED_RESPONSE, failure.reason)
                val stage = if (upload) "上传回执" else "提交回执"
                assertTrue(failure.receiptDiagnostic.orEmpty().startsWith("$stage HTTP $code"))
                assertFalse("hidden" in failure.receiptDiagnostic.orEmpty())
                assertEquals(if (upload) 1 else 2, transport.requests.count { it.method == SchoolHttpMethod.POST })
                assertFalse(transport.requests.any { "confirmation" in it.url })
            }
        }
    }

    @Test
    fun doesNotReplayAcceptedWritesAfterLosingEitherReceipt() = runBlocking {
        for (target in listOf("homeworkUpload.shtml", "sendStuHomeWorks")) {
            val server = initializedTransport(successfulUpload(), smartResponse("""{"flag":"success"}"""))
            val transport = object : SchoolHttpTransport by server {
                override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
                    val accepted = server.executeWithoutRedirects(request)
                    if (target in request.url) throw SchoolNetworkException("connection reset while reading receipt")
                    return accepted
                }
            }
            assertEquals(HomeworkRemoteFailure.NETWORK, submitFailure(transport).reason)
            assertEquals(1, server.requests.count { "homeworkUpload.shtml" in it.url })
            assertEquals(if (target == "sendStuHomeWorks") 1 else 0, server.requests.count { "sendStuHomeWorks" in it.url })
            assertTrue(server.requests.filter { it.method == SchoolHttpMethod.POST }.none { it.retryable })
        }
    }

    @Test
    fun uploadRecognizesUtf8AndLegacyGbkRejectionsWithoutSubmitting() = runBlocking {
        val message = "上传文件类型不支持，请更换文件！"
        val gbk = byteArrayOf(
            -55, -49, -76, -85, -50, -60, -68, -2, -64, -32, -48, -51, -78, -69, -42, -89,
            -77, -42, -93, -84, -57, -21, -72, -4, -69, -69, -50, -60, -68, -2, -93, -95,
        )
        for (response in listOf(
            smartResponse(message),
            smartBytes(gbk, "text/plain; charset=GBK"),
            smartBytes(gbk, "text/plain"),
        )) {
            val transport = initializedTransport(response)
            val failure = submitFailure(transport)
            assertEquals(HomeworkRemoteFailure.SUBMIT_REJECTED, failure.reason)
            assertEquals(message, failure.message)
            assertTrue(transport.requests.none { "sendStuHomeWorks" in it.url })
        }
    }

    @Test
    fun malformedReceiptsReportStageWithoutEchoingSensitiveContent() = runBlocking {
        val html = smartBytes("<html>private 上传文件类型不支持</html>".encodeToByteArray(), "text/html; charset=utf-8")
        val uploadFailure = submitFailure(initializedTransport(html))
        assertEquals(HomeworkRemoteFailure.MALFORMED_RESPONSE, uploadFailure.reason)
        val upload = uploadFailure.receiptDiagnostic.orEmpty()
        assertTrue("上传回执" in upload && "HTTP 200" in upload && "Content-Type=text/html" in upload)
        assertFalse("private" in upload)

        val badJson = smartResponse("""{"flag":"private","private-key":"private-value"}""")
        val submitFailure = submitFailure(initializedTransport(successfulUpload(), badJson))
        assertEquals(HomeworkRemoteFailure.MALFORMED_RESPONSE, submitFailure.reason)
        val submit = submitFailure.receiptDiagnostic.orEmpty()
        assertTrue("提交回执" in submit && "keys=[flag]" in submit)
        assertFalse("private" in submit)
    }

    @Test
    fun doesNotRetryUploadAfterTimeout() = runBlocking {
        val transport = TimeoutFirstRequestTransport(
            "homeworkUpload.shtml",
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)

        val error = assertFailsWith<HomeworkRemoteException> {
            remote.submitHomework(
                homework = homework(),
                content = "提交说明",
                files = listOf(FileContent("答案.pdf", "application/pdf", byteArrayOf(1, 2, 3, 4))),
            )
        }

        assertEquals(HomeworkRemoteFailure.TIMEOUT, error.reason)
        assertEquals(1, transport.requests.count { "homeworkUpload.shtml" in it.url })
        assertEquals(0, transport.requests.count { "sendStuHomeWorks" in it.url })
    }

    @Test
    fun doesNotRetrySubmitAfterTimeout() = runBlocking {
        val transport = TimeoutFirstRequestTransport(
            "sendStuHomeWorks",
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            smartResponse(
                """{"STATUS":"0","fileNameNoExt":"answer","fileExtName":"pdf","fileSize":"4","visitName":"server-visit"}""",
            ),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)

        val error = assertFailsWith<HomeworkRemoteException> {
            remote.submitHomework(
                homework = homework(),
                content = "提交说明",
                files = listOf(FileContent("答案.pdf", "application/pdf", byteArrayOf(1, 2, 3, 4))),
            )
        }

        assertEquals(HomeworkRemoteFailure.TIMEOUT, error.reason)
        assertEquals(1, transport.requests.count { "homeworkUpload.shtml" in it.url })
        assertEquals(1, transport.requests.count { "sendStuHomeWorks" in it.url })
    }

    @Test
    fun rejectsUploadWhenReceiptStatusIsNotZero() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            // 老师端点/非法扩展名的真实回执形状。
            smartResponse("""{"STATUS":"2","MSG":"学生角色无权限上传"}"""),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)

        val error = assertFailsWith<HomeworkRemoteException> {
            remote.submitHomework(
                homework = homework(),
                content = "提交说明",
                files = listOf(FileContent("答案.pdf", "application/pdf", byteArrayOf(1))),
            )
        }

        assertEquals(HomeworkRemoteFailure.SUBMIT_REJECTED, error.reason)
        assertEquals("学生角色无权限上传", error.message)
    }

    @Test
    fun rejectsSubmitWhenServerFlagIsNotSuccess() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            smartResponse(
                """{"STATUS":"0","fileNameNoExt":"answer","fileExtName":"pdf","fileSize":"11","visitName":"server-visit"}""",
            ),
            // `return_num` 取错值时服务端的真实回执：提交未生效。
            smartResponse("""{"flag":"bad"}"""),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)

        val error = assertFailsWith<HomeworkRemoteException> {
            remote.submitHomework(
                homework = homework(),
                content = "提交说明",
                files = listOf(FileContent("答案.pdf", "application/pdf", byteArrayOf(1))),
            )
        }

        assertEquals(HomeworkRemoteFailure.MALFORMED_RESPONSE, error.reason)
    }

    @Test
    fun classifiesStatusMessageUploadResponseAsSessionExpired() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            smartResponse("""{"STATUS":"1","MSG":"会话结束，请重新登录"}"""),
        )
        val remote = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0)

        val error = assertFailsWith<HomeworkRemoteException> {
            remote.submitHomework(
                homework = homework(),
                content = "提交说明",
                files = listOf(FileContent("答案.pdf", "application/pdf", byteArrayOf(1))),
            )
        }

        assertEquals(HomeworkRemoteFailure.SESSION_EXPIRED, error.reason)
    }

    @Test
    fun reportsMalformedHomeworkListSoTheRepositoryCanKeepItsCache() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}"""),
            smartResponse("""{"STATUS":"0","courseList":[{"id":17,"name":"程序设计","teacher_id":28}]}"""),
            smartResponse("<html>login</html>"),
            smartResponse(homeworkList(102, "课程设计")),
            smartResponse("""{"STATUS":"5","message":"系统异常"}"""),
        )

        val error = assertFailsWith<HomeworkRemoteException> {
            SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0).fetchHomework()
        }

        assertEquals(HomeworkRemoteFailure.MALFORMED_RESPONSE, error.reason)
    }

    @Test
    fun emptySemesterYieldsEmptyHomeworkWithoutCourseRequests() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            smartResponse("""{"STATUS":"0","result":[]}"""),
        )

        val homework = SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0).fetchHomework()

        assertEquals(emptyList(), homework)
        assertTrue(transport.requests.none { "getCourseList" in it.url || "getHomeWorkList" in it.url })
    }

    @Test
    fun refusesApiRedirectBeforeSendingSessionHeaderOffOrigin() = runBlocking {
        val transport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            SchoolHttpResponse(
                statusCode = 302,
                finalUrl = "https://bksycenter.bjtu.edu.cn/ve/back/coursePlatform/course.shtml",
                headers = mapOf("Location" to listOf("https://evil.example/collect")),
            ),
        )

        val error = assertFailsWith<HomeworkRemoteException> {
            SchoolHomeworkRemoteDataSource(transport, requestDelayMillis = 0).fetchHomework()
        }

        assertEquals(HomeworkRemoteFailure.SESSION_EXPIRED, error.reason)
        assertEquals(3, transport.requests.size)
        assertTrue(transport.requests.none { "evil.example" in it.url })
        assertTrue(transport.requests.last().headers.containsKey("sessionid"))
    }

    @Test
    fun classifies401403429AndTimeoutInsteadOfSwallowingAsNetwork() = runBlocking {
        // 401 必须判 SESSION_EXPIRED 并清空内部初始化标记，不能被吞成 NETWORK
        val unauthorizedTransport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            SchoolHttpResponse(401, "https://bksycenter.bjtu.edu.cn/ve/back/rp/common/teachCalendar.shtml"),
        )
        val unauthorized = assertFailsWith<HomeworkRemoteException> {
            SchoolHomeworkRemoteDataSource(unauthorizedTransport, requestDelayMillis = 0).fetchHomework()
        }
        assertEquals(HomeworkRemoteFailure.SESSION_EXPIRED, unauthorized.reason)

        // 403 WAF 拦截判 ACCESS_BLOCKED
        val wafTransport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            SchoolHttpResponse(
                403,
                "https://bksycenter.bjtu.edu.cn/ve/back/rp/common/teachCalendar.shtml",
                body = "<html><title>403 Forbidden</title></html>".encodeToByteArray(),
            ),
        )
        val waf = assertFailsWith<HomeworkRemoteException> {
            SchoolHomeworkRemoteDataSource(wafTransport, requestDelayMillis = 0).fetchHomework()
        }
        assertEquals(HomeworkRemoteFailure.ACCESS_BLOCKED, waf.reason)

        // 429 频控判 RATE_LIMITED
        val limitedTransport = QueueTransport(
            smartResponse("<html></html>"),
            smartResponse("""{"sessionId":"session-value"}"""),
            SchoolHttpResponse(429, "https://bksycenter.bjtu.edu.cn/ve/back/rp/common/teachCalendar.shtml"),
        )
        val limited = assertFailsWith<HomeworkRemoteException> {
            SchoolHomeworkRemoteDataSource(limitedTransport, requestDelayMillis = 0).fetchHomework()
        }
        assertEquals(HomeworkRemoteFailure.RATE_LIMITED, limited.reason)

        // 超时异常判 TIMEOUT
        val timeoutTransport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
                throw SchoolNetworkException("timed out", io.ktor.client.network.sockets.SocketTimeoutException("read timeout"))
            }
            override fun clearSession() = Unit
        }
        val timeout = assertFailsWith<HomeworkRemoteException> {
            SchoolHomeworkRemoteDataSource(timeoutTransport, requestDelayMillis = 0).fetchHomework()
        }
        assertEquals(HomeworkRemoteFailure.TIMEOUT, timeout.reason)
    }

    private class QueueTransport(vararg responses: SchoolHttpResponse) : SchoolHttpTransport {
        private val queue = responses.toMutableList()
        val requests = mutableListOf<SchoolHttpRequest>()

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
            requests += request
            return queue.removeFirst()
        }

        override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse =
            execute(request)

        override fun clearSession() = Unit
    }

    /** 第一次命中 [target] 的请求抛超时异常；之后按队列正常返回。 */
    private class TimeoutFirstRequestTransport(
        private val target: String,
        vararg responses: SchoolHttpResponse,
    ) : SchoolHttpTransport {
        private val queue = responses.toMutableList()
        val requests = mutableListOf<SchoolHttpRequest>()
        private var timedOut = 0

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
            requests += request
            if (target in request.url && timedOut == 0) {
                timedOut += 1
                throw SchoolNetworkException(
                    "synthetic timeout",
                    io.ktor.client.network.sockets.SocketTimeoutException("read timeout"),
                )
            }
            return queue.removeFirst()
        }

        override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse =
            execute(request)

        override fun clearSession() = Unit
    }

    private inner class ConcurrentHomeworkTransport : SchoolHttpTransport {
        var activeListRequests = 0
        var maxActiveListRequests = 0
        var activeScoreRequests = 0
        var maxActiveScoreRequests = 0

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = when {
            request.url == "https://mis.bjtu.edu.cn/module/module/28/" -> smartResponse("<html></html>")
            "message.shtml" in request.url -> smartResponse("""{"sessionId":"session-value"}""")
            "teachCalendar.shtml" in request.url ->
                smartResponse("""{"STATUS":"0","result":[{"xqCode":"2026-1"}]}""")
            "course.shtml" in request.url -> smartResponse(
                """{"STATUS":"0","courseList":[""" +
                    """{"id":17,"name":"课程17","teacher_id":28},""" +
                    """{"id":18,"name":"课程18","teacher_id":29}]}""",
            )
            "homeWork.shtml" in request.url -> {
                activeListRequests += 1
                maxActiveListRequests = maxOf(maxActiveListRequests, activeListRequests)
                delay(20)
                val courseId = request.url.queryInt("cId")
                val homeworkType = request.url.queryInt("subType")
                activeListRequests -= 1
                smartResponse(
                    """{"STATUS":"0","courseNoteList":[{"id":${courseId * 10 + homeworkType},""" +
                        """"course_id":$courseId,"course_name":"课程$courseId","title":"$courseId-$homeworkType",""" +
                        """"end_time":"2026-08-01 20:00","subStatus":"已提交","scoreId":1}]}""",
                )
            }
            "courseWorkInfo.shtml" in request.url -> {
                activeScoreRequests += 1
                maxActiveScoreRequests = maxOf(maxActiveScoreRequests, activeScoreRequests)
                delay(20)
                activeScoreRequests -= 1
                smartResponse("""<input id="oldScore" value="95">""")
            }
            else -> error("Unexpected request")
        }

        override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse =
            execute(request)

        override fun clearSession() = Unit
    }

    private fun smartResponse(body: String) = SchoolHttpResponse(
        statusCode = 200,
        finalUrl = "https://bksycenter.bjtu.edu.cn/ve/",
        body = body.encodeToByteArray(),
    )

    private fun String.queryInt(name: String): Int = substringAfter("$name=")
        .substringBefore('&')
        .toInt()

    private fun legacyResponse(body: String) = SchoolHttpResponse(
        statusCode = 200,
        finalUrl = "http://123.121.147.7:88/ve/",
        body = body.encodeToByteArray(),
    )

    private fun smartBytes(bytes: ByteArray, contentType: String) = SchoolHttpResponse(
        statusCode = 200,
        finalUrl = "https://bksycenter.bjtu.edu.cn/ve/download",
        headers = mapOf("Content-Type" to listOf(contentType)),
        body = bytes,
    )

    private fun homeworkList(id: Int, title: String) = """{
      "STATUS":"0","courseNoteList":[{
        "id":$id,"course_id":17,"course_name":"程序设计","title":"$title",
        "end_time":"2026-08-01 20:00","subStatus":"未提交","scoreId":0
      }]
    }""".trimIndent()

    private fun homework() = Homework(
        id = 1,
        upId = 101,
        idSnId = 201,
        score = "95",
        userId = 301,
        courseId = 17,
        courseName = "程序设计",
        title = "综合作业",
        content = "要求",
        createDate = "2026-07-01 08:00",
        endTime = "2026-08-01 20:00",
        openDate = "2026-07-01 09:00",
        status = 1,
        submitCount = 1,
        allCount = 30,
        subStatus = "已提交",
        scoreId = 1,
        homeworkType = 0,
    )
}
