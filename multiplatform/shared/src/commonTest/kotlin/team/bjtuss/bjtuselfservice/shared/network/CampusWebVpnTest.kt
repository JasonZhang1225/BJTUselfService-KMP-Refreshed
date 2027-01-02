package team.bjtuss.bjtuselfservice.shared.network

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.data.moodle.MoodleAssignmentFailure
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabRemoteException
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabRemoteFailure
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabSessionProtocol
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabSessionResult
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.SchoolPhyVlabRemoteDataSource
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabActivity
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabAttachment
import team.bjtuss.bjtuselfservice.shared.feature.phydemo.PhysicsDemoFailure
import team.bjtuss.bjtuselfservice.shared.feature.phydemo.PhysicsDemoRemote
import team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLabFailure
import team.bjtuss.bjtuselfservice.shared.feature.physicslab.PhysicsLabRemote
import team.bjtuss.bjtuselfservice.shared.feature.phyvlab.phyVlabCaptchaHtml
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CampusWebVpnTest {

    @Test
    fun urlMappingAllowsOnlyThreePhysicsSystemsAndRejectsTraversalOrForeignHosts() {
        val wlsyMapped = CampusWebVpn.toWebVpnUrl("http://wlsy.bjtu.edu.cn/Student/Teach/Course/CourseResult.aspx?a=1")
        assertEquals("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/Student/Teach/Course/CourseResult.aspx?a=1", wlsyMapped)
        assertEquals(
            "http://wlsy.bjtu.edu.cn/Student/Teach/Course/CourseResult.aspx?a=1",
            CampusWebVpn.fromWebVpnUrl(wlsyMapped!!),
        )
        assertEquals(
            "http://wlsy.bjtu.edu.cn/Notice/Index.aspx",
            CampusWebVpn.fromWebVpnUrl("${CampusWebVpn.PHYSICS_LAB_PATH}/Notice/Index.aspx"),
        )

        val demoMapped = CampusWebVpn.toWebVpnUrl("https://physpace.bjtu.edu.cn:8089/phydemo/appointment/")
        assertEquals("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/appointment/", demoMapped)
        assertEquals(
            "https://physpace.bjtu.edu.cn:8089/phydemo/appointment/",
            CampusWebVpn.fromWebVpnUrl("${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/appointment/"),
        )

        val vlabMapped = CampusWebVpn.toWebVpnUrl("https://phyvlab.bjtu.edu.cn/my/courses.php")
        assertEquals("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/my/courses.php", vlabMapped)
        assertEquals(
            "https://phyvlab.bjtu.edu.cn/my/courses.php",
            CampusWebVpn.fromWebVpnUrl(vlabMapped!!),
        )

        // 非物理域名、备用 IP、错误端口、错误路径与路径穿越全部拒绝
        assertNull(CampusWebVpn.toWebVpnUrl("https://aa.bjtu.edu.cn/"))
        assertNull(CampusWebVpn.toWebVpnUrl("http://59.64.5.228/"))
        assertNull(CampusWebVpn.toWebVpnUrl("https://physpace.bjtu.edu.cn:8089/other/"))
        assertNull(CampusWebVpn.toWebVpnUrl("https://phyvlab.bjtu.edu.cn:8443/login/index.php"))
        assertNull(CampusWebVpn.toWebVpnUrl("https://wlsy.bjtu.edu.cn/"))
        assertNull(CampusWebVpn.toWebVpnUrl("https://user:pass@phyvlab.bjtu.edu.cn/"))
        assertNull(CampusWebVpn.toWebVpnUrl("https://phyvlab.bjtu.edu.cn/../admin"))
        assertNull(CampusWebVpn.toWebVpnUrl("https://phyvlab.bjtu.edu.cn/%2e%2e/admin"))
        assertNull(CampusWebVpn.toWebVpnUrl("https://evil.example/"))
        assertNull(CampusWebVpn.fromWebVpnUrl("https://webvpn.bjtu.edu.cn/http/other/"))
        assertNull(CampusWebVpn.fromWebVpnUrl("${CampusWebVpn.PHYSICS_DEMO_PATH}/other/"))
    }

    @Test
    fun requestAllowlistRestrictsMethodsAndPaths() {
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "${CampusWebVpn.ORIGIN}/")))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "${CampusWebVpn.ORIGIN}/login")))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "${CampusWebVpn.ORIGIN}/set-fingerprint?fingerprint=abc")))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.POST, CampusWebVpn.SSO_LOGIN_URL)))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.POST, "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/")))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/Student/Teach/Course/CourseResult.aspx")))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.POST, "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/login")))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/appointment/")))
        assertTrue(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.POST, "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/login/index.php")))

        assertFalse(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.POST, "${CampusWebVpn.ORIGIN}/login")))
        assertFalse(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.POST, "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/Student/Teach/Course/CourseResult.aspx")))
        assertFalse(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "${CampusWebVpn.ORIGIN}/https/deadbeef/")))
        assertFalse(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/../login")))
        assertFalse(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "http://webvpn.bjtu.edu.cn/")))
        assertFalse(CampusWebVpn.isAllowedWebVpnRequest(SchoolHttpRequest(SchoolHttpMethod.GET, "https://webvpn.bjtu.edu.cn:8443/")))
    }

    @Test
    fun rewriteResponseHandlesHeadersHtmlAndSkipsPluginFileBytes() {
        val html = """
            <form action="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/"></form>
            <form action="${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/login"></form>
            <a href="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/course/view.php?id=1">课程</a>
            <script>var u = "https:\/\/webvpn.bjtu.edu.cn\/https\/77726476706e69737468656265737421e0ff588a2b316a1e7c029db9d6502720e8e4db\/mod\/assign\/view.php?id=2";</script>
        """.trimIndent()
        val rewritten = CampusWebVpn.rewriteResponse(
            requestUrl = "https://phyvlab.bjtu.edu.cn/my/courses.php",
            response = SchoolHttpResponse(
                statusCode = 200,
                finalUrl = "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/my/courses.php",
                headers = mapOf(
                    "Content-Type" to listOf("text/html; charset=utf-8"),
                    "Location" to listOf("${CampusWebVpn.PHYSICS_LAB_PATH}/Notice/Index.aspx"),
                ),
                body = html.encodeToByteArray(),
            ),
        )
        assertEquals("https://phyvlab.bjtu.edu.cn/my/courses.php", rewritten.finalUrl)
        assertEquals("http://wlsy.bjtu.edu.cn/Notice/Index.aspx", rewritten.header("Location"))
        val body = rewritten.bodyText()
        assertTrue("""action="http://wlsy.bjtu.edu.cn/"""" in body)
        assertTrue("""action="https://physpace.bjtu.edu.cn:8089/phydemo/login"""" in body)
        assertTrue("""href="https://phyvlab.bjtu.edu.cn/course/view.php?id=1"""" in body)
        assertTrue("""https:\/\/phyvlab.bjtu.edu.cn\/mod\/assign\/view.php?id=2""" in body)

        // 附件路径绝不改写字节（即使 Content-Type 是 text/html）
        val rawAttachment = """<a href="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/x">raw</a>"""
        val attachmentResponse = CampusWebVpn.rewriteResponse(
            requestUrl = "https://phyvlab.bjtu.edu.cn/pluginfile.php/12/report.html",
            response = SchoolHttpResponse(
                statusCode = 200,
                finalUrl = "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/pluginfile.php/12/report.html",
                headers = mapOf("Content-Type" to listOf("text/html")),
                body = rawAttachment.encodeToByteArray(),
            ),
        )
        assertEquals(rawAttachment, attachmentResponse.bodyText())

        // 出站头部仅改写允许的 Origin/Referer，剥离无关来源
        val outHeaders = CampusWebVpn.rewriteOutgoingHeaders(
            mapOf(
                "Origin" to "https://phyvlab.bjtu.edu.cn",
                "Referer" to "https://physpace.bjtu.edu.cn:8089/phydemo/login",
                "Accept" to "text/html",
            ),
        )
        assertEquals(CampusWebVpn.ORIGIN, outHeaders["Origin"])
        assertEquals("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/login", outHeaders["Referer"])
        assertEquals("text/html", outHeaders["Accept"])
        val stripped = CampusWebVpn.rewriteOutgoingHeaders(
            mapOf("Origin" to "https://other.example", "Referer" to "https://other.example/secret"),
        )
        assertFalse("Origin" in stripped)
        assertFalse("Referer" in stripped)
    }

    @Test
    fun mfaDetectionIgnoresHiddenTokenCodeAndFlagsVisibleSmsChallenges() {
        val normalSsoHtml = """
            <form id="loginForm" action="${CampusWebVpn.WEBVPN_SSO_PATH}/sso/login" method="post">
              <input type="text" name="username" value="">
              <input type="password" name="password" value="">
              <input type="hidden" name="flowId" value="flow-1">
              <input type="hidden" name="tokenCode" value="">
              <input type="hidden" name="captcha" value="">
            </form>
        """.trimIndent()
        assertFalse(CampusWebVpn.looksLikeMfaChallenge(normalSsoHtml))

        val visibleOtpHtml = """
            <form id="loginForm"><input type="text" name="tokenCode" placeholder="动态口令"></form>
        """.trimIndent()
        assertTrue(CampusWebVpn.looksLikeMfaChallenge(visibleOtpHtml))
        assertTrue(CampusWebVpn.looksLikeMfaChallenge("<html><body>请输入短信验证码</body></html>"))
    }

    @Test
    fun concurrentEnsureAuthenticatedLogsInOnceAndReusesPortalSession() = runBlocking {
        val enteredPost = CompletableDeferred<Unit>()
        val releasePost = CompletableDeferred<Unit>()
        val fake = FakeWebVpnTransport().apply {
            onSsoPost = {
                enteredPost.complete(Unit)
                releasePost.await()
            }
        }
        val session = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )

        val first = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        enteredPost.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        val third = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        releasePost.complete(Unit)
        val results = listOf(first, second, third).awaitAll()
        assertTrue(results.all { it is CampusWebVpnAuthResult.Ready })
        assertEquals(1, fake.ssoPostCount)

        // 再次调用复用已登录门户，不重复提交密码
        assertEquals(CampusWebVpnAuthResult.Ready, session.ensureAuthenticated())
        assertEquals(1, fake.ssoPostCount)
    }

    @Test
    fun concurrentEnsureAuthenticatedShares503FailureWithoutReplayingAndAllowsLaterRetry() = runBlocking {
        val enteredPost = CompletableDeferred<Unit>()
        val releasePost = CompletableDeferred<Unit>()
        val fake = FakeWebVpnTransport().apply {
            ssoPostStatus = 503
            onSsoPost = {
                if (!enteredPost.isCompleted) {
                    enteredPost.complete(Unit)
                    releasePost.await()
                }
            }
        }
        val session = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )

        val first = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        enteredPost.await()
        val second = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        val third = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        releasePost.complete(Unit)
        val results = listOf(first, second, third).awaitAll()
        assertTrue(results.all { it == CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.SERVICE_ERROR) })
        assertEquals(1, fake.ssoPostCount)

        // 后续新一轮用户重试不被永久锁存，服务端恢复后可正常登录。
        fake.ssoPostStatus = null
        assertEquals(CampusWebVpnAuthResult.Ready, session.ensureAuthenticated())
        assertEquals(2, fake.ssoPostCount)
    }

    @Test
    fun physicsLabHttpErrorDoesNotFallbackWhenSharedCacheTurnsUnreachable() = runBlocking {
        lateinit var vpn: CampusWebVpnSession
        val fake = FakeWebVpnTransport().apply {
            directWlsyStatus = 503
            onDirectWlsyRequest = { vpn.markCampusUnreachable() }
        }
        vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertFailsWith<PhysicsLabFailure> {
            PhysicsLabRemote(fake, vpn).fetchWithRoute(Credentials("lab-user", "lab-pw"))
        }
        assertEquals(0, fake.ssoPostCount)
        assertTrue(fake.requests.none { CampusWebVpn.HOST in it.url })
    }

    @Test
    fun phyVlabDetectsRelativeAndAttachmentWebVpnAuthRedirectsAsSessionExpired() = runBlocking {
        val fake = FakeWebVpnTransport()
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertEquals(CampusWebVpnAuthResult.Ready, vpn.ensureAuthenticated())
        vpn.setPhyVlabRoute(CampusWebVpnRoute.WEBVPN)
        val remote = SchoolPhyVlabRemoteDataSource(fake, vpn)

        // 相对 /login 跳转（普通页面 & 附件下载）均须判定为 SESSION_EXPIRED，而不是 NETWORK。
        fake.expireWebVpn = true
        fake.webVpnExpireLocation = "/login"
        assertEquals(
            PhyVlabRemoteFailure.SESSION_EXPIRED,
            assertFailsWith<PhyVlabRemoteException> { remote.fetchCourses() }.reason,
        )
        assertEquals(
            PhyVlabRemoteFailure.SESSION_EXPIRED,
            assertFailsWith<PhyVlabRemoteException> {
                remote.downloadAttachment(PhyVlabAttachment("r.pdf", "https://phyvlab.bjtu.edu.cn/pluginfile.php/1/r.pdf"))
            }.reason,
        )

        // 绝对网关登录地址跳转（附件下载）同样须判定为 SESSION_EXPIRED。
        fake.webVpnExpireLocation = CampusWebVpn.LOGIN_URL
        assertEquals(
            PhyVlabRemoteFailure.SESSION_EXPIRED,
            assertFailsWith<PhyVlabRemoteException> {
                remote.downloadAttachment(PhyVlabAttachment("r.pdf", "https://phyvlab.bjtu.edu.cn/pluginfile.php/1/r.pdf"))
            }.reason,
        )

        // 非认证外部地址仍按 NETWORK 拒绝。
        fake.webVpnExpireLocation = "https://example.com/login/index.php"
        assertEquals(
            PhyVlabRemoteFailure.NETWORK,
            assertFailsWith<PhyVlabRemoteException> {
                remote.downloadAttachment(PhyVlabAttachment("r.pdf", "https://phyvlab.bjtu.edu.cn/pluginfile.php/1/r.pdf"))
            }.reason,
        )
    }

    @Test
    fun phyVlabSaveAssignmentAbortsWriteWhenRouteChangesMidOperation() = runBlocking {
        val activity = PhyVlabActivity(
            3700, 72, "物理", "实验", "作业",
            "https://phyvlab.bjtu.edu.cn/mod/assign/view.php?id=3700",
        )
        lateinit var vpn: CampusWebVpnSession
        val fake = FakeWebVpnTransport().apply {
            onWebVpnPhyVlabGet = { url ->
                if ("action=editsubmission" in url) {
                    vpn.setPhyVlabRoute(CampusWebVpnRoute.DIRECT)
                    SchoolHttpResponse(
                        200,
                        url,
                        body = """
                            <form action="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/mod/assign/view.php">
                                <input type="hidden" name="sesskey" value="abc123"><input type="hidden" name="id" value="3700">
                                <input type="hidden" name="action" value="savesubmission"><input type="hidden" name="files_filemanager" value="42">
                            </form>
                            <script>M.form_filemanager.init(Y,{"itemid":42,"client_id":"client-3700","context":{"id":17},"maxfiles":20,"maxbytes":1000,"accepted_types":[".pdf"],"list":[],"filepicker":{"repositories":{"4":{"type":"upload"}}}});</script>
                        """.trimIndent().encodeToByteArray(),
                    )
                } else if ("mod/assign/view.php?id=3700" in url) {
                    SchoolHttpResponse(
                        200,
                        url,
                        body = """<main id="region-main"><form><input name="action" value="editsubmission"></form></main>""".encodeToByteArray(),
                    )
                } else {
                    null
                }
            }
        }
        vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertEquals(CampusWebVpnAuthResult.Ready, vpn.ensureAuthenticated())
        vpn.setPhyVlabRoute(CampusWebVpnRoute.WEBVPN)

        val remote = SchoolPhyVlabRemoteDataSource(fake, vpn)
        assertFailsWith<MoodleAssignmentFailure> {
            remote.saveAssignment(activity, listOf(FileContent("report.pdf", "application/pdf", byteArrayOf(1, 2))), emptySet())
        }
        assertEquals(0, fake.requests.count { it.method == SchoolHttpMethod.POST && "phyvlab" in it.url })
        assertEquals(0, fake.requests.count { it.method == SchoolHttpMethod.POST && CampusWebVpn.PHYVLAB_PATH in it.url })
    }

    @Test
    fun phyVlabWebVpnSessionOwnershipLogsOutMismatchedOrStaleUserBeforeReLogin() = runBlocking {
        val fake = FakeWebVpnTransport().apply { trackPhyVlabSession = true }
        var currentAccount = Credentials("user-a", "pw-a")
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val protocol = PhyVlabSessionProtocol(
            transport = fake,
            credentials = { currentAccount },
            webVpn = vpn,
        )

        // 1. WebVPN 登录账号 A
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        assertEquals(listOf("user-a"), fake.phyVlabPostedUsers)

        // 2. 切直连登录账号 B（此时 WebVPN 上仍保留 A 的 Moodle 会话）
        currentAccount = Credentials("user-b", "pw-b")
        fake.directPhyVlabOk = true
        vpn.markCampusReachable()
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        assertEquals(CampusWebVpnRoute.DIRECT, vpn.phyVlabRoute)

        // 3. 再切回 WebVPN（账号 B），不得误认 A 的仍存活 WebVPN 会话，必须注销 A 再用 B 登录。
        fake.directPhyVlabOk = false
        vpn.markCampusUnreachable()
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        assertEquals(CampusWebVpnRoute.WEBVPN, vpn.phyVlabRoute)
        assertEquals(1, fake.phyVlabLogoutCount)
        assertEquals(listOf("user-a", "user-b", "user-b"), fake.phyVlabPostedUsers)
    }

    @Test
    fun phyVlabManualLoginFallsBackOnFastConnectivityErrorAndIsolatesWebVpnVerification() = runBlocking {
        // 1. 直连快速网络异常（而非超时）必须触发 WebVPN 回退，且使用独立传输不触动共享会话。
        val shared = FakeWebVpnTransport().apply {
            trackPhyVlabSession = true
            webVpnAuthed = true
            webVpnPhyVlabLoggedIn = true
        }
        val vpn = CampusWebVpnSession(
            transport = shared,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 5_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val protocol = PhyVlabSessionProtocol(
            transport = shared,
            credentials = { Credentials("user-a", "pw-a") },
            webVpn = vpn,
        )
        val isolatedDirect = FakeWebVpnTransport()
        val isolatedWebVpn = FakeWebVpnTransport().apply { trackPhyVlabSession = true }
        val attempt = protocol.prepareManualLoginWithFactories(
            directTransportFactory = { isolatedDirect },
            webVpnTransportFactory = { isolatedWebVpn },
        )
        try {
            assertIs<PhyVlabSessionResult.Ready>(attempt.complete(Credentials("user-b", "pw-b")))
        } finally {
            attempt.close()
        }
        assertEquals(0, shared.phyVlabLogoutCount)
        assertEquals(0, shared.phyVlabPostCount)
        assertEquals(listOf("user-b"), isolatedWebVpn.phyVlabPostedUsers)
        assertTrue(isolatedWebVpn.closed)

        // 2. 直连返回 HTTP 503（无连接异常 cause）不得回退到 WebVPN。
        val vpn2 = CampusWebVpnSession(
            transport = shared,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 5_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val protocol2 = PhyVlabSessionProtocol(shared, webVpn = vpn2)
        val direct503 = FakeWebVpnTransport().apply { directPhyVlabStatus = 503 }
        var webVpnFactoryCalls = 0
        assertEquals(
            PhyVlabRemoteFailure.NETWORK,
            assertFailsWith<PhyVlabRemoteException> {
                protocol2.prepareManualLoginWithFactories(
                    directTransportFactory = { direct503 },
                    webVpnTransportFactory = { webVpnFactoryCalls++; FakeWebVpnTransport() },
                )
            }.reason,
        )
        assertEquals(0, webVpnFactoryCalls)
    }

    @Test
    fun manualCaptchaHtmlMentionsCampusNetworkOnlyOnLoadFailure() {
        val html = phyVlabCaptchaHtml("a".repeat(32))
        assertTrue("学校验证码加载失败，请连接校园网后重试。" in html)
    }

    @Test
    fun expiredPortalSessionLatchesRejectedCredentialsAfterSingleNewPost() = runBlocking {
        val fake = FakeWebVpnTransport()
        val session = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertEquals(CampusWebVpnAuthResult.Ready, session.ensureAuthenticated())
        assertEquals(1, fake.ssoPostCount)

        // 门户会话过期且随后拒绝密码：连续两次调用只能新增 1 次密码 POST。
        fake.webVpnAuthed = false
        fake.rejectPassword = true
        assertEquals(CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.CREDENTIALS_REJECTED), session.ensureAuthenticated())
        assertEquals(2, fake.ssoPostCount)
        assertEquals(CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.CREDENTIALS_REJECTED), session.ensureAuthenticated())
        assertEquals(2, fake.ssoPostCount)
    }

    @Test
    fun cancelledEnsureAuthenticatedLeaderCompletesWaitersWithoutHanging() = runBlocking {
        val enteredPost = CompletableDeferred<Unit>()
        val releasePost = CompletableDeferred<Unit>()
        val fake = FakeWebVpnTransport().apply {
            onSsoPost = {
                enteredPost.complete(Unit)
                releasePost.await()
            }
        }
        val session = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )

        val leader = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        enteredPost.await()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { session.ensureAuthenticated() }
        leader.cancelAndJoin()
        val waiterResult = withTimeout(2_000L) { waiter.await() }
        assertEquals(CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.NETWORK), waiterResult)
        assertEquals(1, fake.ssoPostCount)
    }

    @Test
    fun isolatedWebVpnVerificationDoesNotOverwriteDirectSessionOwnerOrVault() = runBlocking {
        val shared = FakeWebVpnTransport().apply {
            trackPhyVlabSession = true
            directPhyVlabOk = true
            directCookies = listOf(
                SchoolSessionCookie("MoodleSession", "cookie-user-a", domain = "phyvlab.bjtu.edu.cn", secure = true, path = "/"),
            )
        }
        val sessionVault = object : CredentialVault {
            var value: Credentials? = null
            override suspend fun load() = value
            override suspend fun save(credentials: Credentials) { value = credentials }
            override suspend fun clear() { value = null }
        }
        var currentAccount = Credentials("user-a", "pw-a")
        val vpn = CampusWebVpnSession(
            transport = shared,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val protocol = PhyVlabSessionProtocol(
            transport = shared,
            sessionVault = sessionVault,
            credentials = { currentAccount },
            webVpn = vpn,
        )

        // 1. 直连登录 A（共享路由为 DIRECT，安全存储保存 A 的 Cookie）
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        assertEquals(CampusWebVpnRoute.DIRECT, vpn.phyVlabRoute)
        assertEquals(Credentials("user-a", "cookie-user-a"), sessionVault.value)

        // 2. 离开校园网，设置页经隔离 WebVPN 校验并保存 B（共享路由仍为 DIRECT，直连 Cookie 仍属于 A）
        shared.directPhyVlabOk = false
        currentAccount = Credentials("user-b", "pw-b")
        val isolatedWebVpn = FakeWebVpnTransport().apply { trackPhyVlabSession = true }
        val attempt = protocol.prepareManualLoginWithFactories(
            directTransportFactory = { FakeWebVpnTransport() },
            webVpnTransportFactory = { isolatedWebVpn },
            adoptWebVpnOnSuccess = false,
            bypassUnreachableCache = false,
        )
        try {
            assertIs<PhyVlabSessionResult.Ready>(attempt.complete(currentAccount))
        } finally {
            attempt.close()
        }
        protocol.rememberCurrentSession("user-b")
        assertEquals(Credentials("user-a", "cookie-user-a"), sessionVault.value)

        // 3. 回到校园网后必须清除 A 的直连会话并重新登录 B。
        shared.directPhyVlabOk = true
        vpn.markCampusReachable()
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        assertEquals(1, shared.clearPhyVlabCalls)
        assertEquals(listOf("user-a", "user-b"), shared.phyVlabPostedUsers)
    }

    @Test
    fun manualWebVpnLoginAdoptsVerifiedSessionAndBypassesUnreachableCache() = runBlocking {
        val shared = FakeWebVpnTransport().apply { trackPhyVlabSession = true }
        val vpn = CampusWebVpnSession(
            transport = shared,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        vpn.markCampusUnreachable()
        val protocol = PhyVlabSessionProtocol(
            transport = shared,
            credentials = { Credentials("user-b", "pw-b") },
            webVpn = vpn,
        )
        var directProbeCalls = 0
        val isolatedWebVpn = FakeWebVpnTransport().apply { trackPhyVlabSession = true }
        val attempt = protocol.prepareManualLoginWithFactories(
            directTransportFactory = {
                directProbeCalls++
                FakeWebVpnTransport()
            },
            webVpnTransportFactory = { isolatedWebVpn },
            adoptWebVpnOnSuccess = true,
            bypassUnreachableCache = true,
        )
        try {
            assertIs<PhyVlabSessionResult.Ready>(attempt.complete(Credentials("user-b", "pw-b")))
        } finally {
            attempt.close()
        }
        assertEquals(1, directProbeCalls)
        assertFalse(isolatedWebVpn.closed)
        protocol.rememberCurrentSession("user-b")

        // 紧接着刷新应复用已接管的 WebVPN 会话，不再重新提交密码或要求验证码。
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        assertEquals(listOf("user-b"), isolatedWebVpn.phyVlabPostedUsers)
        assertEquals(0, shared.phyVlabPostCount)

        // 账号结束清理时须关闭已接管的传输。
        vpn.clear()
        assertTrue(isolatedWebVpn.closed)
    }

    @Test
    fun physicsDemoSecondWebVpnSyncFallsBackToIsolatedTicketWhenLoginRedirects() = runBlocking {
        val shared = FakeWebVpnTransport().apply { redirectLoggedInDemoLogin = true }
        val isolated = FakeWebVpnTransport().apply { redirectLoggedInDemoLogin = true }
        val vpn = CampusWebVpnSession(
            transport = shared,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val remote = PhysicsDemoRemote(
            transport = shared,
            webVpn = vpn,
            isolatedTransportFactory = { isolated },
        )

        val first = remote.fetchWithRoute(Credentials("demo-user", "demo-pw"))
        assertTrue(first.viaWebVpn)
        assertEquals(1, shared.demoPostCount)
        assertEquals(0, isolated.demoPostCount)

        // 第二次同步时共享票据下 GET /phydemo/login 302 跳回 /phydemo/，必须切到独立票据取表单并重新 POST，不把跳转当作已登录。
        val second = remote.fetchWithRoute(Credentials("demo-user-b", "demo-pw-b"))
        assertTrue(second.viaWebVpn)
        assertEquals(1, shared.demoPostCount)
        assertEquals(1, isolated.demoPostCount)
        assertTrue(isolated.closed)
    }

    @Test
    fun staleRequestAuthRedirectDoesNotInvalidateNewlyAdoptedWebVpnSession() = runBlocking {
        val enteredOldRequest = CompletableDeferred<Unit>()
        val releaseOldRequest = CompletableDeferred<Unit>()
        val oldTransport = FakeWebVpnTransport().apply {
            onWebVpnPhyVlabGet = { url ->
                enteredOldRequest.complete(Unit)
                releaseOldRequest.await()
                SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("/login")))
            }
        }
        val newTransport = FakeWebVpnTransport().apply { webVpnAuthed = true }
        val vpn = CampusWebVpnSession(
            transport = oldTransport,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertEquals(CampusWebVpnAuthResult.Ready, vpn.ensureAuthenticated())

        val staleCall = async(start = CoroutineStart.UNDISPATCHED) {
            vpn.requestViaWebVpn(SchoolHttpRequest(SchoolHttpMethod.GET, "https://phyvlab.bjtu.edu.cn/my/courses.php"))
        }
        enteredOldRequest.await()

        val adoptedGeneration = vpn.adoptAuthenticatedTransport(newTransport)
        releaseOldRequest.complete(Unit)
        val staleResponse = staleCall.await()
        assertEquals(302, staleResponse.statusCode)
        // 旧请求的 /login 跳转不得推进新代次或使新接管的 WebVPN 会话失效。
        assertEquals(adoptedGeneration, vpn.sessionGeneration)
        assertEquals(CampusWebVpnAuthResult.Ready, vpn.ensureAuthenticated())
        assertEquals(0, newTransport.ssoPostCount)
    }

    @Test
    fun clearRememberedSessionLogsOutWebVpnAndBumpsLoginGeneration() = runBlocking {
        val fake = FakeWebVpnTransport().apply { trackPhyVlabSession = true }
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val protocol = PhyVlabSessionProtocol(
            transport = fake,
            credentials = { Credentials("user-a", "pw-a") },
            webVpn = vpn,
        )
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        val generationBefore = protocol.loginGeneration
        assertEquals(CampusWebVpnRoute.WEBVPN, vpn.phyVlabRoute)

        protocol.clearRememberedSession()
        assertTrue(protocol.loginGeneration > generationBefore)
        assertEquals(1, fake.phyVlabLogoutCount)
    }

    @Test
    fun webVpnMfaFailurePreservesUserMessageAcrossVerifyAndManualLogin() = runBlocking {
        val fake = FakeWebVpnTransport().apply { requireMfaOnLoginPage = true }
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        vpn.markCampusUnreachable()
        val protocol = PhyVlabSessionProtocol(
            transport = fake,
            credentials = { Credentials("user-a", "pw-a") },
            webVpn = vpn,
        )

        val verifyResult = assertIs<PhyVlabSessionResult.Failed>(
            protocol.verifyConfigurationWithFactories(
                account = Credentials("user-a", "pw-a"),
                directTransportFactory = { fake },
                webVpnTransportFactory = { fake },
            ),
        )
        assertEquals(CampusWebVpnFailure.MFA_REQUIRED.userMessage, verifyResult.detail)

        val thrown = assertFailsWith<team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabWebVpnAuthException> {
            protocol.prepareManualLoginViaWebVpn(vpn, isolatedTransportFactory = { fake })
        }
        assertEquals(CampusWebVpnFailure.MFA_REQUIRED.userMessage, thrown.userMessage)
    }

    @Test
    fun mfaAndRejectedCredentialsLatchFailureAndNeverReplayPassword() = runBlocking {
        val fake = FakeWebVpnTransport().apply { requireMfaOnLoginPage = true }
        val session = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertEquals(CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.MFA_REQUIRED), session.ensureAuthenticated())
        assertEquals(0, fake.ssoPostCount)
        val requestsAfterFirst = fake.requests.size
        // 相同凭据不再重复请求 SSO
        assertEquals(CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.MFA_REQUIRED), session.ensureAuthenticated())
        assertEquals(requestsAfterFirst, fake.requests.size)

        val rejected = FakeWebVpnTransport().apply { rejectPassword = true }
        val session2 = CampusWebVpnSession(
            transport = rejected,
            credentialsProvider = { Credentials("stu-fixture", "wrong-pw") },
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertEquals(CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.CREDENTIALS_REJECTED), session2.ensureAuthenticated())
        assertEquals(1, rejected.ssoPostCount)
        assertEquals(CampusWebVpnAuthResult.Failed(CampusWebVpnFailure.CREDENTIALS_REJECTED), session2.ensureAuthenticated())
        assertEquals(1, rejected.ssoPostCount)
    }

    @Test
    fun physicsLabFallsBackToWebVpnOnlyOnConnectivityFailureAndRejectsStalePost200() = runBlocking {
        // 1. 直连网络失败 -> 回退到 WebVPN 成功
        val fake = FakeWebVpnTransport()
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val res = PhysicsLabRemote(fake, vpn).fetchWithRoute(Credentials("lab-user", "lab-pw"))
        assertTrue(res.viaWebVpn)
        assertEquals(1, res.labs.size)
        assertEquals(1, fake.ssoPostCount)
        assertEquals(1, fake.wlsyPostCount)

        // 2. 直连返回 HTTP 503 -> 视为校内可达但服务异常，不触碰 WebVPN
        val http503 = FakeWebVpnTransport().apply { directWlsyStatus = 503 }
        val vpn2 = CampusWebVpnSession(
            transport = http503,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertFailsWith<PhysicsLabFailure> {
            PhysicsLabRemote(http503, vpn2).fetchWithRoute(Credentials("lab-user", "lab-pw"))
        }
        assertEquals(0, http503.ssoPostCount)
        assertTrue(http503.requests.none { CampusWebVpn.HOST in it.url })

        // 3. WebVPN 共享票据下 POST 返回 200 登录表单 -> 立即失败，不读旧结果页
        val stale = FakeWebVpnTransport().apply { wlsyPostReturnsLogin200 = true }
        val vpn3 = CampusWebVpnSession(
            transport = stale,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertFailsWith<PhysicsLabFailure> {
            PhysicsLabRemote(stale, vpn3).fetchWithRoute(Credentials("lab-user", "lab-pw"))
        }
        assertEquals(1, stale.wlsyPostCount)
        assertTrue(stale.requests.none { "CourseResult.aspx" in it.url })

        // 4. 主域名超时但备用 IP 直连成功 -> 不触碰 WebVPN
        val backupOk = FakeWebVpnTransport().apply { directBackupWlsyOk = true }
        val vpn4 = CampusWebVpnSession(
            transport = backupOk,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val backupRes = PhysicsLabRemote(backupOk, vpn4).fetchWithRoute(Credentials("lab-user", "lab-pw"))
        assertFalse(backupRes.viaWebVpn)
        assertEquals(1, backupRes.labs.size)
        assertEquals(0, backupOk.ssoPostCount)
    }

    @Test
    fun physicsDemoFallsBackToWebVpnAndRejectsStalePost200() = runBlocking {
        val fake = FakeWebVpnTransport()
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val res = PhysicsDemoRemote(fake, vpn).fetchWithRoute(Credentials("demo-user", "demo-pw"))
        assertTrue(res.viaWebVpn)
        assertEquals(1, res.bookings.size)
        assertEquals(1, fake.demoPostCount)

        val stale = FakeWebVpnTransport().apply { demoPostReturns200 = true }
        val vpn2 = CampusWebVpnSession(
            transport = stale,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        assertFailsWith<PhysicsDemoFailure> {
            PhysicsDemoRemote(stale, vpn2).fetchWithRoute(Credentials("demo-user", "demo-pw"))
        }
        assertEquals(1, stale.demoPostCount)
        assertTrue(stale.requests.none { "appointment/" in it.url })
    }

    @Test
    fun phyVlabFallsBackToWebVpnPreservesSavedDirectCookieAndAttachments() = runBlocking {
        val fake = FakeWebVpnTransport()
        val savedDirectCookie = Credentials("vlab-user", "direct-moodle-cookie-token")
        val sessionVault = object : CredentialVault {
            var value: Credentials? = savedDirectCookie
            override suspend fun load() = value
            override suspend fun save(credentials: Credentials) { value = credentials }
            override suspend fun clear() { value = null }
        }
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val protocol = PhyVlabSessionProtocol(
            transport = fake,
            sessionVault = sessionVault,
            credentials = { Credentials("vlab-user", "vlab-pw") },
            webVpn = vpn,
        )
        assertIs<PhyVlabSessionResult.Ready>(protocol.establishSession())
        assertEquals(CampusWebVpnRoute.WEBVPN, vpn.phyVlabRoute)
        // 校内保存的直连 MoodleSession 绝不被 WebVPN 流程误删或覆盖
        assertEquals(savedDirectCookie, sessionVault.value)
        assertEquals(1, fake.phyVlabPostCount)

        val remote = SchoolPhyVlabRemoteDataSource(fake, vpn)
        val courses = remote.fetchCourses()
        assertEquals(1, courses.size)
        assertEquals("https://phyvlab.bjtu.edu.cn/course/view.php?id=72", courses.single().courseUrl)

        val file = remote.downloadAttachment(
            PhyVlabAttachment("raw.html", "https://phyvlab.bjtu.edu.cn/pluginfile.php/1/raw.html"),
        )
        assertEquals(fake.rawAttachmentHtml, file.bytes.decodeToString())

        // WebVPN 票据过期跳回 /login 时按会话失效处理，不重放密码
        fake.expireWebVpn = true
        val err = assertFailsWith<PhyVlabRemoteException> {
            remote.fetchCourses()
        }
        assertEquals(PhyVlabRemoteFailure.SESSION_EXPIRED, err.reason)
        assertEquals(1, fake.phyVlabPostCount)
    }

    @Test
    fun phyVlabDirectHttp503DoesNotTriggerWebVpn() = runBlocking {
        val fake = FakeWebVpnTransport().apply { directPhyVlabStatus = 503 }
        val vpn = CampusWebVpnSession(
            transport = fake,
            credentialsProvider = { Credentials("stu-fixture", "pw-fixture") },
            directProbeTimeoutMillis = 1_000L,
            fingerprintProvider = { "0123456789abcdef0123456789abcdef" },
        )
        val protocol = PhyVlabSessionProtocol(
            transport = fake,
            credentials = { Credentials("vlab-user", "vlab-pw") },
            webVpn = vpn,
        )
        assertIs<PhyVlabSessionResult.Failed>(protocol.establishSession())
        assertEquals(CampusWebVpnRoute.DIRECT, vpn.phyVlabRoute)
        assertEquals(0, fake.ssoPostCount)
    }
}

private class FakeWebVpnTransport : SchoolHttpTransport {
    val requests = mutableListOf<SchoolHttpRequest>()
    var webVpnAuthed = false
    var expireWebVpn = false
    var webVpnExpireLocation: String = CampusWebVpn.LOGIN_URL
    var requireMfaOnLoginPage = false
    var rejectPassword = false
    var ssoPostStatus: Int? = null
    var onSsoPost: (suspend () -> Unit)? = null
    var onDirectWlsyRequest: (() -> Unit)? = null
    var onWebVpnPhyVlabGet: (suspend (String) -> SchoolHttpResponse?)? = null
    var directWlsyStatus: Int? = null
    var directBackupWlsyOk = false
    var directPhyVlabStatus: Int? = null
    var directPhyVlabOk = false
    var trackPhyVlabSession = false
    var directPhyVlabLoggedIn = false
    var webVpnPhyVlabLoggedIn = false
    var wlsyPostReturnsLogin200 = false
    var demoPostReturns200 = false
    var redirectLoggedInDemoLogin = false
    var demoLoggedIn = false
    var directCookies: List<SchoolSessionCookie> = emptyList()
    var clearPhyVlabCalls = 0
    var ssoPostCount = 0
    var wlsyPostCount = 0
    var demoPostCount = 0
    var phyVlabPostCount = 0
    var phyVlabLogoutCount = 0
    var closed = false
    val phyVlabPostedUsers = mutableListOf<String>()
    val rawAttachmentHtml = """<a href="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/keep">unchanged</a>"""

    override fun close() {
        closed = true
    }

    override fun clearSession() = Unit

    override suspend fun sessionCookiesFor(url: String): List<SchoolSessionCookie> = directCookies

    override suspend fun clearPhyVlabSession() {
        clearPhyVlabCalls++
        directCookies = emptyList()
        directPhyVlabLoggedIn = false
    }

    override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = executeWithoutRedirects(request)

    override suspend fun executeWithoutRedirects(request: SchoolHttpRequest): SchoolHttpResponse {
        requests += request
        val url = request.url
        return when {
            url.startsWith("http://wlsy.bjtu.edu.cn/") -> {
                onDirectWlsyRequest?.invoke()
                directWlsyStatus?.let { return SchoolHttpResponse(it, url) }
                throw SchoolNetworkException("direct wlsy unreachable")
            }
            url.startsWith("http://59.64.5.228/") -> {
                if (!directBackupWlsyOk) throw SchoolNetworkException("direct backup unreachable")
                if (request.method == SchoolHttpMethod.POST) {
                    SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("/Notice/Index.aspx")))
                } else if (url.endsWith("CourseResult.aspx")) {
                    SchoolHttpResponse(200, url, body = wlsyResultHtml().encodeToByteArray())
                } else {
                    SchoolHttpResponse(200, url, body = wlsyLoginHtml("http://59.64.5.228/").encodeToByteArray())
                }
            }
            url.startsWith("https://physpace.bjtu.edu.cn:8089/") ->
                throw SchoolNetworkException("direct demo unreachable")
            url.startsWith("https://phyvlab.bjtu.edu.cn/") -> {
                directPhyVlabStatus?.let { return SchoolHttpResponse(it, url) }
                if (!directPhyVlabOk) throw SchoolNetworkException("direct phyvlab unreachable")
                when {
                    request.method == SchoolHttpMethod.POST && url.endsWith("/login/index.php") -> {
                        phyVlabPostCount++
                        request.formFields["username"]?.let { phyVlabPostedUsers += it }
                        directPhyVlabLoggedIn = true
                        SchoolHttpResponse(
                            303,
                            url,
                            headers = mapOf("Location" to listOf("https://phyvlab.bjtu.edu.cn/")),
                        )
                    }
                    url.contains("/login/logout.php") -> {
                        phyVlabLogoutCount++
                        directPhyVlabLoggedIn = false
                        SchoolHttpResponse(303, url, headers = mapOf("Location" to listOf("https://phyvlab.bjtu.edu.cn/login/index.php")))
                    }
                    url.endsWith("/login/index.php") && trackPhyVlabSession && directPhyVlabLoggedIn ->
                        SchoolHttpResponse(200, url, body = """<html><body><a href="https://phyvlab.bjtu.edu.cn/login/logout.php?sesskey=direct">退出</a></body></html>""".encodeToByteArray())
                    url.endsWith("/login/index.php") ->
                        SchoolHttpResponse(200, url, body = phyVlabLoginHtml("https://phyvlab.bjtu.edu.cn").encodeToByteArray())
                    else ->
                        SchoolHttpResponse(200, url, body = """<html><body><a href="https://phyvlab.bjtu.edu.cn/login/logout.php?sesskey=direct">退出</a></body></html>""".encodeToByteArray())
                }
            }
            url == "${CampusWebVpn.ORIGIN}/" -> {
                if (webVpnAuthed && !expireWebVpn) {
                    SchoolHttpResponse(200, url, body = "<html><body>资源访问控制系统</body></html>".encodeToByteArray())
                } else {
                    SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("${CampusWebVpn.ORIGIN}/login")))
                }
            }
            url == CampusWebVpn.LOGIN_URL -> {
                if (webVpnAuthed && !expireWebVpn) {
                    SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("/")))
                } else {
                    SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("/fingerprint")))
                }
            }
            url == "${CampusWebVpn.ORIGIN}/fingerprint" ->
                SchoolHttpResponse(200, url, body = "<html><script>set-fingerprint</script></html>".encodeToByteArray())
            url.startsWith(CampusWebVpn.SET_FINGERPRINT_URL) ->
                SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("${CampusWebVpn.SSO_LOGIN_URL}?service=https%3A%2F%2Fwebvpn.bjtu.edu.cn%2Flogin%3Fcas_login%3Dtrue")))
            url.startsWith(CampusWebVpn.SSO_LOGIN_URL) -> {
                if (request.method == SchoolHttpMethod.POST) {
                    ssoPostCount++
                    onSsoPost?.invoke()
                    ssoPostStatus?.let { status ->
                        return SchoolHttpResponse(status, CampusWebVpn.SSO_LOGIN_URL)
                    }
                    if (rejectPassword) {
                        val body = ssoLoginHtml(errorJson = """{"code":40400,"msg":"用户名或密码错误"}""")
                        SchoolHttpResponse(200, CampusWebVpn.SSO_LOGIN_URL, body = body.encodeToByteArray())
                    } else {
                        webVpnAuthed = true
                        SchoolHttpResponse(
                            302,
                            CampusWebVpn.SSO_LOGIN_URL,
                            headers = mapOf("Location" to listOf("${CampusWebVpn.SELF_LOGIN_URL}?cas_login=true&ticket=ST-1")),
                        )
                    }
                } else {
                    val body = if (requireMfaOnLoginPage) {
                        """<form id="loginForm"><input type="text" name="username"><input type="password" name="password"><input type="text" name="tokenCode" placeholder="动态口令"><input type="hidden" name="flowId" value="f1"></form>"""
                    } else {
                        ssoLoginHtml()
                    }
                    SchoolHttpResponse(200, url, body = body.encodeToByteArray())
                }
            }
            url.startsWith(CampusWebVpn.SELF_LOGIN_URL) ->
                SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("${CampusWebVpn.LOGIN_URL}?cas_login=true&ticket=ST-1")))
            url.startsWith("${CampusWebVpn.ORIGIN}/login?") ->
                SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("/")))
            url.startsWith("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/") -> {
                if (expireWebVpn) return SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf(webVpnExpireLocation)))
                when {
                    request.method == SchoolHttpMethod.POST -> {
                        wlsyPostCount++
                        if (wlsyPostReturnsLogin200) {
                            SchoolHttpResponse(200, url, body = wlsyLoginHtml("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/").encodeToByteArray())
                        } else {
                            SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("${CampusWebVpn.PHYSICS_LAB_PATH}/Notice/Index.aspx")))
                        }
                    }
                    url.endsWith("CourseResult.aspx") ->
                        SchoolHttpResponse(200, url, body = wlsyResultHtml().encodeToByteArray())
                    else ->
                        SchoolHttpResponse(200, url, body = wlsyLoginHtml("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_LAB_PATH}/").encodeToByteArray())
                }
            }
            url.startsWith("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/") -> {
                if (expireWebVpn) return SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf(webVpnExpireLocation)))
                when {
                    request.method == SchoolHttpMethod.POST -> {
                        demoPostCount++
                        if (demoPostReturns200) {
                            SchoolHttpResponse(200, url, body = demoLoginHtml().encodeToByteArray())
                        } else {
                            demoLoggedIn = true
                            SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/")))
                        }
                    }
                    url.endsWith("appointment/") ->
                        SchoolHttpResponse(200, url, body = demoAppointmentsHtml().encodeToByteArray())
                    redirectLoggedInDemoLogin && demoLoggedIn ->
                        SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf("${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/")))
                    else ->
                        SchoolHttpResponse(200, url, body = demoLoginHtml().encodeToByteArray())
                }
            }
            url.startsWith("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/") -> {
                if (expireWebVpn) return SchoolHttpResponse(302, url, headers = mapOf("Location" to listOf(webVpnExpireLocation)))
                if (request.method == SchoolHttpMethod.GET) {
                    onWebVpnPhyVlabGet?.invoke(url)?.let { return it }
                }
                when {
                    request.method == SchoolHttpMethod.POST && url.endsWith("/login/index.php") -> {
                        phyVlabPostCount++
                        request.formFields["username"]?.let { phyVlabPostedUsers += it }
                        webVpnPhyVlabLoggedIn = true
                        SchoolHttpResponse(
                            303,
                            url,
                            headers = mapOf("Location" to listOf("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/")),
                        )
                    }
                    url.contains("/login/logout.php") -> {
                        phyVlabLogoutCount++
                        webVpnPhyVlabLoggedIn = false
                        SchoolHttpResponse(303, url, headers = mapOf("Location" to listOf("${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/login/index.php")))
                    }
                    url.endsWith("/login/index.php") && trackPhyVlabSession && webVpnPhyVlabLoggedIn ->
                        SchoolHttpResponse(200, url, body = """<html><body><a href="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/login/logout.php?sesskey=abc">退出</a></body></html>""".encodeToByteArray())
                    url.endsWith("/login/index.php") ->
                        SchoolHttpResponse(200, url, body = phyVlabLoginHtml().encodeToByteArray())
                    url.endsWith("/my/courses.php") ->
                        SchoolHttpResponse(200, url, body = phyVlabCoursesHtml().encodeToByteArray())
                    url.contains("/pluginfile.php/") ->
                        SchoolHttpResponse(
                            200,
                            url,
                            headers = mapOf("Content-Type" to listOf("text/html")),
                            body = rawAttachmentHtml.encodeToByteArray(),
                        )
                    else ->
                        SchoolHttpResponse(200, url, body = """<html><body><a href="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/login/logout.php?sesskey=abc">退出</a></body></html>""".encodeToByteArray())
                }
            }
            else -> error("Unexpected request: ${request.method} $url")
        }
    }

    private fun ssoLoginHtml(errorJson: String? = null): String = buildString {
        append("""<html><head><script>""")
        if (errorJson != null) {
            append("var error = ").append(errorJson).append(";\n")
        }
        append("""var config = {"sm2":{"enabled":false,"publicKey":""}};""")
        append("""</script></head><body><form id="loginForm" action="${CampusWebVpn.WEBVPN_SSO_PATH}/sso/login" method="post">""")
        append("""<input type="text" name="username" value="">""")
        append("""<input type="password" name="password" value="">""")
        append("""<input type="hidden" name="flowId" value="flow-fixture">""")
        append("""<input type="hidden" name="tokenCode" value="">""")
        append("""<input type="hidden" name="captcha" value="">""")
        append("""</form></body></html>""")
    }

    private fun wlsyLoginHtml(action: String) = """
        <form action="$action" method="post">
          <input type="hidden" name="__VIEWSTATE" value="vs">
          <input type="text" name="ctl00${'$'}tbUserId" value="">
          <input type="password" name="ctl00${'$'}tbPassword" value="">
          <input type="hidden" name="ctl00${'$'}ASPxRadioButtonListType" value="0">
          <input type="text" name="ctl00${'$'}RB0" value="C">
          <input type="text" name="ctl00${'$'}RB1" value="U">
          <input type="text" name="ctl00${'$'}RB2" value="U">
          <input type="submit" name="ctl00${'$'}btnLogin" value="登录">
        </form>
    """.trimIndent()

    private fun wlsyResultHtml() = """
        <table id="ctl00_ASPxGridViewCourseList_DXMainTable">
          <tr class="dxgvDataRow"><td>1</td><td>2027/1/10</td><td>1</td><td>迈克尔逊干涉仪</td><td>9401</td><td>张老师</td></tr>
        </table>
    """.trimIndent()

    private fun demoLoginHtml() = """
        <form action="${CampusWebVpn.PHYSICS_DEMO_PATH}/phydemo/login" method="post">
          <input type="text" name="username">
          <input type="password" name="password">
        </form>
    """.trimIndent()

    private fun demoAppointmentsHtml() = """
        <html><body><h1>已预约实验信息</h1>
          <fieldset><legend>已预约实验：光学</legend>
            <dl><dt>实验日期：</dt><dd>2027-01-11</dd></dl>
            <dl><dt>预约的时间段：</dt><dd>08:10-09:50</dd></dl>
            <dl><dt>助教：</dt><dd>李老师()</dd></dl>
          </fieldset>
        </body></html>
    """.trimIndent()

    private fun phyVlabLoginHtml(origin: String = "${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}") = """
        <html><body>
          <form id="login" action="$origin/login/index.php" method="post">
            <input type="hidden" name="logintoken" value="tok-1">
            <input type="text" name="username">
            <input type="password" name="password">
          </form>
        </body></html>
    """.trimIndent()

    private fun phyVlabCoursesHtml() = """
        <html><body>
          <div data-region="course-content" data-course-id="72">
            <a class="aalink coursename" href="${CampusWebVpn.ORIGIN}${CampusWebVpn.PHYVLAB_PATH}/course/view.php?id=72">
              <span class="multiline">大学物理实验</span>
            </a>
          </div>
        </body></html>
    """.trimIndent()
}
