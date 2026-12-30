package net.osmand.plus.routepreparationmenu

import androidx.annotation.StringRes
import net.osmand.plus.R

enum class PreferredTerrain(
	val parameterId: String?,
	@param:StringRes val titleId: Int,
	@param:StringRes val descriptionId: Int
) {
	NO_PREFERENCE(null, R.string.routing_attr_difficulty_preference_no_preference_name, R.string.preferred_terrain_no_preference_descr),
	FLAT("relief_smoothness_factor_more_plains", R.string.routing_attr_relief_smoothness_factor_more_plains_name, R.string.preferred_terrain_flat_descr),
	LESS_HILLY("relief_smoothness_factor_plains", R.string.routing_attr_relief_smoothness_factor_plains_name, R.string.preferred_terrain_less_hilly_descr),
	HILLY("relief_smoothness_factor_hills", R.string.routing_attr_relief_smoothness_factor_hills_name, R.string.preferred_terrain_hilly_descr)
}
