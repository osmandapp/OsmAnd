package net.osmand.plus.routing

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.data.TransportStop
import net.osmand.plus.OsmandApplication
import net.osmand.router.TransportRoutePlanner.TransportRouteResultSegment
import net.osmand.router.TransportRouteResult
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class TransportRouteProgress(
	private val app: OsmandApplication,
	private val transportRoutingHelper: TransportRoutingHelper,
	val route: TransportRouteResult,
	startLocation: LatLon,
	endLocation: LatLon
) {

	companion object {
		private const val AWAY_DISTANCE_M = 300.0
		private const val AWAY_TIME_MS = 120_000L
		private const val AWAY_MAX_FIX_GAP_MS = 30_000L
		private const val BRANCH_TOLERANCE_M = 25.0
		private const val BRANCH_WINDOW_M = 150.0
		private const val BACKWARD_PENALTY = 3
		private const val BACKWARD_NOISE_M = 50.0
		private const val BACKWARD_WEIGHT = 0.25
		private const val STOP_LEFT_DISTANCE_M = 30.0
		private const val BOARDED_DISTANCE_M = 60.0
		private const val EXIT_ALERT_DISTANCE_M = 200.0
		private const val EXIT_ALERTS_MIN_INTERVAL_M = 200.0
		private val EXIT_ALERT_PATTERN = longArrayOf(0, 400, 200, 400)
	}

	private class Leg(val segment: TransportRouteResultSegment?, val segmentIndex: Int) {
		var start = 0.0
		var end = 0.0
		var stops = DoubleArray(0)
	}

	private class Projection(val distanceToRoute: Double, val position: Double)

	private val points = ArrayList<LatLon>()
	private val positions = ArrayList<Double>()
	private val legs = ArrayList<Leg>()
	private val departureAlertedLegs = HashSet<Leg>()
	private val exitAlertedLegs = HashSet<Leg>()

	private var position = 0.0
	private var leg: Leg
	private var awaySince = 0L
	private var lastFixTime = 0L

	var hasPosition = false
		private set
	var isAwayFromRoute = false
		private set
	var nextStopIndex = 0
		private set

	val segmentIndex: Int
		get() = leg.segmentIndex

	val nextStop: TransportStop?
		get() = route.segments.getOrNull(segmentIndex)?.travelStops?.getOrNull(nextStopIndex)

	val isBoarding: Boolean
		get() = nextStop != null && nextStopIndex == 0

	val stopsToExit: Int
		get() = route.segments.getOrNull(segmentIndex)?.let { it.travelStops.size - 1 - nextStopIndex } ?: 0

	val stopsToGo: Int
		get() = if (isRiding) stopsToExit + 1 else 0

	val isRiding: Boolean
		get() = leg.segment != null && !isBoarding

	val distanceToExit: Double
		get() = max(0.0, leg.end - position)

	init {
		var from = startLocation
		var previous: TransportRouteResultSegment? = null
		route.segments.forEachIndexed { index, segment ->
			addWalk(previous, segment, from, segment.getStart().location, index)
			addRide(segment, index)
			from = segment.getEnd().location
			previous = segment
		}
		addWalk(previous, null, from, endLocation, route.segments.size)
		leg = legs.first()
	}

	private fun addWalk(
		previous: TransportRouteResultSegment?, next: TransportRouteResultSegment?,
		from: LatLon, to: LatLon, segmentIndex: Int
	) {
		val walk = transportRoutingHelper.getWalkingRouteSegment(previous, next)
		val locations = walk?.routeLocations?.map { LatLon(it.latitude, it.longitude) }.orEmpty()
		addLeg(Leg(null, segmentIndex), locations.ifEmpty { listOf(from, to) })
	}

	private fun addRide(segment: TransportRouteResultSegment, segmentIndex: Int) {
		val nodes = segment.nodes.map { LatLon(it.latitude, it.longitude) }
		val stops = segment.travelStops
		val ride = Leg(segment, segmentIndex)
		val first = points.size
		addLeg(ride, nodes.ifEmpty { stops.map { it.location } })

		var minPosition = ride.start
		ride.stops = DoubleArray(stops.size) { i ->
			when (i) {
				0 -> ride.start
				stops.size - 1 -> ride.end
				else -> {
					val projections = project(stops[i].location, first, points.size - 1)
						.filter { it.position >= minPosition }
					val nearest = projections.minOfOrNull { it.distanceToRoute } ?: 0.0
					projections.firstOrNull { it.distanceToRoute <= nearest + BRANCH_TOLERANCE_M }
						?.let { branch -> nearestInWindow(projections, branch.position).position }
						?: minPosition
				}
			}.also { minPosition = it }
		}
	}

	private fun addLeg(leg: Leg, locations: List<LatLon>) {
		locations.forEachIndexed { i, location ->
			val last = points.lastOrNull()
			positions.add(if (last == null) 0.0 else positions.last() + MapUtils.getDistance(last, location))
			points.add(location)
			if (i == 0) {
				leg.start = positions.last()
			}
		}
		leg.end = positions.last()
		legs.add(leg)
	}

	private fun project(location: LatLon, first: Int, last: Int): List<Projection> =
		(first until last).map { i ->
			val from = points[i]
			val to = points[i + 1]
			val projection = MapUtils.getProjection(location.latitude, location.longitude,
				from.latitude, from.longitude, to.latitude, to.longitude)
			Projection(MapUtils.getDistance(projection, location), positions[i] + MapUtils.getDistance(from, projection))
		}

	private fun nearestInWindow(projections: List<Projection>, position: Double): Projection =
		projections.filter { abs(it.position - position) <= BRANCH_WINDOW_M }.minBy { it.distanceToRoute }

	fun update(location: Location): Boolean {
		val projections = project(LatLon(location.latitude, location.longitude), 0, points.size - 1)
		val nearest = projections.minOfOrNull { it.distanceToRoute } ?: return false
		val oldLeg = leg
		val oldStop = nextStopIndex
		val oldAway = isAwayFromRoute
		val hadPosition = hasPosition

		updateAway(nearest, location.time)
		if (nearest <= AWAY_DISTANCE_M) {
			val branch = projections
				.filter { it.distanceToRoute <= nearest + BRANCH_TOLERANCE_M }
				.minBy { branchPenalty(it.position) }
			val newPosition = projections
				.filter { abs(it.position - branch.position) <= BRANCH_WINDOW_M }
				.minBy { it.distanceToRoute + max(0.0, position - it.position) * BACKWARD_WEIGHT }
				.position
			if (newPosition !in position - BACKWARD_NOISE_M..position) {
				position = newPosition
			}
			hasPosition = true
			updateNextStop()
			alertExit()
		}
		return oldLeg !== leg || oldStop != nextStopIndex || oldAway != isAwayFromRoute || hadPosition != hasPosition
	}

	private fun branchPenalty(candidate: Double): Double = when {
		!hasPosition -> candidate
		candidate >= position -> candidate - position
		else -> (position - candidate) * BACKWARD_PENALTY
	}

	private fun updateAway(distance: Double, time: Long) {
		val fixGap = time - lastFixTime
		lastFixTime = time
		if (distance <= AWAY_DISTANCE_M) {
			awaySince = 0
			isAwayFromRoute = false
		} else if (awaySince == 0L || !isAwayFromRoute && fixGap > AWAY_MAX_FIX_GAP_MS) {
			awaySince = time
		} else if (time - awaySince >= AWAY_TIME_MS) {
			isAwayFromRoute = true
		}
	}

	private fun updateNextStop() {
		leg = legs.firstOrNull { position < it.end } ?: legs.last()
		nextStopIndex = when {
			leg.segment == null || position - leg.start < BOARDED_DISTANCE_M && leg.stops.size > 1 -> 0
			else -> {
				val next = leg.stops.indexOfFirst { position <= it + STOP_LEFT_DISTANCE_M }
				min(max(next, 1), leg.stops.size - 1)
			}
		}
	}

	private fun alertExit() {
		if (!isRiding || stopsToExit != 0 || leg in exitAlertedLegs || !transportRoutingHelper.isNotifyMeEnabled) {
			return
		}
		val departed = departureAlertedLegs.add(leg)
		val nearExit = distanceToExit <= EXIT_ALERT_DISTANCE_M
		if (nearExit || departed && distanceToExit <= EXIT_ALERT_DISTANCE_M + EXIT_ALERTS_MIN_INTERVAL_M) {
			exitAlertedLegs.add(leg)
		}
		if (departed || nearExit) {
			vibrate()
		}
	}

	private fun vibrate() {
		val vibrator = app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator ?: return
		val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			vibrator.vibrate(VibrationEffect.createWaveform(EXIT_ALERT_PATTERN, -1), attributes)
		} else {
			vibrator.vibrate(EXIT_ALERT_PATTERN, -1, attributes)
		}
	}
}
