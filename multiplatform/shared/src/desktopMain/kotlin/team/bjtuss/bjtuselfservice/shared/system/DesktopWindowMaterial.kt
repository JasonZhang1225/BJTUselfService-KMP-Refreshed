package team.bjtuss.bjtuselfservice.shared.system

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import team.bjtuss.bjtuselfservice.shared.WindowMaterialSupport
import team.bjtuss.bjtuselfservice.shared.locateInputSourceHelper
import java.util.Locale

/**
 * 桌面端原生窗口材质的能力探测。
 *
 * 平台判断只看运行环境，不读取用户偏好：
 * - macOS 走 AppKit `NSVisualEffectView`，所需函数编译在随包的 InputSource helper 中；
 * - Windows 仅 11 22H2（Build 22621+）支持 `DWMWA_SYSTEMBACKDROP_TYPE` 云母；
 * - Windows 10/旧版 Windows 11 返回 [WindowMaterialSupport.WINDOWS_MICA_UNAVAILABLE]，
 *   设置页显示但置灰，避免用户误以为开关失效。
 */
internal object DesktopWindowMaterialRuntime {
    /** 纯函数便于在任意测试机上覆盖 Windows 版本边界。 */
    internal fun supportFor(osName: String, windowsBuildNumber: Int): WindowMaterialSupport {
        val name = osName.lowercase(Locale.ROOT)
        return when {
            name.startsWith("mac") -> WindowMaterialSupport.MACOS_VIBRANCY
            name.startsWith("windows") && windowsBuildNumber >= WINDOWS_11_22H2_BUILD ->
                WindowMaterialSupport.WINDOWS_MICA
            name.startsWith("windows") -> WindowMaterialSupport.WINDOWS_MICA_UNAVAILABLE
            else -> WindowMaterialSupport.NONE
        }
    }

    val support: WindowMaterialSupport by lazy {
        supportFor(
            osName = System.getProperty("os.name").orEmpty(),
            windowsBuildNumber = WindowsBuildNumber.value,
        )
    }

    /** 平台是否提供原生窗口材质（macOS Vibrancy / Windows 11 云母）。 */
    val supportsNativeMaterial: Boolean
        get() = support == WindowMaterialSupport.MACOS_VIBRANCY || support == WindowMaterialSupport.WINDOWS_MICA

    internal fun isMac(): Boolean = System.getProperty("os.name").orEmpty().startsWith("Mac", ignoreCase = true)

    internal fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)
}

/** Windows 11 22H2 起 `DWMWA_SYSTEMBACKDROP_TYPE` 才可用。 */
internal const val WINDOWS_11_22H2_BUILD = 22621

/**
 * 读取 Windows Build 号。
 *
 * `os.version` 在 Windows 11 上仍长期报告 10.0，不能用来判断 22H2；
 * 这里读注册表 `CurrentBuildNumber`（普通用户可读），失败时回退 `RtlGetVersion` 常用的
 * `os.version` 解析，再失败按 0 处理（自动降级为纯色）。
 */
internal object WindowsBuildNumber {
    val value: Int by lazy {
        runCatching { readFromRegistry() }.getOrDefault(0)
            .takeIf { it > 0 }
            ?: runCatching { readFromOsVersion() }.getOrDefault(0)
    }

    private fun readFromRegistry(): Int {
        val buffer = Memory(64 * 2)
        val size = IntByReference(buffer.size().toInt())
        val result = Advapi32.INSTANCE.RegGetValueW(
            HKEY_LOCAL_MACHINE,
            WString("SOFTWARE\\Microsoft\\Windows NT\\CurrentVersion"),
            WString("CurrentBuildNumber"),
            RRF_RT_REG_SZ,
            null,
            buffer,
            size,
        )
        if (result != 0) return 0
        return buffer.getWideString(0).trim().toIntOrNull() ?: 0
    }

    private fun readFromOsVersion(): Int =
        System.getProperty("os.version").orEmpty().substringAfterLast('.', "").toIntOrNull() ?: 0

    private interface Advapi32 : Library {
        fun RegGetValueW(
            hkey: Long,
            subKey: WString?,
            valueName: WString?,
            flags: Int,
            type: IntByReference?,
            data: Memory?,
            dataSize: IntByReference?,
        ): Int

        companion object {
            val INSTANCE: Advapi32 by lazy { Native.load("advapi32", Advapi32::class.java) }
        }
    }

    private const val HKEY_LOCAL_MACHINE = 0x80000002L
    private const val RRF_RT_REG_SZ = 0x00000002
}

/**
 * macOS 原生材质桥：调用随包 `libBJTUInputSourceHelper.dylib` 中新增的
 * `bjtuApplyWindowMaterial`。函数内部会切到主线程执行 AppKit 操作。
 */
internal interface MacWindowMaterialBridge : Library {
    /**
     * @param windowHandle `ComposeWindow.windowHandle`（NSWindow 指针）。
     * @param enabled 1 开启侧边栏模糊，0 关闭并恢复不透明窗口。
     * @param dark 1 深色外观（`NSAppearanceNameDarkAqua`），0 浅色。
     * @param backgroundArgb 关闭材质时恢复的窗口底色（0xRRGGBB）。
     * @return 1 表示原生调用成功。
     */
    fun bjtuApplyWindowMaterial(
        windowHandle: Long,
        enabled: Int,
        dark: Int,
        backgroundArgb: Int,
    ): Int

    /**
     * 触发 AppKit 原生窗口拖动（`NSWindow.performWindowDragWithEvent:`）。
     * @return 1 表示已成功派发到主线程。
     */
    fun bjtuStartWindowDrag(windowHandle: Long): Int

    companion object {
        fun loadOrNull(): MacWindowMaterialBridge? = runCatching {
            val library = locateInputSourceHelper() ?: return null
            Native.load(library.absolutePath, MacWindowMaterialBridge::class.java)
        }.getOrNull()
    }
}
