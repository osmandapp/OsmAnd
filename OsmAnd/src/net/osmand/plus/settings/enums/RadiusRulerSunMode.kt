package net.osmand.plus.settings.enums

import androidx.annotation.StringRes
import net.osmand.plus.R

/** How the radius ruler shows the sun: not at all, only where it is now, or its whole way of the day. */
enum class RadiusRulerSunMode(@StringRes val titleId: Int, @StringRes val descriptionId: Int?) {
	OFF(R.string.shared_string_off, null),
	NOW(R.string.radius_ruler_sun_now, R.string.radius_ruler_sun_now_descr),
	DAY(R.string.radius_ruler_sun_day, R.string.radius_ruler_sun_day_descr)
}
