package net.osmand.plus.plugins.mapillary

import androidx.annotation.ColorRes
import net.osmand.plus.R
import net.osmand.plus.plugins.mapillary.MapillaryImage.CAPTURED_AT_KEY
import net.osmand.plus.plugins.mapillary.MapillaryImage.IS_PANORAMIC_KEY
import java.util.Objects

/**
 * Snapshot of the Mapillary date filter: the main range and up to two split ranges,
 * each drawn in its own color. Used by both the Canvas layer and the OpenGL tiles provider,
 * so a snapshot is taken once per drawn tile instead of reading preferences per geometry.
 */
class MapillaryDateRanges(plugin: MapillaryPlugin) {

	private val usePrimaryFilter = plugin.USE_MAPILLARY_FILTER.get()
	private val storedMainFrom = plugin.MAPILLARY_FILTER_MAIN_SPLIT_FROM_DATE.get()
	private val storedMainTo = plugin.MAPILLARY_FILTER_MAIN_SPLIT_TO_DATE.get()

	// Filters saved (or exported) before the splits were added have only the From/To dates.
	private val hasStoredMainRange = storedMainFrom != 0L || storedMainTo != 0L
	private val mainFrom = if (hasStoredMainRange) storedMainFrom else plugin.MAPILLARY_FILTER_FROM_DATE.get()
	private val mainTo = if (hasStoredMainRange) storedMainTo else plugin.MAPILLARY_FILTER_TO_DATE.get()

	private val firstSplitActive = plugin.MAPILLARY_FILTER_SPLIT_FIRST.get()
	private val firstSplitFrom = plugin.MAPILLARY_FILTER_FIRST_SPLIT_FROM_DATE.get()
	private val firstSplitTo = plugin.MAPILLARY_FILTER_FIRST_SPLIT_TO_DATE.get()

	private val secondSplitActive = plugin.MAPILLARY_FILTER_SPLIT_SECOND.get()
	private val secondSplitFrom = plugin.MAPILLARY_FILTER_SECOND_SPLIT_FROM_DATE.get()
	private val secondSplitTo = plugin.MAPILLARY_FILTER_SECOND_SPLIT_TO_DATE.get()

	private val panoOnly = plugin.MAPILLARY_FILTER_PANO.get()

	private val hasMainRange = mainFrom != 0L || mainTo != 0L
	private val hasFirstSplit = firstSplitActive && (firstSplitFrom != 0L || firstSplitTo != 0L)
	private val hasSecondSplit = secondSplitActive && (secondSplitFrom != 0L || secondSplitTo != 0L)

	/**
	 * Changes whenever anything that affects drawing changes; cached tiles must be dropped then.
	 */
	val key: Long = Objects.hash(usePrimaryFilter, mainFrom, mainTo,
		firstSplitActive, firstSplitFrom, firstSplitTo,
		secondSplitActive, secondSplitFrom, secondSplitTo, panoOnly).toLong()

	/**
	 * Returns [MAIN_RANGE], [FIRST_SPLIT] or [SECOND_SPLIT] for the image or sequence described
	 * by vector tile [userData], or [HIDDEN] when it is filtered out.
	 */
	fun getRangeIndex(userData: Any?): Int {
		val data = userData as? Map<*, *> ?: return HIDDEN
		val capturedAt = (data[CAPTURED_AT_KEY] as? Number)?.toLong() ?: return HIDDEN

		if (panoOnly && data[IS_PANORAMIC_KEY] != true) {
			return HIDDEN
		}
		if ((hasMainRange || !hasFirstSplit && !hasSecondSplit || !usePrimaryFilter)
			&& matches(capturedAt, mainFrom, mainTo)) {
			return MAIN_RANGE
		}
		if (hasFirstSplit && matches(capturedAt, firstSplitFrom, firstSplitTo)) {
			return FIRST_SPLIT
		}
		if (hasSecondSplit && matches(capturedAt, secondSplitFrom, secondSplitTo)) {
			return SECOND_SPLIT
		}
		return if (!usePrimaryFilter && !hasFirstSplit && !hasSecondSplit) MAIN_RANGE else HIDDEN
	}

	private fun matches(capturedAt: Long, from: Long, to: Long): Boolean {
		return (from == 0L || capturedAt >= from) && (to == 0L || capturedAt <= to)
	}

	companion object {
		const val HIDDEN = -1
		const val MAIN_RANGE = 0
		const val FIRST_SPLIT = 1
		const val SECOND_SPLIT = 2

		/** Bottom to top, so the main (newest) range stays visible above the splits. */
		@JvmField
		val DRAW_ORDER = intArrayOf(SECOND_SPLIT, FIRST_SPLIT, MAIN_RANGE)

		/** Indexed by range index. */
		@JvmField
		@ColorRes
		val RANGE_COLORS = intArrayOf(
			R.color.mapillary_layer_green_color,
			R.color.mapillary_layer_yellow_color,
			R.color.mapillary_layer_red_color
		)
	}
}
