package net.osmand.plus.gpsstatus

import android.location.LocationManager
import androidx.annotation.StringRes
import net.osmand.Location
import net.osmand.plus.OsmAndLocationProvider.GPSInfo
import net.osmand.plus.R

/** What the position was found with: satellites or Wi-Fi and mobile networks. */
enum class LocationFix(@StringRes val titleId: Int) {

	GPS(R.string.gps_fix),
	NETWORK(R.string.network_fix);

	companion object {

		/** Null for a position which does not come from the device, for example a simulated one. */
		@JvmStatic
		fun of(location: Location, gpsInfo: GPSInfo): LocationFix? = when (location.provider) {
			LocationManager.GPS_PROVIDER -> GPS
			LocationManager.NETWORK_PROVIDER -> NETWORK
			// Google Play services do not tell the source, only satellites in use do
			LocationManager.FUSED_PROVIDER -> if (gpsInfo.fixed) GPS else NETWORK
			else -> null
		}
	}
}
