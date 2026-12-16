package team.bjtuss.bjtuselfservice.shared.feature.experiment

import team.bjtuss.bjtuselfservice.shared.feature.theme.contentCard
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone

@Composable
fun ExperimentStatusBar(
    fromCache: Boolean,
    refreshing: Boolean,
    failed: Boolean,
    message: String?,
    syncedAtEpochSeconds: Long?,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (refreshing) Text("正在同步…", style = MaterialTheme.typography.labelMedium)
        if (fromCache) Text("当前显示缓存", style = MaterialTheme.typography.labelMedium)
        Text(
            syncedAtEpochSeconds?.let { "${if (fromCache) "缓存于" else "同步于"} ${formatExperimentSyncTime(it)}" } ?: "尚无同步记录",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        message?.let {
            Text(
                if (failed) "需要校园网。$it" else it,
                style = MaterialTheme.typography.bodyMedium,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ExperimentCard(
    title: String,
    details: List<String>,
    modifier: Modifier = Modifier,
    label: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.contentCard)) {
        Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                label?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                details.filter(String::isNotBlank).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
            trailing?.invoke()
        }
    }
}

fun formatExperimentSyncTime(epochSeconds: Long): String {
    val dateTime = Instant.fromEpochSeconds(epochSeconds).toLocalDateTime(SchoolTimeZone)
    fun Int.twoDigits() = toString().padStart(2, '0')
    return "${dateTime.year}-${(dateTime.month.ordinal + 1).twoDigits()}-${dateTime.day.twoDigits()} " +
        "${dateTime.hour.twoDigits()}:${dateTime.minute.twoDigits()}:${dateTime.second.twoDigits()}"
}
