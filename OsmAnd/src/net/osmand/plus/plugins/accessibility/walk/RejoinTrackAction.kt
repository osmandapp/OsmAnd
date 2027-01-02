package net.osmand.plus.plugins.accessibility.walk

import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.accessibility.AccessibilityPlugin
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.helpers.NavigateGpxHelper
import net.osmand.plus.utils.UiUtilities

/** Guides the user back to the route or track: to its nearest point ahead, then along it. */
class RejoinTrackAction : QuickAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val app = mapActivity.app
		val location = app.locationProvider.lastKnownLocation
		if (location == null) {
			app.showToastMessage(R.string.unknown_location)
			return
		}
		val routingHelper = app.routingHelper
		val currentRoute = routingHelper.currentGPXRoute
		if (routingHelper.isFollowingMode) {
			// Following a track: start again from its nearest point ahead rather than from its start. Ordinary
			// navigation: a new route from the position leads back to the way to the destination.
			currentRoute?.setPassWholeRoute(false)
			routingHelper.recalculateRouteDueToSettingsChange(false)
		} else {
			val track = PluginsHelper.getActivePlugin(AccessibilityPlugin::class.java)?.walkAssist
				?.findDisplayedTrack(location)
			if (track == null) {
				app.showToastMessage(R.string.track_position_no_track)
				return
			}
			NavigateGpxHelper.startNavigation(mapActivity, track, false, false)
		}
		app.showToastMessage(R.string.rejoin_track_started)
	}

	override fun drawUI(parent: ViewGroup, mapActivity: MapActivity, nightMode: Boolean) {
		val view = UiUtilities.inflate(parent.context, nightMode, R.layout.quick_action_with_text, parent, false)
		view.findViewById<TextView>(R.id.text).setText(R.string.rejoin_track_action_descr)
		parent.addView(view)
	}

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(QuickActionIds.REJOIN_TRACK_ACTION_ID, "accessibility.rejoin_track",
			RejoinTrackAction::class.java)
			.nameRes(R.string.rejoin_track_action).iconRes(R.drawable.ic_action_gdirections_dark)
			.nonEditable().category(QuickActionType.NAVIGATION)
	}
}
