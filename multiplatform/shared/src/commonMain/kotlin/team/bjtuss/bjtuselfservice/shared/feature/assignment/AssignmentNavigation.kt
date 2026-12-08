package team.bjtuss.bjtuselfservice.shared.feature.assignment

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 聚合作业的选中状态（会话级）。
 *
 * 放在会话而不是页面里：iPhone 玻璃壳的每个一级 Tab 是独立 Compose 根，首页与「作业」
 * Tab 不共享页面状态；只有会话级状态才能让首页点按后切到「作业」并定位到同一条。
 * 宽屏未点击时的首项预览**不写入**这里——只有用户主动点卡片或从首页跳转才写入，
 * 因此未点击时把宽屏缩窄会自然落在列表页。
 */
internal class AssignmentNavigationState {
    var selectedKey: String? by mutableStateOf(null)
        private set

    /**
     * 紧凑原生壳（iPhone 玻璃 TabBar）从首页跳转时，详情页要由「作业」Tab 自己 push：
     * 首页所属的 UINavigationController 不是「作业」Tab 的栈。这里只留一个一次性请求，
     * 由「作业」页消费后立刻清掉，返回列表时不会重复打开。
     */
    var pendingNativeDetail: Boolean by mutableStateOf(false)
        private set

    fun select(key: String?) {
        selectedKey = key
    }

    fun clear() {
        selectedKey = null
    }

    fun requestNativeDetail() {
        pendingNativeDetail = true
    }

    fun consumeNativeDetailRequest(): Boolean {
        val requested = pendingNativeDetail
        pendingNativeDetail = false
        return requested
    }
}
