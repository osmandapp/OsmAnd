package net.osmand.plus.mapcontextmenu.other

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.graphics.RectF
import android.text.style.LineBackgroundSpan
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.components.YAxis
import com.github.mikephil.charting.data.LineDataSet
import com.github.mikephil.charting.utils.MPPointD
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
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
import net.osmand.router.RouteStatisticsHelper.RouteSegmentAttribute
import net.osmand.router.RouteStatisticsHelper.RouteStatistics
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.io.KFile
import net.osmand.shared.routing.ColoringType
import net.osmand.util.Algorithms
import kotlin.math.max
import kotlin.math.min

/**
 * Road attributes (road type, surface, smoothness, steepness) of a track that was attached to roads,
 * shown in the "Analyze on map" screen: chips to pick an attribute, the profile under the altitude line
 * colored by its values, a legend, and the track on the map colored the same way while the screen is open.
 * A value tapped in the legend stays in color and the rest turns grey; the value under the chart cursor is bold.
 */
class TrackRoadAttributes(private val app: OsmandApplication) {

	private var statistics: List<RouteStatistics> = emptyList()
	private var selectedName: String? = null
	private var pinnedValue: String? = null
	private var cursorValue: String? = null
	private var loadedSegment: TrkSegment? = null
	private var loadingSegment: TrkSegment? = null
	private var drawInfo: TrackDrawInfo? = null
	private var drawInfoPath: String? = null

	private var chipsView: HorizontalChipsView? = null
	private var legendView: TextView? = null
	private var nightMode = false

	/** Called when the attribute or the pinned value changes, so the chart and the map are redrawn. */
	var onChanged: (() -> Unit)? = null

	fun hasData(): Boolean = statistics.isNotEmpty()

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
				if (statistics.none { it.name == selectedName }) {
					selectedName = null
					pinnedValue = null
				}
				onChanged?.invoke()
			}
		}, "TrackRoadAttributes").start()
	}

	// null while "None" is selected: the chart and the track look as usual
	private fun selectedStatistics(): RouteStatistics? =
		statistics.firstOrNull { it.name == selectedName }

	/** Puts the chips above the chart and the legend under it. */
	fun bindViews(chart: View, nightMode: Boolean) {
		this.nightMode = nightMode
		val parent = chart.parent as? ViewGroup ?: return
		removeViews()
		if (statistics.isEmpty()) {
			return
		}
		val stat = selectedStatistics()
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
		chips.setSelected(items.firstOrNull { it.id == (stat?.name ?: NONE_ID) })
		chips.setOnSelectChipListener { chip ->
			selectedName = if (chip.id == NONE_ID) null else chip.id
			pinnedValue = null
			cursorValue = null
			chips.smoothScrollTo(chip)
			onChanged?.invoke()
			true
		}

		val legend = TextView(context)
		legend.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
		val padding = context.resources.getDimensionPixelSize(R.dimen.content_padding)
		legend.setPadding(padding, dp(4), padding, dp(8))
		legend.textSize = 13f
		legend.setLineSpacing(dp(4).toFloat(), 1f)
		legend.movementMethod = LinkMovementMethod.getInstance()
		legend.highlightColor = Color.TRANSPARENT

		val chartIndex = parent.indexOfChild(chart)
		parent.addView(chips, chartIndex)
		if (stat != null) {
			parent.addView(legend, chartIndex + 2)
		}
		val params = chart.layoutParams
		if (params is LinearLayout.LayoutParams && params.height == ViewGroup.LayoutParams.MATCH_PARENT) {
			// landscape: the chart takes what is left after the chips and the legend
			params.height = 0
			params.weight = 1f
			chart.layoutParams = params
		}
		chipsView = chips
		legendView = legend
		updateLegend()
	}

	fun removeViews() {
		chipsView?.let { (it.parent as? ViewGroup)?.removeView(it) }
		legendView?.let { (it.parent as? ViewGroup)?.removeView(it) }
		chipsView = null
		legendView = null
	}

	private fun updateLegend() {
		val legend = legendView ?: return
		val stat = selectedStatistics() ?: return
		val context = legend.context
		val activeValue = pinnedValue ?: cursorValue
		val primary = ColorUtilities.getPrimaryTextColor(context, nightMode)
		val secondary = ColorUtilities.getSecondaryTextColor(context, nightMode)
		val activeBackground = ColorUtils.setAlphaComponent(ColorUtilities.getActiveColor(context, nightMode), 36)
		val text = SpannableStringBuilder()
		val items = stat.partition.values.sortedByDescending { it.distance }
		for (item in items) {
			if (text.isNotEmpty()) {
				text.append("   ")
			}
			val active = item.propertyName == activeValue
			val dimmed = pinnedValue != null && !active
			val start = text.length
			text.append(" ■ ")
			text.setSpan(ForegroundColorSpan(if (dimmed) DIMMED_COLOR else opaque(item.color)), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			val titleStart = text.length
			text.append(legendTitle(item).replace(' ', ' '))
			text.setSpan(ForegroundColorSpan(if (dimmed) secondary else primary), titleStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			val distanceStart = text.length
			text.append(' ').append(OsmAndFormatter.getFormattedDistance(item.distance, app).replace(' ', ' ')).append(' ')
			text.setSpan(ForegroundColorSpan(secondary), distanceStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			if (active) {
				text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
				text.setSpan(RoundedItemBackground(legend, start, text.length, activeBackground, dp(6).toFloat(), dp(2).toFloat()),
					start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			}
			val value = item.propertyName
			text.setSpan(object : ClickableSpan() {
				override fun onClick(widget: View) {
					pinnedValue = if (pinnedValue == value) null else value
					onChanged?.invoke()
				}

				override fun updateDrawState(ds: TextPaint) {
				}
			}, start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		}
		legend.text = text
	}

	private fun legendTitle(item: RouteSegmentAttribute): String {
		val propertyName = item.userPropertyName ?: item.propertyName ?: ""
		val name = AndroidUtils.getRenderingStringPropertyName(app, propertyName, propertyName.replace("_", " "))
		return Algorithms.capitalizeFirstLetter(name)
	}

	/** Colors the fill under the first line of the chart by the values of the selected attribute. */
	fun applyFill(chart: LineChart, distanceAxis: Boolean) {
		val dataSet = chart.lineData?.dataSets?.firstOrNull() as? LineDataSet ?: return
		val stat = selectedStatistics()
		val total = stat?.elements?.sumOf { it.distance.toDouble() } ?: 0.0
		if (stat == null || !distanceAxis || total <= 0 || dataSet.xMax <= dataSet.xMin) {
			if (dataSet.fillDrawable is AttributeFill) {
				dataSet.fillDrawable = null
			}
			return
		}
		val scale = (dataSet.xMax - dataSet.xMin) / total
		var position = dataSet.xMin.toDouble()
		val runs = stat.elements.map { element ->
			val end = position + element.distance * scale
			val dimmed = pinnedValue != null && element.propertyName != pinnedValue
			val color = if (dimmed) DIMMED_COLOR else ColorUtils.setAlphaComponent(element.color, FILL_ALPHA)
			AttributeFill.Run(position.toFloat(), end.toFloat(), color).also { position = end }
		}
		dataSet.setDrawFilled(true)
		dataSet.fillDrawable = AttributeFill(chart, dataSet.axisDependency, runs)
	}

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

	/** Colors the track on the map by the selected attribute until [restoreMapColoring]. */
	fun applyMapColoring(gpxFile: GpxFile?) {
		val stat = selectedStatistics()
		val path = gpxFile?.path
		if (stat == null || !isMapColoringAvailable()) {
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
		info.setColoringType(ColoringType.ATTRIBUTE)
		info.setRouteInfoAttribute(RouteStatisticsHelper.ROUTE_INFO_PREFIX + stat.name)
		info.highlightedRouteInfoValue = pinnedValue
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

	/** A rounded background behind one legend item, also when the item is wrapped to the next line. */
	private class RoundedItemBackground(
		private val view: TextView,
		private val itemStart: Int,
		private val itemEnd: Int,
		private val color: Int,
		private val radius: Float,
		private val padding: Float
	) : LineBackgroundSpan {

		private val rect = RectF()
		private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

		override fun drawBackground(
			canvas: Canvas, textPaint: Paint, left: Int, right: Int, top: Int, baseline: Int, bottom: Int,
			text: CharSequence, start: Int, end: Int, lineNumber: Int
		) {
			val layout = view.layout ?: return
			val from = max(itemStart, start)
			val to = min(itemEnd, end)
			if (from >= to) {
				return
			}
			val x1 = layout.getPrimaryHorizontal(from)
			val x2 = if (itemEnd < end) layout.getPrimaryHorizontal(to) else layout.getLineRight(lineNumber)
			val fm = textPaint.fontMetrics
			rect.set(x1 - padding, baseline + fm.ascent - padding, x2 + padding, baseline + fm.descent + padding)
			paint.color = color
			canvas.drawRoundRect(rect, radius, radius, paint)
		}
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
		private const val FILL_ALPHA = 191
		private val DIMMED_COLOR = Color.argb(110, 160, 160, 168)
	}
}
