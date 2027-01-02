package net.osmand.plus.views.mapwidgets.widgetstates

import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.views.mapwidgets.WidgetType

class BearingWidgetState(
	app: OsmandApplication,
	customId: String?,
	private val widgetType: WidgetType
) : WidgetState(app) {

	val targetPref: OsmandPreference<BearingTarget> = registerTargetPref(customId)

	val target: BearingTarget
		get() = targetPref.get()

	override fun getTitle(): String {
		val title = app.getString(widgetType.titleId)
		return if (target == BearingTarget.NAVIGATION) title
		else app.getString(R.string.ltr_or_rtl_combine_via_colon, title, app.getString(target.titleId))
	}

	override fun getSettingsIconId(nightMode: Boolean): Int = widgetType.getIconId(nightMode)

	override fun changeToNextState() {
		targetPref.set(BearingTarget.entries[(target.ordinal + 1) % BearingTarget.entries.size])
	}

	override fun copyPrefs(appMode: ApplicationMode, customId: String?) {
		copyPrefsFromMode(appMode, appMode, customId)
	}

	override fun copyPrefsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		registerTargetPref(customId).setModeValue(appMode, targetPref.getModeValue(sourceAppMode))
	}

	private fun registerTargetPref(customId: String?): OsmandPreference<BearingTarget> {
		val prefId = widgetType.id + "_target" + customId.orEmpty()
		return settings.registerEnumStringPreference(prefId, BearingTarget.NAVIGATION,
			BearingTarget.entries.toTypedArray(), BearingTarget::class.java).makeProfile()
	}

	enum class BearingTarget(@param:StringRes @field:StringRes val titleId: Int) {
		NAVIGATION(R.string.shared_string_navigation),
		FIRST_MARKER(R.string.marker_1st),
		MAP_CENTER(R.string.shared_string_map_center)
	}
}
