package net.osmand.plus.plugins.accessibility.walk

import android.os.Bundle
import android.view.ViewGroup
import android.widget.TextView
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.accessibility.AccessibilityPlugin
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.utils.UiUtilities

/**
 * Turns the walk mode on or off: while it is on, the junctions ahead on the way walked are told without route or
 * track, also with the screen off.
 */
class WalkModeAction : QuickAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val plugin = PluginsHelper.getActivePlugin(AccessibilityPlugin::class.java) ?: return
		val on = !plugin.WALK_MODE.get()
		plugin.walkAssist?.setWalkMode(on)
		// The button looks the same in both states: say the new one
		mapActivity.app.showToastMessage(if (on) R.string.walk_mode_on else R.string.walk_mode_off)
	}

	override fun drawUI(parent: ViewGroup, mapActivity: MapActivity, nightMode: Boolean) {
		val view = UiUtilities.inflate(parent.context, nightMode, R.layout.quick_action_with_text, parent, false)
		view.findViewById<TextView>(R.id.text).setText(R.string.walk_mode_descr)
		parent.addView(view)
	}

	override fun getActionText(app: OsmandApplication): String {
		return app.getString(if (isWalkModeOn()) R.string.walk_mode_turn_off else R.string.walk_mode_turn_on)
	}

	override fun isActionWithSlash(app: OsmandApplication): Boolean = isWalkModeOn()

	private fun isWalkModeOn(): Boolean {
		return PluginsHelper.getActivePlugin(AccessibilityPlugin::class.java)?.WALK_MODE?.get() == true
	}

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(QuickActionIds.WALK_MODE_ACTION_ID, "accessibility.walk_mode",
			WalkModeAction::class.java)
			.nameRes(R.string.walk_mode).iconRes(R.drawable.ic_action_pedestrian_dark)
			.nonEditable().category(QuickActionType.NAVIGATION)
			.nameActionRes(R.string.quick_action_verb_turn_on_off)
	}
}
