package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerLayer
import platform.AVFoundation.currentItem
import platform.AVFoundation.presentationSize
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIColor
import platform.UIKit.UIView
import team.bjtuss.bjtuselfservice.shared.logging.AppLog

/**
 * 双路画面容器：每个 `AVPlayer` 一个 `AVPlayerLayer`，由 Compose 的 `UIKitView` 承载。
 *
 * 布局沿用旧网页播放器的规则：两路时宽高比 `width < height * 1.1`（竖屏/窄窗口）上下排列，
 * 否则左右并排；`layout` 是 [PLAYBACK_LAYOUT_ALL] 时两路都显示，否则只放大其中一路。
 * 容器本身不接收触摸（`userInteractionEnabled = false`），手势与控制层完全由 Compose 负责。
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosPlaybackLayersView : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {

    private val panes = List(2) { UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) }
    private val videoLayers = List(2) { AVPlayerLayer() }
    private var layout = PLAYBACK_LAYOUT_ALL
    private var streamCount = 0
    private var lastLayoutLog = ""

    init {
        backgroundColor = UIColor.blackColor
        clipsToBounds = true
        userInteractionEnabled = false
        panes.forEachIndexed { index, pane ->
            pane.backgroundColor = UIColor.blackColor
            pane.clipsToBounds = true
            addSubview(pane)
            val videoLayer = videoLayers[index]
            videoLayer.videoGravity = AVLayerVideoGravityResizeAspect
            pane.layer.addSublayer(videoLayer)
        }
        panes.forEach { it.hidden = true }
    }

    /** 引擎换人或重新创建后重新绑定；未挂上的 pane 保持隐藏。 */
    fun bind(players: List<AVPlayer>, layout: Int, streamCount: Int) {
        this.layout = layout
        this.streamCount = streamCount.coerceIn(0, 2)
        videoLayers.forEachIndexed { index, layer ->
            val player = players.getOrNull(index)
            if (layer.player !== player) layer.player = player
        }
        setNeedsLayout()
    }

    /** `UIKitView.onRelease` 时解绑，避免 surface 被复用（旋转、全屏往返）后串台。 */
    fun unbind() {
        videoLayers.forEach { it.player = null }
        streamCount = 0
        setNeedsLayout()
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val width = bounds.useContents { size.width }
        val height = bounds.useContents { size.height }
        if (width <= 0.0 || height <= 0.0) return
        val visible = when {
            streamCount <= 0 -> emptyList()
            layout != PLAYBACK_LAYOUT_ALL && layout in 0 until streamCount -> listOf(layout)
            else -> (0 until streamCount).toList()
        }
        val frames = visibleFrames(visible, width, height)
        val signature = "bounds=${width}x${height} visible=$visible frames=$frames"
        if (AppLog.enabled && signature != lastLayoutLog) {
            lastLayoutLog = signature
            AppLog.d("ReplayLayout", signature)
        }
        panes.forEachIndexed { index, pane ->
            val position = visible.indexOf(index)
            val shown = position >= 0
            pane.hidden = !shown
            if (shown) {
                val frame = frames[position]
                pane.setFrame(CGRectMake(frame.x, frame.y, frame.width, frame.height))
                videoLayers[index].frame = pane.bounds
            }
        }
    }

    /**
     * 视频 pane 按真实画面比例排版，而不是各自占半屏后再在内部 letterbox。
     * 两路上下/左右排列时整组居中，中间只留 [GAP]；超出一维时等比缩小。
     */
    private fun visibleFrames(visible: List<Int>, width: Double, height: Double): List<VideoPaneFrame> {
        if (visible.isEmpty()) return emptyList()
        if (visible.size == 1) {
            val aspect = aspectFor(visible.first())
            return if (width / height > aspect) {
                val paneWidth = height * aspect
                listOf(VideoPaneFrame((width - paneWidth) / 2.0, 0.0, paneWidth, height))
            } else {
                val paneHeight = width / aspect
                listOf(VideoPaneFrame(0.0, (height - paneHeight) / 2.0, width, paneHeight))
            }
        }
        val aspects = visible.map { aspectFor(it) }
        return if (width < height * STACK_WIDTH_PER_HEIGHT) {
            stackedFrames(aspects, width, height)
        } else {
            sideBySideFrames(aspects, width, height)
        }
    }

    private fun stackedFrames(aspects: List<Double>, width: Double, height: Double): List<VideoPaneFrame> {
        val gapTotal = GAP * (aspects.size - 1)
        val naturalHeights = aspects.map { width / it }
        val naturalHeight = naturalHeights.sum() + gapTotal
        val scale = if (naturalHeight > height) {
            ((height - gapTotal) / naturalHeights.sum()).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        val paneWidth = width * scale
        val paneHeights = naturalHeights.map { it * scale }
        val totalHeight = paneHeights.sum() + gapTotal
        val left = (width - paneWidth) / 2.0
        var top = (height - totalHeight) / 2.0
        return paneHeights.map { paneHeight ->
            VideoPaneFrame(left, top, paneWidth, paneHeight).also { top += paneHeight + GAP }
        }
    }

    private fun sideBySideFrames(aspects: List<Double>, width: Double, height: Double): List<VideoPaneFrame> {
        val gapTotal = GAP * (aspects.size - 1)
        val naturalWidths = aspects.map { height * it }
        val naturalWidth = naturalWidths.sum() + gapTotal
        val scale = if (naturalWidth > width) {
            ((width - gapTotal) / naturalWidths.sum()).coerceIn(0.0, 1.0)
        } else {
            1.0
        }
        val paneHeight = height * scale
        val paneWidths = naturalWidths.map { it * scale }
        val totalWidth = paneWidths.sum() + gapTotal
        val top = (height - paneHeight) / 2.0
        var left = (width - totalWidth) / 2.0
        return paneWidths.map { paneWidth ->
            VideoPaneFrame(left, top, paneWidth, paneHeight).also { left += paneWidth + GAP }
        }
    }

    private fun aspectFor(index: Int): Double {
        val presentation = videoLayers.getOrNull(index)?.player?.currentItem?.presentationSize
            ?: return FALLBACK_VIDEO_ASPECT
        val (videoWidth, videoHeight) = presentation.useContents { width to height }
        return if (videoWidth > 1.0 && videoHeight > 1.0) {
            videoWidth / videoHeight
        } else {
            FALLBACK_VIDEO_ASPECT
        }
    }
}

private data class VideoPaneFrame(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
)

/** 与旧 HTML 播放器 `stack` 阈值一致：宽 < 高 × 1.1 时改为上下排列。 */
private const val STACK_WIDTH_PER_HEIGHT = 1.1
private const val GAP = 2.0
private const val FALLBACK_VIDEO_ASPECT = 16.0 / 9.0
