package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import team.bjtuss.bjtuselfservice.shared.feature.home.CampusAccountEntry

/**
 * Presentation state for one platform host, never for an account.
 * The Activity/navigation container owns this object and passes it to its Compose pages.
 * It contains no session, native controller, navigation callbacks or data-retention policy.
 */
@Stable
class NativeHostState {
    // UIKit 的同一导航栈共享宿主状态，只允许当前可见的 Compose 页面呈现这次弹窗。
    internal var campusShortcut by mutableStateOf<Pair<String?, CampusAccountEntry>?>(null)

    fun openCampusShortcut(routeId: String, ownerRouteId: String?): Boolean {
        val entry = AppSection.entries.firstOrNull { it.name == routeId }?.campusEntry ?: return false
        campusShortcut = ownerRouteId to entry
        return true
    }

    /** Full tab-bar frame, including its bottom safe area, in points/dp. */
    var glassTabBarBottomInsetDp: Float by mutableStateOf(0f)
    /** UIKit already constrains the body's horizontal safe rectangle. */
    var systemManagedContentBounds: Boolean by mutableStateOf(false)
    /** System bottom safe area; Android carries the first-frame measurement in its route Intent. */
    var systemBottomInsetDp: Float by mutableStateOf(0f)
    /** Native navigation bar's bottom edge, including the status bar, in points/dp. */
    var glassTopBarInsetDp: Float by mutableStateOf(0f)
}
