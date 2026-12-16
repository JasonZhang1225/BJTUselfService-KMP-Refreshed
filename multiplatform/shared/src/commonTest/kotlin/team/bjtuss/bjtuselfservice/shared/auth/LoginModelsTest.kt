package team.bjtuss.bjtuselfservice.shared.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LoginModelsTest {
    @Test
    fun credentialsNeverExposePasswordInToString() {
        val credentials = Credentials("student", "top-secret")
        assertFalse(credentials.toString().contains("top-secret"))
        assertFalse(credentials.toString().contains("student"))
        assertEquals(true, credentials.isValid)
    }

    @Test
    fun stateMachineOnlyAcceptsOrderedTransitions() {
        val challenge = CaptchaChallenge("https://cas.example/login", "csrf", "captcha", byteArrayOf(1))
        val profile = StudentProfile("测试用户", "student", "学生", "测试学院")

        var state: LoginState = LoginState.SignedOut
        state = reduceLoginState(state, LoginEvent.Start)
        assertEquals(LoginState.CheckingSession, state)
        state = reduceLoginState(state, LoginEvent.ChallengeLoaded(challenge))
        state = reduceLoginState(state, LoginEvent.SubmitCredentials)
        assertEquals(LoginState.SubmittingCredentials, state)
        state = reduceLoginState(state, LoginEvent.MisAuthenticated(profile))
        state = reduceLoginState(state, LoginEvent.AcademicLinked)
        assertEquals(LoginState.SignedIn(profile), state)
        assertEquals(LoginState.SignedOut, reduceLoginState(state, LoginEvent.Logout))
    }

    @Test
    fun outOfOrderEventsDoNotSkipAuthenticationSteps() {
        val profile = StudentProfile("测试用户", "student", "学生", "测试学院")
        val state: LoginState = LoginState.SignedOut

        assertEquals(state, reduceLoginState(state, LoginEvent.MisAuthenticated(profile)))
        assertEquals(state, reduceLoginState(state, LoginEvent.AcademicLinked))
    }

    @Test
    fun connectivityFailuresEnterOfflineModeInsteadOfLoginPrompt() {
        assertTrue(LoginFailure.NETWORK.isEntryConnectivityFailure)
        // 移动数据/网关/5xx 常表现为登录页结构不符合预期，但对用户来说仍是“连不上”。
        assertTrue(LoginFailure.MALFORMED_RESPONSE.isEntryConnectivityFailure)
    }

    @Test
    fun explicitAuthenticationFailuresStillRequireManualLogin() {
        listOf(
            LoginFailure.INVALID_CREDENTIALS,
            LoginFailure.ACCOUNT_REJECTED,
            LoginFailure.CAPTCHA_REJECTED,
            LoginFailure.CAPTCHA_RECOGNITION_FAILED,
            LoginFailure.SESSION_EXPIRED,
        ).forEach { reason ->
            assertFalse(reason.isEntryConnectivityFailure, reason.name)
        }
    }

    @Test
    fun silentFailureKeepsChallengeForDirectCaptchaEntry() {
        val challenge = CaptchaChallenge(
            loginPageUrl = "https://sso.bjtu.edu.cn/o/authorize/",
            csrfToken = "",
            captchaId = "captcha-id",
            imageBytes = byteArrayOf(1, 2, 3),
        )
        val failure = SilentAutoLoginFailure(
            reason = LoginFailure.CAPTCHA_REJECTED,
            attempts = 1,
            challenge = challenge,
        )

        assertEquals(LoginFailure.CAPTCHA_REJECTED, failure.reason)
        assertEquals(1, failure.attempts)
        assertEquals(challenge, failure.challenge)
    }
}
