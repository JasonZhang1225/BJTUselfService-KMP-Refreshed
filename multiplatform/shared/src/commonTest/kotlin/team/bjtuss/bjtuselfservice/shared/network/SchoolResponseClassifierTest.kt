package team.bjtuss.bjtuselfservice.shared.network

import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.network.sockets.SocketTimeoutException
import io.ktor.client.plugins.HttpRequestTimeoutException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SchoolResponseClassifierTest {
    @Test
    fun distinguishesTimeoutFromGeneralNetworkException() {
        assertEquals(
            SchoolHttpFailureKind.TIMEOUT,
            SchoolNetworkException("failed", HttpRequestTimeoutException("https://aa.bjtu.edu.cn/", 30_000L))
                .classifyNetworkFailure(),
        )
        assertEquals(
            SchoolHttpFailureKind.TIMEOUT,
            SchoolNetworkException("failed", SocketTimeoutException("read timed out"))
                .classifyNetworkFailure(),
        )
        assertEquals(
            SchoolHttpFailureKind.TIMEOUT,
            SchoolNetworkException("failed", ConnectTimeoutException("connect timeout"))
                .classifyNetworkFailure(),
        )
        assertEquals(
            SchoolHttpFailureKind.NETWORK,
            SchoolNetworkException("failed", RuntimeException("ECONNREFUSED"))
                .classifyNetworkFailure(),
        )
    }

    @Test
    fun distinguishes401Login403WafAnd429RateLimitInsteadOfSwallowingAsNetwork() {
        val unauthorized = SchoolHttpResponse(401, "https://aa.bjtu.edu.cn/score/scores/stu/view/")
        assertEquals(SchoolHttpFailureKind.SESSION_EXPIRED, unauthorized.classifyFailure(SchoolEndpoints.AA_ORIGIN))

        val tooMany = SchoolHttpResponse(429, "https://aa.bjtu.edu.cn/score/scores/stu/view/")
        assertEquals(SchoolHttpFailureKind.RATE_LIMITED, tooMany.classifyFailure(SchoolEndpoints.AA_ORIGIN))

        val overloaded = SchoolHttpResponse(503, "http://123.121.147.7:88/ve/back/coursePlatform/homeWork.shtml")
        assertEquals(SchoolHttpFailureKind.RATE_LIMITED, overloaded.classifyFailure())

        val waf403 = SchoolHttpResponse(
            statusCode = 403,
            finalUrl = "https://aa.bjtu.edu.cn/course_selection/courseselecttask/schedule/",
            body = "<html><title>403 Forbidden</title><body>Access Denied</body></html>".encodeToByteArray(),
        )
        assertEquals(SchoolHttpFailureKind.ACCESS_BLOCKED, waf403.classifyFailure(SchoolEndpoints.AA_ORIGIN))

        // 403 但返回的是明确登录页，应判为 SESSION_EXPIRED 以便触发会话恢复
        val login403 = SchoolHttpResponse(
            statusCode = 403,
            finalUrl = "https://sso.bjtu.edu.cn/sso/login",
            body = "<html><form><input type=\"password\"></form></html>".encodeToByteArray(),
        )
        assertEquals(SchoolHttpFailureKind.SESSION_EXPIRED, login403.classifyFailure(SchoolEndpoints.AA_ORIGIN))
    }

    @Test
    fun detectsLoginPageRateLimitAndWafReturnedWithHttp200() {
        val login200 = SchoolHttpResponse(
            statusCode = 200,
            finalUrl = "https://aa.bjtu.edu.cn/course_selection/courseselect/stuschedule/",
            body = "<!doctype html><form><input name=\"password\" type=\"password\"></form>".encodeToByteArray(),
        )
        assertEquals(SchoolHttpFailureKind.SESSION_EXPIRED, login200.classifyFailure(SchoolEndpoints.AA_ORIGIN))

        val rateLimit200 = SchoolHttpResponse(
            statusCode = 200,
            finalUrl = "https://aa.bjtu.edu.cn/course_selection/courseselect/stuschedule/",
            body = "<html><body>您的访问过于频繁，请稍后再试</body></html>".encodeToByteArray(),
        )
        assertEquals(SchoolHttpFailureKind.RATE_LIMITED, rateLimit200.classifyFailure(SchoolEndpoints.AA_ORIGIN))

        val waf200 = SchoolHttpResponse(
            statusCode = 200,
            finalUrl = "https://aa.bjtu.edu.cn/score/scores/stu/view/",
            body = "<html><title>安全拦截</title><body>请求被拦截，请联系管理员</body></html>".encodeToByteArray(),
        )
        assertEquals(SchoolHttpFailureKind.ACCESS_BLOCKED, waf200.classifyFailure(SchoolEndpoints.AA_ORIGIN))

        val normal = SchoolHttpResponse(
            statusCode = 200,
            finalUrl = "https://aa.bjtu.edu.cn/score/scores/stu/view/",
            body = "<!doctype html><table><tr><td>离散数学</td></tr></table>".encodeToByteArray(),
        )
        assertNull(normal.classifyFailure(SchoolEndpoints.AA_ORIGIN))
    }

    @Test
    fun endpointLabelRedactsQueryTokens() {
        val labeled = safeEndpointLabel("https://sso.bjtu.edu.cn/o/authorize/?code=SECRET_TOKEN&ticket=ST-123#frag")
        assertEquals("https://sso.bjtu.edu.cn/o/authorize/", labeled)
        assertFalse("SECRET_TOKEN" in labeled)
        assertFalse("ST-123" in labeled)
        assertTrue(safeEndpointLabel("http://123.121.147.7:88/ve/back/coursePlatform/homeWork.shtml?cId=17")
            .endsWith("123.121.147.7:88/ve/back/coursePlatform/homeWork.shtml"))
    }
}
