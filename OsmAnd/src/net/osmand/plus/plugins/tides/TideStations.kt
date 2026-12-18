package net.osmand.plus.plugins.tides

import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.util.MapUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TideStation(
	val latitude: Double,
	val longitude: Double,
	val names: Array<String>,
	val amplitudes: DoubleArray,
	val phases: DoubleArray
)

/** Tide gauges with harmonic constants (TICON-3), read once from the app assets. */
class TideStations(private val app: OsmandApplication) {

	val prediction = TidePrediction()

	val stations: List<TideStation> by lazy { load() }

	private val extremesCache = java.util.concurrent.ConcurrentHashMap<TideStation, List<TideExtreme>>()

	/** Height, direction and surrounding high and low waters; extremes are cached for about a day. */
	fun phase(station: TideStation, timeMillis: Long, nodal: TidePrediction.NodalFactors): TidePhase {
		var extremes = extremesCache[station]
		if (extremes == null || extremes.none { it.timeMillis > timeMillis } || extremes.none { it.timeMillis <= timeMillis }) {
			extremes = prediction.extremes(station, timeMillis - PHASE_WINDOW_MILLIS, timeMillis + PHASE_WINDOW_MILLIS)
			extremesCache[station] = extremes
		}
		val height = prediction.height(station, timeMillis, nodal)
		val rising = prediction.height(station, timeMillis + TREND_MILLIS, nodal) > height
		return TidePhase(timeMillis, height, rising,
			extremes.lastOrNull { it.timeMillis <= timeMillis }, extremes.firstOrNull { it.timeMillis > timeMillis })
	}

	/** Up to [count] gauges within [maxDistanceMeters], nearest first, with their distances. */
	fun findNearest(latitude: Double, longitude: Double, maxDistanceMeters: Double, count: Int): List<Pair<TideStation, Double>> =
		stations.asSequence()
			.map { it to MapUtils.getDistance(latitude, longitude, it.latitude, it.longitude) }
			.filter { it.second <= maxDistanceMeters }
			.sortedBy { it.second }
			.take(count)
			.toList()

	fun findNearest(latitude: Double, longitude: Double, maxDistanceMeters: Double): Pair<TideStation, Double>? {
		var best: TideStation? = null
		var bestDistance = maxDistanceMeters
		for (station in stations) {
			val distance = MapUtils.getDistance(latitude, longitude, station.latitude, station.longitude)
			if (distance < bestDistance) {
				best = station
				bestDistance = distance
			}
		}
		return best?.let { it to bestDistance }
	}

	/**
	 * Format: u16 station count, u8 constituent count, constituent names (4 bytes each);
	 * per station: lat and lon (i32, 1e-5 deg, lon 0..360), type u8, n u8,
	 * then n x (constituent index u8, amplitude u16 mm, Greenwich phase u16 0.01 deg).
	 */
	private fun load(): List<TideStation> {
		val start = System.currentTimeMillis()
		val bytes = try {
			app.assets.open(ASSET_PATH).use { it.readBytes() }
		} catch (e: Exception) {
			LOG.error("Cannot read $ASSET_PATH", e)
			return emptyList()
		}
		val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
		val count = buf.short.toInt() and 0xffff
		val nameCount = buf.get().toInt() and 0xff
		val constituentNames = Array(nameCount) {
			val raw = ByteArray(4)
			buf.get(raw)
			String(raw).trim { it <= ' ' }
		}
		val result = ArrayList<TideStation>(count)
		repeat(count) {
			val lat = buf.int / 1e5
			var lon = buf.int / 1e5
			if (lon > 180) {
				lon -= 360
			}
			buf.get()
			val n = buf.get().toInt() and 0xff
			val names = Array(n) { "" }
			val amplitudes = DoubleArray(n)
			val phases = DoubleArray(n)
			for (i in 0 until n) {
				names[i] = constituentNames[buf.get().toInt() and 0xff]
				amplitudes[i] = (buf.short.toInt() and 0xffff) / 1000.0
				phases[i] = (buf.short.toInt() and 0xffff) / 100.0
			}
			result.add(TideStation(lat, lon, names, amplitudes, phases))
		}
		LOG.info("Loaded ${result.size} tide stations in ${System.currentTimeMillis() - start} ms")
		return result
	}

	companion object {
		private val LOG = PlatformUtil.getLog(TideStations::class.java)
		private const val ASSET_PATH = "tides/tide_stations.bin"
		private const val PHASE_WINDOW_MILLIS = 14 * 3_600_000L
		private const val TREND_MILLIS = 10 * 60_000L
	}
}
