package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 桌面端没有实时活动：花瓣保留为纯装饰（FlClash 同款“每卡一枚几何纸片”的构图），
 * 点击交给调用方打开课程详情，按压缩放与触感反馈照常。
 */
@Composable
internal actual fun LiveActivityButton(
    target: LiveActivityTarget,
    modifier: Modifier,
    onOpenCourse: () -> Unit,
    nowMinute: Int?,
    spinSignal: Int,
) = DecorativePetalButton(target, modifier, onOpenCourse, nowMinute, spinSignal)

/** 桌面端没有实时活动。 */
@Composable
internal actual fun rememberLiveActivityPermissionIntro(): LiveActivityPermissionIntro? = null
