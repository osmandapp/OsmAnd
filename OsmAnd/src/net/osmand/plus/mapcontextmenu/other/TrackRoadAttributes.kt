package net.osmand.plus.mapcontextmenu.other

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.utils.MPPointD
import com.github.mikephil.charting.utils.Transformer
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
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
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.widgets.chips.ChipItem
import net.osmand.plus.widgets.chips.HorizontalChipsView
import net.osmand.router.RouteImporter
import net.osmand.router.RouteStatisticsHelper
import net.osmand.router.RouteStatisticsHelper.RouteStatistics
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.GpxTrackAnalysis
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.io.KFile
import net.osmand.shared.routing.ColoringType
import net.osmand.util.Algorithms
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Colors of the "Analyze on map" graph. Chips above the chart pick what colors the area under the first line:
 * a numeric track value (slope, speed, heart rate, altitude, sensor and OBD values) split into automatic groups
 * (slope in 4% steps, the others in about 5 round ranges),
 * or a road attribute (road type, surface, smoothness, steepness) of a track attached to roads.
 * The legend under the chart is one line as on the web: what does not fit fades out, the value under the cursor
 * pops out as a bubble on the right when it is cut off, and the chevron opens the full list.
 * A value tapped in the legend stays in color and the rest turns grey. The track on the map is colored the same way
 * while the screen is open.
 */
class TrackRoadAttributes(private val app: OsmandApplication) {

	private class LegendItem(val id: String, val label: String, val color: Int, val length: String?, val share: String)

	private class Group(val id: String, val label: String, val color: Int) {
		var length = 0.0
	}

	private class Numeric(val type: GPXDataSetType, val xs: FloatArray, val entryGroup: IntArray, val groups: List<Group>,
	                      val divX: Float)

	private var statistics: List<RouteStatistics> = emptyList()
	private var lineWidth: Float? = null
	private var numericTypes: List<GPXDataSetType> = emptyList()
	private var analysis: GpxTrackAnalysis? = null
	private var axisType: GPXDataSetAxisType = GPXDataSetAxisType.DISTANCE
	private var withoutGaps = false
	private var selectedId: String? = null
	private var pinnedValue: String? = null
	private var cursorValue: String? = null
	private var numeric: Numeric? = null
	private var legendItems: List<LegendItem> = emptyList()
	private var legendExpanded = false
	private var loadedSegment: TrkSegment? = null
	private var loadingSegment: TrkSegment? = null
	private var drawInfo: TrackDrawInfo? = null
	private var drawInfoPath: String? = null

	private var chipsView: HorizontalChipsView? = null
	private var legendView: LinearLayout? = null
	private var legendScroll: HorizontalScrollView? = null
	private var legendRow: LinearLayout? = null
	private var legendFade: View? = null
	private var legendBubble: TextView? = null
	private var legendChevron: ImageView? = null
	private var legendList: LinearLayout? = null
	private var nightMode = false

	/** Called when the chip or the pinned value changes, so the chart and the map are redrawn. */
	var onChanged: (() -> Unit)? = null

	fun hasData(): Boolean = statistics.isNotEmpty() || numericTypes.isNotEmpty()

	/** True while a chip other than None colors the chart: the chart then shows only its first line. */
	fun isColoring(): Boolean = selectedNumericType() != null || selectedStatistics() != null

	/** The values the chart can be colored by; numeric chips are the Y axis values the track has. */
	fun setSource(analysis: GpxTrackAnalysis, axisType: GPXDataSetAxisType, withoutGaps: Boolean) {
		if (this.analysis !== analysis || this.axisType != axisType || this.withoutGaps != withoutGaps) {
			numeric = null
		}
		this.analysis = analysis
		this.axisType = axisType
		this.withoutGaps = withoutGaps
		val types = ChartModeBottomSheet.getAvailableDefaultYTypes(analysis) + ChartModeBottomSheet.getAvailableSensorYTypes(analysis)
		numericTypes = types.distinct().sortedBy { NUMERIC_ORDER.indexOf(it).let { i -> if (i < 0) NUMERIC_ORDER.size else i } }
		val id = selectedId
		if (id != null && id.startsWith(NUMERIC_PREFIX) && selectedNumericType() == null) {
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
			legendExpanded = false
			chips.smoothScrollTo(chip)
			onChanged?.invoke()
			true
		}

		val chartIndex = parent.indexOfChild(chart)
		parent.addView(chips, chartIndex)
		chipsView = chips
		if (isColoring()) {
			val legend = createLegend(chart)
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
		legendScroll = null
		legendRow = null
		legendFade = null
		legendBubble = null
		legendChevron = null
		legendList = null
	}

	private fun createLegend(chart: View): LinearLayout {
		val context = chart.context
		val padding = context.resources.getDimensionPixelSize(R.dimen.content_padding)
		val background = ColorUtilities.getListBgColor(context, nightMode)

		val root = LinearLayout(context)
		root.orientation = LinearLayout.VERTICAL
		root.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
		root.setPadding(padding, dp(2), padding - dp(8), dp(6))

		val line = LinearLayout(context)
		line.orientation = LinearLayout.HORIZONTAL
		line.gravity = Gravity.CENTER_VERTICAL

		val frame = FrameLayout(context)
		frame.clipChildren = false
		frame.clipToPadding = false
		val scroll = HorizontalScrollView(context)
		scroll.isHorizontalScrollBarEnabled = false
		scroll.overScrollMode = View.OVER_SCROLL_NEVER
		val row = LinearLayout(context)
		row.orientation = LinearLayout.HORIZONTAL
		row.gravity = Gravity.CENTER_VERTICAL
		scroll.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
		frame.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
			Gravity.CENTER_VERTICAL))

		val fade = View(context)
		fade.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
			intArrayOf(ColorUtils.setAlphaComponent(background, 0), background))
		frame.addView(fade, FrameLayout.LayoutParams(dp(FADE_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

		val bubble = TextView(context)
		bubble.textSize = 13f
		bubble.setPadding(dp(10), dp(3), dp(10), dp(3))
		bubble.background = GradientDrawable().apply {
			cornerRadius = dp(14).toFloat()
			setColor(background)
		}
		bubble.elevation = dp(3).toFloat()
		bubble.visibility = View.GONE
		frame.addView(bubble, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
			Gravity.END or Gravity.CENTER_VERTICAL))
		line.addView(frame, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

		val chevron = ImageView(context)
		chevron.scaleType = ImageView.ScaleType.CENTER
		chevron.contentDescription = app.getString(R.string.shared_string_more)
		chevron.setOnClickListener {
			legendExpanded = !legendExpanded
			updateLegend()
		}
		line.addView(chevron, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT))
		// a fixed height: the fade has no content of its own and would take all the height it is offered
		root.addView(line, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(LEGEND_LINE_DP)))

		val list = LinearLayout(context)
		list.orientation = LinearLayout.VERTICAL
		root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

		scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateLegendOverflow() }
		legendScroll = scroll
		legendRow = row
		legendFade = fade
		legendBubble = bubble
		legendChevron = chevron
		legendList = list
		updateLegend()
		return root
	}

	private fun updateLegend() {
		val row = legendRow ?: return
		val list = legendList ?: return
		val context = row.context
		val activeValue = pinnedValue ?: cursorValue
		val primary = ColorUtilities.getPrimaryTextColor(context, nightMode)
		val secondary = ColorUtilities.getSecondaryTextColor(context, nightMode)
		val activeBackground = ColorUtils.setAlphaComponent(ColorUtilities.getActiveColor(context, nightMode), 36)

		row.removeAllViews()
		list.removeAllViews()
		for (item in legendItems) {
			val active = item.id == activeValue
			val view = TextView(context)
			view.textSize = 13f
			view.maxLines = 1
			view.text = itemText(item, active, primary, secondary, false)
			view.setPadding(dp(6), dp(3), dp(6), dp(3))
			view.background = if (active) roundedBackground(activeBackground) else null
			view.alpha = if (activeValue != null && !active) 0.5f else 1f
			view.tag = item.id
			view.setOnClickListener { pin(item.id) }
			row.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
				.apply { marginEnd = dp(4) })

			if (legendExpanded) {
				val full = TextView(context)
				full.textSize = 14f
				full.text = itemText(item, active, primary, secondary, true)
				full.setPadding(dp(6), dp(6), dp(6), dp(6))
				full.background = if (active) roundedBackground(activeBackground) else null
				full.setOnClickListener { pin(item.id) }
				list.addView(full)
			}
		}
		list.visibility = if (legendExpanded) View.VISIBLE else View.GONE
		legendChevron?.setImageDrawable(app.uiUtilities.getIcon(
			if (legendExpanded) R.drawable.ic_action_arrow_up else R.drawable.ic_action_arrow_down,
			ColorUtilities.getDefaultIconColorId(nightMode)))
		val bubble = legendBubble
		val activeItem = legendItems.firstOrNull { it.id == activeValue }
		if (bubble != null && activeItem != null) {
			bubble.text = itemText(activeItem, true, primary, secondary, false)
		}
		row.post { updateLegendOverflow() }
	}

	/** The fade at the end of a cut line, and the bubble when the value under the cursor is out of sight. */
	private fun updateLegendOverflow() {
		val scroll = legendScroll ?: return
		val row = legendRow ?: return
		val width = scroll.width
		if (width == 0) {
			return
		}
		val cut = row.width - scroll.scrollX > width + 1
		legendFade?.visibility = if (cut) View.VISIBLE else View.GONE
		val activeValue = pinnedValue ?: cursorValue
		var hidden = false
		if (activeValue != null && !legendExpanded) {
			for (i in 0 until row.childCount) {
				val child = row.getChildAt(i)
				if (child.tag == activeValue) {
					val left = child.left - scroll.scrollX
					val right = child.right - scroll.scrollX
					hidden = left < 0 || right > width - (if (cut) dp(FADE_DP) else 0)
				}
			}
		}
		legendBubble?.visibility = if (hidden) View.VISIBLE else View.GONE
	}

	private fun pin(id: String) {
		pinnedValue = if (pinnedValue == id) null else id
		onChanged?.invoke()
	}

	private fun itemText(item: LegendItem, active: Boolean, primary: Int, secondary: Int, full: Boolean): CharSequence {
		val text = SpannableStringBuilder()
		text.append("■ ")
		text.setSpan(ForegroundColorSpan(opaque(item.color)), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		val titleStart = text.length
		text.append(item.label)
		text.setSpan(ForegroundColorSpan(primary), titleStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		val details = if (full && item.length != null) "  " + item.length + " · " + item.share else " " + item.share
		val detailsStart = text.length
		text.append(details)
		text.setSpan(ForegroundColorSpan(secondary), detailsStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		if (active) {
			text.setSpan(StyleSpan(Typeface.BOLD), 0, detailsStart, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		}
		return text
	}

	private fun roundedBackground(color: Int): Drawable = GradientDrawable().apply {
		cornerRadius = dp(8).toFloat()
		setColor(color)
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
		val stat = selectedStatistics()
		val result = if (numericType != null) calculateNumeric(chart, numericType) else null
		val runs = if (numericType == null && stat != null) attributeRuns(dataSet, stat) else null
		if (numericType != null) {
			numeric = result
			legendItems = if (result != null) numericLegend(result) else emptyList()
		}
		if (dataSet.fillDrawable is AttributeFill && (runs == null || dataSet.xMax <= dataSet.xMin)) {
			dataSet.fillDrawable = null
		}
		colorLine(chart, dataSet, result)
		if (runs != null && dataSet.xMax > dataSet.xMin) {
			dataSet.setDrawFilled(true)
			dataSet.fillDrawable = AttributeFill(chart, dataSet.axisDependency, runs)
		}
		if (result != null || runs != null) {
			updateLegend()
		}
	}

	/** Colors the line by the groups of [result]; restores the line of the chart without it. */
	private fun colorLine(chart: LineChart, dataSet: LineDataSet, result: Numeric?) {
		if (result == null) {
			if (dataSet.fillDrawable is LineColors) {
				dataSet.fillDrawable = null
				dataSet.lineWidth = lineWidth ?: dataSet.lineWidth
			}
			chart.renderer?.paintRender?.shader = null
			return
		}
		if (dataSet.fillDrawable !is LineColors) {
			lineWidth = dataSet.lineWidth
		}
		val runs = mutableListOf<AttributeFill.Run>()
		var start = 0
		for (i in 1 until result.xs.size) {
			if (i == result.xs.size - 1 || result.entryGroup[i] != result.entryGroup[start]) {
				val group = result.groups[result.entryGroup[start]]
				val color = if (pinnedValue != null && group.id != pinnedValue) DIMMED_COLOR else group.color
				runs.add(AttributeFill.Run(result.xs[start], result.xs[i], color))
				start = i
			}
		}
		dataSet.lineWidth = COLORED_LINE_WIDTH
		dataSet.setDrawFilled(true)
		dataSet.fillDrawable = LineColors(chart, dataSet.axisDependency, runs, ColorUtils.setAlphaComponent(dataSet.fillColor, dataSet.fillAlpha))
	}

	private fun numericLegend(result: Numeric): List<LegendItem> {
		val total = result.groups.sumOf { it.length }
		return result.groups.filter { it.length > 0 }.map { g ->
			val length = if (axisType == GPXDataSetAxisType.DISTANCE) OsmAndFormatter.getFormattedDistance((g.length * result.divX).toFloat(), app) else null
			LegendItem(g.id, g.label, g.color, length, percent(g.length / total))
		}
	}

	private fun attributeRuns(dataSet: LineDataSet, stat: RouteStatistics): List<AttributeFill.Run>? {
		numeric = null
		val total = stat.elements.sumOf { it.distance.toDouble() }
		if (axisType != GPXDataSetAxisType.DISTANCE || total <= 0) {
			legendItems = emptyList()
			return null
		}
		legendItems = stat.partition.values.sortedByDescending { it.distance }.map { item ->
			val name = item.propertyName ?: ""
			LegendItem(name, legendTitle(item.userPropertyName ?: name), item.color,
				OsmAndFormatter.getFormattedDistance(item.distance, app), percent(item.distance / total))
		}
		val scale = (dataSet.xMax - dataSet.xMin) / total
		var position = dataSet.xMin.toDouble()
		return stat.elements.map { element ->
			val end = position + element.distance * scale
			AttributeFill.Run(position.toFloat(), end.toFloat(), fillColor(element.propertyName, element.color)).also { position = end }
		}
	}

	/** Splits the values of [type] into automatic groups: slope in 4% steps, the others in about 5 round ranges. */
	private fun calculateNumeric(chart: LineChart, type: GPXDataSetType): Numeric? {
		val analysis = analysis ?: return null
		val numeric = numeric
		if (numeric != null && numeric.type == type) {
			return numeric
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
		var ys = DoubleArray(n) { dataSet.getEntryForIndex(it).y.toDouble() }
		val divX = dataSet.divX
		if (axisType == GPXDataSetAxisType.DISTANCE && divX > 0) {
			// recorded values are noisy: without this, groups break into hundreds of thin stripes
			ys = smooth(xs, ys, SMOOTH_WINDOW_METERS / divX)
		}
		val unit = dataSet.units ?: ""
		val edges: List<Double>
		val labels: List<String>
		val colors: List<Int>
		when (type) {
			GPXDataSetType.SLOPE -> {
				edges = (-5..5).map { it * 4.0 }
				labels = listOf("< −20%") + (0 until 10).map { "${fmt(edges[it])}…${fmt(edges[it + 1])}%" } + listOf("≥ 20%")
				colors = labels.indices.map { paletteColor(SLOPE_PALETTE, it / (labels.size - 1.0)) }
			}
			else -> {
				val minY = ys.minOrNull() ?: return null
				val maxY = ys.maxOrNull() ?: return null
				if (maxY - minY < 1e-6) {
					return null
				}
				val step = niceStep((maxY - minY) / GROUPS)
				val first = floor(minY / step) * step
				val count = max(1, ceil((maxY - first) / step - 1e-9).toInt())
				edges = (1 until count).map { first + it * step }
				labels = (0 until count).map { "${fmt(first + it * step)}–${fmt(first + (it + 1) * step)} $unit" }
				// heart rate zones need the person's max heart rate (#26659); until there is such a setting it is split like the others
								colors = labels.indices.map { paletteColor(GROUP_PALETTE, if (labels.size == 1) 0.0 else it / (labels.size - 1.0)) }
			}
		}
		val groups = labels.indices.map { Group(it.toString(), labels[it], colors[it]) }
		val entryGroup = IntArray(n) { i -> edges.count { ys[i] >= it } }
		mergeShortRuns(xs, entryGroup, abs(xs[n - 1] - xs[0]) * MIN_RUN_SHARE)
		for (i in 0 until n - 1) {
			groups[entryGroup[i]].length += abs(xs[i + 1] - xs[i]).toDouble()
		}
		return Numeric(type, xs, entryGroup, groups, divX)
	}

	/** A value that wavers around a group edge gives thin stripes: a run shorter than [minLength] joins the run before it. */
	private fun mergeShortRuns(xs: FloatArray, entryGroup: IntArray, minLength: Float) {
		var start = 0
		while (start < entryGroup.size - 1) {
			var end = start + 1
			while (end < entryGroup.size - 1 && entryGroup[end] == entryGroup[start]) {
				end++
			}
			val neighbour = when {
				start > 0 -> entryGroup[start - 1]
				end < entryGroup.size - 1 -> entryGroup[end]
				else -> entryGroup[start]
			}
			if (abs(xs[end] - xs[start]) < minLength && neighbour != entryGroup[start]) {
				for (i in start until end) {
					entryGroup[i] = neighbour
				}
				// the joined run may now be followed by a run of its own group: look again from the start of it
				while (start > 0 && entryGroup[start - 1] == entryGroup[start]) {
					start--
				}
				continue
			}
			start = end
		}
	}

	private fun smooth(xs: FloatArray, ys: DoubleArray, window: Float): DoubleArray {
		val out = DoubleArray(ys.size)
		var from = 0
		var to = 0
		var sum = 0.0
		for (i in ys.indices) {
			while (to < ys.size && xs[to] <= xs[i] + window / 2) {
				sum += ys[to]
				to++
			}
			while (xs[from] < xs[i] - window / 2) {
				sum -= ys[from]
				from++
			}
			out[i] = sum / (to - from)
		}
		return out
	}

	private fun fillColor(id: String?, color: Int): Int =
		if (pinnedValue != null && id != pinnedValue) DIMMED_COLOR else ColorUtils.setAlphaComponent(color, FILL_ALPHA)

	/** Makes the value under the chart cursor bold in the legend. */
	fun onChartHighlight(chart: LineChart, x: Float?) {
		val value = if (x != null) valueAt(chart, x) else null
		if (value != cursorValue) {
			cursorValue = value
			if (pinnedValue == null) {
				updateLegend()
			}
		}
	}

	private fun valueAt(chart: LineChart, x: Float): String? {
		val numeric = numeric
		if (numeric != null && selectedNumericType() != null) {
			var index = numeric.xs.indexOfFirst { it >= x }
			if (index < 0) index = numeric.xs.size - 1
			return numeric.groups[numeric.entryGroup[index]].id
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
		val coloringType = when (selectedNumericType()) {
			GPXDataSetType.SLOPE -> ColoringType.SLOPE
			GPXDataSetType.SPEED -> ColoringType.SPEED
			GPXDataSetType.ALTITUDE -> ColoringType.ALTITUDE
			else -> if (stat != null) ColoringType.ATTRIBUTE else null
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
		if (stat != null) {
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

	private fun opaque(color: Int): Int = ColorUtils.setAlphaComponent(color, 255)

	private fun percent(share: Double): String = "${(share * 100).roundToInt()}%"

	private fun fmt(value: Double): String =
		if (abs(value - value.roundToInt()) < 1e-6) value.roundToInt().toString().replace('-', '−') else String.format("%.1f", value)

	private fun niceStep(raw: Double): Double {
		val p = 10.0.pow(floor(log10(raw)))
		return listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * p }.first { it >= raw }
	}

	private fun paletteColor(palette: IntArray, t: Double): Int {
		val f = min(1.0, max(0.0, t)) * (palette.size - 1)
		val i = min(palette.size - 2, floor(f).toInt())
		return ColorUtils.blendARGB(palette[i], palette[i + 1], (f - i).toFloat())
	}

	/**
	 * Draws the usual fill and gives the line of the same data set the colors of the runs.
	 * The chart library skips the segments of a line of several colors on a distance axis (it checks the bounds
	 * with values instead of pixels), so the colors go to the paint of the line as a gradient with hard stops;
	 * the fill is drawn just before the line.
	 */
	private class LineColors(
		private val chart: LineChart,
		private val axis: YAxis.AxisDependency,
		private val runs: List<AttributeFill.Run>,
		fillColor: Int
	) : Drawable() {

		private val fillPaint = Paint().apply {
			style = Paint.Style.FILL
			color = fillColor
		}

		override fun draw(canvas: Canvas) {
			canvas.drawRect(bounds, fillPaint)
			if (runs.isEmpty()) {
				return
			}
			val transformer = chart.getTransformer(axis)
			val left = pixelX(transformer, runs.first().start)
			val right = max(pixelX(transformer, runs.last().end), left + 1f)
			val width = right - left
			val colors = IntArray(runs.size * 2)
			val positions = FloatArray(runs.size * 2)
			for ((i, run) in runs.withIndex()) {
				colors[i * 2] = run.color
				colors[i * 2 + 1] = run.color
				positions[i * 2] = ((pixelX(transformer, run.start) - left) / width).coerceIn(0f, 1f)
				positions[i * 2 + 1] = ((pixelX(transformer, run.end) - left) / width).coerceIn(0f, 1f)
			}
			chart.renderer?.paintRender?.shader = LinearGradient(left, 0f, right, 0f, colors, positions, Shader.TileMode.CLAMP)
		}

		private fun pixelX(transformer: Transformer, x: Float): Float {
			val point = transformer.getPixelForValues(x, 0f)
			val result = point.x.toFloat()
			MPPointD.recycleInstance(point)
			return result
		}

		override fun setAlpha(alpha: Int) {
			fillPaint.alpha = alpha
		}

		override fun setColorFilter(colorFilter: ColorFilter?) {
			fillPaint.colorFilter = colorFilter
		}

		@Deprecated("Deprecated in Java")
		override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
	}

	/** Paints vertical bands of the value colors; the chart clips it to the area under the line. */
	private class AttributeFill(
		private val chart: LineChart,
		private val axis: YAxis.AxisDependency,
		private val runs: List<Run>
	) : Drawable() {

		data class Run(val start: Float, val end: Float, val color: Int)

		private val paint = Paint().apply { style = Paint.Style.FILL }

		override fun draw(canvas: Canvas) {
			val transformer = chart.getTransformer(axis)
			val area = bounds
			for (run in runs) {
				val startPoint = transformer.getPixelForValues(run.start, 0f)
				val endPoint = transformer.getPixelForValues(run.end, 0f)
				val left = max(startPoint.x.toFloat(), area.left.toFloat())
				val right = min(endPoint.x.toFloat(), area.right.toFloat())
				MPPointD.recycleInstance(startPoint)
				MPPointD.recycleInstance(endPoint)
				if (right <= left) {
					continue
				}
				paint.color = run.color
				canvas.drawRect(left, area.top.toFloat(), right, area.bottom.toFloat(), paint)
			}
		}

		override fun setAlpha(alpha: Int) {
		}

		override fun setColorFilter(colorFilter: ColorFilter?) {
		}

		@Deprecated("Deprecated in Java")
		override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TrackRoadAttributes::class.java)
		private const val NONE_ID = "none"
		private const val NUMERIC_PREFIX = "y_"
		private const val FILL_ALPHA = 191
		private const val FADE_DP = 24
		private const val LEGEND_LINE_DP = 36
		private const val MIN_RUN_SHARE = 0.01f
		private const val COLORED_LINE_WIDTH = 2.5f
		private const val GROUPS = 5
		// values are averaged over 150 m, as slope for the track colored on the map; 20 m is too noisy for groups
		private const val SMOOTH_WINDOW_METERS = 150f
		private val DIMMED_COLOR = Color.argb(110, 160, 160, 168)
		private val NUMERIC_ORDER = listOf(GPXDataSetType.SLOPE, GPXDataSetType.SPEED, GPXDataSetType.SENSOR_HEART_RATE, GPXDataSetType.ALTITUDE)
		private val SLOPE_PALETTE = intArrayOf(0xFF1864AB.toInt(), 0xFF74C0FC.toInt(), 0xFF8CE99A.toInt(), 0xFFFFD43B.toInt(), 0xFFFF922B.toInt(), 0xFFC92A2A.toInt())
		private val GROUP_PALETTE = intArrayOf(0xFF4DABF7.toInt(), 0xFF38D9A9.toInt(), 0xFFFFD43B.toInt(), 0xFFFF922B.toInt(), 0xFFE03131.toInt())
	}
}
