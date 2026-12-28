package net.osmand.shared.gpx

import net.osmand.shared.ColorPalette
import net.osmand.shared.power.PowerZone
import net.osmand.shared.util.SharedNumberFormatter
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * A numeric track value (slope, speed, heart rate, altitude, sensor or OBD value) split into automatic groups,
 * each with its own color: slope in 4% steps, the others in about [RANGE_GROUPS] round ranges.
 * The values are averaged first and a run of points shorter than [MIN_RUN_SHARE] of the track joins its neighbour,
 * so a value that wavers around a group edge does not break the track into thin stripes.
 *
 * Built from the points of the track in the order of the axis: [xs] (distance or time) and [ys] (the values).
 * The same groups can color the chart ([pointGroup], [groups]) and the track line ([toColorPalette]).
 */
class TrackValueGroups private constructor(
	val xs: FloatArray,
	/** The index in [groups] of every point; a point colors the stretch up to the next point. */
	val pointGroup: IntArray,
	val groups: List<Group>
) {

	class Group(val index: Int, val from: Double, val to: Double, val label: String, val color: Int) {
		/** The length along the axis of all the stretches of the track in this group. */
		var length = 0.0
			internal set
	}

	/** The group at [x] on the axis: the one of the last point at or before it. */
	fun groupAt(x: Float): Group {
		var lo = 0
		var hi = xs.size - 1
		while (lo < hi) {
			val mid = (lo + hi + 1) / 2
			if (xs[mid] <= x) lo = mid else hi = mid - 1
		}
		return groups[pointGroup[lo]]
	}

	/** Runs of points of one group, in the order of the axis: what has one color on the chart and on the map. */
	fun runs(): List<Run> {
		val runs = mutableListOf<Run>()
		var start = 0
		for (i in 1 until xs.size) {
			if (i == xs.size - 1 || pointGroup[i] != pointGroup[start]) {
				runs.add(Run(xs[start], xs[i], groups[pointGroup[start]]))
				start = i
			}
		}
		return runs
	}

	class Run(val start: Float, val end: Float, val group: Group)

	/**
	 * A palette with hard steps at the group edges, in the units of the values, so the track line on the map
	 * can be colored by the same groups as the chart.
	 */
	fun toColorPalette(): ColorPalette {
		val palette = ColorPalette()
		for (group in groups) {
			palette.colors.add(ColorPalette.ColorValue(group.from, group.color))
			palette.colors.add(ColorPalette.ColorValue(group.to - EDGE_EPSILON, group.color))
		}
		return palette
	}

	companion object {
		const val RANGE_GROUPS = 5
		const val MIN_RUN_SHARE = 0.01f
		private const val SLOPE_STEP = 4.0
		private const val SLOPE_LIMIT = 20.0
		private const val EDGE_EPSILON = 1e-9

		val SLOPE_COLORS = intArrayOf(
			0xFF1864AB.toInt(), 0xFF74C0FC.toInt(), 0xFF8CE99A.toInt(),
			0xFFFFD43B.toInt(), 0xFFFF922B.toInt(), 0xFFC92A2A.toInt())
		val RANGE_COLORS = intArrayOf(
			0xFF4DABF7.toInt(), 0xFF38D9A9.toInt(), 0xFFFFD43B.toInt(), 0xFFFF922B.toInt(), 0xFFE03131.toInt())

		/**
		 * Slope in % in steps of 4%, with everything below −20% and from 20% up in one group each.
		 * [smoothWindow] is the length along the axis to average over, 0 to keep the values as they are.
		 */
		fun slope(xs: FloatArray, ys: DoubleArray, smoothWindow: Float): TrackValueGroups? {
			if (xs.size < 2 || xs.size != ys.size) {
				return null
			}
			val steps = (SLOPE_LIMIT / SLOPE_STEP).toInt()
			val edges = (-steps..steps).map { it * SLOPE_STEP }
			val bounds = listOf(Double.NEGATIVE_INFINITY) + edges + listOf(Double.POSITIVE_INFINITY)
			val labels = listOf("< ${format(-SLOPE_LIMIT)}%") +
					(0 until edges.size - 1).map { "${format(edges[it])}…${format(edges[it + 1])}%" } +
					listOf("≥ ${format(SLOPE_LIMIT)}%")
			return build(xs, smooth(xs, ys, smoothWindow), bounds, labels, SLOPE_COLORS)
		}

		/**
		 * About [RANGE_GROUPS] ranges with a round step between the smallest and the largest value.
		 * Heart rate is split this way too until max heart rate / heart rate zones can be set.
		 */
		fun ranges(xs: FloatArray, ys: DoubleArray, unit: String, smoothWindow: Float): TrackValueGroups? {
			if (xs.size < 2 || xs.size != ys.size) {
				return null
			}
			val values = smooth(xs, ys, smoothWindow)
			val minY = values.filter { !it.isNaN() }.minOrNull() ?: return null
			val maxY = values.filter { !it.isNaN() }.maxOrNull() ?: return null
			if (maxY - minY < 1e-6) {
				return null
			}
			val step = niceStep((maxY - minY) / RANGE_GROUPS)
			val first = floor(minY / step) * step
			val count = max(1, ceil((maxY - first) / step - 1e-9).toInt())
			val bounds = (0..count).map { first + it * step }
			val suffix = if (unit.isEmpty()) "" else " $unit"
			val labels = (0 until count).map { "${format(bounds[it])}–${format(bounds[it + 1])}$suffix" }
			return build(xs, values, bounds, labels, RANGE_COLORS)
		}

		fun powerZones(xs: FloatArray, ys: DoubleArray, ftp: Int, zoneColors: IntArray, unit: String,
		               smoothWindow: Float): TrackValueGroups? {
			if (xs.size < 2 || xs.size != ys.size || ftp <= 0) {
				return null
			}
			val zones = PowerZone.entries
			val edges = zones.dropLast(1).map { it.maxFtpShare * ftp }
			val bounds = listOf(Double.NEGATIVE_INFINITY) + edges + listOf(Double.POSITIVE_INFINITY)
			val labels = zones.mapIndexed { i, zone ->
				val range = when (i) {
					0 -> "< ${edges.first().roundToInt()}"
					zones.lastIndex -> "> ${edges.last().roundToInt()}"
					else -> "${edges[i - 1].roundToInt()}–${edges[i].roundToInt()}"
				}
				"${zone.number}: $range $unit"
			}
			return build(xs, smooth(xs, ys, smoothWindow), bounds, labels, zoneColors, 0f)
		}

		private fun build(xs: FloatArray, ys: DoubleArray, bounds: List<Double>, labels: List<String>,
		                  palette: IntArray, minRunShare: Float = MIN_RUN_SHARE): TrackValueGroups {
			val count = labels.size
			val groups = (0 until count).map {
				Group(it, bounds[it], bounds[it + 1], labels[it], paletteColor(palette, if (count == 1) 0.0 else it / (count - 1.0)))
			}
			val inner = bounds.subList(1, bounds.size - 1)
			val pointGroup = IntArray(xs.size) { i -> inner.count { ys[i] >= it } }
			mergeShortRuns(xs, pointGroup, abs(xs[xs.size - 1] - xs[0]) * minRunShare)
			for (i in 0 until xs.size - 1) {
				groups[pointGroup[i]].length += abs(xs[i + 1] - xs[i]).toDouble()
			}
			return TrackValueGroups(xs, pointGroup, groups)
		}

		/** A run shorter than [minLength] joins the run before it (the one after it at the start of the track). */
		internal fun mergeShortRuns(xs: FloatArray, pointGroup: IntArray, minLength: Float) {
			var start = 0
			while (start < pointGroup.size - 1) {
				var end = start + 1
				while (end < pointGroup.size - 1 && pointGroup[end] == pointGroup[start]) {
					end++
				}
				val neighbour = when {
					start > 0 -> pointGroup[start - 1]
					end < pointGroup.size - 1 -> pointGroup[end]
					else -> pointGroup[start]
				}
				if (abs(xs[end] - xs[start]) < minLength && neighbour != pointGroup[start]) {
					for (i in start until end) {
						pointGroup[i] = neighbour
					}
					// the joined run may now follow a run of its own group: look again from the start of that one
					while (start > 0 && pointGroup[start - 1] == pointGroup[start]) {
						start--
					}
					continue
				}
				start = end
			}
		}

		/** The average of the values within [window] / 2 on each side along the axis. */
		internal fun smooth(xs: FloatArray, ys: DoubleArray, window: Float): DoubleArray {
			if (window <= 0f) {
				return ys
			}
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

		private fun niceStep(raw: Double): Double {
			val p = 10.0.pow(floor(log10(raw)))
			return listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * p }.first { it >= raw }
		}

		private fun paletteColor(palette: IntArray, t: Double): Int {
			val f = min(1.0, max(0.0, t)) * (palette.size - 1)
			val i = min(palette.size - 2, floor(f).toInt())
			return blend(palette[i], palette[i + 1], f - i)
		}

		private fun blend(from: Int, to: Int, ratio: Double): Int {
			fun channel(shift: Int): Int {
				val a = (from shr shift) and 0xFF
				val b = (to shr shift) and 0xFF
				return ((a + (b - a) * ratio).roundToInt() and 0xFF) shl shift
			}
			return channel(24) or channel(16) or channel(8) or channel(0)
		}

		private fun format(value: Double): String {
			val text = if (abs(value - value.roundToInt()) < 1e-6) value.roundToInt().toString()
			else SharedNumberFormatter.formatDecimal(value, 1)
			return text.replace('-', '−')
		}
	}
}
