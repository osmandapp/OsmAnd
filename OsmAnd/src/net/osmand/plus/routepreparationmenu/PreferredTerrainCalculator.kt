package net.osmand.plus.routepreparationmenu

import net.osmand.Location
import net.osmand.plus.OsmandApplication
import net.osmand.plus.routing.RouteCalculationParams
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.RouteProvider
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.track.helpers.GpxUiHelper
import net.osmand.router.RouteCalculationProgress
import net.osmand.shared.gpx.GpxFile
import net.osmand.shared.gpx.GpxTrackAnalysis
import java.util.EnumMap
import java.util.concurrent.Executors

class PreferredTerrainCalculator(
	private val app: OsmandApplication,
	private val mode: ApplicationMode,
	private val terrainSettings: PreferredTerrainSettings,
	private val onUpdate: () -> Unit
) {

	class TerrainRoute(val result: RouteCalculationResult, val gpxFile: GpxFile, val analysis: GpxTrackAnalysis)

	val routes: MutableMap<PreferredTerrain, TerrainRoute> = EnumMap(PreferredTerrain::class.java)
	val failed: MutableSet<PreferredTerrain> = HashSet()
	var calculating: PreferredTerrain? = null
		private set
	var preferred: PreferredTerrain? = null

	private val routeProvider = RouteProvider()
	private val executor = Executors.newSingleThreadExecutor()
	private val calculatedTerrain = terrainSettings.getSelected()
	private val calculatedRoute = app.routingHelper.route
	private var progress: RouteCalculationProgress? = null
	private var stopped = false

	fun start() = calculateNext()

	fun stop() {
		stopped = true
		progress?.isCancelled = true
		executor.shutdown()
	}

	private fun calculateNext() {
		val order = listOf(calculatedTerrain) + listOfNotNull(preferred) + PreferredTerrain.entries
		val terrain = order.firstOrNull { it !in routes && it !in failed }
		calculating = terrain
		onUpdate()
		if (terrain == null) {
			return
		}
		val params = if (terrain == calculatedTerrain) null else createParams(terrain)
		progress = params?.calculationProgress
		executor.execute {
			val result = if (params == null) calculatedRoute else routeProvider.calculateRouteImpl(params)
			val route = if (result.isCalculated) createTerrainRoute(result) else null
			app.runInUIThread {
				if (!stopped) {
					if (route != null) {
						routes[terrain] = route
					} else {
						failed.add(terrain)
					}
					calculateNext()
				}
			}
		}
	}

	private fun createParams(terrain: PreferredTerrain) = RouteCalculationParams().apply {
		start = getStart()
		end = app.routingHelper.finalLocation
		intermediates = app.routingHelper.intermediatePoints
		leftSide = app.settings.DRIVING_REGION.get().leftHandDriving
		fast = app.settings.FAST_ROUTE_MODE.getModeValue(this@PreferredTerrainCalculator.mode)
		mode = this@PreferredTerrainCalculator.mode
		ctx = app
		calculationProgress = RouteCalculationProgress()
		customRoutingParameters = terrainSettings.getRoutingParameters(terrain)
	}

	private fun getStart(): Location {
		val point = app.targetPointsHelper.pointToStart ?: return calculatedRoute.immutableAllLocations.first()
		return Location("", point.latitude, point.longitude)
	}

	private fun createTerrainRoute(result: RouteCalculationResult): TerrainRoute {
		val gpxFile = GpxUiHelper.makeGpxFromRoute(result, app)
		return TerrainRoute(result, gpxFile, gpxFile.getAnalysis(0))
	}
}
