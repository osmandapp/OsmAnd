package net.osmand.plus.routing

import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.ValueHolder
import net.osmand.router.RouteCalculationProgress
import java.util.concurrent.Executors

class AlternativeRoutes(private val routingHelper: RoutingHelper) : IRouteInformationListener {

	private val app = routingHelper.application
	private val routeProvider = RouteProvider()
	private val executor = Executors.newSingleThreadExecutor()
	private var progress: RouteCalculationProgress? = null

	var routes: List<RouteCalculationResult> = emptyList()
		private set
	var onRoutesChanged: Runnable? = null

	fun isRoutePreparation(): Boolean = routingHelper.isRoutePlanningMode && !routingHelper.isFollowingMode
			&& !routingHelper.isPublicTransportMode && routingHelper.route.routeService == RouteService.OSMAND

	fun select(route: RouteCalculationResult) {
		if (route !== routingHelper.route && routes.any { it === route }) {
			routingHelper.selectRoute(route)
		}
	}

	override fun newRouteIsCalculated(newRoute: Boolean, showToast: ValueHolder<Boolean>?) {
		val route = routingHelper.route
		if (routes.none { it === route }) {
			clear()
			if (canCalculate(route)) {
				calculate(route)
			}
		}
	}

	override fun routeWasCancelled() = clear()

	override fun routeWasFinished() = clear()

	private fun clear() {
		progress?.isCancelled = true
		progress = null
		routes = emptyList()
	}

	private fun canCalculate(route: RouteCalculationResult): Boolean {
		val mode = routingHelper.appMode
		return route.isCalculated && !route.isInitialCalculation && isRoutePreparation()
				&& routingHelper.currentGPXRoute == null
				&& routingHelper.intermediatePoints.isNullOrEmpty()
				&& app.settings.ROUTE_CALCULATION_METHOD.getModeValue(mode).isFastRoutingPossible(mode)
	}

	private fun calculate(route: RouteCalculationResult) {
		val params = createParams(route)
		val currentProgress = params.calculationProgress
		progress = currentProgress
		executor.execute {
			if (!currentProgress.isCancelled) {
				val time = System.currentTimeMillis()
				routeProvider.calculateRouteImpl(params)
				LOG.info("Alternative routes: ${params.alternativeRoutes.size} in ${System.currentTimeMillis() - time} ms")
				app.runInUIThread {
					if (!currentProgress.isCancelled && routingHelper.route === route && params.alternativeRoutes.isNotEmpty()) {
						routes = listOf(route) + params.alternativeRoutes
						onRoutesChanged?.run()
					}
				}
			}
		}
	}

	private fun createParams(route: RouteCalculationResult) = RouteCalculationParams().apply {
		start = getStart(route)
		end = routingHelper.finalLocation
		mode = routingHelper.appMode
		ctx = app
		RoutingHelper.applyApplicationSettings(this, app.settings, mode)
		calculationProgress = RouteCalculationProgress()
		alternativesCount = MAX_ALTERNATIVES
	}

	private fun getStart(route: RouteCalculationResult): Location {
		val point = app.targetPointsHelper.pointToStart ?: return Location(route.immutableAllLocations.first())
		return Location("", point.latitude, point.longitude)
	}

	companion object {
		private val LOG = PlatformUtil.getLog(AlternativeRoutes::class.java)
		private const val MAX_ALTERNATIVES = 2
	}
}
