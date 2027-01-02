package net.osmand.plus.routepreparationmenu

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.CompoundButton
import android.widget.TextView
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.github.mikephil.charting.charts.ElevationChart
import com.github.mikephil.charting.data.Entry
import com.github.mikephil.charting.data.LineData
import com.github.mikephil.charting.highlight.Highlight
import com.github.mikephil.charting.interfaces.datasets.ILineDataSet
import com.github.mikephil.charting.listener.OnChartValueSelectedListener
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.MenuBottomSheetDialogFragment
import net.osmand.plus.base.bottomsheetmenu.BaseBottomSheetItem
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem
import net.osmand.plus.charts.ChartUtils
import net.osmand.plus.charts.ElevationChartAppearance
import net.osmand.plus.charts.GPXDataSetAxisType
import net.osmand.plus.charts.GPXDataSetType
import net.osmand.plus.charts.OrderedLineDataSet
import net.osmand.plus.routing.RouteService
import net.osmand.plus.routing.RoutingHelperUtils
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.track.helpers.GpxUtils
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.UiUtilities

class PreferredTerrainRoutesBottomSheet : MenuBottomSheetDialogFragment() {

	private lateinit var terrainSettings: PreferredTerrainSettings
	private lateinit var saved: PreferredTerrain
	private lateinit var selected: PreferredTerrain
	private val rows = LinkedHashMap<PreferredTerrain, View>()
	private var calculator: PreferredTerrainCalculator? = null
	private var chart: ElevationChart? = null
	private var routesLayer: PreferredTerrainLayer? = null
	private var fittedRoutes = 0
	private var chartRoute: PreferredTerrainCalculator.TerrainRoute? = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		terrainSettings = PreferredTerrainSettings(app, appMode)
		saved = terrainSettings.getSelected()
		selected = savedInstanceState?.getString(SELECTED_KEY)?.let(PreferredTerrain::valueOf) ?: saved
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(SELECTED_KEY, selected.name)
	}

	override fun createMenuItems(savedInstanceState: Bundle?) {
		items.add(TitleItem(getString(R.string.preferred_terrain)))
		PreferredTerrain.entries.forEach(::addRow)
		addChart()
		updateContent()
	}

	private fun addRow(terrain: PreferredTerrain) {
		val row = inflate(R.layout.item_preferred_terrain_route)
		row.findViewById<TextView>(R.id.title).setText(terrain.titleId)
		UiUtilities.setupCompoundButton(nightMode, appMode.getProfileColor(nightMode), row.findViewById<CompoundButton>(R.id.compound_button))
		rows[terrain] = row
		items.add(BaseBottomSheetItem.Builder().setCustomView(row).setOnClickListener {
			selected = terrain
			calculator?.preferred = terrain
			updateContent()
			updateBottomButtons()
		}.create())
	}

	private fun addChart() {
		val container = inflate(R.layout.item_preferred_terrain_chart)
		val elevationChart = container.findViewById<ElevationChart>(R.id.chart)
		elevationChart.setOnChartValueSelectedListener(object : OnChartValueSelectedListener {
			override fun onValueSelected(entry: Entry, highlight: Highlight) = showChartPoint(highlight.x)

			override fun onNothingSelected() = showChartPoint(null)
		})
		chart = elevationChart
		items.add(BaseBottomSheetItem.Builder().setCustomView(container).create())
	}

	private fun showChartPoint(position: Float?) {
		val layer = routesLayer ?: return
		val gpxFile = chartRoute?.gpxFile
		val dataSet = chart?.lineData?.dataSets?.firstOrNull() as? OrderedLineDataSet
		val segment = gpxFile?.tracks?.firstOrNull()?.segments?.firstOrNull()
		val point = if (position == null || dataSet == null || segment == null) null else
			GpxUtils.getSegmentPointByDistance(segment, gpxFile, position * dataSet.divX, true, false)
		layer.selectedPoint = point?.let { LatLon(it.lat, it.lon) }
		(activity as? MapActivity)?.mapView?.refreshMap()
	}

	private fun updateContent() {
		rows.forEach { (terrain, row) ->
			row.findViewById<CompoundButton>(R.id.compound_button).isChecked = terrain == selected
			updateRowRoute(terrain, row)
		}
		updateChart()
		updateMapRoutes()
	}

	private fun updateRowRoute(terrain: PreferredTerrain, row: View) {
		val route = calculator?.routes?.get(terrain)
		row.findViewById<View>(R.id.progress).isVisible = calculator?.calculating == terrain
		row.findViewById<TextView>(R.id.distance).text = when {
			route != null -> OsmAndFormatter.getFormattedDistance(route.result.wholeDistance.toFloat(), app) + " • " +
					OsmAndFormatter.getFormattedDuration(route.result.getLeftTime(null).toLong(), app)
			calculator?.failed?.contains(terrain) == true -> "—"
			else -> ""
		}
		val elevation = route?.analysis?.takeIf { it.hasElevationData() }
		row.findViewById<View>(R.id.elevation_container).isVisible = elevation != null
		if (elevation != null) {
			row.findViewById<TextView>(R.id.uphill).text = OsmAndFormatter.getFormattedAlt(elevation.diffElevationUp, app)
			row.findViewById<TextView>(R.id.downhill).text = OsmAndFormatter.getFormattedAlt(elevation.diffElevationDown, app)
		}
	}

	private fun updateChart() {
		val elevationChart = chart ?: return
		val route = calculator?.routes?.get(selected)?.takeIf { it.analysis.hasElevationData() }
		elevationChart.isInvisible = route == null
		if (route == null || route == chartRoute) {
			return
		}
		chartRoute = route
		elevationChart.highlightValue(null)
		routesLayer?.selectedPoint = null
		val appearance = ElevationChartAppearance()
		appearance.topOffset = 10f
		appearance.bottomOffset = 4f
		ChartUtils.setupElevationChart(elevationChart, appearance)
		val elevationSet = ChartUtils.createGPXElevationDataSet(app, elevationChart, route.analysis,
			GPXDataSetType.ALTITUDE, GPXDataSetAxisType.DISTANCE, false, true, false)
		val slopeSet = ChartUtils.createGPXSlopeDataSet(app, elevationChart, route.analysis,
			GPXDataSetType.SLOPE, GPXDataSetAxisType.DISTANCE, elevationSet.entries, true, true, false)
		elevationChart.data = LineData(listOfNotNull<ILineDataSet>(elevationSet, slopeSet))
		elevationChart.invalidate()
	}

	private fun updateMapRoutes() {
		val layer = routesLayer ?: return
		val routes = calculator?.routes.orEmpty()
		layer.setRoutes(routes.filterKeys { it != selected }.values.map { it.result.immutableAllLocations },
			routes[selected]?.result?.immutableAllLocations)
		if (routes.size > fittedRoutes) {
			fittedRoutes = routes.size
			view?.post(::fitRoutes)
		}
		(activity as? MapActivity)?.mapView?.refreshMap()
	}

	private fun fitRoutes() {
		val sheet = view?.findViewById<View>(R.id.main_container) ?: return
		val mapView = (activity as? MapActivity)?.mapView ?: return
		val rects = calculator?.routes.orEmpty().values.mapNotNull { RoutingHelperUtils.getRouteRect(app, it.result) }
		if (rects.isEmpty()) {
			return
		}
		val rect = QuadRect(rects.minOf { it.left }, rects.maxOf { it.top }, rects.maxOf { it.right }, rects.minOf { it.bottom })
		val mapHeight = mapView.view?.height ?: return
		mapView.fitRectToMap(rect.left, rect.right, rect.top, rect.bottom, 0, mapHeight - sheet.height, 0)
	}

	private fun setRouteMenuVisible(visible: Boolean) {
		parentFragmentManager.findFragmentByTag(MapRouteInfoMenuFragment.TAG)?.view?.alpha = if (visible) 1f else 0f
	}

	override fun onStart() {
		super.onStart()
		val mapActivity = activity as? MapActivity
		if (mapActivity != null) {
			setRouteMenuVisible(false)
			dialog?.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
			routesLayer = PreferredTerrainLayer(mapActivity, appMode.getProfileColor(nightMode)).also {
				mapActivity.mapView.addLayer(it, ROUTES_LAYER_ORDER)
			}
			fittedRoutes = 0
			calculator = PreferredTerrainCalculator(app, appMode, terrainSettings) { if (isAdded) updateContent() }.also {
				it.preferred = selected
				it.start()
			}
		}
	}

	override fun onStop() {
		routesLayer?.let {
			setRouteMenuVisible(true)
			(activity as? MapActivity)?.mapView?.apply {
				removeLayer(it)
				refreshMap()
			}
		}
		routesLayer = null
		calculator?.stop()
		calculator = null
		super.onStop()
	}

	override fun getRightBottomButtonTextId(): Int = R.string.shared_string_apply

	override fun isRightBottomButtonEnabled(): Boolean = selected != saved

	override fun onRightBottomButtonClick() {
		terrainSettings.save(selected)
		dismiss()
	}

	companion object {
		private val TAG = PreferredTerrainRoutesBottomSheet::class.java.simpleName
		private const val ROUTES_LAYER_ORDER = 6.5f
		private const val SELECTED_KEY = "selected_terrain"

		@JvmStatic
		fun canCompareRoutes(app: OsmandApplication, appMode: ApplicationMode): Boolean {
			val routingHelper = app.routingHelper
			return routingHelper.isRouteCalculated && routingHelper.appMode == appMode
					&& routingHelper.currentGPXRoute == null && appMode.routeService == RouteService.OSMAND
		}

		@JvmStatic
		fun showInstance(manager: FragmentManager, appMode: ApplicationMode) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG, true)) {
				val fragment = PreferredTerrainRoutesBottomSheet()
				fragment.setAppMode(appMode)
				fragment.setUsedOnMap(true)
				fragment.show(manager, TAG)
			}
		}
	}
}
