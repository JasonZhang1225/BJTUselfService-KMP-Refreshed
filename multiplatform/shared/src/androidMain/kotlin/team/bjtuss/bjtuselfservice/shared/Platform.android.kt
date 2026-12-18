package team.bjtuss.bjtuselfservice.shared

import android.os.Build

/** 宿主 App 的 BuildConfig.DEBUG 与 APK 调试构建一致；共享库反射读取，避免引入额外构建配置。 */
private val androidDebugBuild: Boolean by lazy {
    runCatching {
        Class.forName("team.bjtuss.bjtuselfservice.kmp.BuildConfig")
            .getField("DEBUG")
            .getBoolean(null)
    }.getOrDefault(false)
}

actual fun currentPlatform(): PlatformInfo = PlatformInfo(
    family = PlatformFamily.Android,
    displayName = "Android ${Build.VERSION.RELEASE}",
    deviceModel = listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }
        .joinToString(" ").ifBlank { "Android" },
    isDebugBuild = androidDebugBuild,
)
