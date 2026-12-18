package net.osmand.plus.plugins.tides

import android.content.Context
import android.text.format.DateFormat
import net.osmand.plus.R
import java.util.Date
import java.util.Locale

class TideFormat(private val context: Context) {

	private val timeFormat = DateFormat.getTimeFormat(context)

	fun height(meters: Double): String = String.format(Locale.getDefault(), "%+.1f m", meters)

	/** Current level with its direction after it: "+0.4 m ↑". */
	fun level(phase: TidePhase): String = height(phase.height) + if (phase.rising) " ↑" else " ↓"

	fun time(millis: Long): String = timeFormat.format(Date(millis))

	fun extreme(extreme: TideExtreme): String {
		val type = context.getString(if (extreme.high) R.string.tide_high_water_short else R.string.tide_low_water_short)
		return "$type ${time(extreme.timeMillis)}  ${height(extreme.height)}"
	}
}
