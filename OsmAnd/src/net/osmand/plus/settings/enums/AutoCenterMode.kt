package net.osmand.plus.settings.enums

import android.content.Context
import androidx.annotation.StringRes
import net.osmand.plus.R
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.OsmandSettings

enum class AutoCenterMode(@StringRes val titleId: Int) {
	OFF(R.string.shared_string_off),
	NAVIGATION(R.string.shared_string_navigation),
	ALWAYS(R.string.shared_string_always);

	companion object {

		@JvmStatic
		fun of(settings: OsmandSettings, appMode: ApplicationMode): AutoCenterMode = when {
			settings.AUTO_FOLLOW_ROUTE.getModeValue(appMode) <= 0 -> OFF
			settings.AUTO_FOLLOW_ALWAYS.getModeValue(appMode) -> ALWAYS
			else -> NAVIGATION
		}

		@JvmStatic
		fun formatDelay(context: Context, seconds: Int): String =
			context.getString(R.string.ltr_or_rtl_combine_via_space, seconds.toString(), context.getString(R.string.int_seconds))
	}
}
