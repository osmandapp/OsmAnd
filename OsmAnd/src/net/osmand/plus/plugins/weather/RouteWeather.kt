package net.osmand.plus.plugins.weather

import com.github.mikephil.charting.charts.LineChart
import com.github.mikephil.charting.data.Entry
import net.osmand.core.jni.Metric
import net.osmand.core.jni.PointI
import net.osmand.core.jni.WeatherTileResourcesManager.IObtainValueAsyncCallback
import net.osmand.core.jni.WeatherTileResourcesManager.ValueRequest
import net.osmand.plus.OsmandApplication
import net.osmand.plus.charts.ChartMapOverlays
import net.osmand.plus.charts.ChartMapOverlays.ChartMapOverlay
import net.osmand.plus.charts.ChartUtils
import net.osmand.plus.charts.GPXDataSetAxisType
import net.osmand.plus.charts.GPXDataSetType
import net.osmand.plus.charts.GpxDataSetTypeGroup
import net.osmand.plus.charts.OrderedLineDataSet
import net.osmand.plus.plugins.weather.WeatherBand.WEATHER_BAND_PRECIPITATION
import net.osmand.plus.plugins.weather.WeatherBand.WEATHER_BAND_TEMPERATURE
import net.osmand.plus.plugins.weather.WeatherBand.WEATHER_BAND_WIND_SPEED
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.track.helpers.GpxDisplayItem
import net.osmand.plus.utils.ColorUtilities
import net.osmand.shared.gpx.GpxTrackAnalysis
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.util.MapUtils
import java.util.Date
import java.util.Locale

class RouteWeather(
	private val app: OsmandApplication,
	private val plugin: WeatherPlugin
) : ChartMapOverlays {

	private data class ForecastKey(val band: Short, val x: Int, val y: Int, val time: Long)

	private val weatherHelper = app.weatherHelper
	private val callbacks = HashMap<Short, ForecastCallback>()
	private val values = HashMap<ForecastKey, Float>()
	private val pending = HashSet<ForecastKey>()

	private var gpxItem: GpxDisplayItem? = null
	private var points: List<WptPt> = emptyList()
	private var samples: List<Int> = emptyList()
	private var updateListener: Runnable? = null

	var highlightedTime = 0L
		private set

	val departureTime: Long
		get() = points.firstOrNull()?.time ?: 0L

	val isUsed: Boolean
		get() = isAttached() && (selectedOverlayIds.isNotEmpty() || hasWeatherChart())

	override val overlays: List<ChartMapOverlay>
		get() = weatherHelper.weatherBands.map {
			ChartMapOverlay(it.bandIndex.toInt(), it.measurementName.orEmpty(), it.iconId)
		}

	override var selectedOverlayIds: Set<Int> = emptySet()
		set(value) {
			field = value
			updateMapTime()
		}

	fun isAttached() = gpxItem != null

	fun isAttachedTo(item: GpxDisplayItem?) = item != null && gpxItem === item

	fun attach(item: GpxDisplayItem, listener: Runnable) {
		updateListener = listener
		if (isAttachedTo(item)) {
			return
		}
		gpxItem = item
		points = item.group.gpxFile.tracks.firstOrNull()?.segments?.firstOrNull()?.points.orEmpty()
		samples = selectSamples()
		values.clear()
		pending.clear()
		highlightedTime = departureTime
		selectedOverlayIds = if (hasWeatherChart()) setOf(WEATHER_BAND_PRECIPITATION.toInt()) else emptySet()
	}

	fun detach() {
		gpxItem = null
		points = emptyList()
		samples = emptyList()
		updateListener = null
		values.clear()
		pending.clear()
		selectedOverlayIds = emptySet()
	}

	fun getSelectedBands(): List<WeatherBand> =
		weatherHelper.weatherBands.filter { it.bandIndex.toInt() in selectedOverlayIds }

	fun collectDataSetTypes(analysis: GpxTrackAnalysis, types: MutableList<GPXDataSetType>) {
		if (analysis === gpxItem?.analysis) {
			types.addAll(GPXDataSetType.entries.filter { it.typeGroup == GpxDataSetTypeGroup.WEATHER })
		}
	}

	fun setHighlightedPosition(position: Float, axisType: GPXDataSetAxisType, divX: Float) {
		highlightedTime = getTimeAtPosition(position, axisType, divX)
		updateMapTime()
	}

	fun getTimeAtPosition(position: Float, axisType: GPXDataSetAxisType, divX: Float) = when {
		position < 0 -> departureTime
		axisType == GPXDataSetAxisType.DISTANCE -> getTimeAtDistance(position.toDouble() * divX)
		else -> departureTime + (position * 1000).toLong()
	}

	fun canDepartEarlier() = departureTime - System.currentTimeMillis() > MINUTE_MS

	fun canDepartLater() = departureTime < getMaxDepartureTime()

	fun departEarlier() =
		setDepartureTime((departureTime - 1) / DEPARTURE_STEP_MS * DEPARTURE_STEP_MS)

	fun departLater() =
		setDepartureTime((departureTime / DEPARTURE_STEP_MS + 1) * DEPARTURE_STEP_MS)

	fun setDepartureTime(time: Long) {
		val analysis = gpxItem?.analysis ?: return
		val now = System.currentTimeMillis()
		val shift = time.coerceIn(now, maxOf(now, getMaxDepartureTime())) - departureTime
		points.forEach { it.time += shift }
		analysis.startTime += shift
		analysis.endTime += shift
		highlightedTime += shift
		updateMapTime()
		updateListener?.run()
	}

	fun getMaxDepartureTime() =
		System.currentTimeMillis() + MAX_FORECAST_MS - (points.lastOrNull()?.time ?: 0L) + departureTime

	fun createDataSet(
		chart: LineChart, analysis: GpxTrackAnalysis, type: GPXDataSetType,
		axisType: GPXDataSetAxisType, useRightAxis: Boolean
	): OrderedLineDataSet? {
		val bandIndex = getBandIndex(type) ?: return null
		val band = weatherHelper.getWeatherBand(bandIndex) ?: return null
		if (analysis !== gpxItem?.analysis) {
			return null
		}
		requestForecast(bandIndex)

		val divX = ChartUtils.getDivX(app, chart, analysis, axisType, false)
		val entries = createEntries(bandIndex, axisType, divX)
		if (entries.isEmpty()) {
			return null
		}
		val yAxis = ChartUtils.getYAxis(chart, ColorUtilities.getColor(app, type.getTextColorId(false)), useRightAxis)
		if (type == GPXDataSetType.WEATHER_TEMPERATURE) {
			yAxis.resetAxisMinimum()
		} else {
			yAxis.axisMinimum = 0f
		}
		if (type == GPXDataSetType.WEATHER_PRECIPITATION) {
			yAxis.axisMaximum = maxOf(MIN_PRECIPITATION_SCALE, entries.maxOf { it.y } * 1.1f)
		}
		val unit = band.bandUnit?.getUnit(app).orEmpty()
		val format = if (type == GPXDataSetType.WEATHER_PRECIPITATION) "%.1f" else "%.0f"
		yAxis.setValueFormatter { value, _ -> String.format(Locale.getDefault(), "$format %s", value, unit) }

		val dataSet = OrderedLineDataSet(entries, "", type, axisType, !useRightAxis)
		dataSet.divX = divX
		dataSet.units = unit
		dataSet.setAxisValueFormatter { _, value -> String.format(Locale.getDefault(), "$format ", value) }
		val color = ColorUtilities.getColor(app, type.getFillColorId(false))
		val nightMode = app.daynightHelper.isNightMode(ThemeUsageContext.APP)
		ChartUtils.setupDataSet(app, dataSet, color, color, true, false, useRightAxis, nightMode)
		return dataSet
	}

	private fun createEntries(band: Short, axisType: GPXDataSetAxisType, divX: Float): List<Entry> {
		val entries = ArrayList<Entry>()
		for (i in 1 until samples.size) {
			val from = points[samples[i - 1]]
			val to = points[samples[i]]
			val fromValue = getForecastValue(band, from) ?: continue
			val toValue = getForecastValue(band, to) ?: continue
			val length = to.distance - from.distance
			for (index in samples[i - 1]..samples[i]) {
				val point = points[index]
				val x = if (axisType == GPXDataSetAxisType.DISTANCE) {
					(point.distance / divX).toFloat()
				} else {
					(point.time - departureTime) / 1000f
				}
				if (entries.isEmpty() || x > entries.last().x) {
					val ratio = if (length > 0) (point.distance - from.distance) / length else 0.0
					entries.add(Entry(x, (fromValue + (toValue - fromValue) * ratio).toFloat()))
				}
			}
		}
		return entries
	}

	private fun getForecastValue(band: Short, point: WptPt): Float? {
		val (first, second) = getForecastKeys(band, point)
		val firstValue = values[first]?.takeUnless { it.isNaN() }
		val secondValue = values[second]?.takeUnless { it.isNaN() }
		if (firstValue == null || secondValue == null) {
			return firstValue ?: secondValue
		}
		return firstValue + (secondValue - firstValue) * (point.time - first.time) / (second.time - first.time)
	}

	private fun getForecastKeys(band: Short, point: WptPt): Pair<ForecastKey, ForecastKey> {
		val step = getForecastStep(point.time)
		val time = point.time / step * step
		val x = MapUtils.get31TileNumberX(point.lon)
		val y = MapUtils.get31TileNumberY(point.lat)
		return ForecastKey(band, x, y, time) to ForecastKey(band, x, y, time + step)
	}

	private fun getForecastStep(time: Long) =
		if (time - System.currentTimeMillis() >= HOURLY_FORECAST_MS) LONG_FORECAST_STEP_MS else HOUR_MS

	private fun requestForecast(band: Short) {
		val manager = weatherHelper.weatherResourcesManager ?: return
		val callback = callbacks.getOrPut(band) {
			ForecastCallback(band).apply { swigReleaseOwnership() }
		}
		for (index in samples) {
			for (key in getForecastKeys(band, points[index]).toList()) {
				if (key !in values && pending.add(key)) {
					val request = ValueRequest()
					request.clientId = CLIENT_ID
					request.band = band.toLong()
					request.dateTime = key.time
					request.localData = false
					request.point31 = PointI(key.x, key.y)
					request.zoom = manager.geoTileZoom
					request.abortIfNotRecent = false
					manager.obtainValueAsync(request, callback.binding)
				}
			}
		}
	}

	private fun onValueObtained(key: ForecastKey, value: Float) {
		if (pending.remove(key)) {
			values[key] = value
			if (pending.isEmpty()) {
				updateListener?.run()
			}
		}
	}

	private inner class ForecastCallback(private val band: Short) : IObtainValueAsyncCallback() {

		override fun method(succeeded: Boolean, point31: PointI, requestedTime: Long, value: Double, metric: Metric?) {
			val key = ForecastKey(band, point31.x, point31.y, requestedTime)
			val manager = weatherHelper.weatherResourcesManager
			val converted = if (succeeded && manager != null) {
				manager.getConvertedBandValue(band.toLong(), value).toFloat()
			} else {
				Float.NaN
			}
			app.runInUIThread { onValueObtained(key, converted) }
		}
	}

	private fun selectSamples(): List<Int> {
		if (points.size < 2) {
			return emptyList()
		}
		val step = points.last().distance / MAX_SAMPLES
		val result = arrayListOf(0)
		for (i in 1 until points.lastIndex) {
			if (points[i].distance - points[result.last()].distance >= step) {
				result.add(i)
			}
		}
		result.add(points.lastIndex)
		return result
	}

	private fun getTimeAtDistance(distance: Double): Long {
		val index = points.indexOfFirst { it.distance >= distance }
		return when {
			index < 0 -> points.lastOrNull()?.time ?: 0L
			index == 0 -> departureTime
			else -> {
				val from = points[index - 1]
				val to = points[index]
				val length = to.distance - from.distance
				val ratio = if (length > 0) (distance - from.distance) / length else 0.0
				from.time + ((to.time - from.time) * ratio).toLong()
			}
		}
	}

	private fun updateMapTime() {
		val date = if (isAttached() && selectedOverlayIds.isNotEmpty()) Date(getMapForecastTime()) else null
		if (date != null || plugin.hasCustomForecast()) {
			plugin.setForecastDate(date, false, false)
			app.osmandMap.mapView.refreshMap()
		}
	}

	private fun getMapForecastTime(): Long {
		val time = highlightedTime
		val step = getForecastStep(time)
		return if (step == HOUR_MS) time else (time + step / 2) / step * step
	}

	private fun hasWeatherChart() =
		gpxItem?.chartTypes?.any { it.typeGroup == GpxDataSetTypeGroup.WEATHER } == true

	private fun getBandIndex(type: GPXDataSetType): Short? = when (type) {
		GPXDataSetType.WEATHER_PRECIPITATION -> WEATHER_BAND_PRECIPITATION
		GPXDataSetType.WEATHER_TEMPERATURE -> WEATHER_BAND_TEMPERATURE
		GPXDataSetType.WEATHER_WIND -> WEATHER_BAND_WIND_SPEED
		else -> null
	}

	companion object {
		const val DEPARTURE_STEP_MINUTES = 15

		private const val CLIENT_ID = "RouteWeather"
		private const val MAX_SAMPLES = 60
		private const val MIN_PRECIPITATION_SCALE = 2f
		private const val MINUTE_MS = 60_000L
		private const val HOUR_MS = 60 * MINUTE_MS
		private const val HOURLY_FORECAST_MS = 24 * HOUR_MS
		private const val LONG_FORECAST_STEP_MS = 3 * HOUR_MS
		private const val DEPARTURE_STEP_MS = DEPARTURE_STEP_MINUTES * MINUTE_MS
		private const val MAX_FORECAST_MS = 7 * 24 * HOUR_MS
	}
}
