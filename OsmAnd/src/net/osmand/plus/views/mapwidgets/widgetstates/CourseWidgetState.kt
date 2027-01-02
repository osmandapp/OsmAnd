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

	val formatPref: OsmandPreference<CourseFormat> = registerFormatPref(customId)

	val format: CourseFormat
		get() = formatPref.get()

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
		registerFormatPref(customId).setModeValue(appMode, formatPref.getModeValue(sourceAppMode))
	}

	private fun registerReferencePref(customId: String?): OsmandPreference<CourseReference> {
		val prefId = "course_reference" + customId.orEmpty()
		return settings.registerEnumStringPreference(prefId, CourseReference.TRUE_NORTH,
			CourseReference.entries.toTypedArray(), CourseReference::class.java).makeProfile()
	}

	private fun registerFormatPref(customId: String?): OsmandPreference<CourseFormat> {
		val prefId = "course_format" + customId.orEmpty()
		return settings.registerEnumStringPreference(prefId, CourseFormat.DEGREES,
			CourseFormat.entries.toTypedArray(), CourseFormat::class.java).makeProfile()
	}

	enum class CourseFormat(@param:StringRes @field:StringRes val titleId: Int) {
		DEGREES(R.string.shared_string_degrees),
		CARDINAL_DIRECTIONS(R.string.course_format_cardinal)
	}

	enum class CourseReference(@param:StringRes @field:StringRes val titleId: Int) {
		TRUE_NORTH(R.string.map_widget_true_bearing),
		MAGNETIC_NORTH(R.string.map_widget_magnetic_bearing)
	}
}
