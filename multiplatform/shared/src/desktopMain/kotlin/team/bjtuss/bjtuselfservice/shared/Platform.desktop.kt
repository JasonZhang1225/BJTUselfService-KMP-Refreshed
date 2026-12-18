package team.bjtuss.bjtuselfservice.shared

actual fun currentPlatform(): PlatformInfo {
    val isWindows = System.getProperty("os.name").lowercase().contains("win")
    return PlatformInfo(
        family = PlatformFamily.MacOS,
        displayName = if (isWindows) {
            "Windows ${System.getProperty("os.version")}"
        } else {
            "macOS ${System.getProperty("os.version")}"
        },
        isWindows = isWindows,
        // 本地调试运行可显式开启活动主题预览；正式安装包默认不显示调试入口。
        isDebugBuild = System.getenv("BJTU_DEBUG_PREVIEW") == "1" || System.getProperty("bjtu.debug") == "true",
    )
}
