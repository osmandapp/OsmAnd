package net.osmand.plus.gpsstatus

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.format.DateUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.activities.actions.StartGPSStatus
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.widgets.ui.SegmentedList
import net.osmand.plus.widgets.ui.SettingRow

/**
 * Why the position is not known yet and what can be done about it: state of the search,
 * satellites, A-GPS data and a link to an external GPS status app. Refreshed while it is open.
 */
class GpsStatusBottomSheet : BaseMaterialBottomSheetWithHeader() {

	private lateinit var stateRow: SettingRow
	private lateinit var satellitesRow: SettingRow
	private lateinit var updateAgpsRow: SettingRow
	private lateinit var resetAgpsRow: SettingRow

	// not View.postDelayed: the view is already detached in onStop, so the callback would stay
	private val handler = Handler(Looper.getMainLooper())
	private val refresh = object : Runnable {
		override fun run() {
			updateContent()
			handler.postDelayed(this, REFRESH_INTERVAL_MS)
		}
	}

	override fun isUsedOnMap(): Boolean = true

	// collapsed, the sheet shows only its header in landscape
	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun shouldSkipCollapsed(): Boolean = true

	override fun onBottomSheetReady(bottomSheet: FrameLayout, behavior: BottomSheetBehavior<FrameLayout>) {
		super.onBottomSheetReady(bottomSheet, behavior)
		// after a rotation the content would stay scrolled to its end
		mainView.doOnNextLayout { getScrollableView()?.scrollTo(0, 0) }
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		super.onCreateView(inflater, container, savedInstanceState)
		// segmented rows are colorSurfaceContainer, so the sheet takes the screen surface under them
		mainView.findViewById<MaterialCardView>(R.id.bottomSheetCard).setCardBackgroundColor(
			ColorUtilities.getColor(requireContext(), if (nightMode) R.color.surface_dark else R.color.surface_light))
		mainView.findViewById<TextView>(R.id.title).setText(R.string.gps_status)
		// the dialog inflater carries the Material 3 theme the ui components need
		inflater.inflate(R.layout.gps_status_bottom_sheet_content, mainView.findViewById(R.id.itemsContainer), true)

		stateRow = createRow(R.id.state_row, R.drawable.ic_action_gps_info, R.string.searching_gps)
		satellitesRow = createRow(R.id.satellites_row, R.drawable.ic_action_antenna, R.string.gps_satellites)
		updateAgpsRow = createRow(R.id.update_agps_row, R.drawable.ic_action_update, R.string.agps_update)
		resetAgpsRow = createRow(R.id.reset_agps_row, R.drawable.ic_action_reset, R.string.agps_reset)
		resetAgpsRow.setSubtitle(getString(R.string.agps_reset_descr))
		val externalAppRow = createRow(R.id.external_app_row,
			R.drawable.ic_action_external_link, R.string.gps_status_open_app)

		satellitesRow.view.isClickable = false
		updateAgpsRow.setOnClickListener { updateAgps() }
		resetAgpsRow.setOnClickListener { confirmResetAgps() }
		externalAppRow.setOnClickListener {
			(activity as? MapActivity)?.let { mapActivity ->
				dismiss()
				StartGPSStatus(mapActivity).run()
			}
		}
		updateContent()
		return mainView
	}

	override fun onStart() {
		super.onStart()
		handler.post(refresh)
	}

	override fun onStop() {
		super.onStop()
		handler.removeCallbacks(refresh)
	}

	private fun createRow(rowId: Int, iconId: Int, @StringRes titleId: Int): SettingRow {
		val row = SettingRow(mainView.findViewById(rowId))
		row.setIcon(iconId, ColorUtilities.getDefaultIconColor(requireContext(), nightMode))
		row.setTitle(titleId)
		return row
	}

	private fun updateContent() {
		val locationProvider = osmandApp.locationProvider
		val serviceEnabled = locationProvider.isGPSEnabled || locationProvider.isNetworkEnabled
		updateStateRow(serviceEnabled)

		satellitesRow.view.isVisible = serviceEnabled
		val gpsInfo = locationProvider.gpsInfo
		satellitesRow.setSubtitle(
			getString(R.string.gps_satellites_used_visible, gpsInfo.usedSatellites, gpsInfo.foundSatellites))

		val online = osmandSettings.isInternetConnectionAvailable
		updateAgpsRow.setSubtitle(if (online) getAgpsRequestTime() else getString(R.string.no_internet_connection))
		// a reset without internet would delete the data with nothing to replace it
		for (row in listOf(updateAgpsRow, resetAgpsRow)) {
			row.setRowEnabled(serviceEnabled && online)
			row.view.alpha = if (serviceEnabled && online) 1f else DISABLED_ALPHA
		}
		SegmentedList.apply(mainView.findViewById<LinearLayout>(R.id.state_group))
		SegmentedList.apply(mainView.findViewById<LinearLayout>(R.id.agps_group))
		SegmentedList.apply(mainView.findViewById<LinearLayout>(R.id.external_app_group))
	}

	private fun updateStateRow(serviceEnabled: Boolean) {
		val location = osmandApp.locationProvider.lastKnownLocation
		when {
			!serviceEnabled -> {
				stateRow.setTitle(R.string.location_service_off)
				stateRow.setSubtitle(getString(R.string.location_service_off_descr))
				stateRow.setOnClickListener {
					AndroidUtils.startActivityIfSafe(requireContext(), Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
				}
			}
			location != null -> {
				val fix = LocationFix.of(location, osmandApp.locationProvider.gpsInfo)
				stateRow.setTitle(fix?.titleId ?: R.string.gps_position_found)
				stateRow.setSubtitle(if (location.hasAccuracy()) {
					getString(R.string.ltr_or_rtl_combine_via_colon, getString(R.string.accuracy),
						OsmAndFormatter.getFormattedDistance(location.accuracy, osmandApp))
				} else null)
			}
			else -> {
				stateRow.setTitle(getString(R.string.searching_gps) + "…")
				stateRow.setSubtitle(getString(R.string.searching_gps_descr))
			}
		}
		if (serviceEnabled) {
			stateRow.setOnClickListener(null)
			stateRow.view.isClickable = false
		}
	}

	private fun getAgpsRequestTime(): String {
		val time = osmandSettings.AGPS_DATA_LAST_TIME_DOWNLOADED.get()
		val formatted = if (time > 0) {
			DateUtils.formatDateTime(requireContext(), time,
				DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH)
		} else {
			getString(R.string.shared_string_never)
		}
		return getString(R.string.agps_last_requested, formatted)
	}

	private fun updateAgps() {
		osmandApp.locationProvider.redownloadAGPS()
		osmandApp.showShortToastMessage(R.string.agps_requested)
		updateContent()
	}

	private fun confirmResetAgps() {
		// the context of the sheet has the Material 3 theme, the one of the activity does not
		MaterialAlertDialogBuilder(requireDialog().context)
			.setTitle(R.string.agps_reset)
			.setMessage(R.string.agps_reset_warning)
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_reset) { _, _ ->
				osmandApp.locationProvider.resetAGPS()
				osmandApp.showShortToastMessage(R.string.agps_requested)
				if (isAdded) {
					updateContent()
				}
			}
			.show()
	}

	companion object {
		val TAG: String = GpsStatusBottomSheet::class.java.simpleName

		private const val REFRESH_INTERVAL_MS = 1000L
		private const val DISABLED_ALPHA = 0.5f

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				GpsStatusBottomSheet().show(manager, TAG)
			}
		}
	}
}
