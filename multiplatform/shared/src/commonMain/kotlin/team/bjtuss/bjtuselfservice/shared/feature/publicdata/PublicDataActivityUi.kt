package team.bjtuss.bjtuselfservice.shared.feature.publicdata

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlin.time.Instant

/**
 * 由当前公开数据状态与系统时钟推导活动卡片/主题覆盖。
 *
 * 主题是否生效严格按活动起止时间与当前时刻计算：离线或刷新失败时使用缓存内容仍会按时结束；
 * 在活动开始/结束边界自动唤醒重组，不需要网络请求。Debug 预览可临时覆盖为合成活动。
 */
@Composable
internal fun rememberPublicDataActivityView(
    state: PublicDataState?,
    previewTheme: PublicDataActivityTheme? = null,
    now: () -> Instant = { Clock.System.now() },
): PublicDataActivityView {
    val payload = state?.payload
    val dismissed = state?.dismissedActivityThemeIds
    var view by remember(payload, dismissed, previewTheme) {
        mutableStateOf(publicDataActivityViewAt(state, now(), previewTheme))
    }
    LaunchedEffect(payload, dismissed, previewTheme) {
        if (previewTheme != null) {
            view = publicDataActivityViewAt(state, now(), previewTheme)
            return@LaunchedEffect
        }
        while (true) {
            val current = now()
            view = publicDataActivityViewAt(state, current, null)
            val next = nextPublicDataActivityBoundary(payload, current) ?: break
            val waitMillis = (next - current).inWholeMilliseconds.coerceAtLeast(1L) + 25L
            delay(waitMillis)
        }
    }
    return view
}
