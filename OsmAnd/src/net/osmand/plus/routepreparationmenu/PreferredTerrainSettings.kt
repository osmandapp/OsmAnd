package net.osmand.plus.routepreparationmenu

import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.RoutingHelperUtils
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.router.GeneralRouter
import net.osmand.router.GeneralRouter.USE_HEIGHT_OBSTACLES

class PreferredTerrainSettings(private val app: OsmandApplication, private val mode: ApplicationMode) {

	private val router: GeneralRouter? = app.getRouter(mode)
	private val parameters = router?.let { RoutingHelperUtils.getParametersForDerivedProfile(mode, it) } ?: emptyMap()

	fun isAvailable(): Boolean = USE_HEIGHT_OBSTACLES in parameters
			&& PreferredTerrain.entries.all { it.parameterId == null || it.parameterId in parameters }

	fun getSelected(): PreferredTerrain {
		if (!isEnabled(USE_HEIGHT_OBSTACLES)) {
			return PreferredTerrain.NO_PREFERENCE
		}
		return PreferredTerrain.entries.firstOrNull { it.parameterId != null && isEnabled(it.parameterId) }
			?: PreferredTerrain.LESS_HILLY
	}

	fun getRoutingParameters(terrain: PreferredTerrain): Map<String, Boolean> {
		if (terrain.parameterId == null) {
			return mapOf(USE_HEIGHT_OBSTACLES to false)
		}
		return PreferredTerrain.entries.mapNotNull { it.parameterId }.associateWith { it == terrain.parameterId } +
				(USE_HEIGHT_OBSTACLES to true)
	}

	fun save(terrain: PreferredTerrain) {
		getRoutingParameters(terrain).forEach { (id, enabled) -> getPreference(id).setModeValue(mode, enabled) }
		app.routingHelper.onSettingsChanged(mode)
	}

	fun getEqualFlatDistance(terrain: PreferredTerrain, distance: Double, inclinePercent: Int): Double {
		val terrainRouter = router
		if (terrain.parameterId == null || terrainRouter == null) {
			return distance
		}
		val penalty = terrainRouter.build(mapOf(USE_HEIGHT_OBSTACLES to "true", terrain.parameterId to "true"))
			.getHeightObstaclePenalty(inclinePercent)
		return distance + penalty * distance * inclinePercent / 100 * mode.defaultSpeed
	}

	private fun isEnabled(id: String): Boolean = getPreference(id).getModeValue(mode)

	private fun getPreference(id: String) =
		app.settings.getCustomRoutingBooleanProperty(id, parameters[id]?.defaultBoolean ?: false)
}
