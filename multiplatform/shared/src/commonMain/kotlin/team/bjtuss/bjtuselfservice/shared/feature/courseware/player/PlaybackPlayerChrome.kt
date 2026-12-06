package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 播放器前端（占位）：Wave 6 会把它替换成完整的 B 站式控制层与手势层。
 * 签名固定为 `PlaybackPlayerChrome(controller, modifier, onBack)`，页面与平台实现按此对接。
 */
@Composable
internal fun PlaybackPlayerChrome(
    controller: PlaybackPlayerController,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
) {
    val state by controller.state.collectAsState()
    Box(modifier.background(Color.Black.copy(alpha = 0.35f))) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("返回", color = Color.White) }
            Text(state.streamLabels.firstOrNull().orEmpty(), color = Color.White, style = MaterialTheme.typography.labelMedium)
        }
        if (state.phase == PlaybackPhase.Loading) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(28.dp), color = Color.White)
        } else {
            IconButton(onClick = controller::toggle, modifier = Modifier.align(Alignment.Center)) {
                Text(if (state.playing) "暂停" else "播放", color = Color.White)
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp)) {
            Slider(
                value = state.progress,
                onValueChange = { controller.beginScrub((it * state.durationMillis).toInt()) },
                onValueChangeFinished = { controller.commitScrub() },
                enabled = state.durationMillis > 0,
            )
            Text(
                "${formatPlayerTime(state.displayPositionMillis)} / ${formatPlayerTime(state.durationMillis)}",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (state.phase == PlaybackPhase.Error) {
            Text(
                state.errorMessage ?: "画面加载失败",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

internal fun formatPlayerTime(millis: Int): String {
    val total = (millis.coerceAtLeast(0) / 1000)
    val hours = total / 3600
    val minutes = total % 3600 / 60
    val seconds = total % 60
    return if (hours > 0) {
        "${hours.toString().padStart(2, '0')}:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    } else {
        "${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
    }
}
