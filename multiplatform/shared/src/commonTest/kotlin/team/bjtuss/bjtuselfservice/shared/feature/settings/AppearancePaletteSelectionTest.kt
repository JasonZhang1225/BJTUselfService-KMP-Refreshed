package team.bjtuss.bjtuselfservice.shared.feature.settings

import team.bjtuss.bjtuselfservice.shared.cache.AppPreferences
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.update.AppUpdateChecker
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 外观卡片：色卡与「壁纸取色」是同一组单选项，不能出现互相矛盾的开关。 */
class AppearancePaletteSelectionTest {
    @Test fun freshInstallUsesSupportedAppearanceDefaults() {
        val defaults = AppPreferences()
        assertTrue(defaults.liquidGlassEnabled)
        assertTrue(defaults.windowMaterialEnabled)
        assertTrue(defaults.dynamicColor)
        assertNull(defaults.paletteId)
        assertNull(selectedPaletteId(defaults.paletteId, defaults.dynamicColor, wallpaperColorAvailable = true))
        assertEquals(MonetPalettes.BRAND_ID,
            selectedPaletteId(defaults.paletteId, defaults.dynamicColor, wallpaperColorAvailable = false))
    }

    @Test fun noPaletteWithWallpaperColorMarksTheWallpaperOption() {
        assertNull(selectedPaletteId(paletteId = null, dynamicColorEnabled = true, wallpaperColorAvailable = true))
    }

    @Test fun legacyStateWithoutWallpaperColorMarksTheBrandPalette() {
        // 旧版本只有「动态取色」开关：关掉后看到的就是默认交大蓝。
        assertEquals(
            MonetPalettes.BRAND_ID,
            selectedPaletteId(paletteId = null, dynamicColorEnabled = false, wallpaperColorAvailable = true),
        )
        // 非 Android 平台没有壁纸取色：没有色卡时始终标记默认交大蓝。
        assertEquals(
            MonetPalettes.BRAND_ID,
            selectedPaletteId(paletteId = null, dynamicColorEnabled = true, wallpaperColorAvailable = false),
        )
    }

    @Test fun explicitPaletteAlwaysWins() {
        assertEquals(
            "waterlily",
            selectedPaletteId(paletteId = "waterlily", dynamicColorEnabled = true, wallpaperColorAvailable = true),
        )
        assertEquals(
            "waterlily",
            selectedPaletteId(paletteId = "waterlily", dynamicColorEnabled = false, wallpaperColorAvailable = false),
        )
    }

    @Test fun selectingPaletteTurnsWallpaperColorOff() {
        val saved = mutableListOf<AppPreferences>()
        val model = model(
            initialPreferences = AppPreferences(dynamicColor = true, paletteId = null),
            persistPreferences = { saved += it; true },
        )

        model.setPalette("gare")

        assertEquals(1, saved.size)
        assertEquals("gare", saved.single().paletteId)
        assertFalse(saved.single().dynamicColor, "选中色卡后壁纸取色必须关闭")
        assertEquals("gare", model.state.value.preferences.paletteId)
        assertFalse(model.state.value.saveFailed)
    }

    @Test fun selectingWallpaperColorClearsPalette() {
        val saved = mutableListOf<AppPreferences>()
        val model = model(
            initialPreferences = AppPreferences(dynamicColor = false, paletteId = "haystack"),
            persistPreferences = { saved += it; true },
        )

        model.setWallpaperColor()

        assertEquals(1, saved.size)
        assertNull(saved.single().paletteId)
        assertTrue(saved.single().dynamicColor, "选中壁纸取色必须打开动态取色")
        assertFalse(model.state.value.saveFailed)
    }

    @Test fun failedSaveKeepsPreviousAppearance() {
        val model = model(
            initialPreferences = AppPreferences(dynamicColor = true, paletteId = null),
            persistPreferences = { false },
        )

        model.setPalette("magpie")

        assertNull(model.state.value.preferences.paletteId)
        assertTrue(model.state.value.preferences.dynamicColor)
        assertTrue(model.state.value.saveFailed)
    }

    private fun model(
        initialPreferences: AppPreferences = AppPreferences(),
        persistPreferences: (AppPreferences) -> Boolean = { true },
    ) = SettingsScreenModel(
        initialPreferences = initialPreferences,
        persistPreferences = persistPreferences,
        clearAccountCache = { true },
        wipeAllLocalData = { true },
        checkLatestRelease = { AppUpdateChecker.Result.Unavailable },
    )
}
