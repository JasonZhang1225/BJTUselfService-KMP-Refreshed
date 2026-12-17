package team.bjtuss.bjtuselfservice.shared.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import java.io.File
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import team.bjtuss.bjtuselfservice.shared.PlatformAppTheme
import team.bjtuss.bjtuselfservice.shared.currentPlatform
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRefreshResult
import team.bjtuss.bjtuselfservice.shared.data.home.HomeStatusRepository
import team.bjtuss.bjtuselfservice.shared.data.library.LibraryReminder
import team.bjtuss.bjtuselfservice.shared.domain.home.HomeStatus

class CampusPaymentUiTest {
    private var copied: AnnotatedString? = null
    private val clipboard = object : ClipboardManager {
        override fun setText(annotatedString: AnnotatedString) { copied = annotatedString }
        override fun getText() = copied
    }

    @Test fun homeOpensElectricityDirectlyBelowCampusNetwork() = SwingUtilities.invokeAndWait {
        val model = HomeScreenModel(object : HomeStatusRepository {
            override fun load(): HomeStatus? = null
            override suspend fun refresh(): HomeStatusRefreshResult = error("Unexpected refresh")
        })
        val scene = ImageComposeScene(390, 880, Density(1f), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(false, false) {
                Surface(Modifier.fillMaxSize()) {
                    HomeWorkspace(
                        model = model, platform = currentPlatform(), expanded = false,
                        libraryReminder = LibraryReminder(0, emptyList(), emptyList()),
                        homework = emptyList(), exams = emptyList(), currentWeek = 14,
                        now = LocalDateTime(2026, 12, 17, 15, 34), timeZone = TimeZone.of("Asia/Shanghai"),
                        isAgendaLoading = false, onOpenMailbox = {}, onOpenHomework = {}, onOpenExams = {},
                        changes = emptyList(), onClearAllChanges = {}, onClearChangeDomain = {}, onOpenChangeDomain = {},
                    )
                }
            }
        }
        try {
            scene.pump()
            assertTrue(scene.label("电费缴纳").top > scene.label("校园网").bottom)
            scene.capture("home")
            scene.click("电费缴纳")
            scene.assertQr("电费")
            assertTrue(scene.hasText("复制电费链接"))
            assertFalse(scene.hasText("网费"))
            scene.capture("electricity-dialog")
            scene.click("关闭")
            scene.click("校园网")
            scene.assertQr("网费")
            assertTrue(scene.hasText("复制网费链接"))
            assertFalse(scene.hasText("复制电费链接"))
        } finally { scene.close() }
    }

    @Test fun desktopNetworkEntryCopiesOnlyTheNetworkLink() = withPayment(CampusPayment.NETWORK) {
        assertQr("网费")
        assertTrue(hasText("用手机微信扫描"))
        assertFalse(hasText("复制链接并打开微信"))
        assertFalse(hasText("保存二维码"))
        capture("network")
        click("复制网费链接")
        assertEquals("https://weixin.bjtu.edu.cn/pay/wap/network/recharge.html", copied?.text)
        assertTrue(hasText("已复制网费"))
    }

    @Test fun electricityTileSkipsSelectionAndSupportsLargeText() =
        withPayment(CampusPayment.ELECTRICITY, dark = true, fontScale = 1.5f) {
            assertQr("电费")
            assertFalse(hasText("网费"))
            capture("electricity-large")
            click("复制电费链接")
            assertEquals("https://weixin.bjtu.edu.cn/w_electricity", copied?.text)
        }

    @Test fun mobileLaunchFailurePreservesElectricityLinkAndOffersScanner() {
        var scanned: QrCodeImage? = null
        var result: ((String) -> Unit)? = null
        withPayment(
            CampusPayment.ELECTRICITY,
            launch = { payment, opened ->
                assertEquals(CampusPayment.ELECTRICITY, payment)
                assertEquals(payment.url, copied?.text)
                opened(false)
            },
            scan = { image, callback -> scanned = image; result = callback },
        ) {
            capture("mobile-actions")
            click("复制链接并打开微信")
            assertTrue(hasText("未能打开微信"))
            click("保存二维码并打开微信扫一扫")
            assertEquals(CampusPayment.ELECTRICITY.qr, scanned)
            checkNotNull(result)(QR_SAVE_FAILED)
            pump()
            assertFalse(hasText("未能打开微信"))
            assertTrue(hasText("无法保存"))
            assertQr("电费")
        }
    }

    private fun withPayment(
        payment: CampusPayment,
        dark: Boolean = false,
        fontScale: Float = 1f,
        launch: WeChatLauncher? = null,
        scan: ((QrCodeImage, (String) -> Unit) -> Unit)? = null,
        check: ImageComposeScene.() -> Unit,
    ) = SwingUtilities.invokeAndWait {
        val scene = ImageComposeScene(320, 760, Density(1f, fontScale), coroutineContext = Dispatchers.Unconfined) {
            PlatformAppTheme(dark, false, pureBlack = dark) {
                CompositionLocalProvider(LocalClipboardManager provides clipboard) {
                    Surface(Modifier.fillMaxSize()) {
                        Column(Modifier.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally) {
                            if (launch == null && scan == null) CampusPaymentBody(payment)
                            else CampusPaymentBody(payment, launch, scan)
                        }
                    }
                }
            }
        }
        try { scene.pump(); scene.check() } finally { scene.close() }
    }

    private fun ImageComposeScene.nodes(): List<SemanticsNode> {
        fun collect(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::collect)
        return semanticsOwners.flatMap { collect(it.unmergedRootSemanticsNode) }
    }

    private fun ImageComposeScene.hasText(prefix: String) = nodes().any { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text.startsWith(prefix) }
    }

    private fun ImageComposeScene.assertQr(label: String) {
        val codes = nodes().flatMap { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
        assertEquals(listOf("${label}缴费二维码"), codes.filter { it.endsWith("二维码") })
    }

    private fun ImageComposeScene.label(title: String) = nodes().single { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == title }
    }.boundsInRoot

    private fun ImageComposeScene.click(title: String) {
        val point = label(title).center
        sendPointerEvent(PointerEventType.Press, point)
        sendPointerEvent(PointerEventType.Release, point)
        pump()
    }

    private var frameTime = 0L
    private fun ImageComposeScene.pump() = repeat(5) {
        frameTime += 100_000_000L
        render(frameTime).close()
    }

    private fun ImageComposeScene.capture(name: String) {
        val output = File("../../.artifacts/electric/$name.png")
        output.parentFile.mkdirs()
        render(frameTime).use { image ->
            image.encodeToData(EncodedImageFormat.PNG)!!.use { output.writeBytes(it.bytes) }
        }
    }
}
