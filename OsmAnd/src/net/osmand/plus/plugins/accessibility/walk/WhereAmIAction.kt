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
import net.osmand.plus.utils.UiUtilities

/** Tells where the user is, see [WalkAssist.whereAmI]; the screen reader reads the message shown. */
class WhereAmIAction : QuickAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val app = mapActivity.app
		PluginsHelper.getActivePlugin(AccessibilityPlugin::class.java)?.walkAssist?.whereAmI { app.showToastMessage(it) }
	}

	override fun drawUI(parent: ViewGroup, mapActivity: MapActivity, nightMode: Boolean) {
		val view = UiUtilities.inflate(parent.context, nightMode, R.layout.quick_action_with_text, parent, false)
		view.findViewById<TextView>(R.id.text).setText(R.string.where_am_i_action_descr)
		parent.addView(view)
	}

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(QuickActionIds.WHERE_AM_I_ACTION_ID, "accessibility.where_am_i",
			WhereAmIAction::class.java)
			.nameRes(R.string.where_am_i_action).iconRes(R.drawable.ic_action_gdirections_dark)
			.nonEditable().category(QuickActionType.NAVIGATION)
	}
}
