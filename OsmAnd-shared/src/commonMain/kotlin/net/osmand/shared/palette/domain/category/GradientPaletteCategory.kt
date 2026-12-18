package net.osmand.shared.palette.domain.category

import net.osmand.shared.gpx.filters.MeasureUnitType
import net.osmand.shared.palette.domain.GradientRangeType
import net.osmand.shared.palette.domain.filetype.GradientFileType

enum class GradientPaletteCategory(
	override val id: String,
	override val nameResId: String,
	val measureUnitType: MeasureUnitType, // Logic for formatting values in UI
	override val editable: Boolean = false
) : PaletteCategory {

	// --- Track / Route Data (Prefix: route_*) ---

	SPEED(
		id = "speed",
		nameResId = "shared_string_speed",
		measureUnitType = MeasureUnitType.SPEED,
		editable = true
	),

	MAX_SPEED(
		id = "maxspeed",
		nameResId = "shared_string_max_speed",
		measureUnitType = MeasureUnitType.SPEED
	),

	ALTITUDE(
		id = "altitude",
		nameResId = "altitude",
		measureUnitType = MeasureUnitType.ALTITUDE,
		editable = true
	),

	SLOPE(
		id = "slope",
		nameResId = "shared_string_slope",
		measureUnitType = MeasureUnitType.NONE,
		editable = true
	),

	/** Values recorded with the points (sensors, OBD): a palette is named by the attribute ([pointValuePaletteName]). */
	POINT_VALUE(
		id = "point_value",
		nameResId = "shared_string_value",
		measureUnitType = MeasureUnitType.NONE
	),

	// --- Terrain / Map Data ---

	TERRAIN_ALTITUDE(
		id = "HEIGHT",
		nameResId = "shared_string_height",
		measureUnitType = MeasureUnitType.ALTITUDE,
		editable = true
	),

	TERRAIN_SLOPE(
		id = "SLOPE",
		nameResId = "shared_string_slope",
		measureUnitType = MeasureUnitType.NONE,
		editable = true
	),

	TERRAIN_HILLSHADE(
		id = "HILLSHADE",
		nameResId = "shared_string_hillshade",
		measureUnitType = MeasureUnitType.NONE
	),

	// --- Weather (Prefix: weather_*) ---

	WEATHER(
		id = "weather",
		nameResId = "shared_string_weather",
		measureUnitType = MeasureUnitType.NONE
	);

	fun isTerrainRelated() = this in setOf(TERRAIN_ALTITUDE, TERRAIN_SLOPE, TERRAIN_HILLSHADE)

	fun isSupportDifferentRangeTypes(): Boolean {
		return GradientFileType.valuesOf(this)
			.map { it.rangeType }
			.distinct()
			.size > 1
	}

	/**
	 * Returns the default file type for this category.
	 * Usually maps to the first defined type in GradientFileType (typically FIXED).
	 */
	fun getFileType(): GradientFileType {
		return GradientFileType.valuesOf(this)[0]
	}

	fun getFileType(rangeType: GradientRangeType): GradientFileType? {
		return GradientFileType.valuesOf(this)
			.find { it.rangeType == rangeType }
	}

	fun getSupportedRangeTypes(): List<GradientRangeType> {
		return GradientFileType.valuesOf(this)
			.map { it.rangeType }
			.distinct()
			.sortedBy { it.ordinal }
	}

	companion object {
		private val map = entries.associateBy(GradientPaletteCategory::id)

		fun fromKey(key: String) = map[key]

		/** The palette of a point value tag, e.g. "gpxtpx:hr" -> "hr" (file route_value_hr.txt). */
		fun pointValuePaletteName(tag: String): String = tag.substringAfterLast(':')
	}
}