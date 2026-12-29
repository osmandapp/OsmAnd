package net.osmand.plus.quickaction.actions

import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.utils.UiUtilities

class NavRouteOverviewAction : QuickAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val app = mapActivity.app
		val tracking = app.mapViewTrackingUtilities
		if (tracking.isRouteOverviewShown) {
			tracking.backToLocationImpl()
		} else if (app.routingHelper.isRouteCalculated) {
			tracking.showRouteOverview()
		} else {
			app.showShortToastMessage(R.string.quick_action_route_overview_no_route)
		}
	}

	override fun drawUI(parent: ViewGroup, mapActivity: MapActivity, nightMode: Boolean) {
		val view = UiUtilities.inflate(parent.context, nightMode, R.layout.quick_action_with_text, parent, false)
		view.findViewById<TextView>(R.id.text).setText(R.string.quick_action_route_overview_descr)
		parent.addView(view)
	}

	override fun getActionText(app: OsmandApplication): String =
		app.getString(if (isActionWithSlash(app)) R.string.quick_action_route_overview_hide
			else R.string.quick_action_route_overview_show)

	override fun isActionWithSlash(app: OsmandApplication): Boolean =
		app.mapViewTrackingUtilities.isRouteOverviewShown

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(QuickActionIds.NAV_ROUTE_OVERVIEW_ACTION_ID,
			"nav.route.overview", NavRouteOverviewAction::class.java)
			.nameRes(R.string.quick_action_route_overview)
			.iconRes(R.drawable.ic_action_center_on_track)
			.nonEditable()
			.category(QuickActionType.NAVIGATION)
			.nameActionRes(R.string.quick_action_verb_show_hide)
	}
}
