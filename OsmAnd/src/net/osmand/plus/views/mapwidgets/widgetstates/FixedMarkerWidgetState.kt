package net.osmand.plus.views.mapwidgets.widgetstates

import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.views.mapwidgets.WidgetType

class FixedMarkerWidgetState(app: OsmandApplication, customId: String?) : WidgetState(app) {

	val placePref: OsmandPreference<String> = registerPlacePref(customId)
	val namePref: OsmandPreference<String> = registerNamePref(customId)
	val showOnlyNamePref: OsmandPreference<Boolean> = registerShowOnlyNamePref(customId)

	private fun registerPlacePref(customId: String?): OsmandPreference<String> =
		settings.registerStringPreference("fixed_marker_place" + customId.orEmpty(), "").makeProfile()

	private fun registerNamePref(customId: String?): OsmandPreference<String> =
		settings.registerStringPreference("fixed_marker_name" + customId.orEmpty(), "").makeProfile()

	private fun registerShowOnlyNamePref(customId: String?): OsmandPreference<Boolean> =
		settings.registerBooleanPreference("fixed_marker_show_only_name" + customId.orEmpty(), false).makeProfile()

	fun getPlace(appMode: ApplicationMode): FixedMarkerPlace? {
		val place = FixedMarkerPlace.fromJson(placePref.getModeValue(appMode)) ?: return null
		val favorite = place.findFavorite(app) ?: return place
		val current = FixedMarkerPlace(app, favorite)
		if (current != place) {
			placePref.setModeValue(appMode, current.toJson())
		}
		return current
	}

	fun getName(appMode: ApplicationMode, place: FixedMarkerPlace): String =
		namePref.getModeValue(appMode).ifEmpty { place.name }

	override fun getTitle(): String {
		val title = app.getString(WidgetType.FIXED_MARKER.titleId)
		val appMode = settings.applicationMode
		val place = getPlace(appMode) ?: return title
		return app.getString(R.string.ltr_or_rtl_combine_via_colon, title, getName(appMode, place))
	}

	override fun getSettingsIconId(nightMode: Boolean): Int =
		if (nightMode) WidgetType.FIXED_MARKER.nightIconId else WidgetType.FIXED_MARKER.dayIconId

	override fun changeToNextState() {
	}

	override fun copyPrefs(appMode: ApplicationMode, customId: String?) {
		copyPrefsFromMode(appMode, appMode, customId)
	}

	override fun copyPrefsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		registerPlacePref(customId).setModeValue(appMode, placePref.getModeValue(sourceAppMode))
		registerNamePref(customId).setModeValue(appMode, namePref.getModeValue(sourceAppMode))
		registerShowOnlyNamePref(customId).setModeValue(appMode, showOnlyNamePref.getModeValue(sourceAppMode))
	}
}
