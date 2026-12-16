package team.bjtuss.bjtuselfservice.shared.system

import team.bjtuss.bjtuselfservice.shared.WindowMaterialSupport
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * 原生窗口材质只在支持的平台暴露：
 * - macOS 恒有侧边栏模糊；
 * - Windows 11 22H2（Build 22621+）才有云母，Win10/旧版 Win11 置灰；
 * - 其它平台不显示设置项。
 */
class DesktopWindowMaterialTest {
    @Test
    fun windowsElevenBuildBoundaryEnablesMicaOnlyFrom22H2() {
        assertEquals(
            WindowMaterialSupport.WINDOWS_MICA,
            DesktopWindowMaterialRuntime.supportFor("Windows 11", 22621),
        )
        assertEquals(
            WindowMaterialSupport.WINDOWS_MICA,
            DesktopWindowMaterialRuntime.supportFor("Windows 11", 26100),
        )
        assertEquals(
            WindowMaterialSupport.WINDOWS_MICA_UNAVAILABLE,
            DesktopWindowMaterialRuntime.supportFor("Windows 11", 22000),
        )
    }

    @Test
    fun windowsTenDegradesWithoutThrowing() {
        assertEquals(
            WindowMaterialSupport.WINDOWS_MICA_UNAVAILABLE,
            DesktopWindowMaterialRuntime.supportFor("Windows 10", 19045),
        )
        // 读不到 Build 号时同样降级，不能启用云母或让设置项看起来可用。
        assertEquals(
            WindowMaterialSupport.WINDOWS_MICA_UNAVAILABLE,
            DesktopWindowMaterialRuntime.supportFor("Windows 10", 0),
        )
    }

    @Test
    fun macAndNonDesktopPlatformsAreClassified() {
        assertEquals(
            WindowMaterialSupport.MACOS_VIBRANCY,
            DesktopWindowMaterialRuntime.supportFor("Mac OS X", 0),
        )
        assertEquals(
            WindowMaterialSupport.NONE,
            DesktopWindowMaterialRuntime.supportFor("Linux", 0),
        )
    }
}
