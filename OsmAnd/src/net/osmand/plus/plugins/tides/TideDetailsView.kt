package net.osmand.plus.plugins.tides

import android.content.Context
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import androidx.core.content.ContextCompat
import android.widget.LinearLayout
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.utils.ColorUtilities
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Expanded content of the tide row: today's curve, then either the high and low waters for three days
 * (a tide gauge itself) or buttons to the nearest gauges (any other point).
 */
class TideDetailsView(
	context: Context,
	nightMode: Boolean,
	dayStartMillis: Long,
	heights: DoubleArray,
	extremes: List<TideExtreme>,
	nowMillis: Long,
	showSchedule: Boolean,
	nearestGauges: List<Pair<String, () -> Unit>>
) : LinearLayout(context) {

	private val scale = context.resources.displayMetrics.density
	private val format = TideFormat(context)

	init {
		orientation = VERTICAL
		val pad = (16 * scale).toInt()
		setPadding((72 * scale).toInt(), 0, pad, pad)
		val curve = TideCurveView(context, nightMode, dayStartMillis, heights, extremes, nowMillis)
		addView(curve, LayoutParams(LayoutParams.MATCH_PARENT, (140 * scale).toInt()))

		val primary = ColorUtilities.getPrimaryTextColor(context, nightMode)
		val secondary = ColorUtilities.getSecondaryTextColor(context, nightMode)
		val dayFormat = SimpleDateFormat("EEE d MMM", Locale.getDefault())
		for (day in 0 until (if (showSchedule) DAYS else 0)) {
			val from = dayStartMillis + day * DAY_MILLIS
			val dayExtremes = extremes.filter { it.timeMillis >= from && it.timeMillis < from + DAY_MILLIS }
			val title = when (day) {
				0 -> context.getString(R.string.today)
				1 -> context.getString(R.string.tomorrow)
				else -> dayFormat.format(Date(from))
			}
			addView(text(title, secondary, 13f, top = 8))
			addView(text(dayExtremes.joinToString("\n") { format.extreme(it) }, primary, 15f, top = 2))
		}
		for ((title, onClick) in nearestGauges) {
			addView(gaugeButton(nightMode, title, onClick))
		}
		addView(text(context.getString(R.string.tide_data_source), secondary, 13f, top = 8))
	}

	/** Same look as the nearest-POI buttons of the context menu. */
	private fun gaugeButton(nightMode: Boolean, title: String, onClick: () -> Unit) = TextView(context).apply {
		text = title
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
		setTextColor(ContextCompat.getColorStateList(context, if (nightMode)
			R.color.ctx_menu_controller_button_text_color_dark_n else R.color.ctx_menu_controller_button_text_color_light_n))
		setBackgroundResource(if (nightMode) R.drawable.context_menu_controller_bg_dark else R.drawable.context_menu_controller_bg_light)
		val padding = (10 * scale).toInt()
		setPadding(padding, padding, padding, padding)
		gravity = Gravity.START or Gravity.CENTER_VERTICAL
		isSingleLine = true
		ellipsize = TextUtils.TruncateAt.END
		setOnClickListener { onClick() }
		layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
			topMargin = (8 * scale).toInt()
		}
	}

	private fun text(value: String, color: Int, sizeSp: Float, top: Int) = TextView(context).apply {
		text = value
		setTextColor(color)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
		layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
			topMargin = (top * scale).toInt()
		}
	}

	companion object {
		const val DAYS = 3
		const val DAY_MILLIS = 86_400_000L

		fun startOfToday(nowMillis: Long): Long = Calendar.getInstance().apply {
			timeInMillis = nowMillis
			set(Calendar.HOUR_OF_DAY, 0)
			set(Calendar.MINUTE, 0)
			set(Calendar.SECOND, 0)
			set(Calendar.MILLISECOND, 0)
		}.timeInMillis
	}
}
