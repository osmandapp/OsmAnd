package net.osmand.plus.plugins.externalsensors.power

import android.view.View
import android.widget.TextView
import androidx.fragment.app.FragmentActivity
import net.osmand.StateChangedListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.bottomsheets.FtpBottomSheet
import net.osmand.shared.gpx.GpxTrackAnalysis
import net.osmand.shared.power.TrackPowerSummary
import java.util.Locale
import kotlin.math.roundToInt

class TrackPowerTab(
	private val app: OsmandApplication,
	private val activity: FragmentActivity?,
	private val view: View,
	analysis: GpxTrackAnalysis
) {

	private val summary = TrackPowerSummary(analysis.pointAttributes)
	private val ftpListener = StateChangedListener<Int> { app.runInUIThread { update() } }

	private val ftpAppMode: ApplicationMode
		get() {
			val currentMode = app.settings.applicationMode
			val hasFtp = app.settings.FUNCTIONAL_THRESHOLD_POWER.getModeValue(currentMode) > 0
			return if (hasFtp) currentMode else ApplicationMode.BICYCLE
		}

	init {
		view.findViewById<View>(R.id.ftp_row).setOnClickListener {
			activity?.let { FtpBottomSheet.showInstance(it.supportFragmentManager, null, true, ftpAppMode) }
		}
		app.settings.FUNCTIONAL_THRESHOLD_POWER.addListener(ftpListener)
		update()
	}

	private fun update() {
		val ftp = app.settings.FUNCTIONAL_THRESHOLD_POWER.getModeValue(ftpAppMode)
		val hasFtp = ftp > 0
		setText(R.id.average_text, formatWatts(summary.average))
		setText(R.id.max_text, formatWatts(summary.max))
		setText(R.id.ftp_text, if (hasFtp) formatWatts(ftp.toDouble()) else app.getString(R.string.set_ftp))
		AndroidUiHelper.setVisibility(hasFtp, view.findViewById(R.id.ftp_blocks))
		setText(R.id.stress_text, NO_VALUE)
		if (hasFtp) {
			setText(R.id.normalized_text, formatWatts(summary.normalized))
			setText(R.id.intensity_text, summary.getIntensity(ftp)?.let { String.format(Locale.US, "%.2f", it) } ?: NO_VALUE)
			setText(R.id.stress_text, summary.getTrainingStress(ftp)?.roundToInt()?.toString() ?: NO_VALUE)
		}
	}

	private fun formatWatts(watts: Double?): String = if (watts == null) NO_VALUE else
		app.getString(R.string.ltr_or_rtl_combine_via_space, watts.roundToInt().toString(), app.getString(R.string.bike_power_unit))

	private fun setText(id: Int, text: String) {
		view.findViewById<TextView>(id).text = text
	}

	private companion object {
		const val NO_VALUE = "—"
	}
}
