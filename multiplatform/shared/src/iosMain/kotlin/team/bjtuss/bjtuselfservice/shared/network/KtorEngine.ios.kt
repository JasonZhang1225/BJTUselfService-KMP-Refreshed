@file:OptIn(kotlinx.cinterop.UnsafeNumber::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package team.bjtuss.bjtuselfservice.shared.network

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.engine.darwin.DarwinClientEngineConfig
import io.ktor.client.engine.darwin.DarwinHttpRequestException
import platform.Foundation.*

/** The host uses Security.framework to evaluate the original server leaf and policies. */
object MisServerTrust {
    val intermediatePem: String get() = GEOTRUST_G2_TLS_CN_2022_CA1_PEM

    internal var evaluate: ((NSURLAuthenticationChallenge, String) -> NSURLCredential?)? = null
        private set

    fun install(handler: (NSURLAuthenticationChallenge, String) -> NSURLCredential?) {
        evaluate = handler
    }
}

private object SchoolDarwinEngineFactory : HttpClientEngineFactory<DarwinClientEngineConfig> {
    override fun create(block: DarwinClientEngineConfig.() -> Unit): HttpClientEngine = Darwin.create {
        block()
        handleChallenge { _, _, challenge, complete ->
            val space = challenge.protectionSpace
            val credential = if ((space.host.equals("mis.bjtu.edu.cn", ignoreCase = true) ||
                    space.host.equals("citel.bjtu.edu.cn", ignoreCase = true)) &&
                space.authenticationMethod == NSURLAuthenticationMethodServerTrust
            ) {
                MisServerTrust.evaluate?.invoke(challenge, GEOTRUST_G2_TLS_CN_2022_CA1_PEM)
            } else null
            if (credential == null) complete(NSURLSessionAuthChallengePerformDefaultHandling, null)
            else complete(NSURLSessionAuthChallengeUseCredential, credential)
        }
    }
}

actual fun schoolHttpEngineFactory(): HttpClientEngineFactory<*> = SchoolDarwinEngineFactory

internal actual fun Throwable.isServerCertificateError(): Boolean {
    val error = (this as? DarwinHttpRequestException)?.origin ?: return false
    return isAppleServerCertificateError(
        error.domain.orEmpty(), error.code,
        hasPeerTrust = error.userInfo.containsKey("NSURLErrorFailingURLPeerTrustErrorKey"),
    )
}
