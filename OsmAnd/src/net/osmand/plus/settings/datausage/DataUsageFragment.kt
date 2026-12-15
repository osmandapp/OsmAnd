package net.osmand.plus.settings.datausage

import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.widget.SwitchCompat
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import net.osmand.plus.R
import net.osmand.plus.settings.datausage.DataUsage.Usage
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.settings.preferences.SwitchPreferenceEx
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.UiUtilities
import net.osmand.shared.api.DataUsageGroup

/**
 * Data usage screen (OsmAnd settings): traffic of the last 7 and 30 days per online feature,
 * a switch per feature, and the main switch that puts OsmAnd offline.
 */
class DataUsageFragment : BaseSettingsFragment() {

	private val dataUsage: DataUsage get() = app.dataUsage
	private var systemWeek: Usage? = null
	private var systemMonth: Usage? = null
	private var systemSinceTracking: Usage? = null
	private var systemRequested = false
	private var systemLoaded = false

	override fun setupPreferences() {
		getContentIcon(R.drawable.ic_action_info_dark)?.let { setPreferenceIcon(INFO_PREF_ID, it) }
		setupCountedByOsmAnd()
		setupCountedByAndroid()
		setupGroups()
		setupResetPref()
		if (!systemRequested) {
			systemRequested = true
			dataUsage.loadSystemUsage { week, month, sinceTracking ->
				systemWeek = week
				systemMonth = month
				systemSinceTracking = sinceTracking
				systemLoaded = true
				if (isAdded) {
					setupCountedByAndroid()
				}
			}
		}
	}

	override fun createToolbar(inflater: LayoutInflater, view: View) {
		super.createToolbar(inflater, view)
		view.findViewById<TextView>(R.id.switchButtonText)
			.setTextColor(ColorUtilities.getActiveColor(app, isNightMode))
		view.findViewById<View>(R.id.toolbar_switch_container).setOnClickListener {
			dataUsage.OFFLINE_MODE.set(!dataUsage.OFFLINE_MODE.get())
			updateToolbar()
			updateAllSettings()
		}
	}

	override fun updateToolbar() {
		super.updateToolbar()
		val view = view ?: return
		val online = !dataUsage.OFFLINE_MODE.get()
		val selectableView = view.findViewById<View>(R.id.selectable_item)
		selectableView.findViewById<SwitchCompat>(R.id.switchWidget).isChecked = online
		selectableView.findViewById<TextView>(R.id.switchButtonText).setText(
			if (online) R.string.data_usage_online_access else R.string.data_usage_offline_mode)
		AndroidUtils.setBackground(selectableView,
			UiUtilities.getColoredSelectableDrawable(app, activeProfileColor, 0.3f))
	}

	private fun setupCountedByOsmAnd() {
		val preference = findPreference<Preference>(COUNTED_BY_OSMAND_PREF_ID) ?: return
		preference.summary = formatPeriods(dataUsage.getUsage(null, 7), dataUsage.getUsage(null, 30))
		preference.icon = getActiveIcon(R.drawable.ic_action_data)
	}

	private fun setupCountedByAndroid() {
		val preference = findPreference<Preference>(COUNTED_BY_ANDROID_PREF_ID) ?: return
		preference.icon = getContentIcon(R.drawable.ic_action_signal_high)
		val week = systemWeek
		val month = systemMonth
		preference.summary = when {
			!systemLoaded -> "…"
			week == null || month == null -> getString(R.string.data_usage_not_available)
			else -> formatPeriods(week, month)
		}
		val notCountedPref = findPreference<Preference>(NOT_COUNTED_PREF_ID) ?: return
		val sinceTracking = systemSinceTracking
		notCountedPref.icon = getContentIcon(R.drawable.ic_action_info_dark)
		notCountedPref.isVisible = systemLoaded && sinceTracking != null
		if (sinceTracking != null) {
			val notCounted = (sinceTracking.total - dataUsage.getTrackedTotal()).coerceAtLeast(0)
			val since = DateUtils.formatDateTime(app, dataUsage.trackingSince,
				DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
			notCountedPref.summary = getString(R.string.data_usage_not_counted_descr, formatSize(notCounted), since)
		}
	}

	private fun setupGroups() {
		val category = findPreference<PreferenceCategory>(FEATURES_PREF_ID) ?: return
		val offline = dataUsage.OFFLINE_MODE.get()
		if (offline) {
			category.summary = getString(R.string.data_usage_offline_mode_descr)
		}
		val groups = DataUsageGroup.entries.sortedByDescending { dataUsage.getUsage(it, 30).total }
		for (group in groups) {
			val allowPref = dataUsage.getAllowPreference(group)
			val preference = createSwitchPreferenceEx(allowPref.id, getGroupTitle(group),
				formatPeriods(dataUsage.getUsage(group, 7), dataUsage.getUsage(group, 30)),
				R.layout.preference_with_descr_dialog_and_switch)
			preference.icon = getPersistentPrefIcon(getGroupIcon(group))
			preference.isEnabled = !offline
			category.addPreference(preference)
		}
	}

	private fun setupResetPref() {
		addDividerPref()
		val reset = Preference(requireContext())
		reset.key = RESET_PREF_ID
		reset.title = getString(R.string.data_usage_reset)
		reset.layoutResource = R.layout.preference_button
		reset.icon = getActiveIcon(R.drawable.ic_action_reset_to_default_dark)
		reset.isPersistent = false
		addOnPreferencesScreen(reset)
	}

	override fun onPreferenceClick(preference: Preference): Boolean {
		if (RESET_PREF_ID == preference.key) {
			dataUsage.reset()
			updateAllSettings()
			return true
		}
		return super.onPreferenceClick(preference)
	}

	override fun onPreferenceChange(preference: Preference, newValue: Any?): Boolean {
		if (preference is SwitchPreferenceEx) {
			return true // stored by the preference data store
		}
		return super.onPreferenceChange(preference, newValue)
	}

	private fun formatPeriods(week: Usage, month: Usage): String {
		if (month.total <= 0) {
			return getString(R.string.data_usage_not_used)
		}
		var text = getString(R.string.data_usage_period_summary, formatSize(week.total), formatSize(month.total))
		if (month.mobile > 0) {
			text += " (" + getString(R.string.data_usage_mobile_part, formatSize(month.mobile)) + ")"
		}
		return text
	}

	private fun formatSize(bytes: Long): String = if (bytes > 0) AndroidUtils.formatSize(app, bytes) else "0"

	private fun getGroupTitle(group: DataUsageGroup): String = getString(when (group) {
		DataUsageGroup.MAP_DOWNLOADS -> R.string.data_usage_map_downloads
		DataUsageGroup.LIVE_UPDATES -> R.string.live_updates
		DataUsageGroup.ONLINE_MAPS -> R.string.data_usage_online_maps
		DataUsageGroup.WEATHER -> R.string.shared_string_weather
		DataUsageGroup.IMAGES -> R.string.data_usage_images
		DataUsageGroup.WIKIPEDIA_TRAVEL -> R.string.data_usage_wikipedia_travel
		DataUsageGroup.CLOUD -> R.string.osmand_cloud
		DataUsageGroup.ROUTING_SEARCH -> R.string.data_usage_routing_search
		DataUsageGroup.OSM_CONTRIBUTIONS -> R.string.data_usage_osm_contributions
		DataUsageGroup.LIVE_TRACKING -> R.string.live_monitoring
		DataUsageGroup.OTHER -> R.string.shared_string_other
	})

	@DrawableRes
	private fun getGroupIcon(group: DataUsageGroup): Int = when (group) {
		DataUsageGroup.MAP_DOWNLOADS -> R.drawable.ic_action_map_download
		DataUsageGroup.LIVE_UPDATES -> R.drawable.ic_action_update
		DataUsageGroup.ONLINE_MAPS -> R.drawable.ic_layer_top
		DataUsageGroup.WEATHER -> R.drawable.ic_action_clouds
		DataUsageGroup.IMAGES -> R.drawable.ic_action_photo
		DataUsageGroup.WIKIPEDIA_TRAVEL -> R.drawable.ic_action_wikipedia
		DataUsageGroup.CLOUD -> R.drawable.ic_action_cloud
		DataUsageGroup.ROUTING_SEARCH -> R.drawable.ic_action_gdirections_dark
		DataUsageGroup.OSM_CONTRIBUTIONS -> R.drawable.ic_action_openstreetmap_logo
		DataUsageGroup.LIVE_TRACKING -> R.drawable.ic_action_track_recordable
		DataUsageGroup.OTHER -> R.drawable.ic_action_world_globe
	}

	companion object {
		private const val INFO_PREF_ID = "data_usage_info"
		private const val COUNTED_BY_OSMAND_PREF_ID = "data_usage_counted_by_osmand"
		private const val COUNTED_BY_ANDROID_PREF_ID = "data_usage_counted_by_android"
		private const val NOT_COUNTED_PREF_ID = "data_usage_not_counted"
		private const val FEATURES_PREF_ID = "data_usage_features"
		private const val RESET_PREF_ID = "data_usage_reset"
	}
}
