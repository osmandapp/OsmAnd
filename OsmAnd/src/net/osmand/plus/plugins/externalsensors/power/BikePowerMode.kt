package net.osmand.plus.plugins.externalsensors.power

import androidx.annotation.StringRes
import net.osmand.plus.R

enum class BikePowerMode(
	@StringRes val titleId: Int,
	@StringRes val unitId: Int,
	val needsFtp: Boolean
) {
	CURRENT(R.string.bike_power_current, R.string.bike_power_unit, false),
	ZONE(R.string.bike_power_zone, 0, true),
	COLORED_ZONE(R.string.bike_power_colored_zone, 0, true),
	AVERAGE(R.string.average, R.string.bike_power_average_short, false),
	MAX(R.string.shared_string_maximum, R.string.bike_power_max_short, false),
	NORMALIZED(R.string.bike_power_normalized, R.string.bike_power_normalized_short, true),
	INTENSITY(R.string.bike_power_intensity, R.string.bike_power_intensity_short, true);

	val isZone: Boolean
		get() = this == ZONE || this == COLORED_ZONE
}
