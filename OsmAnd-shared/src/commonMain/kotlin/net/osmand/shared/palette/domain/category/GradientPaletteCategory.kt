package net.osmand.shared.palette.domain.category

import net.osmand.shared.gpx.filters.MeasureUnitType
import net.osmand.shared.palette.domain.GradientRangeType
import net.osmand.shared.palette.domain.PaletteConstants
import net.osmand.shared.palette.domain.PaletteItem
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

		/** The palette name of a point value tag, e.g. "gpxtpx:hr" -> "hr" (file route_value_hr.txt). */
		fun pointValuePaletteName(tag: String): String = tag.substringAfterLast(':')

		/** Whether [paletteId] is a palette of the point value [tag]: "hr", "hr_zones" for heart rate. */
		fun isPointValuePalette(paletteId: String, tag: String): Boolean {
			val name = pointValuePaletteName(tag)
			return paletteId == name || paletteId.startsWith(name + "_")
		}

		/**
		 * Palettes offered for the point value [tag]: its own ones if it has any (heart rate zones),
		 * else the default one, which colors by the same groups as the chart.
		 */
		fun pointValuePalettes(items: List<PaletteItem>, tag: String): List<PaletteItem> {
			val own = items.filter { isPointValuePalette(it.id, tag) }
			return own.ifEmpty { items.filter { it.id == PaletteConstants.DEFAULT_NAME } }
		}

		/** The palette to color the point value [tag] with: the chosen one if it is of this value, else its first own one; null - by groups. */
		fun pointValuePalette(items: List<PaletteItem>, tag: String, chosen: String?): PaletteItem.Gradient? {
			val own = items.filterIsInstance<PaletteItem.Gradient>().filter { isPointValuePalette(it.id, tag) }
			return own.firstOrNull { it.id == chosen } ?: own.firstOrNull()
		}
	}
}