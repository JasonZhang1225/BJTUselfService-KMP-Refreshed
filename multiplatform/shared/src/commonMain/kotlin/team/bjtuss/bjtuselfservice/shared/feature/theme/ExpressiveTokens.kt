package team.bjtuss.bjtuselfservice.shared.feature.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.PlatformFamily
import team.bjtuss.bjtuselfservice.shared.ReducedMotionScheme
import team.bjtuss.bjtuselfservice.shared.currentPlatform

internal val expressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// Material supplies the regular and emphasized system-font type scales.
internal val expressiveTypography = Typography()

internal object ExpressiveSpacing {
    val connection = 2.dp
    val group = 12.dp
    val compactEdge = 16.dp
    val wideEdge = 24.dp
    val touchTarget = 48.dp
}

internal object ExpressiveCorners {
    val group = 24.dp
    val anchor = 28.dp
    val connection = 4.dp
    val activeConnection = 8.dp
    val pressedGroupConnection = 10.dp
    /** 首页周历日期格：未选中/今天用软方，选中时弹变为更饱满的胶囊。 */
    val agendaDay = 16.dp
    val agendaDaySelected = 20.dp
    val agendaDayPressed = 14.dp
    /** 非 iOS 下拉选单容器：Material 默认落到 4.dp 近直角，这里对齐顶栏玻璃选单的 20.dp。 */
    val menuContainer = 20.dp
    val menuContainerShape = RoundedCornerShape(menuContainer)
    val capsule = RoundedCornerShape(percent = 50)
}

@Immutable
internal data class ContentMotion(
    val scheme: MotionScheme,
    val reduced: Boolean,
    val pressedScale: Float,
    val neighborRetreat: Dp,
)

internal fun contentMotion(scheme: MotionScheme, reduced: Boolean, ios: Boolean): ContentMotion =
    when {
        reduced -> ContentMotion(ReducedMotionScheme, true, 1f, 0.dp)
        ios -> ContentMotion(scheme, false, 0.99f, 0.dp)
        else -> ContentMotion(scheme, false, 0.98f, 3.dp)
    }

@Composable
internal fun rememberContentMotion(): ContentMotion {
    val scheme = MaterialTheme.motionScheme
    val reduced = LocalReduceMotion.current
    return remember(scheme, reduced) {
        contentMotion(scheme, reduced, ios = currentPlatform().family == PlatformFamily.IOS)
    }
}


internal enum class ExpressivePressSize(val pressedScale: Float, val reboundLimit: Float) {
    CHROME(0.92f, 1.02f),
    CONTROL(0.955f, 1.015f),
    ROW(0.985f, 1.005f),
}

internal data class ExpressivePressScale(val pressed: Float, val reboundLimit: Float)

internal fun expressivePressScale(size: ExpressivePressSize, reduced: Boolean, ios: Boolean): ExpressivePressScale =
    when {
        reduced -> ExpressivePressScale(1f, 1f)
        ios -> ExpressivePressScale(0.99f, 1.002f)
        else -> ExpressivePressScale(size.pressedScale, size.reboundLimit)
    }
