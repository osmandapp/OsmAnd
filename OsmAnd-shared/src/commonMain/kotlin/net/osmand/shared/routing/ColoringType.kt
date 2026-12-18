package net.osmand.shared.routing

import net.osmand.shared.gpx.ColoringPurpose
import net.osmand.shared.gpx.GradientScaleType

enum class ColoringType(val id: String, val titleId: String, val iconId: String) {
	// For route only
	DEFAULT("default", "map_widget_renderer", "ic_action_map_style"),
	CUSTOM_COLOR("custom_color", "shared_string_custom", "ic_action_settings"),
	// For gpx track only
	TRACK_SOLID("solid", "track_coloring_solid", "ic_action_circle"),
	SPEED("speed", "shared_string_speed", "ic_action_speed"),
	// For both route and gpx file
	ALTITUDE("altitude", "altitude", "ic_action_hillshade_dark"),
	SLOPE("slope", "shared_string_slope", "ic_action_altitude_ascent"),
	ATTRIBUTE("attribute", "attribute", "ic_action_hillshade_dark"),
	// For gpx track only: a value recorded with the points (sensors, OBD), named POINT_VALUE_PREFIX + its tag
	POINT_VALUE("point_value", "shared_string_value", "ic_action_sensor_heart_rate_outlined");

	companion object {
		val ROUTE_TYPES = arrayOf(DEFAULT, CUSTOM_COLOR, ALTITUDE, SLOPE, ATTRIBUTE)
		val TRACK_TYPES = arrayOf(TRACK_SOLID, SPEED, ALTITUDE, SLOPE, ATTRIBUTE, POINT_VALUE)

		const val POINT_VALUE_PREFIX = "point_value_"

		/** The attribute part of a coloring type name: a route info attribute or a point value, null for the rest. */
		fun getRouteInfoAttribute(name: String?): String? {
			return if (isRouteInfoAttributeName(name) || isPointValueName(name)) name else null
		}

		private fun isRouteInfoAttributeName(name: String?): Boolean {
			return !name.isNullOrEmpty() && (name.startsWith(RouteStatisticsHelper.ROUTE_INFO_PREFIX) || name.startsWith(RouteStatisticsHelper.OLD_ROUTE_INFO_PREFIX))
		}

		private fun isPointValueName(name: String?): Boolean {
			return !name.isNullOrEmpty() && name.startsWith(POINT_VALUE_PREFIX) && name.length > POINT_VALUE_PREFIX.length
		}

		/** The coloring type name of a point value with [tag], as [net.osmand.shared.gpx.PointAttributes] keeps it. */
		fun getPointValueName(tag: String): String = POINT_VALUE_PREFIX + tag

		/** The tag of a point value from its coloring type name, null for other types. */
		fun getPointValueTag(name: String?): String? {
			return if (isPointValueName(name)) name!!.substring(POINT_VALUE_PREFIX.length) else null
		}

		fun valueOfId(id: String): ColoringType? {
			if (isRouteInfoAttributeName(id)) {
				return ATTRIBUTE
			}
			if (isPointValueName(id)) {
				return POINT_VALUE
			}
			return entries.find { it.id.equals(id, ignoreCase = true) }
		}

		fun valueOf(scaleType: GradientScaleType?): ColoringType? {
			return when (scaleType) {
				GradientScaleType.SPEED -> SPEED
				GradientScaleType.ALTITUDE -> ALTITUDE
				GradientScaleType.SLOPE -> SLOPE
				GradientScaleType.POINT_VALUE -> POINT_VALUE
				else -> null
			}
		}

		fun requireValueOf(purpose: ColoringPurpose, name: String? = null): ColoringType {
			val defaultValue = if (purpose == ColoringPurpose.ROUTE_LINE) DEFAULT else TRACK_SOLID
			return valueOf(purpose, name, defaultValue)
		}

		fun valueOf(purpose: ColoringPurpose, name: String?, defaultValue: ColoringType): ColoringType {
			return valueOf(purpose, name) ?: defaultValue
		}

		fun valueOf(purpose: ColoringPurpose, name: String?): ColoringType? {
			if (isRouteInfoAttributeName(name)) {
				return ATTRIBUTE
			}
			if (isPointValueName(name)) {
				return if (valuesOf(purpose).contains(POINT_VALUE)) POINT_VALUE else null
			}
			for (coloringType in valuesOf(purpose)) {
				if (coloringType.id.equals(name, ignoreCase = true) && !coloringType.hasAttribute()) {
					return coloringType
				}
			}
			return null
		}

		fun valuesOf(purpose: ColoringPurpose): Array<ColoringType> {
			return if (purpose == ColoringPurpose.TRACK) TRACK_TYPES else ROUTE_TYPES
		}

		fun valueOf(type: Gpx3DWallColorType?): ColoringType? {
			return when (type) {
				Gpx3DWallColorType.SPEED -> SPEED
				Gpx3DWallColorType.ALTITUDE -> return ALTITUDE
				Gpx3DWallColorType.SLOPE -> return SLOPE
				Gpx3DWallColorType.SOLID -> return TRACK_SOLID
				else -> return null
			}
		}

		fun isColorTypeInPurpose(
			type: ColoringType,
			purpose: ColoringPurpose): Boolean {
			return ColoringType.valuesOf(purpose).contains(type)
		}
	}

	fun getName(routeInfoAttribute: String?): String? {
		return if (!hasAttribute()) {
			id
		} else {
			if (routeInfoAttribute.isNullOrEmpty()) null else routeInfoAttribute
		}
	}

	fun isDefault(): Boolean = this == DEFAULT

	fun isCustomColor(): Boolean = this == CUSTOM_COLOR

	fun isTrackSolid(): Boolean = this == TRACK_SOLID

	fun isSolidSingleColor(): Boolean = isDefault() || isCustomColor() || isTrackSolid()

	fun isGradient(): Boolean = this == SPEED || this == ALTITUDE || this == SLOPE || this == POINT_VALUE

	fun isRouteInfoAttribute(): Boolean = this == ATTRIBUTE

	fun isPointValue(): Boolean = this == POINT_VALUE

	/** The type is one of many by an attribute name: a route info attribute or a point value. */
	fun hasAttribute(): Boolean = isRouteInfoAttribute() || isPointValue()

	fun toGradientScaleType(): GradientScaleType? {
		return when (this) {
			SPEED -> GradientScaleType.SPEED
			ALTITUDE -> GradientScaleType.ALTITUDE
			SLOPE -> GradientScaleType.SLOPE
			POINT_VALUE -> GradientScaleType.POINT_VALUE
			else -> null
		}
	}

	open fun toColorizationType(): RouteColorize.ColorizationType? {
		return when(this){
			SPEED -> RouteColorize.ColorizationType.SPEED
			ALTITUDE -> RouteColorize.ColorizationType.ELEVATION
			SLOPE -> RouteColorize.ColorizationType.SLOPE
			POINT_VALUE -> RouteColorize.ColorizationType.POINT_VALUE
			else -> null
		}
	}
}

object RouteStatisticsHelper {
	const val ROUTE_INFO_PREFIX = "route_info_"
	const val OLD_ROUTE_INFO_PREFIX = "routeInfo_"
}
