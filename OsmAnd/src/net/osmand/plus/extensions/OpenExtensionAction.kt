package net.osmand.plus.extensions

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.OPEN_EXTENSION_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.utils.AndroidUtils

/**
 * One generic quick action for every web extension: params "extension" (id) and optional "page".
 * An OSF ships a QUICK_ACTIONS item with this action, so the extension gets its own map button
 * without any code of its own in OsmAnd.
 */
class OpenExtensionAction : QuickAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val app = mapActivity.app
		val id = getParameter(KEY_EXTENSION, "")
		val extension = WebExtension.load(app, id)
		if (extension == null) {
			app.showToastMessage(app.getString(R.string.extension_not_installed, id))
			return
		}
		if (!extension.isSupported) {
			app.showToastMessage(R.string.extension_needs_newer_app)
			return
		}
		// An extension shipped inside a plugin OSF follows the plugin switch in the Plugins list.
		val plugin = extension.pluginId?.let { PluginsHelper.getPlugin(it) }
		if (plugin != null && !plugin.isEnabled) {
			app.showToastMessage(app.getString(R.string.extension_enable_plugin, plugin.name))
			return
		}
		WebExtensionFragment.showInstance(mapActivity, extension, getParameter(KEY_PAGE, ""))
	}

	override fun drawUI(parent: ViewGroup, mapActivity: MapActivity, nightMode: Boolean) {
		val context = parent.context
		val pad = AndroidUtils.dpToPx(context, 16f)
		val layout = LinearLayout(context).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(pad, pad, pad, pad)
		}
		layout.addView(TextView(context).apply { setText(R.string.open_extension_descr) })
		layout.addView(EditText(context).apply {
			tag = KEY_EXTENSION
			setHint(R.string.extension_id)
			setText(getParameter(KEY_EXTENSION, ""))
		})
		parent.addView(layout)
	}

	override fun fillParams(root: View, mapActivity: MapActivity): Boolean {
		val field = root.findViewWithTag<View>(KEY_EXTENSION) as? EditText ?: return false
		val id = field.text.toString().trim()
		setParameter(KEY_EXTENSION, id)
		return id.isNotEmpty()
	}

	companion object {
		const val KEY_EXTENSION = "extension"
		const val KEY_PAGE = "page"

		@JvmField
		val TYPE: QuickActionType = QuickActionType(OPEN_EXTENSION_ACTION_ID, "extension.open",
			OpenExtensionAction::class.java)
			.nameRes(R.string.open_extension)
			.iconRes(R.drawable.ic_action_gprint_dark)
			.category(QuickActionType.INTERFACE)
	}
}
