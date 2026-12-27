package net.osmand.plus.views.mapwidgets.widgetstates

import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.views.mapwidgets.WidgetType

class CourseWidgetState(
	app: OsmandApplication,
	customId: String?
) : WidgetState(app) {

	val referencePref: OsmandPreference<CourseReference> = registerReferencePref(customId)

	val reference: CourseReference
		get() = referencePref.get()

	override fun getTitle(): String = app.getString(WidgetType.COURSE.titleId)

	override fun getSettingsIconId(nightMode: Boolean): Int = WidgetType.COURSE.getIconId(nightMode)

	override fun changeToNextState() {
		referencePref.set(CourseReference.entries[(reference.ordinal + 1) % CourseReference.entries.size])
	}

	override fun copyPrefs(appMode: ApplicationMode, customId: String?) {
		copyPrefsFromMode(appMode, appMode, customId)
	}

	override fun copyPrefsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		registerReferencePref(customId).setModeValue(appMode, referencePref.getModeValue(sourceAppMode))
	}

	private fun registerReferencePref(customId: String?): OsmandPreference<CourseReference> {
		val prefId = "course_reference" + customId.orEmpty()
		return settings.registerEnumStringPreference(prefId, CourseReference.TRUE_NORTH,
			CourseReference.entries.toTypedArray(), CourseReference::class.java).makeProfile()
	}

	enum class CourseReference(@param:StringRes @field:StringRes val titleId: Int) {
		TRUE_NORTH(R.string.map_widget_true_bearing),
		MAGNETIC_NORTH(R.string.map_widget_magnetic_bearing)
	}
}
