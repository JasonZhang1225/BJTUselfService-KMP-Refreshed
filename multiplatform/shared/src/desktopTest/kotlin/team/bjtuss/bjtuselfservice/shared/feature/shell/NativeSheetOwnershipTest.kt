package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.Dispatchers
import team.bjtuss.bjtuselfservice.shared.LocalReduceMotion
import team.bjtuss.bjtuselfservice.shared.LocalReduceTransparency
import team.bjtuss.bjtuselfservice.shared.ReducedMotionScheme
import team.bjtuss.bjtuselfservice.shared.feature.theme.MonetPalettes
import team.bjtuss.bjtuselfservice.shared.feature.theme.expressiveShapes
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Exercise the real AppleSheet effects with a host that completes native dismissal later. */
class NativeSheetOwnershipTest {
    @Test
    fun disposingCourseDetailsDoesNotDismissAnOverlappingWeekPicker() = onUiThread {
        val host = TestSheetHost()
        val courseVisible = mutableStateOf(true)
        val pickerVisible = mutableStateOf(true)
        withScene(host, content = {
            key("course") {
                if (courseVisible.value) AppleSheet(onDismissRequest = { courseVisible.value = false }) {}
            }
            key("picker") {
                if (pickerVisible.value) AppleSheet(onDismissRequest = { pickerVisible.value = false }) {}
            }
        }) { render ->
            render()
            assertEquals(2, host.presentations.size)
            val course = host.presentations[0]
            val picker = host.presentations[1]
            assertNotSame(course, picker)
            courseVisible.value = false
            render()
            assertEquals(1, course.dismissals.size)
            assertEquals(0, picker.dismissals.size)
            course.finishDismissal()
            assertTrue(picker.presented)
            assertNotNull(picker.content)
        }
    }

    @Test
    fun fastCloseAndReopenKeepsNewContentAfterOldNativeCompletion() = onUiThread {
        val host = TestSheetHost()
        val course = mutableStateOf<Int?>(1)
        withScene(host, content = {
            course.value?.let { id ->
                key(id) { AppleSheet(onDismissRequest = { course.value = null }, title = "course-$id") {} }
            }
        }) { render ->
            render()
            val first = host.presentations.single()
            // The close button changes Compose state before UIKit finishes its animation.
            first.requestClose()
            render()
            course.value = 2
            render()
            val second = host.presentations.last()
            assertNotSame(first, second)
            first.finishDismissal()
            assertEquals(2, course.value)
            assertEquals("course-2", second.title)
            assertTrue(second.presented)
            assertNotNull(second.content)
            second.requestClose()
            render()
            assertNull(course.value)
        }
    }

    @Test
    fun recompositionUpdatesCallbacksWithoutCreatingAnotherPresentation() = onUiThread {
        val host = TestSheetHost()
        val revision = mutableStateOf(1)
        var dismissedRevision = 0
        withScene(host, content = {
            val value = revision.value
            AppleSheet(onDismissRequest = { dismissedRevision = value }, title = "revision-$value") {}
        }) { render ->
            render()
            revision.value = 2
            render()
            val sheet = host.presentations.single()
            assertEquals(1, sheet.presentCalls)
            assertEquals("revision-2", sheet.title)
            sheet.requestClose()
            assertEquals(2, dismissedRevision)
        }
    }

    @Test
    fun independentlyComposedBodyReceivesUpdatedThemeAndAccessibilityLocals() = onUiThread {
        data class Snapshot(
            val scheme: ColorScheme,
            val type: Typography,
            val shapes: Shapes,
            val motion: MotionScheme,
            val ink: Color,
            val fontScale: Float,
            val reduced: Boolean,
            val opaque: Boolean,
        )

        val host = TestSheetHost()
        val accessibility = mutableStateOf(false)
        val regularMotion = MotionScheme.expressive()
        val typography = Typography().let { it.copy(bodyLarge = it.titleLarge) }
        var observed: Snapshot? = null
        withScene(host, content = {
            val reduced = accessibility.value
            MaterialTheme(
                colorScheme = if (reduced) MonetPalettes.brand.black else MonetPalettes.brand.light,
                shapes = expressiveShapes,
                typography = typography,
                motionScheme = if (reduced) ReducedMotionScheme else regularMotion,
            ) {
                CompositionLocalProvider(
                    LocalContentColor provides if (reduced) Color.White else Color.Blue,
                    LocalDensity provides Density(1f, if (reduced) 1.5f else 1f),
                    LocalReduceMotion provides reduced,
                    LocalReduceTransparency provides reduced,
                ) {
                    AppleSheet(onDismissRequest = {}) {
                        val locals = Snapshot(
                            MaterialTheme.colorScheme, MaterialTheme.typography, MaterialTheme.shapes,
                            MaterialTheme.motionScheme, LocalContentColor.current, LocalDensity.current.fontScale,
                            LocalReduceMotion.current, LocalReduceTransparency.current,
                        )
                        SideEffect { observed = locals }
                    }
                }
            }
        }) { render ->
            render()
            val presentation = host.presentations.single()
            val body = ImageComposeScene(320, 280, coroutineContext = Dispatchers.Unconfined) {
                presentation.content?.invoke()
            }
            try {
                body.render().close()
                assertEquals(
                    Snapshot(MonetPalettes.brand.light, typography, expressiveShapes, regularMotion, Color.Blue, 1f, false, false),
                    observed,
                )
                accessibility.value = true
                render()
                body.render().close()
                assertEquals(
                    Snapshot(MonetPalettes.brand.black, typography, expressiveShapes, ReducedMotionScheme, Color.White, 1.5f, true, true),
                    observed,
                )
                assertEquals(1, presentation.presentCalls)
                assertEquals(1, host.presentations.size)
            } finally {
                body.close()
            }
        }
    }

    private fun onUiThread(block: () -> Unit) = SwingUtilities.invokeAndWait(block)

    private fun withScene(
        host: TestSheetHost,
        content: @Composable () -> Unit,
        assertions: (render: () -> Unit) -> Unit,
    ) {
        val scene = ImageComposeScene(width = 390, height = 844, coroutineContext = Dispatchers.Unconfined) {
            MaterialTheme {
                CompositionLocalProvider(LocalNativeSheetPresenter provides host) { content() }
            }
        }
        var frame = 0L
        try {
            assertions { repeat(4) { scene.render(++frame * 16_000_000L).close() } }
        } finally {
            scene.close()
        }
    }

    private class TestSheetHost : NativeSheetPresenter by TestPresentation() {
        val presentations = mutableListOf<TestPresentation>()
        override fun createPresentation(): NativeSheetPresenter = TestPresentation().also(presentations::add)
    }

    private class TestPresentation : NativeSheetPresenter {
        var content: (@Composable () -> Unit)? by mutableStateOf(null)
        var title: String? = null
        var presented = false
        var presentCalls = 0
        private var onDismissRequest: () -> Unit = {}
        val dismissals = mutableListOf<() -> Unit>()

        override fun update(
            content: @Composable () -> Unit,
            onDismissRequest: () -> Unit,
            title: String?,
            confirmLabel: String?,
            confirmEnabled: Boolean,
            onConfirm: (() -> Unit)?,
            todayLabel: String?,
            todayEnabled: Boolean,
            onToday: (() -> Unit)?,
            dismissLabel: String?,
            dismissEnabled: Boolean,
            showDismissButton: Boolean,
        ) {
            this.content = content
            this.onDismissRequest = onDismissRequest
            this.title = title
        }

        override fun present(needsFullHeight: Boolean) {
            presentCalls++
            presented = true
        }

        override fun dismiss() {
            dismissals += { presented = false; content = null }
        }

        fun requestClose() = onDismissRequest()
        fun finishDismissal() = dismissals.removeAt(0).invoke()
    }
}
