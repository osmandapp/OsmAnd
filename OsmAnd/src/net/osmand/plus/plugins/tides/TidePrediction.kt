package net.osmand.plus.plugins.tides

import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Tide height from harmonic constants: h(t) = sum f * A * cos(V(t) + u - G), relative to mean sea level.
 * V from Doodson numbers over (tau, s, h, p, N', p1); nodal factors f/u from Pugh (1987), table 4.3.
 */
class TidePrediction {

	private class Constituent(val doodson: IntArray, offset: Double) {
		// offsets follow t_tide, whose tau has no 180 degrees; ours does, so odd species turn over
		val phaseOffset = offset + if (doodson[0] % 2 != 0) 180.0 else 0.0
	}

	private class Astro(timeMillis: Long) {
		val tau: Double
		val s: Double
		val h: Double
		val p: Double
		val nPrime: Double
		val p1: Double

		init {
			val centuries = (timeMillis - J2000_MILLIS) / DAY_MILLIS / 36525.0
			s = 218.3164 + 481267.8812 * centuries
			h = 280.4661 + 36000.7698 * centuries
			p = 83.3535 + 4069.0137 * centuries
			nPrime = -nodeLongitude(centuries)
			p1 = 282.9384 + 1.7195 * centuries
			val utHours = Math.floorMod(timeMillis, DAY_MILLIS.toLong()) / 3_600_000.0
			tau = 180.0 + 15.0 * utHours + h - s
		}
	}

	class NodalFactors(timeMillis: Long) {
		private val factors = HashMap<String, DoubleArray>()

		init {
			val n = Math.toRadians(nodeLongitude((timeMillis - J2000_MILLIS) / DAY_MILLIS / 36525.0))
			val m2 = fu(1.0004 - 0.0373 * cos(n) + 0.0002 * cos(2 * n), -2.14 * sin(n))
			val o1 = fu(1.0089 + 0.1871 * cos(n) - 0.0147 * cos(2 * n) + 0.0014 * cos(3 * n),
				10.80 * sin(n) - 1.34 * sin(2 * n) + 0.19 * sin(3 * n))
			val k1 = fu(1.0060 + 0.1150 * cos(n) - 0.0088 * cos(2 * n) + 0.0006 * cos(3 * n),
				-8.86 * sin(n) + 0.68 * sin(2 * n) - 0.07 * sin(3 * n))
			val k2 = fu(1.0241 + 0.2863 * cos(n) + 0.0083 * cos(2 * n) - 0.0015 * cos(3 * n),
				-17.74 * sin(n) + 0.68 * sin(2 * n) - 0.04 * sin(3 * n))
			val mf = fu(1.0429 + 0.4135 * cos(n) - 0.004 * cos(2 * n),
				-23.74 * sin(n) + 2.68 * sin(2 * n) - 0.38 * sin(3 * n))
			factors["M2"] = m2
			factors["O1"] = o1
			factors["K1"] = k1
			factors["K2"] = k2
			factors["MF"] = mf
			factors["MTM"] = mf
			factors["MM"] = fu(1.0000 - 0.1300 * cos(n) + 0.0013 * cos(2 * n), 0.0)
			factors["J1"] = fu(1.0129 + 0.1676 * cos(n) - 0.0170 * cos(2 * n) + 0.0016 * cos(3 * n),
				-12.94 * sin(n) + 1.34 * sin(2 * n) - 0.19 * sin(3 * n))
			factors["OO1"] = fu(1.1027 + 0.6504 * cos(n) + 0.0317 * cos(2 * n) - 0.0014 * cos(3 * n),
				-36.68 * sin(n) + 4.02 * sin(2 * n) - 0.57 * sin(3 * n))
			for (name in listOf("N2", "2N2", "MI2", "NI2", "LM2", "L2", "MA2", "MB2", "EP2")) {
				factors[name] = m2
			}
			factors["Q1"] = o1
			factors["2Q1"] = o1
			val fm = m2[0]
			val um = m2[1]
			factors["MSF"] = fu(fm, -um)
			factors["MSQ"] = fu(fm * fm, -2 * um)
			factors["MKS"] = fu(fm * k2[0], um + k2[1])
			factors["M3"] = fu(fm.pow(1.5), 1.5 * um)
			factors["MN4"] = fu(fm * fm, 2 * um)
			factors["M4"] = fu(fm * fm, 2 * um)
			factors["N4"] = fu(fm * fm, 2 * um)
			factors["MS4"] = fu(fm, um)
			factors["M6"] = fu(fm.pow(3), 3 * um)
			factors["M8"] = fu(fm.pow(4), 4 * um)
		}

		fun get(name: String): DoubleArray = factors[name] ?: SOLAR

		private fun fu(f: Double, u: Double) = doubleArrayOf(f, u)
	}

	fun nodalFactors(timeMillis: Long) = NodalFactors(timeMillis)

	fun height(station: TideStation, timeMillis: Long): Double =
		height(station, timeMillis, NodalFactors(timeMillis))

	fun height(station: TideStation, timeMillis: Long, nodal: NodalFactors): Double {
		val a = Astro(timeMillis)
		var z = 0.0
		for (i in station.names.indices) {
			val name = station.names[i]
			val c = CONSTITUENTS[name] ?: continue
			val d = c.doodson
			val v = d[0] * a.tau + d[1] * a.s + d[2] * a.h + d[3] * a.p + d[4] * a.nPrime + d[5] * a.p1 +
					c.phaseOffset
			val fu = nodal.get(name)
			z += fu[0] * station.amplitudes[i] * cos(Math.toRadians(v + fu[1] - station.phases[i]))
		}
		return z
	}

	/** High and low waters between the two times, found on a one-minute grid. */
	fun extremes(station: TideStation, fromMillis: Long, toMillis: Long,
	             stepMillis: Long = STEP_MILLIS): List<TideExtreme> {
		val nodal = NodalFactors((fromMillis + toMillis) / 2)
		val result = ArrayList<TideExtreme>()
		var prev = height(station, fromMillis - stepMillis, nodal)
		var cur = height(station, fromMillis, nodal)
		var t = fromMillis
		while (t < toMillis) {
			val next = height(station, t + stepMillis, nodal)
			val high = cur > prev && cur >= next
			if (high || (cur < prev && cur <= next)) {
				// refine the turning point with a parabola through the three samples
				val denominator = prev - 2 * cur + next
				val shift = if (denominator != 0.0) (0.5 * (prev - next) / denominator).coerceIn(-0.5, 0.5) else 0.0
				val time = t + (shift * stepMillis).toLong()
				val height = cur - 0.25 * (prev - next) * shift
				result.add(TideExtreme(time, height, high))
			}
			prev = cur
			cur = next
			t += stepMillis
		}
		return result
	}

	companion object {
		private const val J2000_MILLIS = 946_728_000_000L
		private const val DAY_MILLIS = 86_400_000.0
		private const val STEP_MILLIS = 10 * 60_000L
		private val SOLAR = doubleArrayOf(1.0, 0.0)

		private fun nodeLongitude(centuries: Double) = 125.0445 - 1934.1363 * centuries

		private fun c(tau: Int, s: Int, h: Int, p: Int, n: Int, p1: Int, offset: Double) =
			Constituent(intArrayOf(tau, s, h, p, n, p1), offset)

		private val CONSTITUENTS: Map<String, Constituent> = mapOf(
			"SA" to c(0, 0, 1, 0, 0, 0, 0.0), "SSA" to c(0, 0, 2, 0, 0, 0, 0.0),
			"MM" to c(0, 1, 0, -1, 0, 0, 0.0), "MSF" to c(0, 2, -2, 0, 0, 0, 0.0),
			"MF" to c(0, 2, 0, 0, 0, 0, 0.0), "MTM" to c(0, 3, 0, -1, 0, 0, 0.0),
			"MSQ" to c(0, 4, -2, 0, 0, 0, 0.0),
			"2Q1" to c(1, -3, 0, 2, 0, 0, -90.0), "Q1" to c(1, -2, 0, 1, 0, 0, -90.0),
			"O1" to c(1, -1, 0, 0, 0, 0, -90.0), "M1" to c(1, 0, 0, 1, 0, 0, -90.0),
			"P1" to c(1, 1, -2, 0, 0, 0, -90.0), "S1" to c(1, 1, -1, 0, 0, 0, 180.0),
			"K1" to c(1, 1, 0, 0, 0, 0, 90.0), "J1" to c(1, 2, 0, -1, 0, 0, 90.0),
			"OO1" to c(1, 3, 0, 0, 0, 0, 90.0),
			"2N2" to c(2, -2, 0, 2, 0, 0, 0.0), "MI2" to c(2, -2, 2, 0, 0, 0, 0.0),
			"N2" to c(2, -1, 0, 1, 0, 0, 0.0), "NI2" to c(2, -1, 2, -1, 0, 0, 0.0),
			"M2" to c(2, 0, 0, 0, 0, 0, 0.0), "MA2" to c(2, 0, -1, 0, 0, 0, 0.0),
			"MB2" to c(2, 0, 1, 0, 0, 0, 0.0), "LM2" to c(2, 1, -2, 1, 0, 0, 180.0),
			"L2" to c(2, 1, 0, -1, 0, 0, 180.0), "T2" to c(2, 2, -3, 0, 0, 1, 0.0),
			"S2" to c(2, 2, -2, 0, 0, 0, 0.0), "R2" to c(2, 2, -1, 0, 0, -1, 180.0),
			"K2" to c(2, 2, 0, 0, 0, 0, 0.0), "EP2" to c(2, -3, 2, 1, 0, 0, 0.0),
			"MKS" to c(2, 0, 2, 0, 0, 0, 0.0),
			"M3" to c(3, 0, 0, 0, 0, 0, 180.0), "S3" to c(3, 3, -3, 0, 0, 0, 0.0),
			"MN4" to c(4, -1, 0, 1, 0, 0, 0.0), "N4" to c(4, -2, 0, 2, 0, 0, 0.0),
			"M4" to c(4, 0, 0, 0, 0, 0, 0.0), "MS4" to c(4, 2, -2, 0, 0, 0, 0.0),
			"S4" to c(4, 4, -4, 0, 0, 0, 0.0), "M6" to c(6, 0, 0, 0, 0, 0, 0.0),
			"M8" to c(8, 0, 0, 0, 0, 0, 0.0)
		)
	}
}

class TideExtreme(val timeMillis: Long, val height: Double, val high: Boolean)

/** State of the tide at one moment: height, direction and the high or low waters around it. */
class TidePhase(val timeMillis: Long, val height: Double, val rising: Boolean,
                val previous: TideExtreme?, val next: TideExtreme?) {

	/** Tide clock hand, degrees clockwise from the top: 0 at high water, 180 at low water. */
	fun clockAngle(): Float {
		val prev = previous ?: return if (rising) 270f else 90f
		val nxt = next ?: return if (rising) 270f else 90f
		val fraction = ((timeMillis - prev.timeMillis).toDouble() / (nxt.timeMillis - prev.timeMillis)).coerceIn(0.0, 1.0)
		val start = if (prev.high) 0.0 else 180.0
		return ((start + 180.0 * fraction) % 360.0).toFloat()
	}
}
