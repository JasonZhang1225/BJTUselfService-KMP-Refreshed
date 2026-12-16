package team.bjtuss.bjtuselfservice.shared.feature.theme

/**
 * 主题模式。偏好里存的是历史字符串（`System` / `Light` / `Dark`），升级后老配置照常生效。
 */
enum class ThemeMode(val setting: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }

    companion object {
        fun fromSetting(value: String?): ThemeMode =
            entries.firstOrNull { it.setting.equals(value?.trim(), ignoreCase = true) } ?: SYSTEM
    }
}
