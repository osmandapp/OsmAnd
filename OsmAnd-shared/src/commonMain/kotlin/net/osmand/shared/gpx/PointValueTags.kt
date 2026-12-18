package net.osmand.shared.gpx

import net.osmand.shared.gpx.primitives.WptPt

/**
 * Finds the values a track carries with its points under tags the app has no code for
 * (a new OBD value, a value of another app's sensor) and keeps them in [PointAttributes] by tag,
 * so charts and track coloring can use them like the known ones.
 *
 * A tag is numeric when nearly all of its values are numbers, otherwise discrete (text values).
 */
class PointValueTags {

	private val numberCounts = HashMap<String, Int>()
	private val textCounts = HashMap<String, Int>()

	/** Tags of numeric values, in the order they were first met. */
	val numericTags: List<String>
		get() = numberCounts.keys.filter { isNumeric(it) }

	/** Tags of text values, e.g. a mode or a state; not shown yet. */
	val discreteTags: List<String>
		get() = (numberCounts.keys + textCounts.keys).filter { !isNumeric(it) }

	fun isNumeric(tag: String): Boolean {
		val numbers = numberCounts[tag] ?: return false
		val texts = textCounts[tag] ?: 0
		return numbers >= MIN_VALUES && numbers >= NUMERIC_SHARE * (numbers + texts)
	}

	internal fun onPoint(analysis: GpxTrackAnalysis, point: WptPt, attributes: PointAttributes) {
		val extensions = point.getExtensionsToRead()
		val deferred = point.getDeferredExtensionsToRead()
		if (extensions.isNotEmpty()) {
			onValues(analysis, extensions, attributes, null)
		}
		if (deferred.isNotEmpty()) {
			onValues(analysis, deferred, attributes, extensions)
		}
	}

	private fun onValues(
		analysis: GpxTrackAnalysis, values: Map<String, String>,
		attributes: PointAttributes, skip: Map<String, String>?
	) {
		for ((tag, text) in values) {
			if (PointAttributes.isKnownTag(tag) || tag in SERVICE_TAGS || skip?.containsKey(tag) == true) {
				continue
			}
			val value = text.trim().toFloatOrNull()
			if (value != null && value.isFinite()) {
				if (analysis.collectPointData) {
					attributes.setAttributeValue(tag, value)
				}
				val count = (numberCounts[tag] ?: 0) + 1
				numberCounts[tag] = count
				if (count == MIN_VALUES && !analysis.hasData(tag)) {
					analysis.setHasData(tag, true)
				}
			} else {
				textCounts[tag] = (textCounts[tag] ?: 0) + 1
			}
		}
	}

	companion object {
		private const val MIN_VALUES = 2
		private const val NUMERIC_SHARE = 0.95

		/** Point extensions that are not measured values. */
		private val SERVICE_TAGS = setOf(
			GpxUtilities.POINT_SPEED, GpxUtilities.POINT_HEADING, GpxUtilities.POINT_BEARING, "course",
			GpxUtilities.OFFSET_EXTENSION, "hdop", "vdop", "pdop", "sat", "fix", "accuracy",
			"trkpt_idx", "color", "icon", "background", "address", "profile"
		)
	}
}
