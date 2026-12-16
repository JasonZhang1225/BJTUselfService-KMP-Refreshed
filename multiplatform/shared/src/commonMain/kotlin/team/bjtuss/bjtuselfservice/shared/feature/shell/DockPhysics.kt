package team.bjtuss.bjtuselfservice.shared.feature.shell

import androidx.compose.runtime.Immutable
import androidx.compose.ui.geometry.Rect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

// Constants 1:1 from FlClash `plugins/prism_ui/lib/navigation_dock.dart`
internal const val DOCK_BAR_HEIGHT_DP = 62f
internal const val DOCK_BAR_PADDING_DP = 4f
internal const val DOCK_EDGE_MARGIN_DP = 21f
internal const val DOCK_SHADOW_ROOM_DP = 8f
internal const val DOCK_HIT_SLOP_DP = 8f
internal const val DOCK_MAX_ITEM_EXTENT_DP = 86f
internal const val DOCK_MIN_CELL_DP = 54f
internal const val DOCK_TITLE_ROOM_DP = 12f
internal const val DOCK_CROWDED_OVERLAP_DP = 8.25f
internal const val DOCK_MIN_FOUR_LENS_DP = 94f
internal const val DOCK_FULL_WIDTH_COUNT = 5
internal const val DOCK_WIDEST_PHONE_DP = 440f
internal const val DOCK_ICON_SIZE_DP = 24f
internal const val DOCK_SQUEEZE_ICON_FLOOR_DP = 28f
internal const val DOCK_LABEL_GAP_DP = 1f
internal const val DOCK_LABEL_INSET_DP = 2f
internal const val DOCK_LABEL_SIZE_SP = 10f
internal const val DOCK_LABEL_LEADING_SP = 12f
internal const val DOCK_CONTENT_LIFT_DP = 1f
internal const val DOCK_MIN_LABEL_SIZE_SP = 9f
internal const val DOCK_PRESS_GROWTH = 1f / 8f
internal const val DOCK_MAX_PRESS_GROWTH_DP = 16f
internal const val DOCK_LENS_GROWTH_DP = 8f
internal const val DOCK_LENS_MAGNIFY = 0.16f
internal const val DOCK_LIFT_SNAP = 0.975f
internal const val DOCK_LIFT_RELEASE = 0.04f
internal const val DOCK_HOVER_MAGNET = 0.2f
internal const val DOCK_HOVER_PARALLAX = 0.5f
internal const val DOCK_HOVER_ALPHA = 0.08f
internal const val DOCK_HOVER_SWELL = 0.4f
internal const val DOCK_JELLY_SPEED = 3f
internal const val DOCK_JELLY_STRETCH = 0.2f
internal const val DOCK_JELLY_BRAKE = 25f
internal const val DOCK_JELLY_SQUASH = 0.15f
internal const val DOCK_JELLY_ASPECT = 1.4f
internal const val DOCK_JELLY_REST = 3e-3
internal const val DOCK_GLOW_REACH_DP = 28f
internal const val DOCK_GLOW_GROWTH = 3f
internal const val DOCK_GLOW_PEAK = 0.06f
internal const val DOCK_GLOW_WASH = 0.7f
internal const val DOCK_OVERDRAG = 0.35f
internal const val DOCK_PULL_LIMIT = 7f / 32f
internal const val DOCK_PULL_STRETCH = 0.5f
internal const val DOCK_FLING_PROJECTION_SEC = 0.1f

internal data class DockSpringSpec(
    val mass: Double,
    val stiffness: Double,
    val dampingRatio: Double,
) {
    val damping: Double get() = 2.0 * dampingRatio * sqrt(stiffness * mass)

    companion object {
        fun fromDampingRatio(
            mass: Double = 1.0,
            stiffness: Double,
            ratio: Double,
        ): DockSpringSpec = DockSpringSpec(mass = mass, stiffness = stiffness, dampingRatio = ratio)

        fun fromDurationAndBounce(
            durationMs: Double,
            bounce: Double = 0.0,
        ): DockSpringSpec {
            val seconds = (durationMs / 1000.0).coerceAtLeast(1e-4)
            val w0 = 2.0 * PI / seconds
            val stiffness = w0 * w0
            val ratio = if (bounce >= 0.0) {
                (1.0 - bounce).coerceAtLeast(1e-4)
            } else {
                1.0 / (1.0 + bounce).coerceAtLeast(1e-4)
            }
            return DockSpringSpec(mass = 1.0, stiffness = stiffness, dampingRatio = ratio)
        }
    }
}

internal object DockSprings {
    val track = DockSpringSpec.fromDurationAndBounce(durationMs = 120.0)
    val press = DockSpringSpec.fromDampingRatio(stiffness = 311.0, ratio = 0.593)
    val follow = DockSpringSpec.fromDampingRatio(stiffness = 1024.0, ratio = 0.9)
    val lift = DockSpringSpec.fromDurationAndBounce(durationMs = 250.0)
    val travel = DockSpringSpec.fromDurationAndBounce(durationMs = 400.0, bounce = 0.15)
    val jelly = DockSpringSpec.fromDampingRatio(stiffness = 100.0, ratio = 0.4)
    val settle = DockSpringSpec.fromDurationAndBounce(durationMs = 500.0, bounce = 0.32)
    val hover = DockSpringSpec.fromDurationAndBounce(durationMs = 260.0, bounce = 0.18)
    val fade = DockSpringSpec.fromDurationAndBounce(durationMs = 200.0)
    val glowIn = DockSpringSpec.fromDurationAndBounce(durationMs = 100.0)
    val glowOut = DockSpringSpec.fromDurationAndBounce(durationMs = 500.0)
}

/**
 * Continuous analytical spring matching FlClash `_Spring`:
 * preserves current value & velocity when retargeted mid-flight without resetting
 * elapsed time back to zero on every pointer-move frame.
 */
internal class DockSpring(
    initialValue: Double,
    private val rest: Double = 1e-3,
) {
    private var currentValue: Double = initialValue
    private var currentTarget: Double = initialValue
    private var startOffset: Double = 0.0
    private var startVelocity: Double = 0.0
    private var activeSpec: DockSpringSpec? = null
    private var startSec: Double = Double.NaN
    private var lastSec: Double = 0.0
    private var clockRunning: Boolean = false

    val value: Float get() = currentValue.toFloat()
    val valueDouble: Double get() = currentValue
    val target: Double get() = if (activeSpec == null) currentValue else currentTarget
    val isActive: Boolean get() = activeSpec != null

    val velocity: Double
        get() {
            val spec = activeSpec ?: return 0.0
            if (startSec.isNaN()) return startVelocity
            return evaluateVelocity((lastSec - startSec).coerceAtLeast(0.0), spec)
        }

    val acceleration: Double
        get() {
            val spec = activeSpec ?: return 0.0
            return (spec.stiffness * (currentTarget - currentValue) - spec.damping * velocity) / spec.mass
        }

    fun springTo(target: Double, spec: DockSpringSpec) {
        val vel = velocity
        val tolVel = rest * sqrt(spec.stiffness / spec.mass)
        if (!clockRunning && abs(currentValue - target) <= rest && abs(vel) <= tolVel) {
            currentValue = target
            currentTarget = target
            activeSpec = null
            startSec = Double.NaN
            return
        }
        startOffset = currentValue - target
        startVelocity = vel
        currentTarget = target
        activeSpec = spec
        startSec = if (clockRunning) lastSec else Double.NaN
    }

    fun jumpTo(value: Double) {
        activeSpec = null
        clockRunning = false
        startSec = Double.NaN
        currentValue = value
        currentTarget = value
        startOffset = 0.0
        startVelocity = 0.0
    }

    /**
     * Advances simulation to [nowSec]. Returns true if still active after this tick.
     * Note: first tick when starting from idle records [nowSec] as `t = 0`, matching
     * Flutter Ticker's kickoff behavior, while mid-flight retargets advance from the
     * previous frame timestamp without stalling.
     */
    fun tick(nowSec: Double): Boolean {
        clockRunning = true
        lastSec = nowSec
        val spec = activeSpec ?: run {
            clockRunning = false
            return false
        }
        if (startSec.isNaN()) {
            startSec = nowSec
        }
        val t = (nowSec - startSec).coerceAtLeast(0.0)
        val x = currentTarget + evaluateDisplacement(t, spec)
        val v = evaluateVelocity(t, spec)
        val tolVel = rest * sqrt(spec.stiffness / spec.mass)
        if (abs(x - currentTarget) < rest && abs(v) < tolVel) {
            currentValue = currentTarget
            activeSpec = null
            clockRunning = false
            startSec = Double.NaN
            return false
        }
        currentValue = x
        return true
    }

    fun markIdle() {
        clockRunning = false
    }

    private fun evaluateDisplacement(t: Double, spec: DockSpringSpec): Double {
        val w0 = sqrt(spec.stiffness / spec.mass)
        val z = spec.dampingRatio
        val x0 = startOffset
        val v0 = startVelocity
        return when {
            z < 1.0 - 1e-6 -> {
                val wd = w0 * sqrt(1.0 - z * z)
                val c2 = (v0 + z * w0 * x0) / wd
                exp(-z * w0 * t) * (x0 * cos(wd * t) + c2 * sin(wd * t))
            }
            z <= 1.0 + 1e-6 -> {
                val c2 = v0 + w0 * x0
                exp(-w0 * t) * (x0 + c2 * t)
            }
            else -> {
                val s = sqrt(z * z - 1.0)
                val r1 = -w0 * (z - s)
                val r2 = -w0 * (z + s)
                val c1 = (v0 - r2 * x0) / (r1 - r2)
                val c2 = x0 - c1
                c1 * exp(r1 * t) + c2 * exp(r2 * t)
            }
        }
    }

    private fun evaluateVelocity(t: Double, spec: DockSpringSpec): Double {
        val w0 = sqrt(spec.stiffness / spec.mass)
        val z = spec.dampingRatio
        val x0 = startOffset
        val v0 = startVelocity
        return when {
            z < 1.0 - 1e-6 -> {
                val wd = w0 * sqrt(1.0 - z * z)
                val c2 = (v0 + z * w0 * x0) / wd
                val cosPart = -z * w0 * x0 + wd * c2
                val sinPart = -z * w0 * c2 - wd * x0
                exp(-z * w0 * t) * (cosPart * cos(wd * t) + sinPart * sin(wd * t))
            }
            z <= 1.0 + 1e-6 -> {
                val c2 = v0 + w0 * x0
                exp(-w0 * t) * (c2 - w0 * (x0 + c2 * t))
            }
            else -> {
                val s = sqrt(z * z - 1.0)
                val r1 = -w0 * (z - s)
                val r2 = -w0 * (z + s)
                val c1 = (v0 - r2 * x0) / (r1 - r2)
                val c2 = x0 - c1
                c1 * r1 * exp(r1 * t) + c2 * r2 * exp(r2 * t)
            }
        }
    }
}

internal fun dockRubberBand(overshoot: Double, limit: Double): Double {
    if (limit <= 0.0 || overshoot == 0.0) return 0.0
    val pull = 1.0 - 1.0 / (abs(overshoot) * 0.55 / limit + 1.0)
    return limit * pull * sign(overshoot)
}

internal fun dockSaturate(value: Double): Double = 1.0 - 2.0 / (exp(2.0 * value) + 1.0)

internal fun dockPressGrowthOf(longestSideDp: Float, maxGrowthDp: Float = DOCK_MAX_PRESS_GROWTH_DP): Float =
    min(DOCK_PRESS_GROWTH * 2f, maxGrowthDp / longestSideDp.coerceAtLeast(1f))

private data class DockSpread(
    val rest: Float,
    val reach: Float,
    val most: Float,
    val loose: Float,
    val slack: Float,
)

private val FIVE_SPREAD = DockSpread(
    rest = 8.25f,
    reach = 34f,
    most = 20f,
    loose = 22f,
    slack = 78f,
)

private fun fourSpread(shortTitles: Boolean): DockSpread = DockSpread(
    rest = if (shortTitles) 40f / 3f else 28f / 3f,
    reach = 40f,
    most = 22f,
    loose = 28f,
    slack = 82f,
)

/**
 * Where destinations rest along the bar (`navigation_dock.dart:_DockLayout`).
 * Coordinates are in dp from the bar's inner start edge (after [DOCK_BAR_PADDING_DP]).
 */
@Immutable
internal data class DockLayout(
    val inset: Float,
    val cells: List<Float>,
    val lenses: List<Float>,
) {
    val centers: List<Float> = buildList(cells.size) {
        var start = inset
        for (cell in cells) {
            add(start + cell * 0.5f)
            start += cell
        }
    }

    private val last: Int get() = cells.size - 1

    fun cellStart(index: Int): Float = centers[index] - cells[index] * 0.5f

    fun pitchAt(position: Float): Float {
        if (last < 1) return cells.firstOrNull() ?: 1f
        val index = floor(position).toInt().coerceIn(0, last - 1)
        return centers[index + 1] - centers[index]
    }

    fun centerAt(position: Float): Float {
        if (cells.isEmpty()) return 0f
        if (last < 1) return centers.first() + position * pitchAt(0f)
        val index = floor(position).toInt().coerceIn(0, last - 1)
        return centers[index] + (position - index) * pitchAt(position)
    }

    fun lensAt(position: Float): Float {
        if (cells.isEmpty()) return 0f
        val clamped = position.coerceIn(0f, last.toFloat())
        val index = floor(clamped).toInt()
        if (index >= last) return lenses[last]
        val t = clamped - index
        return lenses[index] + (lenses[index + 1] - lenses[index]) * t
    }

    fun indexAt(dx: Float): Int {
        var end = inset
        for (index in 0 until last) {
            end += cells[index]
            if (dx < end) return index
        }
        return max(last, 0)
    }

    fun positionOf(dx: Float): Float {
        if (cells.isEmpty()) return 0f
        var index = 0
        while (index < last - 1 && dx > centers[index + 1]) {
            index++
        }
        return index + (dx - centers[index]) / pitchAt(index.toFloat()).coerceAtLeast(1e-4f)
    }

    /** The lens's box in dp relative to the bar's inner start/top edge. */
    fun lensRect(
        position: Float,
        stretch: Float,
        innerHeight: Float,
        lift: Float,
    ): Rect {
        val growth = DOCK_LENS_GROWTH_DP * 2f * lift
        val width = (lensAt(position) + growth) * (1f + stretch)
        val lensHeight = (innerHeight + growth) * (1f - stretch * DOCK_JELLY_ASPECT)
        val left = centerAt(position) - width * 0.5f
        val top = (innerHeight - lensHeight) * 0.5f
        return Rect(left, top, left + width, top + lensHeight)
    }

    companion object {
        fun even(span: Float, count: Int, lens: Float): DockLayout {
            if (count <= 1) {
                return DockLayout(
                    inset = DOCK_BAR_PADDING_DP,
                    cells = if (count == 1) listOf(max(span - DOCK_BAR_PADDING_DP * 2f, 0f)) else emptyList(),
                    lenses = if (count == 1) listOf(span) else emptyList(),
                )
            }
            val overlap = (lens * count - span) / (count - 1)
            return DockLayout(
                inset = overlap * 0.5f,
                cells = List(count) { max(lens - overlap, 0f) },
                lenses = List(count) { lens },
            )
        }

        fun titled(span: Float, rooms: List<Float>, overlap: Float): DockLayout {
            val room = max(span - overlap, 0f)
            val total = rooms.sum()
            val cells = if (total <= room) {
                rooms.map { want -> want * room / total.coerceAtLeast(1e-4f) }
            } else {
                squeeze(rooms, room)
            }
            return DockLayout(
                inset = overlap * 0.5f,
                cells = cells,
                lenses = cells.map { cell -> cell + overlap },
            )
        }

        private fun squeeze(rooms: List<Float>, room: Float): List<Float> {
            val floor = min(room / rooms.size, DOCK_SQUEEZE_ICON_FLOOR_DP + DOCK_LABEL_INSET_DP * 2f)
            val wide = rooms.sortedDescending()
            var cut = 0f
            var taken = 0f
            for (count in 1..wide.size) {
                taken += wide[count - 1]
                cut = (taken - (room - (wide.size - count) * floor)) / count
                if (count == wide.size || wide[count] - cut <= floor) {
                    break
                }
            }
            return rooms.map { want -> max(want - cut, floor) }
        }
    }
}

internal fun computeDockLayout(spanDp: Float, labelWidthsDp: List<Float>): DockLayout {
    val count = labelWidthsDp.size
    if (count <= 3) {
        return DockLayout.even(
            span = spanDp,
            count = count,
            lens = (spanDp + DOCK_BAR_PADDING_DP * 2f * (count - 1)) / max(count, 1),
        )
    }
    val widest = labelWidthsDp.max()
    val rooms = labelWidthsDp.map { title -> max(DOCK_MIN_CELL_DP, title + DOCK_TITLE_ROOM_DP) }
    val shortTitles = widest + DOCK_TITLE_ROOM_DP <= DOCK_MIN_CELL_DP
    val spread = if (count == 4) fourSpread(shortTitles) else FIVE_SPREAD
    val wanted = rooms.sum()
    if (spanDp < wanted + spread.slack) {
        return DockLayout.titled(spanDp, rooms, DOCK_CROWDED_OVERLAP_DP)
    }
    val lens = max(
        (spanDp + spread.rest * (count - 1)) / count,
        widest + spread.reach,
    )
    if ((lens * count - spanDp) / (count - 1) > spread.most) {
        return DockLayout.titled(spanDp, rooms, spread.loose)
    }
    return DockLayout.even(
        span = spanDp,
        count = count,
        lens = if (count == 4 && shortTitles) max(lens, DOCK_MIN_FOUR_LENS_DP) else lens,
    )
}
