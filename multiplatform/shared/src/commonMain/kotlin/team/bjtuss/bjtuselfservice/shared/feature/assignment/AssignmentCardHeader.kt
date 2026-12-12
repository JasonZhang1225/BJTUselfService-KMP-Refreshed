package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.feature.theme.SemanticTone
import team.bjtuss.bjtuselfservice.shared.feature.theme.monetSemanticColors

@Composable
internal fun AssignmentCardHeader(course: String, title: String, submitted: Boolean, source: AssignmentSource? = null,
    statusLabel: String = if (submitted) "已提交" else "未提交",
    completionKey: AssignmentCompletionKey? = null) {
    val semantics = monetSemanticColors()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(course, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        source?.let { AssignmentSourceBadge(it) }
        if (isAssignmentIgnored(submitted, completionKey, assignmentCompletionState().completedKeys)) AssignmentIgnoredBadge()
        else {
            // 状态胶囊走语义色：对比度按当前表面现场求解，不再写死十六进制。
            val tone = if (submitted) semantics.submitted else semantics.deadline
            StatusChip(statusLabel, tone)
        }
    }
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
        maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun StatusChip(label: String, tone: SemanticTone) {
    Surface(shape = RoundedCornerShape(999.dp), color = tone.container, contentColor = tone.onContainer) {
        Text(label, Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun AssignmentSourceBadge(source: AssignmentSource, compact: Boolean = false) {
    val semantics = monetSemanticColors()
    val tone = when (source) {
        AssignmentSource.MANUAL -> SemanticTone(
            mark = MaterialTheme.colorScheme.secondary,
            text = MaterialTheme.colorScheme.onSurface,
            container = MaterialTheme.colorScheme.secondaryContainer,
            onContainer = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        AssignmentSource.COURSE_PLATFORM -> semantics.course
        AssignmentSource.PHYVLAB -> semantics.lab
        AssignmentSource.CITEL -> semantics.citel
    }
    Surface(shape = RoundedCornerShape(999.dp), color = tone.container, contentColor = tone.onContainer) {
        Text(
            source.displayLabel,
            Modifier.padding(horizontal = if (compact) 7.dp else 8.dp, vertical = if (compact) 2.dp else 4.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
