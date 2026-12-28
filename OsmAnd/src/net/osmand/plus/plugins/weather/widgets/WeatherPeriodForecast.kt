package net.osmand.plus.plugins.weather.widgets

import net.osmand.core.jni.Metric
import net.osmand.core.jni.PointI
import net.osmand.core.jni.WeatherTileResourcesManager
import net.osmand.core.jni.WeatherTileResourcesManager.IObtainValueAsyncCallback
import net.osmand.core.jni.WeatherTileResourcesManager.ValueRequest
import net.osmand.core.jni.ZoomLevel
import net.osmand.plus.OsmandApplication
import net.osmand.plus.plugins.weather.WeatherBand
import net.osmand.plus.plugins.weather.enums.WeatherPeriod
import net.osmand.plus.plugins.weather.enums.WeatherSource
import net.osmand.plus.plugins.weather.units.PressureUnit
import net.osmand.util.MapUtils
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.TreeMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class WeatherPeriodForecast(
	private val app: OsmandApplication,
	private val weatherBand: WeatherBand,
	private val clientId: String,
	private val onUpdated: Runnable
) {

	companion object {
		private const val HOUR = 60 * 60 * 1000L
		private const val STEP_3H = 3 * HOUR
		private const val DAY = 24 * HOUR
		private const val RELOAD_DISTANCE_METERS = 5_000
		private const val OUTDATED_DISTANCE_METERS = 30_000
		private const val MAP_SETTLE_MILLIS = 1_000L
		private const val RETRY_MILLIS = 60_000L
		private const val MIN_PRECIPITATION_MM_PER_HOUR = 0.1
		private const val SECONDS_PER_HOUR = 3600
	}

	private class Request(
		val point31: PointI,
		val period: WeatherPeriod,
		val source: WeatherSource,
		val startTime: Long,
		val times: List<Long>
	) {
		val endTime = startTime + period.hours * HOUR
		val values = TreeMap<Long, Double>()
		val answered = HashSet<Long>()

		fun isComplete(): Boolean {
			var previous = startTime
			for (time in values.keys) {
				if (time - previous > STEP_3H) {
					return false
				}
				previous = time
			}
			return values.isNotEmpty() && endTime - previous <= STEP_3H
		}
	}

	private class ValueCallback(forecast: WeatherPeriodForecast) : IObtainValueAsyncCallback() {

		private val forecastRef = WeakReference(forecast)

		override fun method(succeeded: Boolean, point31: PointI, requestedTime: Long, value: Double, metric: Metric?) {
			val x = point31.x
			val y = point31.y
			forecastRef.get()?.app?.runInUIThread {
				forecastRef.get()?.onValueObtained(succeeded, x, y, requestedTime, value)
			}
		}
	}

	private val band = weatherBand.bandIndex
	private val bandId = band.toLong()
	private val callback = ValueCallback(this).apply { swigReleaseOwnership() }

	private var request: Request? = null
	private var loaded: Request? = null
	private var requestTime = 0L
	private var settlingPoint31: PointI? = null
	private var settlingSince = 0L

	fun update(
		resourcesManager: WeatherTileResourcesManager, point31: PointI, zoom: ZoomLevel,
		period: WeatherPeriod, source: WeatherSource
	) {
		val now = System.currentTimeMillis()
		val startTime = now / HOUR * HOUR
		val last = request
		val failed = last != null && last.answered.size == last.times.size && !last.isComplete()
		val upToDate = last != null && last.period == period && last.source == source && last.startTime == startTime
				&& getDistance(last.point31, point31) <= RELOAD_DISTANCE_METERS
				&& !(failed && now - requestTime > RETRY_MILLIS)
		if (upToDate) {
			settlingPoint31 = null
			return
		}
		val settling = settlingPoint31
		if (settling == null || getDistance(settling, point31) > RELOAD_DISTANCE_METERS) {
			settlingPoint31 = point31
			settlingSince = now
			return
		}
		if (now - settlingSince >= MAP_SETTLE_MILLIS) {
			settlingPoint31 = null
			requestTime = now
			load(resourcesManager, zoom, Request(point31, period, source, startTime, getTimes(startTime, period, source)))
		}
	}

	fun isLoadedFor(point31: PointI, period: WeatherPeriod, source: WeatherSource): Boolean {
		val data = loaded
		return data != null && data.period == period && data.source == source
				&& getDistance(data.point31, point31) <= OUTDATED_DISTANCE_METERS
	}

	fun getFormattedValue(resourcesManager: WeatherTileResourcesManager): String? {
		val data = loaded ?: return null
		val values = data.values.values.map { resourcesManager.getConvertedBandValue(bandId, it) }
		return when (band) {
			WeatherBand.WEATHER_BAND_TEMPERATURE -> {
				val lowest = values.min().roundToInt()
				val highest = values.max().roundToInt()
				if (lowest == highest) lowest.toString() else "$lowest…$highest"
			}
			WeatherBand.WEATHER_BAND_PRECIPITATION -> {
				resourcesManager.getFormattedBandValue(bandId, getPrecipitationSum(data, values), true)
			}
			WeatherBand.WEATHER_BAND_PRESSURE -> formatPressureChange(values.last() - values.first())
			else -> resourcesManager.getFormattedBandValue(bandId, values.max(), true)
		}
	}

	fun getRelevantTime(): Long? {
		val data = loaded ?: return null
		val time = when (band) {
			WeatherBand.WEATHER_BAND_TEMPERATURE -> {
				val current = data.values.firstEntry()?.value ?: 0.0
				data.values.maxByOrNull { abs(it.value - current) }?.key
			}
			WeatherBand.WEATHER_BAND_PRECIPITATION -> {
				val firstWet = data.values.entries
					.firstOrNull { it.value * SECONDS_PER_HOUR >= MIN_PRECIPITATION_MM_PER_HOUR }
				(firstWet ?: data.values.maxByOrNull { it.value })?.key
			}
			WeatherBand.WEATHER_BAND_PRESSURE -> data.values.lastKey()
			else -> data.values.maxByOrNull { it.value }?.key
		}
		return time?.let { max(it, data.startTime) }
	}

	private fun getPrecipitationSum(data: Request, ratesPerHour: List<Double>): Double {
		val times = data.values.keys.toList()
		var sum = 0.0
		for (i in times.indices) {
			val from = if (i == 0) data.startTime else times[i]
			val to = if (i == times.lastIndex) data.endTime else min(times[i + 1], data.endTime)
			sum += max(ratesPerHour[i], 0.0) * max(to - from, 0L) / HOUR
		}
		return sum
	}

	private fun formatPressureChange(change: Double): String {
		val format = if (weatherBand.bandUnit == PressureUnit.INCHES_OF_MERCURY) "%.2f" else "%.0f"
		val value = String.format(Locale.US, format, abs(change))
		return when {
			value.toDouble() == 0.0 -> "0"
			change > 0 -> "↑ $value"
			else -> "↓ $value"
		}
	}

	private fun load(resourcesManager: WeatherTileResourcesManager, zoom: ZoomLevel, newRequest: Request) {
		request = newRequest
		newRequest.times.forEachIndexed { index, time ->
			val valueRequest = ValueRequest()
			valueRequest.clientId = clientId + "_" + index
			valueRequest.band = bandId
			valueRequest.dateTime = time
			valueRequest.localData = false
			valueRequest.point31 = newRequest.point31
			valueRequest.zoom = zoom
			valueRequest.abortIfNotRecent = true
			resourcesManager.obtainValueAsync(valueRequest, callback.binding)
		}
	}

	private fun onValueObtained(succeeded: Boolean, x: Int, y: Int, time: Long, value: Double) {
		val current = request ?: return
		if (current.point31.x != x || current.point31.y != y || time !in current.times || !current.answered.add(time)) {
			return
		}
		if (succeeded) {
			current.values[time] = value
		}
		if (current.answered.size == current.times.size) {
			loaded = if (current.isComplete()) current else null
			onUpdated.run()
		}
	}

	private fun getTimes(startTime: Long, period: WeatherPeriod, source: WeatherSource): List<Long> {
		val endTime = startTime + period.hours * HOUR
		val times = ArrayList<Long>()
		var time = if (source == WeatherSource.ECMWF) startTime / STEP_3H * STEP_3H else startTime
		while (time <= endTime) {
			times.add(time)
			val nextHour = time + HOUR
			time = if (source == WeatherSource.ECMWF || nextHour - startTime > DAY) {
				(nextHour + STEP_3H - 1) / STEP_3H * STEP_3H
			} else {
				nextHour
			}
		}
		return times
	}

	private fun getDistance(a: PointI, b: PointI): Double = MapUtils.measuredDist31(a.x, a.y, b.x, b.y)
}
