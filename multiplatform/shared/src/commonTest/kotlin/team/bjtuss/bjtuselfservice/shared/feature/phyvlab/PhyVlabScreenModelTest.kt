package team.bjtuss.bjtuselfservice.shared.feature.phyvlab

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import team.bjtuss.bjtuselfservice.shared.auth.Credentials
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabActivitiesResult
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabAssignmentDetailResult
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabAttachmentResult
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabCacheSnapshot
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabCachedAssignmentDetail
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabCoursesResult
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabEventsResult
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabLocalDataSource
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabRepository
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabSessionProtocol
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabSubmissionResult
import team.bjtuss.bjtuselfservice.shared.data.phyvlab.PhyVlabSyncFailure
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabActivity
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabAttachment
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabAssignmentDetail
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabCourse
import team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabEvent
import team.bjtuss.bjtuselfservice.shared.files.FileContent
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpMethod
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpRequest
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpResponse
import team.bjtuss.bjtuselfservice.shared.network.SchoolHttpTransport
import team.bjtuss.bjtuselfservice.shared.network.SchoolSessionCookie
import team.bjtuss.bjtuselfservice.shared.security.CredentialVault

class PhyVlabScreenModelTest {
    @Test fun partialRefreshPublishesNewAndCompletedWorkWithoutDroppingAnotherCoursesCache() = runBlocking {
        val first = PhyVlabCourse(72, "课程一", "", 0, "https://phyvlab.bjtu.edu.cn/course/view.php?id=72")
        val second = first.copy(id = 73, name = "课程二")
        val old = activity(first, 7)
        val retained = activity(second, 8)
        val added = activity(first, 9)
        val secondRequested = CompletableDeferred<Unit>()
        val failSecond = CompletableDeferred<Unit>()
        val repository = object : PhyVlabRepository by FailingRepository {
            override suspend fun fetchCourses() = PhyVlabCoursesResult.Success(listOf(first, second))
            override suspend fun fetchCourseActivities(course: PhyVlabCourse): PhyVlabActivitiesResult {
                if (course.id == first.id) {
                    return PhyVlabActivitiesResult.Success(listOf(old.copy(completed = true), added))
                }
                secondRequested.complete(Unit)
                failSecond.await()
                return PhyVlabActivitiesResult.Failure(PhyVlabSyncFailure.NETWORK)
            }
        }
        val local = MemoryLocalDataSource(PhyVlabCacheSnapshot(
            listOf(first, second), listOf(old, retained), emptyList(), emptyList(), 1L,
        ))
        val model = PhyVlabScreenModel(
            repository, PhyVlabSessionProtocol(AuthenticatedTransport), localDataSource = local, accountScope = "fixture",
        )
        model.initialize(refreshFromNetwork = false)
        val refresh = async { model.refresh() }
        withTimeout(5_000) { secondRequested.await() }
        val expected = mapOf("activity-72-7-due" to true, "activity-72-9-due" to false, "activity-73-8-due" to false)
        fun deadlineStates() = model.state.value.agendaEvents
            .filter { it.id.endsWith("-due") }.associate { it.id to it.submitted }
        try {
            assertEquals(expected, deadlineStates())
        } finally {
            failSecond.complete(Unit)
        }
        refresh.await()
        assertEquals(expected, deadlineStates())
        assertEquals(PhyVlabSyncFailure.NETWORK, model.state.value.failure)
    }

    @Test fun finalSubmissionRequiresPreparedFilesAndExplicitConfirmation() = runBlocking {
        val course = PhyVlabCourse(72, "测试课程", "", 0, "https://phyvlab.bjtu.edu.cn/course/view.php?id=72")
        val activity = activity(course, 7)
        val repository = FinalizationRepository()
        val model = PhyVlabScreenModel(repository, PhyVlabSessionProtocol(AuthenticatedTransport))
        model.showActivityDetails(activity)
        model.submitSelectedActivity(emptyList(), finalize = true, filesChecked = true)
        assertEquals(0, repository.finalCalls)
        model.submitSelectedActivity(listOf(FileContent("report.pdf", "application/pdf", byteArrayOf(1))))
        assertEquals(1, repository.saveCalls)
        assertEquals(0, repository.finalCalls)
        assertTrue(model.state.value.assignmentDetail!!.isDraft)
        assertTrue(model.prepareFinalization())
        assertEquals(listOf("report.pdf"), model.state.value.assignmentDetail!!.submittedFiles.map { it.fileName })
        model.submitSelectedActivity(emptyList(), finalize = true)
        assertEquals(0, repository.finalCalls)
        assertTrue(model.prepareFinalization())
        model.submitSelectedActivity(emptyList(), finalize = true, filesChecked = true)
        assertEquals(1, repository.finalCalls)
        assertFalse(model.state.value.assignmentDetail!!.isDraft)
        model.submitSelectedActivity(emptyList(), finalize = true, filesChecked = true)
        assertEquals(1, repository.finalCalls)
    }

    @Test fun changedOrEmptyFileListCannotBeFinalized() = runBlocking {
        val course = PhyVlabCourse(72, "测试课程", "", 0, "https://phyvlab.bjtu.edu.cn/course/view.php?id=72")
        val repository = FinalizationRepository()
        val model = PhyVlabScreenModel(repository, PhyVlabSessionProtocol(AuthenticatedTransport))
        model.showActivityDetails(activity(course, 7))
        assertTrue(model.prepareFinalization())
        repository.detail = repository.detail.copy(submittedFiles = listOf(
            team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabSubmissionFile("changed.pdf")))
        model.submitSelectedActivity(emptyList(), finalize = true, filesChecked = true)
        assertEquals(0, repository.finalCalls)
        assertTrue(model.state.value.submissionFeedback!!.contains("重新检查"))
        repository.detail = repository.detail.copy(submittedFiles = emptyList())
        assertFalse(model.prepareFinalization())
        model.submitSelectedActivity(emptyList(), finalize = true, filesChecked = true)
        assertEquals(0, repository.finalCalls)
    }

    private class FinalizationRepository : PhyVlabRepository by FailingRepository {
        var saveCalls = 0
        var finalCalls = 0
        var detail = PhyVlabAssignmentDetail(submissionStatus = "草稿（未提交）", isDraft = true, canSubmit = true, canFinalize = true,
            submittedFiles = listOf(team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabSubmissionFile("report.pdf")))
        override suspend fun fetchAssignmentDetail(activity: PhyVlabActivity) = PhyVlabAssignmentDetailResult.Success(detail)
        override suspend fun saveAssignment(activity: PhyVlabActivity, files: List<FileContent>, removed: Set<String>): PhyVlabSubmissionResult {
            saveCalls++
            return PhyVlabSubmissionResult.Success
        }
        override suspend fun finalizationStatement(activity: PhyVlabActivity): String? = null
        override suspend fun finalizeAssignment(activity: PhyVlabActivity, acceptedStatement: String?): PhyVlabSubmissionResult {
            finalCalls++
            detail = detail.copy(submissionStatus = "已提交请评分", isDraft = false, canSubmit = false, canFinalize = false)
            return PhyVlabSubmissionResult.Success
        }
    }

    @Test fun draftOverridesCompletionMarkAndFinalSubmissionUpdatesHomeImmediately() = runBlocking {
        val course = PhyVlabCourse(72, "测试课程", "", 0, "https://phyvlab.bjtu.edu.cn/course/view.php?id=72")
        val activity = PhyVlabActivity(7, 72, course.name, "测试报告", "作业", "https://phyvlab.bjtu.edu.cn/mod/assign/view.php?id=7", dueTimestamp = 1792339140, completed = true)
        val draft = PhyVlabAssignmentDetail(submissionStatus = "草稿（未提交）", isDraft = true,
            submittedFiles = listOf(team.bjtuss.bjtuselfservice.shared.domain.phyvlab.PhyVlabSubmissionFile("draft.pdf")), canFinalize = true)
        val local = MemoryLocalDataSource(PhyVlabCacheSnapshot(listOf(course), listOf(activity), emptyList(), emptyList(), 1L))
        val repository = DetailRepository(draft)
        val model = PhyVlabScreenModel(repository, PhyVlabSessionProtocol(AuthenticatedTransport), localDataSource = local, accountScope = "fixture")
        model.initialize(refreshFromNetwork = false)
        model.showActivityDetails(activity)
        model.loadSelectedActivityDetail()
        assertFalse(model.state.value.activities.single().completed)
        assertFalse(model.state.value.agendaEvents.single().submitted)
        repository.freshDetail = draft.copy(submissionStatus = "已提交请评分", isDraft = false, canFinalize = false)
        model.loadSelectedActivityDetail(force = true)
        assertTrue(model.state.value.activities.single().completed)
        assertTrue(model.state.value.agendaEvents.single().submitted)
    }
    @Test
    fun assignmentDetailShowsCacheImmediatelyAndRefreshesItInBackground() = runBlocking {
        val course = PhyVlabCourse(
            id = 72,
            name = "大学物理I_(2026春)",
            category = "自然科学",
            progressPercent = 8,
            courseUrl = "https://phyvlab.bjtu.edu.cn/course/view.php?id=72",
        )
        val activity = PhyVlabActivity(
            id = 3689,
            courseId = course.id,
            courseName = course.name,
            title = "Chap 25-26",
            activityType = "作业",
            activityUrl = "https://phyvlab.bjtu.edu.cn/mod/assign/view.php?id=3689",
        )
        val cachedDetail = PhyVlabAssignmentDetail(
            description = "缓存中的作业要求",
            submissionStatus = "未提交",
        )
        val freshDetail = cachedDetail.copy(description = "网络返回的最新作业要求")
        val local = MemoryLocalDataSource(
            PhyVlabCacheSnapshot(
                courses = listOf(course),
                activities = listOf(activity),
                events = emptyList(),
                assignmentDetails = listOf(
                    PhyVlabCachedAssignmentDetail(course.id, activity.id, cachedDetail),
                ),
                savedAtEpochMillis = 123L,
            ),
        )
        val repository = DetailRepository(freshDetail)
        val model = PhyVlabScreenModel(
            repository = repository,
            sessionProtocol = PhyVlabSessionProtocol(AuthenticatedTransport),
            localDataSource = local,
            accountScope = "25531058",
        )

        model.initialize(refreshFromNetwork = false)
        model.showActivityDetails(activity)

        assertEquals(cachedDetail, model.state.value.assignmentDetail)
        assertFalse(model.state.value.isDetailLoading)

        model.loadSelectedActivityDetail()

        assertEquals(1, repository.detailRequestCount)
        assertEquals(freshDetail, model.state.value.assignmentDetail)
        assertFalse(model.state.value.isDetailLoading)
    }

    @Test
    fun loadsCacheBeforeNetworkAndKeepsItWhenTheCampusNetworkIsUnavailable() = runBlocking {
        val course = PhyVlabCourse(
            id = 72,
            name = "大学物理I_(2026春)",
            category = "自然科学",
            progressPercent = 8,
            courseUrl = "https://phyvlab.bjtu.edu.cn/course/view.php?id=72",
        )
        val activity = PhyVlabActivity(
            id = 3689,
            courseId = course.id,
            courseName = course.name,
            title = "Chap 25-26",
            activityType = "作业",
            activityUrl = "https://phyvlab.bjtu.edu.cn/mod/assign/view.php?id=3689",
            openText = "2026年06月10日 00:00",
            openTimestamp = 1781020800L,
            dueText = "2026年06月16日 00:00",
            dueTimestamp = 1781539200L,
        )
        val local = MemoryLocalDataSource(
            PhyVlabCacheSnapshot(
                courses = listOf(course),
                activities = listOf(activity),
                events = emptyList(),
                savedAtEpochMillis = 123L,
            ),
        )
        val model = PhyVlabScreenModel(
            repository = FailingRepository,
            sessionProtocol = PhyVlabSessionProtocol(UnavailableTransport),
            localDataSource = local,
            accountScope = "25531058",
        )

        model.initialize(refreshFromNetwork = false)

        assertEquals(PhyVlabContentSource.CACHE, model.state.value.contentSource)
        assertEquals(listOf(course), model.state.value.courses)
        assertEquals(listOf(activity), model.state.value.activities)
        assertEquals(2, model.state.value.agendaEvents.size)

        model.refresh()

        assertEquals(PhyVlabContentSource.CACHE, model.state.value.contentSource)
        assertEquals(listOf(course), model.state.value.courses)
        assertEquals(PhyVlabSyncFailure.NETWORK, model.state.value.failure)
        assertFalse(model.state.value.isLoading)
        assertNull(local.replaced)
    }

    @Test
    fun pageInitializationDoesNotRetryAfterHomeRefreshAndDetailNavigationKeepsFailure() = runBlocking {
        val course = PhyVlabCourse(
            id = 72,
            name = "大学物理I_(2026春)",
            category = "自然科学",
            progressPercent = 8,
            courseUrl = "https://phyvlab.bjtu.edu.cn/course/view.php?id=72",
        )
        val activity = PhyVlabActivity(
            id = 3689,
            courseId = course.id,
            courseName = course.name,
            title = "Chap 25-26",
            activityType = "作业",
            activityUrl = "https://phyvlab.bjtu.edu.cn/mod/assign/view.php?id=3689",
            openText = "2026年06月10日 00:00",
            openTimestamp = 1781020800L,
            dueText = "2026年06月16日 00:00",
            dueTimestamp = 1781539200L,
        )
        val local = MemoryLocalDataSource(
            PhyVlabCacheSnapshot(
                courses = listOf(course),
                activities = listOf(activity),
                events = emptyList(),
                savedAtEpochMillis = 123L,
            ),
        )
        val transport = CountingUnavailableTransport()
        val model = PhyVlabScreenModel(
            repository = FailingRepository,
            sessionProtocol = PhyVlabSessionProtocol(transport),
            localDataSource = local,
            accountScope = "25531058",
        )

        model.initialize(refreshFromNetwork = false)
        model.refresh()
        val requestsAfterHomeRefresh = transport.requestCount

        // 进入物理在线页时的 initialize() 不应把首页刚做过的失败刷新再执行一遍。
        model.initialize()

        assertEquals(requestsAfterHomeRefresh, transport.requestCount)
        assertEquals(PhyVlabSyncFailure.NETWORK, model.state.value.failure)

        // 打开/退出作业详情属于视图导航，不应清掉顶层的同步失败状态。
        model.selectCourse(course)
        model.showActivityDetails(activity)
        model.dismissActivityDetails()
        assertEquals(PhyVlabSyncFailure.NETWORK, model.state.value.failure)
    }

    @Test
    fun assignmentScheduleFollowsSelectedCourseWhileHomeAgendaKeepsBothCourses() = runBlocking {
        val physics = PhyVlabCourse(
            id = 76,
            name = "大学物理II_(2026秋)",
            category = "",
            progressPercent = 0,
            courseUrl = "https://phyvlab.bjtu.edu.cn/course/view.php?id=76",
        )
        val laboratory = PhyVlabCourse(
            id = 78,
            name = "物理实验II_(2026秋)",
            category = "",
            progressPercent = 0,
            courseUrl = "https://phyvlab.bjtu.edu.cn/course/view.php?id=78",
        )
        val local = MemoryLocalDataSource(
            PhyVlabCacheSnapshot(
                courses = listOf(physics, laboratory),
                activities = listOf(activity(physics, 3963), activity(laboratory, 3947)),
                events = emptyList(),
                savedAtEpochMillis = 123L,
            ),
        )
        val model = PhyVlabScreenModel(
            repository = FailingRepository,
            sessionProtocol = PhyVlabSessionProtocol(UnavailableTransport),
            localDataSource = local,
            accountScope = "25531058",
            nowProvider = { Instant.parse("2026-09-23T04:00:00Z") },
        )

        model.initialize(refreshFromNetwork = false)

        assertEquals(2, model.state.value.events.size)
        assertTrue(model.state.value.events.all { it.title.startsWith("${physics.name} · ") })
        assertEquals(4, model.state.value.agendaEvents.size)

        model.selectCourse(laboratory)

        assertEquals(2, model.state.value.events.size)
        assertTrue(model.state.value.events.all { it.title.startsWith("${laboratory.name} · ") })
        assertEquals(4, model.state.value.agendaEvents.size)
    }

    @Test
    fun agendaEventsCarrySubmittedSignalFromCompletedActivities() = runBlocking {
        val course = PhyVlabCourse(
            id = 76,
            name = "大学物理II_(2026秋)",
            category = "",
            progressPercent = 0,
            courseUrl = "https://phyvlab.bjtu.edu.cn/course/view.php?id=76",
        )
        val doneActivity = activity(course, 3963).copy(completed = true)
        val todoActivity = activity(course, 3947)
        // 日历事件用作业链接与活动关联；合并后已做信号不能丢。
        val calendarEvent = PhyVlabEvent(
            id = "9999",
            title = "chap 已到期",
            dateText = "09月24日",
            dayTimestamp = 1790179200L,
            eventUrl = doneActivity.activityUrl,
        )
        val local = MemoryLocalDataSource(
            PhyVlabCacheSnapshot(
                courses = listOf(course),
                activities = listOf(doneActivity, todoActivity),
                events = listOf(calendarEvent),
                savedAtEpochMillis = 123L,
            ),
        )
        val model = PhyVlabScreenModel(
            repository = FailingRepository,
            sessionProtocol = PhyVlabSessionProtocol(UnavailableTransport),
            localDataSource = local,
            accountScope = "25531058",
        )

        model.initialize(refreshFromNetwork = false)

        val byId = model.state.value.agendaEvents.associateBy(PhyVlabEvent::id)
        assertEquals(4, byId.size)
        assertTrue(byId["9999"]?.submitted == true)
        assertTrue(byId["activity-76-3963-start"]?.submitted == true)
        assertFalse(byId["activity-76-3947-due"]?.submitted == true)
        assertFalse(byId["activity-76-3947-start"]?.submitted == true)
    }

    @Test
    fun concurrentPostLoginRefreshesReadTheNewSessionOnce() = runBlocking {
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        var authenticated = false
        var calls = 0
        val gatedTransport = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
                calls += 1
                if (calls == 1) {
                    firstEntered.complete(Unit)
                    releaseFirst.await()
                }
                return if (authenticated) {
                    SchoolHttpResponse(200, "https://phyvlab.bjtu.edu.cn/login/index.php", body = "<a href=\"/login/logout.php\">退出登录</a>".encodeToByteArray())
                } else {
                    SchoolHttpResponse(200, "https://phyvlab.bjtu.edu.cn/login/index.php", body = "<form id=\"login\"><input name=\"logintoken\" type=\"hidden\" value=\"t\"><input name=\"username\"><input name=\"password\"><div id=\"aliyun-captcha-element\"></div></form>".encodeToByteArray())
                }
            }
            override fun clearSession() = Unit
        }
        val courses = listOf(PhyVlabCourse(1, "物理在线", "", 0, "https://phyvlab.bjtu.edu.cn/course/view.php?id=1"))
        val repository = object : PhyVlabRepository {
            override suspend fun fetchCourses() = PhyVlabCoursesResult.Success(courses)
            override suspend fun fetchCourseActivities(course: PhyVlabCourse) = PhyVlabActivitiesResult.Success(emptyList())
            override suspend fun fetchEvents(monthTimestampSeconds: Long) = PhyVlabEventsResult.Success(emptyList())
            override suspend fun fetchAssignmentDetail(activity: PhyVlabActivity) = error("unused")
            override suspend fun submitAssignment(activity: PhyVlabActivity, files: List<FileContent>) = error("unused")
        }
        val model = PhyVlabScreenModel(repository, PhyVlabSessionProtocol(gatedTransport))
        val first = async(Dispatchers.Default) { model.refresh() }
        withTimeout(5_000) { firstEntered.await() }

        authenticated = true
        model.sessionChanged()
        val afterAuth = async(Dispatchers.Default) { model.refreshAfterLogin() }
        val concurrentAfterAuth = async(Dispatchers.Default) { model.refreshAfterLogin() }
        withTimeout(5_000) { model.refresh() }
        releaseFirst.complete(Unit)
        withTimeout(5_000) { first.await(); afterAuth.await(); concurrentAfterAuth.await() }

        assertEquals(2, calls)
        assertEquals(courses, model.state.value.courses)
        assertFalse(model.state.value.accountLoginRequired)

        // A normal refresh already read the next verified session before its follow-up arrived.
        model.sessionChanged()
        model.refresh()
        assertEquals(3, calls)
        model.refreshAfterLogin()
        assertEquals(3, calls)
    }

    @Test
    fun postLoginRefreshRetriesUntilCoursesAndActivitiesSucceed() = runBlocking {
        val course = PhyVlabCourse(72, "测试课程", "", 0, "https://phyvlab.bjtu.edu.cn/course/view.php?id=72")
        val assignment = activity(course, 7)
        var courseReads = 0
        var activityReads = 0
        val repository = object : PhyVlabRepository by FailingRepository {
            override suspend fun fetchCourses(): PhyVlabCoursesResult =
                if (++courseReads == 1) PhyVlabCoursesResult.Failure(PhyVlabSyncFailure.NETWORK)
                else PhyVlabCoursesResult.Success(listOf(course))

            override suspend fun fetchCourseActivities(course: PhyVlabCourse): PhyVlabActivitiesResult =
                if (++activityReads == 1) PhyVlabActivitiesResult.Failure(PhyVlabSyncFailure.NETWORK)
                else PhyVlabActivitiesResult.Success(listOf(assignment))
        }
        val model = PhyVlabScreenModel(repository, PhyVlabSessionProtocol(AuthenticatedTransport))

        model.sessionChanged()
        model.refresh()
        assertEquals(1, courseReads)
        assertEquals(PhyVlabSyncFailure.NETWORK, model.state.value.failure)

        model.refreshAfterLogin()
        assertEquals(1, activityReads)
        assertEquals(PhyVlabSyncFailure.NETWORK, model.state.value.failure)

        model.refreshAfterLogin()
        assertEquals(listOf(assignment), model.state.value.activities)
        assertNull(model.state.value.failure)

        model.refreshAfterLogin()
        assertEquals(3, courseReads)
        assertEquals(2, activityReads)
    }

    @Test
    fun agentDetailAndAttachmentKeepCaptchaReasonWithoutRetryingBlockedBatch() = runBlocking {
        val transport = AgentLoginTransport()
        val model = PhyVlabScreenModel(
            FailingRepository, PhyVlabSessionProtocol(transport) { Credentials("test-user", "test-password") },
        )
        val course = PhyVlabCourse(72, "测试课程", "", 0, "https://phyvlab.bjtu.edu.cn/course/view.php?id=72")
        val attachment = PhyVlabAttachment("老师附件.pdf", "https://phyvlab.bjtu.edu.cn/pluginfile.php/test")
        val before = model.state.value
        model.beginAgentDetailBatch()
        try {
            assertEquals(PhyVlabAssignmentDetailResult.Failure(PhyVlabSyncFailure.CAPTCHA_REQUIRED), model.fetchDetailForAgent(activity(course, 7)))
            assertEquals(PhyVlabAttachmentResult.Failure(PhyVlabSyncFailure.CAPTCHA_REQUIRED), model.downloadAttachmentForAgent(attachment))
            // 登录页要求验证码时先静默打卡一次，被拒后再交给人工面板；仍然不发密码。
            assertEquals(listOf(SchoolHttpMethod.GET, SchoolHttpMethod.POST), transport.methods)
            assertEquals(before, model.state.value)
        } finally {
            model.endAgentDetailBatch()
        }
        assertEquals(PhyVlabAttachmentResult.Failure(PhyVlabSyncFailure.CAPTCHA_REQUIRED), model.downloadAttachmentForAgent(attachment))
        assertEquals(
            listOf(SchoolHttpMethod.GET, SchoolHttpMethod.POST, SchoolHttpMethod.GET, SchoolHttpMethod.POST),
            transport.methods,
        )
    }

    @Test
    fun agentAttachmentReportsCaptchaEncounteredWhileRecoveringExpiredSession() = runBlocking {
        val transport = AgentLoginTransport(authenticatedOnce = true)
        var downloads = 0
        val repository = object : PhyVlabRepository by FailingRepository {
            override suspend fun downloadAttachment(attachment: PhyVlabAttachment): PhyVlabAttachmentResult {
                downloads++
                return PhyVlabAttachmentResult.Failure(PhyVlabSyncFailure.SESSION_EXPIRED)
            }
        }
        val model = PhyVlabScreenModel(repository, PhyVlabSessionProtocol(transport) { Credentials("test-user", "test-password") })
        val attachment = PhyVlabAttachment("老师附件.pdf", "https://phyvlab.bjtu.edu.cn/pluginfile.php/test")

        assertEquals(PhyVlabAttachmentResult.Failure(PhyVlabSyncFailure.CAPTCHA_REQUIRED), model.downloadAttachmentForAgent(attachment))
        assertEquals(1, downloads)
        assertEquals(
            listOf(SchoolHttpMethod.GET, SchoolHttpMethod.GET, SchoolHttpMethod.POST),
            transport.methods,
        )
    }

    @Test
    fun rejectedSilentCaptchaLeavesTheManualEntryAvailable() = runBlocking {
        val transport = CaptchaLoginTransport(verifyResponse = """{"ok":false}""")
        val model = PhyVlabScreenModel(
            FailingRepository,
            PhyVlabSessionProtocol(transport) { Credentials("test-user", "test-password") },
        )

        model.refresh()

        assertTrue(model.state.value.accountLoginRequired)
        assertTrue(model.state.value.captchaRequired)
        // WaitingManual：自动打卡被拒后，手动入口仍然可用。
        assertTrue(model.state.value.manualCaptchaAvailable)
        assertTrue(transport.requests.none { "password" in it.formFields })
        assertEquals(1, transport.requests.count { it.url == CAPTCHA_VERIFY })
    }

    @Test
    fun automaticNetworkFailureStillKeepsTheManualCaptchaEntry() = runBlocking {
        val model = PhyVlabScreenModel(
            FailingRepository,
            PhyVlabSessionProtocol(UnavailableTransport) { Credentials("test-user", "test-password") },
        )

        model.refresh()

        assertEquals(PhyVlabSyncFailure.NETWORK, model.state.value.failure)
        assertTrue(model.state.value.manualCaptchaAvailable)
    }

    @Test
    fun expiredSessionFailureStillKeepsTheManualCaptchaEntry() = runBlocking {
        val model = PhyVlabScreenModel(
            FailingRepository,
            PhyVlabSessionProtocol(PlainLoginTransport) { Credentials("test-user", "test-password") },
        )

        model.refresh()

        assertEquals(PhyVlabSyncFailure.SESSION_EXPIRED, model.state.value.failure)
        assertTrue(model.state.value.accountLoginRequired)
        assertTrue(model.state.value.manualCaptchaAvailable)
    }

    @Test
    fun manualLoginSuccessClearsFailureStateAndRemembersTheSession() = runBlocking {
        val vault = RecordingSessionVault()
        val model = PhyVlabScreenModel(
            FailingRepository,
            PhyVlabSessionProtocol(SessionCookieTransport(), vault),
        )
        model.manualCredentialsRejected()
        assertTrue(model.state.value.manualCaptchaAvailable)

        assertTrue(model.manualLoginSucceeded("fixture-lab"))

        assertFalse(model.state.value.accountLoginRequired)
        assertFalse(model.state.value.accountRejected)
        assertFalse(model.state.value.captchaRequired)
        assertFalse(model.state.value.manualCaptchaAvailable)
        assertNull(model.state.value.failure)
        assertEquals("fixture-lab", vault.entry?.username)
    }

    @Test
    fun manualLoginWaitsUntilTheAutomaticAttemptReleasesTheSessionMutex() = runBlocking {
        val firstEntered = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val methods = mutableListOf<SchoolHttpMethod>()
        val gated = object : SchoolHttpTransport {
            override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
                methods += request.method
                firstEntered.complete(Unit)
                releaseFirst.await()
                return SchoolHttpResponse(200, CAPTCHA_LOGIN, body = CAPTCHA_LOGIN_HTML.encodeToByteArray())
            }

            override fun clearSession() = Unit
        }
        val model = PhyVlabScreenModel(
            FailingRepository,
            PhyVlabSessionProtocol(gated) { Credentials("test-user", "test-password") },
        )
        val auto = async { model.refresh() }
        withTimeout(5_000) { firstEntered.await() }

        val manualEntered = CompletableDeferred<Unit>()
        val manual = async {
            model.awaitAutoLoginIdle()
            manualEntered.complete(Unit)
        }
        yield()
        // 自动流程还握着登录互斥锁：手动入口必须先等它结束，不能并发 submitLogin。
        assertFalse(manualEntered.isCompleted)

        releaseFirst.complete(Unit)
        withTimeout(5_000) { auto.await(); manual.await() }
        assertTrue(manualEntered.isCompleted)
        // 自动流程只做一次登录页读取与一次静默打卡，没有并发的第二次密码提交。
        assertEquals(listOf(SchoolHttpMethod.GET, SchoolHttpMethod.POST), methods)
    }

    private class RecordingSessionVault : CredentialVault {
        var entry: Credentials? = null

        override suspend fun save(credentials: Credentials) {
            entry = credentials
        }

        override suspend fun load(): Credentials? = entry

        override suspend fun clear() {
            entry = null
        }
    }

    private class SessionCookieTransport : SchoolHttpTransport {
        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = SchoolHttpResponse(
            statusCode = 200,
            finalUrl = CAPTCHA_LOGIN,
            body = "<a href=\"/login/logout.php\">退出登录</a>".encodeToByteArray(),
        )

        override suspend fun sessionCookiesFor(url: String): List<SchoolSessionCookie> =
            listOf(SchoolSessionCookie("MoodleSession", "session-fixture", domain = "phyvlab.bjtu.edu.cn"))

        override fun clearSession() = Unit
    }

    private class CaptchaLoginTransport(private val verifyResponse: String) : SchoolHttpTransport {
        val requests = mutableListOf<SchoolHttpRequest>()

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
            requests += request
            return if (request.url == CAPTCHA_VERIFY) {
                SchoolHttpResponse(200, request.url, body = verifyResponse.encodeToByteArray())
            } else {
                SchoolHttpResponse(200, CAPTCHA_LOGIN, body = CAPTCHA_LOGIN_HTML.encodeToByteArray())
            }
        }

        override fun clearSession() = Unit
    }

    private object PlainLoginTransport : SchoolHttpTransport {
        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = SchoolHttpResponse(
            statusCode = 200,
            finalUrl = CAPTCHA_LOGIN,
            body = PLAIN_LOGIN_HTML.encodeToByteArray(),
        )

        override fun clearSession() = Unit
    }

    private companion object {
        const val CAPTCHA_LOGIN = "https://phyvlab.bjtu.edu.cn/login/index.php"
        const val CAPTCHA_VERIFY = "https://phyvlab.bjtu.edu.cn/login/captcha_verify.php"
        val PLAIN_LOGIN_HTML = """
            <html><body>
              <form action="https://phyvlab.bjtu.edu.cn/login/index.php" method="post" id="login">
                <input id="anchor" type="hidden" name="anchor" value="">
                <input type="hidden" name="logintoken" value="token-fixture">
                <input type="text" name="username" id="username">
                <input type="password" name="password" id="password">
              </form>
            </body></html>
        """.trimIndent()
        val CAPTCHA_LOGIN_HTML = """
            <html><body>
              <form action="https://phyvlab.bjtu.edu.cn/login/index.php" method="post" id="login">
                <input id="anchor" type="hidden" name="anchor" value="">
                <input type="hidden" name="logintoken" value="token-fixture">
                <input type="text" name="username" id="username">
                <input type="password" name="password" id="password">
                <div id="aliyun-captcha-element"></div>
              </form>
              <script>initAlicom4({captchaId: 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'})</script>
            </body></html>
        """.trimIndent()
    }

    private class AgentLoginTransport(private val authenticatedOnce: Boolean = false) : SchoolHttpTransport {
        val methods = mutableListOf<SchoolHttpMethod>()

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
            methods += request.method
            return if (authenticatedOnce && methods.size == 1) AuthenticatedTransport.execute(request) else SchoolHttpResponse(
                statusCode = 200,
                finalUrl = request.url,
                body = "<form id='login'><div id='aliyun-captcha-element'></div></form>".encodeToByteArray(),
            )
        }

        override fun clearSession() = Unit
    }

    private fun activity(course: PhyVlabCourse, id: Int) = PhyVlabActivity(
        id = id,
        courseId = course.id,
        courseName = course.name,
        title = "作业 $id",
        activityType = "作业",
        activityUrl = "https://phyvlab.bjtu.edu.cn/mod/assign/view.php?id=$id",
        openText = "2026年09月23日 00:00",
        openTimestamp = 1790092800L,
        dueText = "2026年09月24日 00:00",
        dueTimestamp = 1790179200L,
    )

    private class MemoryLocalDataSource(
        private val snapshot: PhyVlabCacheSnapshot,
    ) : PhyVlabLocalDataSource {
        var replaced: PhyVlabCacheSnapshot? = null

        override fun load(accountScope: String): PhyVlabCacheSnapshot = snapshot

        override fun replace(accountScope: String, snapshot: PhyVlabCacheSnapshot) {
            replaced = snapshot
        }
    }

    private object FailingRepository : PhyVlabRepository {
        override suspend fun fetchCourses(): PhyVlabCoursesResult = error("not reached")

        override suspend fun fetchCourseActivities(course: PhyVlabCourse): PhyVlabActivitiesResult =
            error("not reached")

        override suspend fun fetchEvents(monthTimestampSeconds: Long): PhyVlabEventsResult = error("not reached")

        override suspend fun fetchAssignmentDetail(activity: PhyVlabActivity): PhyVlabAssignmentDetailResult =
            error("not reached")

        override suspend fun submitAssignment(
            activity: PhyVlabActivity,
            files: List<FileContent>,
        ): PhyVlabSubmissionResult = error("not reached")
    }

    private class DetailRepository(
        var freshDetail: PhyVlabAssignmentDetail,
    ) : PhyVlabRepository {
        var detailRequestCount = 0

        override suspend fun fetchCourses(): PhyVlabCoursesResult = error("not reached")

        override suspend fun fetchCourseActivities(course: PhyVlabCourse): PhyVlabActivitiesResult =
            error("not reached")

        override suspend fun fetchEvents(monthTimestampSeconds: Long): PhyVlabEventsResult =
            error("not reached")

        override suspend fun fetchAssignmentDetail(activity: PhyVlabActivity): PhyVlabAssignmentDetailResult {
            detailRequestCount += 1
            return PhyVlabAssignmentDetailResult.Success(freshDetail)
        }

        override suspend fun submitAssignment(
            activity: PhyVlabActivity,
            files: List<FileContent>,
        ): PhyVlabSubmissionResult = error("not reached")
    }

    private object AuthenticatedTransport : SchoolHttpTransport {
        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse = SchoolHttpResponse(
            statusCode = 200,
            finalUrl = "https://phyvlab.bjtu.edu.cn/login/index.php",
            body = "<a href=\"/login/logout.php\">退出登录</a>".encodeToByteArray(),
        )

        override fun clearSession() = Unit
    }

    private object UnavailableTransport : SchoolHttpTransport {
        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse =
            error("campus network unavailable")

        override fun clearSession() = Unit
    }

    private class CountingUnavailableTransport : SchoolHttpTransport {
        var requestCount: Int = 0

        override suspend fun execute(request: SchoolHttpRequest): SchoolHttpResponse {
            requestCount += 1
            error("campus network unavailable")
        }

        override fun clearSession() = Unit
    }
}
