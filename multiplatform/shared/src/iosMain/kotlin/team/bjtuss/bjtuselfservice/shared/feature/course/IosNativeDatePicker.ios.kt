package team.bjtuss.bjtuselfservice.shared.feature.course

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.interop.UIKitView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.ObjCAction
import kotlinx.cinterop.useContents
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant
import team.bjtuss.bjtuselfservice.shared.domain.homework.MANUAL_MAX_EPOCH
import team.bjtuss.bjtuselfservice.shared.domain.time.SchoolTimeZone
import team.bjtuss.bjtuselfservice.shared.domain.time.displayTimeZone
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSDate
import platform.Foundation.NSLocale
import platform.Foundation.NSTimeZone
import platform.Foundation.timeZoneWithName
import platform.Foundation.NSSelectorFromString
import platform.UIKit.UIControlContentHorizontalAlignmentLeading
import platform.UIKit.UIControlEventValueChanged
import platform.UIKit.UIDatePicker
import platform.UIKit.UIDatePickerMode
import platform.UIKit.UIDatePickerStyle
import platform.UIKit.UIView
import platform.UIKit.UILayoutFittingCompressedSize
import kotlinx.cinterop.readValue
import platform.darwin.NSObject

private const val UNIX_REFERENCE_SECONDS = 978_307_200.0

@OptIn(ExperimentalComposeUiApi::class, ExperimentalForeignApi::class)
@Composable
internal actual fun IosNativeDatePicker(
    selectedDate: LocalDate,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val latestOnDateSelected = rememberUpdatedState(onDateSelected)
    var pickerHeight by remember { mutableStateOf(420.dp) }
    UIKitView(
        modifier = modifier.fillMaxWidth().height(pickerHeight),
        factory = {
            NativeDatePickerView(
                compact = false,
                onDateSelected = { date -> latestOnDateSelected.value(localDateFromDate(date)) },
                onSizeChanged = { _, height -> pickerHeight = height.toFloat().dp },
            )
        },
        update = { view -> view.updateDate(selectedDate) },
        onRelease = NativeDatePickerView::dispose,
    )
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalForeignApi::class)
@Composable
internal actual fun IosCompactDatePicker(
    selectedDate: LocalDate,
    minimumDate: LocalDate?,
    onDateSelected: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val latestOnDateSelected = rememberUpdatedState(onDateSelected)
    // 先给系统紧凑按钮的典型尺寸，布局后按 sizeThatFits 回报的固有尺寸收紧。
    var pickerSize by remember { mutableStateOf(DpSize(128.dp, 34.dp)) }
    UIKitView(
        modifier = modifier.size(pickerSize),
        factory = {
            NativeDatePickerView(
                compact = true,
                onDateSelected = { date -> latestOnDateSelected.value(localDateFromDate(date)) },
                onSizeChanged = { width, height -> pickerSize = DpSize(width.toFloat().dp, height.toFloat().dp) },
            )
        },
        update = { view ->
            view.updateMinimumDate(minimumDate)
            view.updateDate(selectedDate)
        },
        onRelease = NativeDatePickerView::dispose,
    )
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalForeignApi::class)
@Composable
internal actual fun IosCompactSchoolDateTimePicker(
    selectedEpoch: Long,
    enabled: Boolean,
    onDeadlineSelected: (Long) -> Unit,
    modifier: Modifier,
) {
    val latestOnSelected = rememberUpdatedState(onDeadlineSelected)
    // 日期文字（如 2026年12月25日）比 12月17日更宽。控件若按上一次的固有宽度收紧，
    // UIDatePicker 会退回 2026/12/25 的短格式；改为横向铺满，交给系统用中文长格式排版。
    var pickerHeight by remember { mutableStateOf(34.dp) }
    UIKitView(
        modifier = modifier.fillMaxWidth().height(pickerHeight),
        factory = {
            NativeDatePickerView(
                compact = true,
                onDateSelected = { date -> latestOnSelected.value((epochSeconds(date) / 60) * 60) },
                onSizeChanged = { _, height -> pickerHeight = height.toFloat().dp },
                schoolDateAndTime = true,
            )
        },
        update = { it.updateDeadline(selectedEpoch, enabled) },
        onRelease = NativeDatePickerView::dispose,
    )
}

@OptIn(ExperimentalForeignApi::class)
private class NativeDatePickerView(
    private val compact: Boolean,
    private val onDateSelected: (NSDate) -> Unit,
    private val onSizeChanged: (width: Double, height: Double) -> Unit,
    private val schoolDateAndTime: Boolean = false,
) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    private var reportedWidth = 0.0
    private var reportedHeight = 0.0
    private val picker = UIDatePicker()
    private val target = DatePickerTarget { pickerDate ->
        // 紧凑按钮的文字宽度随日期变化，重新量一次，否则系统会退回更短的数字格式。
        if (compact) setNeedsLayout()
        onDateSelected(pickerDate)
    }

    init {
        picker.datePickerMode = if (schoolDateAndTime) UIDatePickerMode.UIDatePickerModeDateAndTime
            else UIDatePickerMode.UIDatePickerModeDate
        if (schoolDateAndTime) {
            picker.locale = NSLocale(localeIdentifier = "zh_CN")
            picker.timeZone = NSTimeZone.timeZoneWithName(SchoolTimeZone.id)
            picker.minimumDate = deadlineToNSDate(60L)
            picker.maximumDate = deadlineToNSDate(MANUAL_MAX_EPOCH)
        }
        picker.preferredDatePickerStyle =
            if (compact) UIDatePickerStyle.UIDatePickerStyleCompact else UIDatePickerStyle.UIDatePickerStyleInline
        if (compact) {
            // 紧凑样式默认把内容靠右；整行铺满后必须显式靠左，才能与“截止时间”标签对齐。
            picker.contentHorizontalAlignment = UIControlContentHorizontalAlignmentLeading
        }
        picker.addTarget(
            target = target,
            action = NSSelectorFromString("valueChanged:"),
            forControlEvents = UIControlEventValueChanged,
        )
        addSubview(picker)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        val boundsWidth = bounds.useContents { size.width }
        val width: Double
        val height: Double
        if (compact) {
            // 用压缩尺寸取紧凑按钮的固有高度；宽度由所在行决定。
            val fitted = picker.systemLayoutSizeFittingSize(UILayoutFittingCompressedSize.readValue())
            height = fitted.useContents { this.height }.coerceAtLeast(28.0)
            // 截止时间控件铺满整行，日期格式不会被上一次的窄宽度挤成 2026/12/25；
            // 筛选页的纯日期按钮仍按固有宽度收紧。
            width = if (schoolDateAndTime) boundsWidth
            else fitted.useContents { this.width }.coerceIn(60.0, 320.0)
            picker.setFrame(CGRectMake(0.0, 0.0, width, height))
        } else {
            width = boundsWidth
            height = picker.sizeThatFits(CGSizeMake(width, 10000.0)).useContents { this.height }
                .coerceAtLeast(320.0)
            picker.setFrame(CGRectMake(0.0, 0.0, width, height))
        }
        if (kotlin.math.abs(reportedHeight - height) > 0.5 ||
            (!schoolDateAndTime && compact && kotlin.math.abs(reportedWidth - width) > 0.5)
        ) {
            reportedWidth = width
            reportedHeight = height
            onSizeChanged(width, height)
        }
    }

    fun updateMinimumDate(date: LocalDate?) {
        val target = date?.let(::dateToNSDate)
        val current = picker.minimumDate
        if (target == null && current == null) return
        if (target != null && current != null &&
            kotlin.math.abs(current.timeIntervalSinceReferenceDate - target.timeIntervalSinceReferenceDate) <= 0.5
        ) return
        picker.minimumDate = target
    }

    fun updateDate(date: LocalDate) = setPickerDate(dateToNSDate(date))

    fun updateDeadline(epoch: Long, enabled: Boolean) {
        picker.enabled = enabled
        setPickerDate(deadlineToNSDate(epoch))
    }

    private fun setPickerDate(targetDate: NSDate) {
        if (
            kotlin.math.abs(
                picker.date.timeIntervalSinceReferenceDate - targetDate.timeIntervalSinceReferenceDate,
            ) > 0.5
        ) {
            picker.setDate(targetDate, animated = false)
            if (compact) setNeedsLayout()
        }
    }

    fun dispose() {
        picker.removeTarget(
            target = target,
            action = NSSelectorFromString("valueChanged:"),
            forControlEvents = UIControlEventValueChanged,
        )
    }

}

// 系统日期控件按手机时区显示日期，换算也按手机时区；取当天中午，避开夏令时切换的那一小时。
private fun dateToNSDate(date: LocalDate): NSDate = NSDate(
    timeIntervalSinceReferenceDate =
        LocalDateTime(date, LocalTime(12, 0)).toInstant(displayTimeZone()).epochSeconds.toDouble() - UNIX_REFERENCE_SECONDS,
)

private fun deadlineToNSDate(epoch: Long): NSDate = NSDate(
    timeIntervalSinceReferenceDate = epoch.toDouble() - UNIX_REFERENCE_SECONDS,
)

private fun epochSeconds(date: NSDate): Long = (date.timeIntervalSinceReferenceDate + UNIX_REFERENCE_SECONDS).toLong()

private fun localDateFromDate(date: NSDate): LocalDate =
    Instant.fromEpochSeconds(epochSeconds(date)).toLocalDateTime(displayTimeZone()).date

@OptIn(ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
private class DatePickerTarget(
    private val onChanged: (NSDate) -> Unit,
) : NSObject() {
    @ObjCAction
    fun valueChanged(sender: UIDatePicker) {
        onChanged(sender.date)
    }
}
