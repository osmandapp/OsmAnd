package net.osmand.plus.gpsstatus

import android.view.View
import com.google.android.material.snackbar.Snackbar
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.UiUtilities

/**
 * Tells that the map can't move to the current position because it is not known yet.
 * On the phone it leads to the details ([GpsStatusBottomSheet]), on Android Auto it is only a text.
 */
class UnknownLocationMessage(private val app: OsmandApplication) {

	fun show(mapActivity: MapActivity?) {
		val locationProvider = app.locationProvider
		val serviceEnabled = locationProvider.isGPSEnabled || locationProvider.isNetworkEnabled
		val text = if (serviceEnabled) {
			app.getString(R.string.searching_gps) + "…"
		} else {
			app.getString(R.string.location_service_off)
		}
		app.toastHelper.showCarToast(text, true)
		if (mapActivity == null) {
			return
		}
		app.runInUIThread {
			if (!mapActivity.isFinishing && !mapActivity.isDestroyed) {
				val snackbar = Snackbar.make(mapActivity.layout, text, DURATION_MS)
					.setAction(R.string.shared_string_details) {
						GpsStatusBottomSheet.showInstance(mapActivity.supportFragmentManager)
					}
				val nightMode = app.daynightHelper.isNightMode(ThemeUsageContext.OVER_MAP)
				UiUtilities.setupSnackbar(snackbar, nightMode)
				getAnchorView(mapActivity)?.let {
					snackbar.setAnchorView(it)
					// the bottom widgets can appear after the tap and move the button
					snackbar.isAnchorViewLayoutListenerEnabled = true
				}
				snackbar.view.setOnClickListener {
					snackbar.dismiss()
					GpsStatusBottomSheet.showInstance(mapActivity.supportFragmentManager)
				}
				snackbar.show()
			}
		}
	}

	/**
	 * The message stays above the My location button, so the button can be tapped again. The button can be
	 * moved by the user: in the upper half of the screen it can't be the anchor.
	 */
	private fun getAnchorView(mapActivity: MapActivity): View? {
		val button = mapActivity.findViewById<View>(R.id.map_my_location_button) ?: return null
		val location = IntArray(2)
		button.getLocationInWindow(location)
		return button.takeIf { it.isShown && location[1] > mapActivity.layout.height / 2 }
	}

	companion object {
		private const val DURATION_MS = 5000
	}
}
