package net.osmand.plus.views.layers

import android.graphics.Color
import androidx.annotation.ColorInt
import androidx.core.graphics.ColorUtils
import kotlin.math.cbrt
import kotlin.math.pow
import kotlin.math.sqrt

class RouteLineColors(@ColorInt routeLineColor: Int, nightMode: Boolean) {

	@ColorInt
	val selected: Int = ColorUtils.setAlphaComponent(routeLineColor, 255)

	@ColorInt
	val selectedCasing: Int

	@ColorInt
	val alternative: Int

	@ColorInt
	val alternativeCasing: Int

	init {
		val background = if (nightMode) 0xFF121926.toInt() else 0xFFEBE7E4.toInt()
		val casing = if (nightMode) 0xFF0B0F18.toInt() else Color.WHITE
		selectedCasing = when {
			ColorUtils.calculateContrast(casing, selected) >= MIN_CASING_CONTRAST -> casing
			nightMode -> 0xFFCFD6E3.toInt()
			else -> mix(selected, Color.BLACK, 0.5)
		}
		var share = 0.5
		while (share > 0.1 && distance(mix(selected, background, share), background) < MIN_BACKGROUND_DISTANCE) {
			share -= 0.05
		}
		alternative = mix(selected, background, maxOf(share, 0.1))
		val alternativeOutline = mix(selected, background, 0.15)
		alternativeCasing = if (distance(alternativeOutline, alternative) < MIN_OUTLINE_DISTANCE)
			mix(selected, Color.BLACK, 0.5) else alternativeOutline
	}

	private fun mix(@ColorInt first: Int, @ColorInt second: Int, share: Double): Int {
		val a = toOkLab(first)
		val b = toOkLab(second)
		return fromOkLab(DoubleArray(3) { (1 - share) * a[it] + share * b[it] })
	}

	private fun distance(@ColorInt first: Int, @ColorInt second: Int): Double {
		val a = toOkLab(first)
		val b = toOkLab(second)
		return sqrt((0..2).sumOf { (a[it] - b[it]).pow(2) })
	}

	private fun toOkLab(@ColorInt color: Int): DoubleArray {
		val r = toLinear(Color.red(color))
		val g = toLinear(Color.green(color))
		val b = toLinear(Color.blue(color))
		val l = cbrt(0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b)
		val m = cbrt(0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b)
		val s = cbrt(0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b)
		return doubleArrayOf(
			0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s,
			1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s,
			0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s)
	}

	@ColorInt
	private fun fromOkLab(lab: DoubleArray): Int {
		val l = (lab[0] + 0.3963377774 * lab[1] + 0.2158037573 * lab[2]).pow(3)
		val m = (lab[0] - 0.1055613458 * lab[1] - 0.0638541728 * lab[2]).pow(3)
		val s = (lab[0] - 0.0894841775 * lab[1] - 1.2914855480 * lab[2]).pow(3)
		return Color.rgb(
			fromLinear(4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s),
			fromLinear(-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s),
			fromLinear(-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s))
	}

	private fun toLinear(channel: Int): Double {
		val c = channel / 255.0
		return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
	}

	private fun fromLinear(value: Double): Int {
		val c = if (value <= 0.0031308) 12.92 * value else 1.055 * value.pow(1 / 2.4) - 0.055
		return Math.round(c.coerceIn(0.0, 1.0) * 255).toInt()
	}

	companion object {
		private const val MIN_CASING_CONTRAST = 1.8
		private const val MIN_BACKGROUND_DISTANCE = 0.12
		private const val MIN_OUTLINE_DISTANCE = 0.1
	}
}
