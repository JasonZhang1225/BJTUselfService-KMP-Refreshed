package team.bjtuss.bjtuselfservice.shared.feature.courseware.player

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.useContents
import platform.AVFoundation.AVLayerVideoGravityResizeAspect
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerLayer
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIColor
import platform.UIKit.UIView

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
        val visible = when {
            streamCount <= 0 -> emptyList()
            layout != PLAYBACK_LAYOUT_ALL && layout in 0 until streamCount -> listOf(layout)
            else -> (0 until streamCount).toList()
        }
        panes.forEachIndexed { index, pane ->
            val shown = index in visible
            pane.hidden = !shown
            if (shown) {
                pane.setFrame(if (visible.size == 1) {
                    CGRectMake(0.0, 0.0, width, height)
                } else if (width < height * STACK_WIDTH_PER_HEIGHT) {
                    val paneHeight = ((height - GAP) / 2.0).coerceAtLeast(0.0)
                    val top = if (index == visible.first()) 0.0 else paneHeight + GAP
                    CGRectMake(0.0, top, width, paneHeight)
                } else {
                    val paneWidth = ((width - GAP) / 2.0).coerceAtLeast(0.0)
                    val left = if (index == visible.first()) 0.0 else paneWidth + GAP
                    CGRectMake(left, 0.0, paneWidth, height)
                })
                videoLayers[index].frame = pane.bounds
            }
        }
    }
}

/** 与旧 HTML 播放器 `stack` 阈值一致：宽 < 高 × 1.1 时改为上下排列。 */
private const val STACK_WIDTH_PER_HEIGHT = 1.1
private const val GAP = 2.0
