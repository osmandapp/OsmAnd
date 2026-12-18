package net.osmand.plus.plugins.tides

import android.content.Context
import android.view.View
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.BuildRowAttrs
import net.osmand.plus.mapcontextmenu.CollapsableView
import net.osmand.plus.mapcontextmenu.MenuBuilder
import net.osmand.plus.mapcontextmenu.MenuController
import net.osmand.plus.plugins.OsmandPlugin
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.openseamaps.NauticalMapsPlugin
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.views.mapwidgets.MapWidgetInfo
import net.osmand.plus.views.mapwidgets.WidgetInfoCreator
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.widgets.MapWidget
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.widgets.ctxmenu.ContextMenuAdapter
import net.osmand.plus.widgets.ctxmenu.callback.OnDataChangeUiAdapter
import net.osmand.plus.widgets.ctxmenu.callback.OnRowItemClick
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.widgets.ctxmenu.data.ContextMenuItem
import net.osmand.render.RenderingRuleProperty
import net.osmand.plus.settings.enums.ScreenLayoutMode

/**
 * Tide times and heights from the nearest tide gauge, computed offline from harmonic constants.
 * Everyone gets the tide row in the context menu; with the nautical plugin also the gauge layer and the widget.
 */
class TidesPlugin(app: OsmandApplication) : OsmandPlugin(app) {

	private val tideStations by lazy { TideStations(app) }
	private val showLayer: CommonPreference<Boolean> = registerBooleanPreference("tides_show_layer", true).makeProfile()
	private val showHeights: CommonPreference<Boolean> = registerBooleanPreference("tides_show_heights", true).makeProfile()
	private var layer: TideStationsLayer? = null

	override fun getId() = ID

	override fun getName(): String = app.getString(R.string.tides_plugin_name)

	override fun getDescription(linksEnabled: Boolean): CharSequence =
		app.getString(R.string.tides_plugin_description)

	override fun getLogoResourceId() = R.drawable.ic_action_tide_clock

	override fun isEnableByDefault() = true

	private fun isNauticalActive() = PluginsHelper.isActive(NauticalMapsPlugin::class.java)

	/** The gauge layer and its settings belong to the nautical plugin's map; without it only the context menu row stays. */
	fun isLayerShown() = isActive && isNauticalActive() && showLayer.get()

	fun isHeightsShown() = showHeights.get()

	override fun registerLayers(context: Context, mapActivity: MapActivity?) {
		val mapView = app.osmandMap.mapView
		val current = layer ?: TideStationsLayer(context, tideStations, ::isLayerShown, ::isHeightsShown).also { layer = it }
		if (!mapView.layers.contains(current)) {
			mapView.addLayer(current, LAYER_Z_ORDER)
		}
	}

	/**
	 * The layer stays registered while this plugin is on and checks [isLayerShown] on every frame:
	 * turning the nautical plugin on or off calls only that plugin's updateLayers.
	 */
	override fun updateLayers(context: Context, mapActivity: MapActivity?) {
		if (isActive) {
			registerLayers(context, mapActivity)
		} else {
			layer?.let { app.osmandMap.mapView.removeLayer(it) }
			layer = null
		}
	}

	/** One "Tide gauges" row: the switch turns the layer on, the row opens the screen with the heights option. */
	override fun registerLayerContextMenuActions(adapter: ContextMenuAdapter, mapActivity: MapActivity,
	                                             customRules: MutableList<RenderingRuleProperty>) {
		if (!isActive || !isNauticalActive()) {
			return
		}
		adapter.addItem(ContextMenuItem(ITEM_LAYER)
			.setTitleId(R.string.tide_gauges, mapActivity)
			.setIcon(R.drawable.ic_action_tide_clock)
			.setSecondaryIcon(R.drawable.ic_action_additional_option)
			.setSelected(showLayer.get())
			.setColor(app, if (showLayer.get()) R.color.osmand_orange else ContextMenuItem.INVALID_ID)
			.setListener(object : OnRowItemClick() {
				override fun onRowItemClick(uiAdapter: OnDataChangeUiAdapter, view: View, item: ContextMenuItem): Boolean {
					mapActivity.dashboard.setDashboardVisibility(true, DashboardType.TIDE_GAUGES)
					return false
				}

				override fun onContextMenuClick(uiAdapter: OnDataChangeUiAdapter?, view: View?,
				                                item: ContextMenuItem, isChecked: Boolean): Boolean {
					setLayerShown(mapActivity, isChecked)
					item.setSelected(isChecked)
					item.setColor(app, if (isChecked) R.color.osmand_orange else ContextMenuItem.INVALID_ID)
					uiAdapter?.onDataSetChanged()
					return true
				}
			}))
	}

	fun isLayerEnabled() = showLayer.get()

	fun setLayerShown(mapActivity: MapActivity, shown: Boolean) {
		showLayer.set(shown)
		updateLayers(mapActivity, mapActivity)
		mapActivity.refreshMap()
	}

	fun setHeightsShown(mapActivity: MapActivity, shown: Boolean) {
		showHeights.set(shown)
		mapActivity.refreshMap()
	}

	override fun createWidgets(mapActivity: MapActivity, widgetInfos: MutableList<MapWidgetInfo>,
	                           appMode: ApplicationMode, layoutMode: ScreenLayoutMode?) {
		if (!isNauticalActive()) {
			return
		}
		val creator = WidgetInfoCreator(app, appMode, layoutMode)
		createMapWidgetForParams(mapActivity, WidgetType.TIDE)?.let { creator.createWidgetInfo(it)?.let(widgetInfos::add) }
	}

	override fun createMapWidgetForParams(mapActivity: MapActivity, widgetType: WidgetType,
	                                      customId: String?, widgetsPanel: WidgetsPanel?): MapWidget? =
		if (widgetType == WidgetType.TIDE && isNauticalActive()) TideWidget(mapActivity, tideStations, customId, widgetsPanel) else null

	override fun isMenuControllerSupported(menuController: MenuController) = true

	/**
	 * A tide gauge gets the full schedule; any other point gets the curve of the nearest gauge
	 * and buttons that open the nearest gauges.
	 */
	override fun buildContextMenuRows(menuBuilder: MenuBuilder, view: View, `object`: Any?, amenity: Amenity?) {
		val latLon = menuBuilder.latLon ?: return
		val isGauge = `object` is TideStation
		val nearest = if (`object` is TideStation) {
			listOf(`object` to 0.0)
		} else {
			tideStations.findNearest(latLon.latitude, latLon.longitude, MAX_DISTANCE_METERS, NEAREST_GAUGES)
		}
		val station = nearest.firstOrNull()?.first ?: return
		val context = view.context
		val prediction = tideStations.prediction
		val now = System.currentTimeMillis()
		val dayStart = TideDetailsView.startOfToday(now)
		val dayMillis = TideDetailsView.DAY_MILLIS
		val days = if (isGauge) TideDetailsView.DAYS else 2
		val extremes = prediction.extremes(station, dayStart, dayStart + days * dayMillis)
		val nodal = prediction.nodalFactors(now)
		val heights = DoubleArray(CURVE_POINTS + 1) { i ->
			prediction.height(station, dayStart + i * dayMillis / CURVE_POINTS, nodal)
		}
		val phase = tideStations.phase(station, now, nodal)
		val format = TideFormat(context)
		val next = extremes.firstOrNull { it.timeMillis > now }
		val text = buildString {
			append(format.level(phase))
			next?.let { append(" · ").append(format.extreme(it)) }
		}
		val mapActivity = menuBuilder.mapActivity
		val gaugeButtons = if (isGauge) emptyList() else nearest.map { (gauge, distance) ->
			val title = app.getString(R.string.tide_gauge) + " (" +
					OsmAndFormatter.getFormattedDistance(distance.toFloat(), app) + ")"
			title to {
				val gaugeLatLon = LatLon(gauge.latitude, gauge.longitude)
				mapActivity.contextMenu.show(gaugeLatLon,
					PointDescription(TideStationsLayer.POINT_TYPE, app.getString(R.string.tide_gauge)), gauge)
				app.osmandMap.setMapLocation(gauge.latitude, gauge.longitude)
			}
		}
		val details = TideDetailsView(context, menuBuilder.isNightMode, dayStart, heights, extremes, now, isGauge, gaugeButtons)
		menuBuilder.buildRow(view, BuildRowAttrs.Builder()
			.setIconId(R.drawable.ic_action_tide_clock)
			.setTextPrefix(app.getString(R.string.tides_plugin_name))
			.setText(text)
			.setCollapsable(true)
			.setCollapsableView(CollapsableView(details, menuBuilder, false))
			.build())
	}

	companion object {
		const val ID = "osmand.tides"
		private const val ITEM_LAYER = "tides_layer"
			private const val LAYER_Z_ORDER = 5.6f
		private const val MAX_DISTANCE_METERS = 30_000.0
		private const val CURVE_POINTS = 96
		private const val NEAREST_GAUGES = 2
	}
}
