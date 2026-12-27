package net.osmand.plus.auto

import net.osmand.Location
import net.osmand.StateChangedListener
import net.osmand.plus.OsmAndLocationProvider.NOT_SWITCH_TO_NETWORK_WHEN_GPS_LOST_MS
import net.osmand.plus.OsmAndLocationProvider.isRunningOnEmulator
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.LocationCallback
import net.osmand.plus.helpers.LocationServiceHelper
import net.osmand.plus.settings.enums.LocationSource

/**
 * Takes locations for the car while any of its sessions lives: the cluster may show the map
 * with no main car screen, no navigation and the phone locked.
 */
class CarLocationUpdates(private val app: OsmandApplication) {

	private var locationServiceHelper: LocationServiceHelper? = null
	private var lastTimeGpsLocationFixed = 0L
	private val locationSourceListener = StateChangedListener<LocationSource> { restart() }

	val isActive: Boolean
		get() = locationServiceHelper != null

	fun start() {
		if (isActive) {
			return
		}
		app.settings.LOCATION_SOURCE.addListener(locationSourceListener)
		requestLocationUpdates()
	}

	fun stop() {
		if (!isActive) {
			return
		}
		app.settings.LOCATION_SOURCE.removeListener(locationSourceListener)
		removeLocationUpdates()
	}

	/**
	 * Requests locations again, e.g. after the location permission is granted.
	 */
	fun restart() {
		if (isActive) {
			removeLocationUpdates()
			requestLocationUpdates()
		}
	}

	private fun requestLocationUpdates() {
		val helper = app.createLocationServiceHelper()
		locationServiceHelper = helper
		try {
			helper.requestLocationUpdates(object : LocationCallback() {
				override fun onLocationResult(locations: List<Location>) {
					if (locations.isNotEmpty()) {
						lastTimeGpsLocationFixed = System.currentTimeMillis()
						setLocation(locations.last())
					}
				}
			})
			// The network location comes faster
			if (helper.isNetworkLocationUpdatesSupported) {
				helper.requestNetworkLocationUpdates(object : LocationCallback() {
					override fun onLocationResult(locations: List<Location>) {
						if (locations.isNotEmpty() && !useOnlyGps()) {
							setLocation(locations.last())
						}
					}
				})
			}
		} catch (e: SecurityException) {
			app.showToastMessage(R.string.no_location_permission)
		} catch (e: IllegalArgumentException) {
			app.showToastMessage(R.string.gps_not_available)
		}
	}

	private fun removeLocationUpdates() {
		try {
			locationServiceHelper?.removeLocationUpdates()
		} catch (e: SecurityException) {
			// Location service permission not granted
		} finally {
			locationServiceHelper = null
			lastTimeGpsLocationFixed = 0
		}
	}

	private fun setLocation(location: Location) {
		// The phone map takes locations itself while it is open
		if (!app.settings.MAP_ACTIVITY_ENABLED) {
			app.locationProvider.setLocationFromService(location)
		}
	}

	private fun useOnlyGps(): Boolean {
		val gpsRecentlyFixed = lastTimeGpsLocationFixed > 0
				&& System.currentTimeMillis() - lastTimeGpsLocationFixed < NOT_SWITCH_TO_NETWORK_WHEN_GPS_LOST_MS
		return app.routingHelper.isFollowingMode || gpsRecentlyFixed || isRunningOnEmulator()
	}
}