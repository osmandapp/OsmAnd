package net.osmand.plus.quickaction.actions

import android.content.Context
import android.os.Bundle
import android.text.TextUtils
import android.view.View
import androidx.appcompat.widget.SwitchCompat
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.card.color.ColoringStyle
import net.osmand.plus.quickaction.QuickAction
import net.osmand.plus.quickaction.QuickActionIds
import net.osmand.plus.quickaction.QuickActionType
import net.osmand.plus.quickaction.SwitchableAction
import net.osmand.plus.routing.ColoringStyleAlgorithms
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.CustomAlert
import net.osmand.router.RouteStatisticsHelper
import net.osmand.shared.gpx.ColoringPurpose
import net.osmand.shared.palette.data.PaletteSortMode
import net.osmand.shared.palette.domain.PaletteConstants
import net.osmand.shared.palette.domain.PaletteItem
import net.osmand.shared.routing.ColoringType

class NavRouteLineColorAction : SwitchableAction<String> {

	constructor() : super(TYPE)

	constructor(quickAction: QuickAction) : super(quickAction)

	override fun execute(mapActivity: MapActivity, params: Bundle?) {
		val app = mapActivity.app
		if (loadListFromParams().isEmpty()) {
			app.showToastMessage(R.string.quick_action_need_to_add_item_to_list)
		} else if (getParams()[KEY_DIALOG].toBoolean()) {
			showChooseDialog(mapActivity)
		} else {
			val nextItem = getNextSelectedItem(app)
			if (nextItem != null) {
				executeWithParams(mapActivity, nextItem)
			} else {
				app.showToastMessage(R.string.quick_action_route_line_color_unavailable)
			}
		}
	}

	override fun executeWithParams(activity: MapActivity, params: String) {
		val app = activity.app
		val style = getColoringStyle(params) ?: return
		val settings = app.settings
		val appMode = app.routingHelper.appMode
		style.type.toGradientScaleType()?.let { scaleType ->
			val palettes = app.paletteRepository
				.getPaletteItems(scaleType.toPaletteCategory().id, PaletteSortMode.LAST_USED_TIME)
				.filterIsInstance<PaletteItem.Gradient>()
			val palette = palettes.firstOrNull { it.lastUsedTime > 0 } ?: palettes.firstOrNull { it.isDefault }
			settings.ROUTE_GRADIENT_PALETTE.setModeValue(appMode, palette?.id ?: PaletteConstants.DEFAULT_NAME)
		}
		settings.ROUTE_INFO_ATTRIBUTE.setModeValue(appMode, style.routeInfoAttribute)
		settings.ROUTE_COLORING_TYPE.setModeValue(appMode, style.type)
		activity.refreshMap()

		if (isAvailable(app, params)) {
			app.showShortToastMessage(R.string.ltr_or_rtl_combine_via_colon,
				app.getString(R.string.quick_action_route_line_color), style.toHumanString(activity))
		} else {
			app.showToastMessage(R.string.quick_action_route_line_color_unavailable)
		}
	}

	override fun getSelectedItem(app: OsmandApplication): String? {
		val appMode = app.routingHelper.appMode
		val type = app.settings.ROUTE_COLORING_TYPE.getModeValue(appMode)
		return ColoringStyle(type, app.settings.ROUTE_INFO_ATTRIBUTE.getModeValue(appMode)).id
	}

	override fun getNextSelectedItem(app: OsmandApplication): String? {
		val items = loadListFromParams()
		val next = items.indexOf(getSelectedItem(app)) + 1
		return (items.drop(next) + items.take(next)).firstOrNull { isAvailable(app, it) }
	}

	override fun getDisabledItem(app: OsmandApplication): String? = null

	private fun isAvailable(app: OsmandApplication, item: String): Boolean {
		val style = getColoringStyle(item) ?: return false
		return if (app.routingHelper.isRouteCalculated) {
			app.osmandMap.mapLayers.routeLayer.isColoringAvailable(style.type, style.routeInfoAttribute)
		} else {
			ColoringStyleAlgorithms.isAvailableInSubscription(app, style, true)
		}
	}

	private fun getColoringStyle(item: String): ColoringStyle? {
		val attribute = ColoringType.getRouteInfoAttribute(item)
		return ColoringType.valueOf(ColoringPurpose.ROUTE_LINE, item)?.let { ColoringStyle(it, attribute) }
	}

	private fun getSupportedItems(app: OsmandApplication): List<String> {
		val types = ColoringType.valuesOf(ColoringPurpose.ROUTE_LINE)
			.filter { !it.isCustomColor() && !it.isRouteInfoAttribute() }
			.map { it.id }
		val registry = app.rendererRegistry
		return types + RouteStatisticsHelper.getRouteStatisticAttrsNames(
			registry.currentSelectedRenderer, registry.defaultRender(), true)
	}

	override fun getOnAddBtnClickListener(
		activity: MapActivity,
		adapter: SwitchableAction<String>.Adapter
	): View.OnClickListener = View.OnClickListener {
		val app = activity.app
		val nightMode = app.daynightHelper.isNightMode(ThemeUsageContext.APP)
		val items = getSupportedItems(app).filter { !adapter.itemsList.contains(it) }
		val checked = BooleanArray(items.size)
		val data = AlertDialogData(activity, nightMode)
			.setTitle(R.string.quick_action_route_line_color)
			.setControlsColor(ColorUtilities.getActiveColor(app, nightMode))
			.setNegativeButton(R.string.shared_string_cancel, null)
			.setPositiveButton(R.string.shared_string_add) { _, _ ->
				items.filterIndexed { index, _ -> checked[index] }.forEach { adapter.addItem(it, activity) }
			}
		val names = items.map { getTranslatedItemName(activity, it) as CharSequence }.toTypedArray()
		CustomAlert.showMultiSelection(data, names, checked) { view ->
			val index = view.tag as Int
			checked[index] = !checked[index]
		}
	}

	override fun fillParams(root: View, mapActivity: MapActivity): Boolean {
		getParams()[KEY_DIALOG] = root.findViewById<SwitchCompat>(R.id.saveButton).isChecked.toString()
		return super.fillParams(root, mapActivity)
	}

	override fun loadListFromParams(): List<String> =
		getParams()[listKey].orEmpty().split(",").filter { it.isNotBlank() }

	override fun saveListToParams(list: List<String>) {
		getParams()[listKey] = TextUtils.join(",", list)
	}

	override fun getItemIdFromObject(item: String): String = item

	override fun getTranslatedItemName(context: Context, item: String): String =
		getColoringStyle(item)?.toHumanString(context) ?: item

	override fun getItemName(context: Context, item: String): String = getTranslatedItemName(context, item)

	public override fun getItemIconRes(context: Context, item: String): Int {
		val iconId = getColoringStyle(item)?.let { AndroidUtils.getDrawableId(context, it.type.iconId) } ?: 0
		return if (iconId != 0) iconId else iconRes
	}

	override fun getTitle(filters: List<String>, ctx: Context): String {
		val first = filters.firstOrNull() ?: return ""
		val name = getTranslatedItemName(ctx, first)
		return if (filters.size > 1) "$name +${filters.size - 1}" else name
	}

	override fun getAddBtnText(): Int = R.string.shared_string_add

	override fun getDiscrHint(): Int = R.string.quick_action_page_list_descr

	override fun getDiscrTitle(): Int = R.string.quick_action_route_line_color

	override fun getListKey(): String = "route_line_colors"

	companion object {
		@JvmField
		val TYPE: QuickActionType = QuickActionType(QuickActionIds.NAV_ROUTE_LINE_COLOR_ACTION_ID,
			"nav.route.line.color", NavRouteLineColorAction::class.java)
			.nameRes(R.string.quick_action_route_line_color)
			.iconRes(R.drawable.ic_action_appearance)
			.category(QuickActionType.NAVIGATION)
			.nameActionRes(R.string.shared_string_change)
	}
}
