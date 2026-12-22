package net.osmand.plus.mapcontextmenu.editors

import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.OsmAndFormatterParams
import net.osmand.shared.settings.enums.MetricsConstants
import net.osmand.shared.units.LengthUnits
import kotlin.math.abs

class PointCircleRadius(private val app: OsmandApplication) {

	class Preset(val value: Int, val unit: LengthUnits) {
		val meters: Double = value / unit.conversionCoefficient
	}

	private val metrics: MetricsConstants = app.settings.METRIC_SYSTEM.get()

	val smallUnit: LengthUnits = when (metrics) {
		MetricsConstants.MILES_AND_FEET, MetricsConstants.NAUTICAL_MILES_AND_FEET -> LengthUnits.FEET
		MetricsConstants.MILES_AND_YARDS -> LengthUnits.YARDS
		else -> LengthUnits.METERS
	}

	@StringRes
	val smallUnitNameId: Int = when (smallUnit) {
		LengthUnits.FEET -> R.string.shared_string_feet
		LengthUnits.YARDS -> R.string.shared_string_yards
		else -> R.string.shared_string_meters
	}

	val presets: List<Preset> =
		(if (smallUnit == LengthUnits.FEET) listOf(250, 500, 1000) else listOf(100, 250, 500)).map { Preset(it, smallUnit) } +
			listOf(1, 2, 5).map { Preset(it, metrics.getDistanceUnit()) }

	fun findPreset(meters: Double): Preset? = presets.find { abs(it.meters - meters) < TOLERANCE_METERS }

	fun format(preset: Preset): String =
		app.getString(R.string.ltr_or_rtl_combine_via_space, preset.value.toString(), app.getString(getSymbolId(preset.unit)))

	fun format(meters: Double): String = findPreset(meters)?.let { format(it) }
		?: OsmAndFormatter.getFormattedDistance(meters.toFloat(), app, OsmAndFormatterParams.NO_TRAILING_ZEROS)

	@StringRes
	private fun getSymbolId(unit: LengthUnits): Int = when (unit) {
		LengthUnits.FEET -> R.string.foot
		LengthUnits.YARDS -> R.string.yard
		LengthUnits.MILES -> R.string.mile
		LengthUnits.NAUTICAL_MILES -> R.string.nm
		LengthUnits.KILOMETERS -> R.string.km
		else -> R.string.m
	}

	companion object {
		private const val TOLERANCE_METERS = 0.1
	}
}
