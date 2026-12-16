package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/**
 * 原生材质开启时侧栏只铺极轻主题色遮罩（6%–10%），关闭时逐值还原现有实色。
 * 右缘分割线在材质态改为 1.dp，实色态仍是原来的 0.5.dp。
 */
class AppSidebarMaterialTest {
    @Test
    fun materialSidebarUsesLightThemeTintOfPrimary() {
        val scheme = lightColorScheme(primary = Color(0xFF6750A4))
        val color = sidebarBackgroundColor(scheme, materialActive = true)

        // Compose 的 sRGB Color 会把 alpha 量化到 8 位，0.08f 读回来是 20/255，
        // 因此这里断言范围而不是精确浮点值。
        assertEquals(true, color.alpha in 0.06f..0.10f)
        assertEquals(scheme.primary.copy(alpha = SidebarMaterialTintAlpha), color)
        assertNotEquals(scheme.surfaceContainerLow, color)
    }

    @Test
    fun materialSidebarTintStaysWithinSpecifiedRange() {
        assertEquals(true, SidebarMaterialTintAlpha in 0.06f..0.10f)
    }

    @Test
    fun materialSidebarWorksInDarkThemeToo() {
        val scheme = darkColorScheme(primary = Color(0xFFD0BCFF))
        val color = sidebarBackgroundColor(scheme, materialActive = true)

        assertEquals(true, color.alpha in 0.06f..0.10f)
        assertEquals(scheme.primary.copy(alpha = SidebarMaterialTintAlpha), color)
    }

    @Test
    fun disabledMaterialRestoresExistingSolidSidebar() {
        val scheme = lightColorScheme()
        assertEquals(scheme.surfaceContainerLow, sidebarBackgroundColor(scheme, materialActive = false))
        assertEquals(SidebarDividerWidth, sidebarDividerWidth(materialActive = false))
        assertEquals(SidebarMaterialDividerWidth, sidebarDividerWidth(materialActive = true))
        assertEquals(1.dp, SidebarMaterialDividerWidth)
        assertEquals(0.5.dp, SidebarDividerWidth)
    }
}
