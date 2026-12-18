package net.osmand.plus.mapcontextmenu.other

import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.core.graphics.ColorUtils
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.data.LineDataSet
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.charts.ChartColorRun
import net.osmand.plus.charts.ChartFillColors
import net.osmand.plus.charts.ChartLineColors
import net.osmand.plus.charts.ChartModeBottomSheet
import net.osmand.plus.charts.ChartUtils
import net.osmand.plus.charts.GPXDataSetAxisType
import net.osmand.plus.charts.GPXDataSetType
import net.osmand.plus.charts.OrderedLineDataSet
import net.osmand.plus.inapp.InAppPurchaseUtils
import net.osmand.plus.routepreparationmenu.RouteDetailsFragment
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.track.TrackDrawInfo
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.widgets.OneLineLegendView
import net.osmand.plus.widgets.chips.ChipItem
import net.osmand.plus.widgets.chips.HorizontalChipsView
import net.osmand.router.RouteImporter
import net.osmand.router.RouteStatisticsHelper
import net.osmand.router.RouteStatisticsHelper.RouteStatistics
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.GpxTrackAnalysis
import net.osmand.shared.gpx.TrackValueGroups
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.io.KFile
import net.osmand.shared.routing.ColoringType
import net.osmand.util.Algorithms
import kotlin.math.roundToInt

/**
 * Colors of the "Analyze on map" graph. Chips above the chart pick what colors the first line:
 * a numeric track value (slope, speed, heart rate, altitude, sensor and OBD values) colors the line itself by
 * [TrackValueGroups], a road attribute (road type, surface, smoothness, steepness) of a track attached to roads
 * colors the area under it. The legend under the chart is a [OneLineLegendView]. A value tapped in the legend stays
 * in color and the rest turns grey. The track on the map is colored the same way while the screen is open.
 */
class TrackRoadAttributes(private val app: OsmandApplication) {

	/** [key]: the chip of a chart type or of a value found in the file. */
	private class Numeric(val key: String, val groups: TrackValueGroups, val divX: Float)

	private var statistics: List<RouteStatistics> = emptyList()
	private var lineWidth: Float? = null
	private var numericTypes: List<GPXDataSetType> = emptyList()
	/** Values found in the file that have no chart type: they color the chart and the track only. */
	private var pointValueTags: List<String> = emptyList()
	private var analysis: GpxTrackAnalysis? = null
	private var axisType: GPXDataSetAxisType = GPXDataSetAxisType.DISTANCE
	private var withoutGaps = false
	private var selectedId: String? = null
	private var pinnedValue: String? = null
	private var cursorValue: String? = null
	private var numeric: Numeric? = null
	private var numericCache: Numeric? = null
	private var legendItems: List<OneLineLegendView.Item> = emptyList()
	private var loadedSegment: TrkSegment? = null
	private var loadingSegment: TrkSegment? = null
	private var drawInfo: TrackDrawInfo? = null
	private var drawInfoPath: String? = null

	private var chipsView: HorizontalChipsView? = null
	private var legendView: OneLineLegendView? = null
	private var nightMode = false

	/** Called when the chip or the pinned value changes, so the chart and the map are redrawn. */
	var onChanged: (() -> Unit)? = null

	fun hasData(): Boolean = statistics.isNotEmpty() || numericTypes.isNotEmpty() || pointValueTags.isNotEmpty()

	/** True while a chip other than None colors the chart: the chart then shows only its first line. */
	fun isColoring(): Boolean = selectedNumericType() != null || selectedPointValueTag() != null || selectedStatistics() != null

	/** The values the chart can be colored by; numeric chips are the Y axis values the track has. */
	fun setSource(analysis: GpxTrackAnalysis, axisType: GPXDataSetAxisType, withoutGaps: Boolean) {
		if (this.analysis !== analysis || this.axisType != axisType || this.withoutGaps != withoutGaps) {
			numericCache = null
		}
		this.analysis = analysis
		this.axisType = axisType
		this.withoutGaps = withoutGaps
		val types = ChartModeBottomSheet.getAvailableDefaultYTypes(analysis) + ChartModeBottomSheet.getAvailableSensorYTypes(analysis)
		numericTypes = types.distinct().sortedBy { NUMERIC_ORDER.indexOf(it).let { i -> if (i < 0) NUMERIC_ORDER.size else i } }
		pointValueTags = GPXDataSetType.getPointValueTags(analysis).filter { GPXDataSetType.getByPointTag(it) == null }
		val id = selectedId
		if (id != null && (id.startsWith(NUMERIC_PREFIX) && selectedNumericType() == null
					|| id.startsWith(VALUE_PREFIX) && selectedPointValueTag() == null)) {
			selectedId = null
		}
	}

	fun load(segment: TrkSegment?, nightMode: Boolean) {
		if (segment == null || !segment.hasRoute() || segment === loadedSegment || segment === loadingSegment) {
			return
		}
		loadingSegment = segment
		Thread({
			val result = try {
				val route = RouteImporter(SharedUtil.jTrkSegment(segment), emptyList()).importRoute()
				if (Algorithms.isEmpty(route)) emptyList()
				else RouteDetailsFragment.calculateRouteStatistics(app, route, nightMode)
					.filter { it.elements.isNotEmpty() }
			} catch (e: Exception) {
				LOG.error("Road attributes of the track are not calculated", e)
				emptyList()
			}
			app.runInUIThread {
				if (loadingSegment !== segment) {
					return@runInUIThread
				}
				loadingSegment = null
				loadedSegment = segment
				statistics = result
				onChanged?.invoke()
			}
		}, "TrackRoadAttributes").start()
	}

	private fun selectedStatistics(): RouteStatistics? = statistics.firstOrNull { it.name == selectedId }

	private fun selectedNumericType(): GPXDataSetType? =
		numericTypes.firstOrNull { NUMERIC_PREFIX + it.name == selectedId }

	private fun selectedPointValueTag(): String? =
		pointValueTags.firstOrNull { VALUE_PREFIX + it == selectedId }

	/** Puts the chips above the chart and the legend under it. */
	fun bindViews(chart: View, nightMode: Boolean) {
		this.nightMode = nightMode
		val parent = chart.parent as? ViewGroup ?: return
		removeViews()
		if (!hasData()) {
			return
		}
		val context = chart.context

		val chips = HorizontalChipsView(context)
		chips.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
		val sidePadding = context.resources.getDimensionPixelSize(R.dimen.content_padding)
		chips.setPadding(sidePadding, 0, sidePadding, dp(4))
		chips.clipToPadding = false
		val items = mutableListOf(ChipItem(NONE_ID).apply {
			title = app.getString(R.string.shared_string_none)
			contentDescription = title
		})
		numericTypes.mapTo(items) { type ->
			ChipItem(NUMERIC_PREFIX + type.name).apply {
				title = type.getName(app)
				contentDescription = title
			}
		}
		pointValueTags.mapTo(items) { tag ->
			ChipItem(VALUE_PREFIX + tag).apply {
				title = GPXDataSetType.getPointValueName(app, tag)
				contentDescription = title
			}
		}
		// Coloring the track on the map by road attributes is a Pro feature; the chart works for everyone.
		val proIcon = if (isMapColoringAvailable()) null else app.uiUtilities.getIcon(R.drawable.ic_action_osmand_pro_logo_colored)
		statistics.mapTo(items) { s ->
			ChipItem(s.name).apply {
				title = AndroidUtils.getStringRouteInfoPropertyValue(app, s.name)
				contentDescription = title
				if (proIcon != null) {
					icon = proIcon
					iconColor = Color.TRANSPARENT
					iconSelectedColor = Color.TRANSPARENT
				}
			}
		}
		chips.setItems(items)
		chips.setSelected(items.firstOrNull { it.id == (if (isColoring()) selectedId else NONE_ID) })
		chips.setOnSelectChipListener { chip ->
			selectedId = if (chip.id == NONE_ID) null else chip.id
			pinnedValue = null
			cursorValue = null
			legendView?.collapse()
			chips.smoothScrollTo(chip)
			onChanged?.invoke()
			true
		}

		val chartIndex = parent.indexOfChild(chart)
		parent.addView(chips, chartIndex)
		chipsView = chips
		if (isColoring()) {
			val legend = OneLineLegendView(context, nightMode)
			legend.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
			legend.onItemClick = { pin(it) }
			legend.setItems(legendItems)
			legend.setActive(pinnedValue ?: cursorValue)
			parent.addView(legend, chartIndex + 2)
			legendView = legend
		}
		val params = chart.layoutParams
		if (params is LinearLayout.LayoutParams && params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
			// landscape: the chart takes what is left after the chips and the legend
			params.height = 0
			params.weight = 1f
			chart.layoutParams = params
		}
	}

	fun removeViews() {
		chipsView?.let { (it.parent as? ViewGroup)?.removeView(it) }
		legendView?.let { (it.parent as? ViewGroup)?.removeView(it) }
		chipsView = null
		legendView = null
	}

	private fun updateLegend() {
		legendView?.setItems(legendItems)
		legendView?.setActive(pinnedValue ?: cursorValue)
	}

	private fun pin(id: String) {
		pinnedValue = if (pinnedValue == id) null else id
		onChanged?.invoke()
	}

	private fun legendTitle(propertyName: String): String {
		val name = AndroidUtils.getRenderingStringPropertyName(app, propertyName, propertyName.replace("_", " "))
		return Algorithms.capitalizeFirstLetter(name)
	}

	/**
	 * Colors the first line of the chart by the selected chip: a numeric value colors the line itself,
	 * a road attribute colors the fill under it.
	 */
	fun applyFill(chart: LineChart) {
		val dataSet = chart.lineData?.dataSets?.firstOrNull { (it as? OrderedLineDataSet)?.isLeftAxis != false } as? LineDataSet
			?: return
		val numericType = selectedNumericType()
		val valueTag = selectedPointValueTag()
		val stat = selectedStatistics()
		numeric = when {
			numericType != null -> calculateNumeric(chart, numericType)
			valueTag != null -> calculatePointValue(chart, valueTag)
			else -> null
		}
		val result = numeric
		val runs = if (numericType == null && valueTag == null && stat != null) attributeRuns(dataSet, stat) else null
		if (numericType != null || valueTag != null) {
			legendItems = if (result != null) numericLegend(result) else emptyList()
		}
		if (dataSet.fillDrawable is ChartFillColors && (runs == null || dataSet.xMax <= dataSet.xMin)) {
			dataSet.fillDrawable = null
		}
		if (result != null) {
			if (dataSet.fillDrawable !is ChartLineColors) {
				lineWidth = dataSet.lineWidth
			}
			ChartLineColors.apply(chart, dataSet, result.groups.runs().map { run ->
				ChartColorRun(run.start, run.end, if (isDimmed(run.group.index.toString())) DIMMED_COLOR else run.group.color)
			})
		} else {
			ChartLineColors.clear(chart, dataSet, lineWidth ?: dataSet.lineWidth)
		}
		if (runs != null && dataSet.xMax > dataSet.xMin) {
			dataSet.setDrawFilled(true)
			dataSet.fillDrawable = ChartFillColors(chart, dataSet.axisDependency, runs)
		}
		if (result != null || runs != null) {
			updateLegend()
		}
	}

	private fun isDimmed(id: String?): Boolean = pinnedValue != null && id != pinnedValue

	private fun numericLegend(result: Numeric): List<OneLineLegendView.Item> {
		val groups = result.groups.groups
		val total = groups.sumOf { it.length }
		return groups.filter { it.length > 0 }.map { g ->
			val share = percent(g.length / total)
			val full = if (axisType == GPXDataSetAxisType.DISTANCE) {
				OsmAndFormatter.getFormattedDistance((g.length * result.divX).toFloat(), app) + " · " + share
			} else share
			OneLineLegendView.Item(g.index.toString(), g.label, g.color, share, full)
		}
	}

	private fun attributeRuns(dataSet: LineDataSet, stat: RouteStatistics): List<ChartColorRun>? {
		val total = stat.elements.sumOf { it.distance.toDouble() }
		if (axisType != GPXDataSetAxisType.DISTANCE || total <= 0) {
			legendItems = emptyList()
			return null
		}
		legendItems = stat.partition.values.sortedByDescending { it.distance }.map { item ->
			val name = item.propertyName ?: ""
			val share = percent(item.distance / total)
			OneLineLegendView.Item(name, legendTitle(item.userPropertyName ?: name), item.color, share,
				OsmAndFormatter.getFormattedDistance(item.distance, app) + " · " + share)
		}
		val scale = (dataSet.xMax - dataSet.xMin) / total
		var position = dataSet.xMin.toDouble()
		return stat.elements.map { element ->
			val end = position + element.distance * scale
			val color = if (isDimmed(element.propertyName)) DIMMED_COLOR else ColorUtils.setAlphaComponent(element.color, FILL_ALPHA)
			ChartColorRun(position.toFloat(), end.toFloat(), color).also { position = end }
		}
	}

	/** The values of [type] as the chart shows them, split into [TrackValueGroups]. */
	private fun calculateNumeric(chart: LineChart, type: GPXDataSetType): Numeric? {
		val analysis = analysis ?: return null
		val key = NUMERIC_PREFIX + type.name
		val cached = numericCache
		if (cached != null && cached.key == key) {
			return cached
		}
		// a separate chart, so the axes of the visible chart are not touched
		val dataSet = try {
			ChartUtils.getDataSet(app, LineChart(chart.context), analysis, type, null, axisType, withoutGaps, false)
		} catch (e: Exception) {
			LOG.error("Values of $type are not calculated", e)
			null
		} ?: return null
		val n = dataSet.entryCount
		if (n < 2) {
			return null
		}
		val xs = FloatArray(n) { dataSet.getEntryForIndex(it).x }
		val ys = DoubleArray(n) { dataSet.getEntryForIndex(it).y.toDouble() }
		val divX = dataSet.divX
		// recorded values are noisy: without averaging, groups break into hundreds of thin stripes
		val window = if (axisType == GPXDataSetAxisType.DISTANCE && divX > 0) TrackValueGroups.SMOOTH_WINDOW_METERS / divX else 0f
		val groups = if (type == GPXDataSetType.SLOPE) {
			TrackValueGroups.slope(xs, ys, window)
		} else {
			TrackValueGroups.ranges(xs, ys, dataSet.units ?: "", window)
		} ?: return null
		return Numeric(key, groups, divX).also { numericCache = it }
	}

	/** Groups of a value found in the file, read from the points the way the charts read theirs. */
	private fun calculatePointValue(chart: LineChart, tag: String): Numeric? {
		val analysis = analysis ?: return null
		val key = VALUE_PREFIX + tag
		val cached = numericCache
		if (cached != null && cached.key == key) {
			return cached
		}
		val divX = ChartUtils.getDivX(app, LineChart(chart.context), analysis, axisType, withoutGaps)
		val time = axisType == GPXDataSetAxisType.TIME || axisType == GPXDataSetAxisType.TIME_OF_DAY
		val xs = ArrayList<Float>()
		val ys = ArrayList<Double>()
		var x = 0f
		analysis.pointAttributes.forEachIndexed { i, point ->
			val step = if (time) point.timeDiff else point.distance
			if (i == 0 || step > 0) {
				if (!(withoutGaps && point.firstPoint)) {
					x += step / divX
				}
				if (point.hasValidValue(tag)) {
					xs.add(x)
					ys.add(point.getAttributeValue(tag).toDouble())
				}
			}
		}
		if (xs.size < 2) {
			return null
		}
		val window = if (axisType == GPXDataSetAxisType.DISTANCE && divX > 0) TrackValueGroups.SMOOTH_WINDOW_METERS / divX else 0f
		val groups = TrackValueGroups.ranges(xs.toFloatArray(), ys.toDoubleArray(), "", window) ?: return null
		return Numeric(key, groups, divX).also { numericCache = it }
	}

	/** Makes the value under the chart cursor bold in the legend. */
	fun onChartHighlight(chart: LineChart, x: Float?) {
		val value = if (x != null) valueAt(chart, x) else null
		if (value != cursorValue) {
			cursorValue = value
			legendView?.setActive(pinnedValue ?: cursorValue)
		}
	}

	private fun valueAt(chart: LineChart, x: Float): String? {
		val numeric = numeric
		if (numeric != null && (selectedNumericType() != null || selectedPointValueTag() != null)) {
			return numeric.groups.groupAt(x).index.toString()
		}
		val dataSet = chart.lineData?.dataSets?.firstOrNull() ?: return null
		val stat = selectedStatistics() ?: return null
		val total = stat.elements.sumOf { it.distance.toDouble() }
		if (total <= 0 || dataSet.xMax <= dataSet.xMin) {
			return null
		}
		val distance = (x - dataSet.xMin) / (dataSet.xMax - dataSet.xMin) * total
		var position = 0.0
		for (element in stat.elements) {
			position += element.distance
			if (distance <= position) {
				return element.propertyName
			}
		}
		return stat.elements.lastOrNull()?.propertyName
	}

	/** Colors the track on the map by the selected chip until [restoreMapColoring]. */
	fun applyMapColoring(gpxFile: GpxFile?) {
		val stat = selectedStatistics()
		val numericType = selectedNumericType()
		val valueTag = selectedPointValueTag() ?: numericType?.takeIf { it.isPointValue }?.dataKey
		val coloringType = when {
			numericType == GPXDataSetType.SLOPE -> ColoringType.SLOPE
			numericType == GPXDataSetType.SPEED -> ColoringType.SPEED
			numericType == GPXDataSetType.ALTITUDE -> ColoringType.ALTITUDE
			valueTag != null -> ColoringType.POINT_VALUE
			stat != null -> ColoringType.ATTRIBUTE
			else -> null
		}
		val path = gpxFile?.path
		if (coloringType == null || !isMapColoringAvailable()) {
			restoreMapColoring()
			return
		}
		if (gpxFile == null || path.isNullOrEmpty()) {
			return
		}
		var info = drawInfo
		if (info == null || drawInfoPath != path) {
			info = TrackDrawInfo(app, gpxFile, app.gpxDbHelper.getItem(KFile(path), null))
			drawInfo = info
			drawInfoPath = path
		}
		info.setColoringType(coloringType)
		if (valueTag != null) {
			info.setRouteInfoAttribute(ColoringType.getPointValueName(valueTag))
			info.highlightedRouteInfoValue = null
		} else if (stat != null) {
			info.setRouteInfoAttribute(RouteStatisticsHelper.ROUTE_INFO_PREFIX + stat.name)
			info.highlightedRouteInfoValue = pinnedValue
		} else {
			info.highlightedRouteInfoValue = null
		}
		app.osmandMap.mapLayers.gpxLayer.setTrackDrawInfo(info)
		app.osmandMap.refreshMap()
	}

	private fun isMapColoringAvailable(): Boolean = InAppPurchaseUtils.isColoringTypeAvailable(app)

	fun restoreMapColoring() {
		if (drawInfo != null) {
			app.osmandMap.mapLayers.gpxLayer.setTrackDrawInfo(null)
			drawInfo = null
			drawInfoPath = null
			app.osmandMap.refreshMap()
		}
	}

	private fun dp(value: Int): Int = AndroidUtils.dpToPx(app, value.toFloat())

	private fun percent(share: Double): String = "${(share * 100).roundToInt()}%"

	companion object {
		private val LOG = PlatformUtil.getLog(TrackRoadAttributes::class.java)
		private const val NONE_ID = "none"
		private const val NUMERIC_PREFIX = "y_"
		private const val VALUE_PREFIX = "v_"
		private const val FILL_ALPHA = 191
		private val DIMMED_COLOR = Color.argb(110, 160, 160, 168)
		private val NUMERIC_ORDER = listOf(GPXDataSetType.SLOPE, GPXDataSetType.SPEED, GPXDataSetType.SENSOR_HEART_RATE, GPXDataSetType.ALTITUDE)
	}
}
