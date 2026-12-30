package net.osmand.plus.myplaces.tracks.dialogs.viewholders

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.widgets.dialogbutton.DialogButton

class EnableTripRecordingViewHolder(
	view: View,
	listener: EnableTripRecordingListener?
) : RecyclerView.ViewHolder(view) {

	init {
		val app = view.context.applicationContext as OsmandApplication
		view.findViewById<ImageView>(R.id.icon)
			.setImageDrawable(app.uiUtilities.getThemedIcon(R.drawable.ic_action_track_recordable))
		view.findViewById<TextView>(R.id.title).setText(R.string.record_plugin_name)
		view.findViewById<TextView>(R.id.description).setText(R.string.enable_trip_recording_summary)

		val enableButton = view.findViewById<DialogButton>(R.id.action_button)
		enableButton.setTitleId(R.string.shared_string_enable)
		enableButton.setOnClickListener { listener?.enableTripRecording() }

		for (id in intArrayOf(R.id.divider, R.id.direction_icon, R.id.checkbox_container,
				R.id.menu_button, R.id.save_button)) {
			AndroidUiHelper.updateVisibility(view.findViewById<View>(id), false)
		}
	}

	fun interface EnableTripRecordingListener {
		fun enableTripRecording()
	}
}
