package team.bjtuss.bjtuselfservice.shared.auth

import team.bjtuss.bjtuselfservice.shared.network.isServerCertificateError
import kotlinx.coroutines.CancellationException

// Only fetching the login page/challenge may retry; credentials are submitted at most once.
const val DEFAULT_AUTO_LOGIN_ATTEMPTS = 3

interface LoginAutomationGateway {
    suspend fun requestCaptchaChallenge(studentId: String): ChallengeResult

    suspend fun authenticateMis(
        credentials: Credentials,
        challenge: CaptchaChallenge,
        captchaAnswer: String,
    ): AuthenticationResult
}

sealed interface AutomaticLoginResult {
    data class SessionActive(val profile: StudentProfile) : AutomaticLoginResult
    data class Authenticated(val profile: StudentProfile, val attempts: Int) : AutomaticLoginResult
    data class ManualRequired(
        val challenge: CaptchaChallenge?,
        val reason: LoginFailure,
        val attempts: Int,
    ) : AutomaticLoginResult
}

class AutomaticLoginCoordinator(
    private val gateway: LoginAutomationGateway,
    private val captchaRecognizer: CaptchaRecognizer,
    private val maximumAttempts: Int = DEFAULT_AUTO_LOGIN_ATTEMPTS,
) {
    init {
        require(maximumAttempts in 1..3)
    }

    suspend fun login(
        credentials: Credentials,
        onAttempt: (Int, Int) -> Unit = { _, _ -> },
    ): AutomaticLoginResult {
        if (!credentials.isValid) {
            return AutomaticLoginResult.ManualRequired(
                challenge = null,
                reason = LoginFailure.INVALID_CREDENTIALS,
                attempts = 0,
            )
        }

        var latestChallenge: CaptchaChallenge? = null
        var latestFailure = LoginFailure.CAPTCHA_RECOGNITION_FAILED
        repeat(maximumAttempts) { index ->
            val attempt = index + 1
            onAttempt(attempt, maximumAttempts)
            val challenge = try {
                gateway.requestCaptchaChallenge(credentials.username)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                latestFailure = error.loginNetworkFailure()
                if (latestFailure == LoginFailure.CERTIFICATE) {
                    return AutomaticLoginResult.ManualRequired(null, latestFailure, attempt)
                }
                return@repeat
            }
            when (challenge) {
                is ChallengeResult.SessionActive -> {
                    return AutomaticLoginResult.SessionActive(challenge.profile)
                }
                is ChallengeResult.Failed -> {
                    latestFailure = challenge.reason
                }
                is ChallengeResult.Ready -> {
                    latestChallenge = challenge.challenge
                    val answer = when {
                        // 统一身份认证默认免验证码：直接提交账号密码。
                        !challenge.challenge.requiresCaptcha -> ""
                        // 学校要求的字母数字验证码不是算式模型能识别的，直接交给用户手动输入。
                        !challenge.challenge.autoRecognizable -> return AutomaticLoginResult.ManualRequired(
                            challenge = challenge.challenge,
                            reason = LoginFailure.CAPTCHA_REJECTED,
                            attempts = attempt,
                        )
                        else -> {
                            val recognition = try {
                                captchaRecognizer.recognize(challenge.challenge.imageBytes)
                            } catch (error: CancellationException) {
                                throw error
                            } catch (_: Exception) {
                                latestFailure = LoginFailure.CAPTCHA_RECOGNITION_FAILED
                                return@repeat
                            }
                            when (recognition) {
                                is CaptchaRecognitionResult.Failed -> {
                                    // No bundled model: keep this image for manual entry instead of
                                    // fetching two more challenges that cannot be recognized either.
                                    if (recognition.reason == CaptchaRecognitionFailure.MODEL_UNAVAILABLE) {
                                        return AutomaticLoginResult.ManualRequired(
                                            challenge = challenge.challenge,
                                            reason = LoginFailure.CAPTCHA_RECOGNITION_FAILED,
                                            attempts = attempt,
                                        )
                                    }
                                    latestFailure = LoginFailure.CAPTCHA_RECOGNITION_FAILED
                                    return@repeat
                                }
                                is CaptchaRecognitionResult.Success -> recognition.value.answer
                            }
                        }
                    }
                    val authentication = try {
                        gateway.authenticateMis(credentials, challenge.challenge, answer)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        // The server may already have received the password. Never replay the POST.
                        return AutomaticLoginResult.ManualRequired(
                            challenge = null,
                            reason = error.loginNetworkFailure(),
                            attempts = attempt,
                        )
                    }
                    when (authentication) {
                        is AuthenticationResult.Success -> {
                            return AutomaticLoginResult.Authenticated(
                                profile = authentication.profile,
                                attempts = attempt,
                            )
                        }
                        is AuthenticationResult.Failed -> {
                            // Any credential submission failure requires user action, including
                            // password rejection, a captcha requirement and an unclear response.
                            return AutomaticLoginResult.ManualRequired(
                                challenge = null,
                                reason = authentication.reason,
                                attempts = attempt,
                            )
                        }
                    }
                }
            }
        }
        return AutomaticLoginResult.ManualRequired(
            challenge = latestChallenge,
            reason = latestFailure,
            attempts = maximumAttempts,
        )
    }
}

internal fun Throwable.loginNetworkFailure(): LoginFailure =
    if (generateSequence(this) { it.cause }.take(16).any { it.isServerCertificateError() }) {
        LoginFailure.CERTIFICATE
    } else {
        LoginFailure.NETWORK
    }
