package net.osmand.plus.quickaction.actions

import android.content.Context
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds.MAP_STYLE_ACTION_ID
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.render.RendererRegistry
import net.osmand.util.Algorithms

class MapStyleAction : MapValueAction {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun getAvailableValues(app: OsmandApplication): List<String> {
		val disabledRenderers = PluginsHelper.getDisabledRendererNames()
		return app.rendererRegistry.getRenderers(false)
			.filterValues { Algorithms.getFileWithoutDirs(it) !in disabledRenderers }
			.keys.toList()
	}

	override fun getSelectedItem(app: OsmandApplication): String = app.settings.RENDERER.get()

	override fun applyValue(app: OsmandApplication, value: String): Boolean {
		val renderer = app.rendererRegistry.getRenderer(value) ?: return false
		app.settings.RENDERER.set(value)
		app.rendererRegistry.setCurrentSelectedRender(renderer)
		return true
	}

	override fun getTranslatedItemName(context: Context, item: String): String =
		RendererRegistry.getRendererName(context, item)

	override fun loadListFromParams(): List<String> =
		params[KEY_STYLES]?.split(",")?.filter { it.isNotBlank() } ?: emptyList()

	override fun saveListToParams(list: List<String>) {
		params[KEY_STYLES] = list.joinToString(",")
	}

	override fun getListKey(): String = KEY_STYLES

	companion object {
		private const val KEY_STYLES = "styles"

		@JvmField
		val TYPE: QuickActionType = QuickActionType(MAP_STYLE_ACTION_ID,
			"mapstyle.change", MapStyleAction::class.java)
			.nameActionRes(R.string.shared_string_change)
			.nameRes(R.string.quick_action_map_style)
			.iconRes(R.drawable.ic_map)
			.category(QuickActionType.CONFIGURE_MAP)
	}
}
