package net.osmand.plus.plugins.accessibility.walk

import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.MapViewTrackingUtilities
import net.osmand.plus.routing.RouteCalculationResult
import net.osmand.plus.routing.NextDirectionInfo
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.router.junction.ResampledTrack
import net.osmand.router.junction.TrackJunctions
import net.osmand.shared.gpx.GpxFile
import net.osmand.util.MapUtils
import kotlin.math.abs

/**
 * The position of the user relative to the route or track they follow, or to the displayed track nearest to them: on
 * or off it, how far along it, and what comes next (junction, turn, change of slope, named point). Reads map files:
 * use it from the [WalkAssist] thread only.
 */
class TrackPosition(
	private val app: OsmandApplication,
	private val junctions: TrackJunctions,
	private val wording: JunctionWording
) {

	/** The position, with the sentence to say. */
	class Result(
		val text: String,
		val track: GpxFile,
		/** The route or track is followed, not only displayed. */
		val followed: Boolean,
		val onTrack: Boolean,
		/**
		 * The route was calculated by OsmAnd, not a GPX track: OsmAnd calculates it again when the user leaves it,
		 * from a position a little behind, so the user is often "off" the new route for a moment.
		 */
		val calculatedRoute: Boolean
	) {
		/** The next junction, with "In 35 m: ..." and possibly the following one; null if none is known. */
		var nextJunction: JunctionText? = null
		var junctionText: String? = null
		/** Metres from the user to the next junction. */
		var junctionDistance = Double.NaN
		/** Metres along the track of the next junction and of the last one in [junctionText], which may give two. */
		var junctionAlong = Double.NaN
		var junctionLastAlong = Double.NaN
		/** The next junction is the next point given in [text]: it has been told with it. */
		var textIncludesJunction = false
		/** "Destination in 30 m, on your left.", and its distance along the route; null when it is not near. */
		var destinationText: String? = null
		var destinationDistance = Double.NaN
		/** Identifies the destination, to tell its side once. */
		var destination: LatLon? = null
	}

	private class Feature(val distance: Double, val description: String, val junction: Boolean = false)

	private var cachedGpx: GpxFile? = null
	private var resampled: ResampledTrack? = null
	/** Navigation route converted to a track, kept until a new route is calculated. */
	private var cachedRoute: RouteCalculationResult? = null
	private var cachedRouteGpx: GpxFile? = null

	/**
	 * @param onTrackDistance metres from the track up to which the user is on it
	 * @return null when no route is followed and no track is displayed within [DISPLAYED_TRACK_MAX_DISTANCE]
	 */
	fun compute(location: Location, onTrackDistance: Double): Result? {
		val followedTrack = getFollowedTrack()
		val gpx = followedTrack ?: findDisplayedTrack(location) ?: return null
		val track = prepare(gpx)
		if (track.size() < 2) {
			return null
		}
		val followed = gpx == followedTrack
		val calculatedRoute = followed && app.routingHelper.currentGPX == null
		val projection = track.project(location.latitude, location.longitude)
		if (projection.distance > onTrackDistance) {
			val direction = app.locationProvider.navigationInfo.getDirectionString(projection.point, getHeading(location))
			val text = app.getString(R.string.track_position_off_track, direction, formatDistance(projection.along))
			return Result(text, gpx, followed, false, calculatedRoute)
		}
		val along = app.getString(R.string.track_position_distance_along, formatDistance(projection.along),
			formatDistance(track.length))
		val text = StringBuilder(app.getString(R.string.track_position_on_track, along))
		// Only the direction of movement tells the way the user walks; the compass only tells where the phone points
		val movement = getMovementBearing(location)
		val reversed = movement != null && abs(MapUtils.degreesDiff(movement.toDouble(), projection.bearing)) > OPPOSITE_DIRECTION_ANGLE
		if (reversed) {
			text.append(' ').append(app.getString(R.string.track_position_wrong_way))
			return Result(text.toString(), gpx, followed, true, calculatedRoute)
		}
		// Several junctions: to know whether the one or two told are the last ones before the destination, and to find
		// the next turn
		val ahead = junctions.findAhead(track, projection.along, JUNCTIONS_AHEAD).map { wording.describe(it) }
		val next = findNextFeature(track, projection.along, gpx, ahead.firstOrNull())
		if (next != null) {
			text.append(' ').append(app.getString(R.string.track_position_next, formatDistance(next.distance), next.description))
		}
		val remaining = track.length - projection.along
		// The side of the destination is also wanted from the last junction before it, which may be farther
		val side = if (followed && remaining <= 2 * DESTINATION_SIDE_DISTANCE) destinationSide(gpx) else null
		var destinationText: String? = null
		if (side != null && remaining <= DESTINATION_SIDE_DISTANCE) {
			destinationText = app.getString(R.string.destination_side, formatDistance(remaining), side)
			text.append(' ').append(destinationText)
		}
		val result = Result(text.toString(), gpx, followed, true, calculatedRoute)
		if (destinationText != null) {
			result.destinationText = destinationText
			result.destinationDistance = remaining
			result.destination = app.targetPointsHelper.pointToNavigate?.latLon
		}
		val first = ahead.firstOrNull() ?: return result
		result.nextJunction = first
		result.junctionAlong = first.junction.distance
		result.junctionLastAlong = first.junction.distance
		result.junctionDistance = first.junction.distance - projection.along
		result.textIncludesJunction = next?.junction == true
		var junctionText = app.getString(R.string.track_position_next, formatDistance(result.junctionDistance), first.ahead)
		val following = ahead.getOrNull(1)
		if (following != null && following.junction.distance - first.junction.distance <= FOLLOWING_JUNCTION_DISTANCE) {
			junctionText += " " + app.getString(R.string.intersection_then,
				formatDistance(following.junction.distance - first.junction.distance), following.ahead)
			result.junctionLastAlong = following.junction.distance
		}
		val told = if (result.junctionLastAlong > first.junction.distance) 2 else 1
		// Passed straight on: where to get ready to turn, asked by a walker who heard only "go on" junction after junction
		if (ahead.take(told).none { wording.isTurn(it.junction) }) {
			val turn = ahead.drop(told).firstOrNull { wording.isTurn(it.junction) }?.junction
			val turnDistance = if (turn != null) turn.distance - projection.along else Double.NaN
			if (turn != null && turnDistance <= NEXT_TURN_MAX_DISTANCE) {
				junctionText += " " + app.getString(R.string.intersection_next_turn, formatDistance(turnDistance),
					wording.describeTurn(turn))
			}
		}
		// No other junction before the destination: say where it is, to cross the street here if needed
		val toDestination = track.length - result.junctionLastAlong
		if (side != null && ahead.size <= told && toDestination <= DESTINATION_SIDE_DISTANCE) {
			junctionText += " " + app.getString(R.string.destination_after_last_intersection,
				formatDistance(toDestination), side)
		}
		result.junctionText = junctionText
		return result
	}

	/**
	 * The track the user is guided along: the followed GPX track, otherwise the calculated navigation route, converted
	 * to a track so that it is described the same way (distance along it, junctions...).
	 */
	fun getFollowedTrack(): GpxFile? {
		val routingHelper = app.routingHelper
		if (!routingHelper.isRouteCalculated) {
			return null
		}
		routingHelper.currentGPX?.let { return it }
		val route = routingHelper.route
		if (route != cachedRoute) {
			cachedRoute = route
			cachedRouteGpx = routingHelper.generateGPXFileWithRoute(route, ROUTE_TRACK_NAME)
		}
		return cachedRouteGpx
	}

	/** The displayed track nearest to the user within [DISPLAYED_TRACK_MAX_DISTANCE], the recording one left out. */
	fun findDisplayedTrack(location: Location): GpxFile? {
		return app.selectedGpxHelper.selectedGPXFiles.mapNotNull { it.gpxFile }
			.filter { !it.isShowCurrentTrack() }
			.map { it to minDistance(it, location) }
			.filter { it.second <= DISPLAYED_TRACK_MAX_DISTANCE }
			.minByOrNull { it.second }?.first
	}

	private fun minDistance(gpx: GpxFile, location: Location): Double {
		return gpx.getAllSegmentsPoints().minOfOrNull {
			MapUtils.getDistance(it.lat, it.lon, location.latitude, location.longitude)
		} ?: Double.MAX_VALUE
	}

	private fun prepare(gpx: GpxFile): ResampledTrack {
		val cached = resampled
		if (gpx == cachedGpx && cached != null) {
			return cached
		}
		val track = ResampledTrack(gpx.getAllSegmentsPoints(), gpx.getPointsList())
		cachedGpx = gpx
		resampled = track
		return track
	}

	/**
	 * The nearest of: the next junction, the next turn (from the router when the track is followed, otherwise from the
	 * track geometry), the next change of slope and the next named track point.
	 */
	private fun findNextFeature(track: ResampledTrack, from: Double, gpx: GpxFile, junction: JunctionText?): Feature? {
		var turn = findNextRouteTurn(gpx) ?: track.getNextTurn(from)?.let { Feature(it.along - from, describeTurn(it.angle)) }
		val candidates = mutableListOf<Feature?>()
		if (junction != null) {
			val crossing = Feature(junction.junction.distance - from, junction.ahead, true)
			candidates.add(crossing)
			// A turn at a junction is the branch taken there, told with the junction
			if (turn != null && abs(turn.distance - crossing.distance) <= TURN_AT_JUNCTION_DISTANCE) {
				turn = null
			}
		}
		candidates.add(turn)
		candidates.add(track.getNextSlopeChange(from)?.let { Feature(it.along - from, describeSlope(it)) })
		candidates.add(track.getNextNamedPoint(from)?.let { Feature(it.along - from, it.name) })
		return candidates.filterNotNull().filter { it.distance <= LOOK_AHEAD }.minByOrNull { it.distance }
	}

	/** When the track is followed, the router knows the turns at real junctions. */
	private fun findNextRouteTurn(gpx: GpxFile): Feature? {
		val routingHelper = app.routingHelper
		if (routingHelper.currentGPX != gpx || !routingHelper.isFollowingMode) {
			return null
		}
		val info = routingHelper.getNextRouteDirectionInfo(NextDirectionInfo(), true)
		val direction = info?.directionInfo
		if (direction == null || info.distanceTo <= 0) {
			return null
		}
		return Feature(info.distanceTo.toDouble(), direction.getDescriptionRoutePart(app))
	}

	private fun describeTurn(angle: Double): String {
		val right = angle > 0
		val a = abs(angle)
		return app.getString(when {
			a < SLIGHT_TURN_MAX_ANGLE -> if (right) R.string.track_turn_slight_right else R.string.track_turn_slight_left
			a < SHARP_TURN_MIN_ANGLE -> if (right) R.string.track_turn_right else R.string.track_turn_left
			else -> if (right) R.string.track_turn_sharp_right else R.string.track_turn_sharp_left
		})
	}

	private fun describeSlope(change: ResampledTrack.SlopeChange): String {
		if (change.direction == 0) {
			return app.getString(R.string.track_slope_flat)
		}
		val grade = "${Math.round(change.grade)} %"
		val res = if (change.direction > 0) R.string.track_slope_climb else R.string.track_slope_descent
		return app.getString(res, grade, formatDistance(change.length))
	}

	/**
	 * On which side of the street the destination is, for the user walking the route to it: "on your left", "on your
	 * right", or a sentence saying that it is not known. Null if the route does not end at the destination.
	 *
	 * The side comes from the map only (the destination against the route), not from the GPS, which is not precise
	 * enough to tell the sidewalk. Tried against house numbering (odd numbers on one side of a street, even ones on
	 * the other): right for 99% of 528 addresses in a big city.
	 */
	private fun destinationSide(gpx: GpxFile): String? {
		val target = app.targetPointsHelper.pointToNavigate ?: return null
		val pts = gpx.getAllSegmentsPoints()
		if (pts.size < 2) {
			return null
		}
		val tLat = target.latitude
		val tLon = target.longitude
		var last = pts.size - 1
		val toEnd = MapUtils.getDistance(pts[last].lat, pts[last].lon, tLat, tLon)
		if (toEnd > DESTINATION_ROUTE_END_DISTANCE) {
			return null
		}
		if (toEnd < 1 && last >= 2) {
			// The route ends with a straight line from the street to the destination: the street is before it
			last--
		}
		// Nearest stretch of the route among its last metres
		var bestDistance = Double.MAX_VALUE
		var bestCross = 0.0
		var walked = 0.0
		var i = last
		while (i > 0 && walked <= DESTINATION_SIDE_DISTANCE) {
			val a = pts[i - 1]
			val b = pts[i]
			val d = MapUtils.getOrthogonalDistance(tLat, tLon, a.lat, a.lon, b.lat, b.lon)
			if (d < bestDistance) {
				bestDistance = d
				// Sign of the cross product in a local flat frame: positive when the destination is on the left
				val cos = Math.cos(Math.toRadians(tLat))
				val dx = (b.lon - a.lon) * cos
				val dy = b.lat - a.lat
				val tx = (tLon - a.lon) * cos
				val ty = tLat - a.lat
				bestCross = dx * ty - dy * tx
			}
			walked += MapUtils.getDistance(a.lat, a.lon, b.lat, b.lon)
			i--
		}
		if (bestDistance < DESTINATION_ON_STREET_DISTANCE) {
			return app.getString(R.string.destination_side_unknown)
		}
		return app.getString(if (bestCross > 0) R.string.destination_side_left else R.string.destination_side_right)
	}

	/** The direction of movement, null when too slow for the GPS to know it. */
	fun getMovementBearing(location: Location): Float? {
		return if (location.hasBearing() && !MapViewTrackingUtilities.isSmallSpeedForCompass(location)) {
			location.bearing
		} else {
			null
		}
	}

	/** Where the user goes, or without movement where the phone points: 12 o'clock of the clock positions told. */
	fun getHeading(location: Location): Float? = getMovementBearing(location) ?: app.locationProvider.heading

	private fun formatDistance(metres: Double) = OsmAndFormatter.getFormattedDistance(metres.toFloat(), app)

	companion object {
		/** Metres: beyond this distance from the track, the user is off it (GPS error is often 10 to 20 m). */
		const val ON_TRACK_DISTANCE = 30.0
		/** Metres: a track only displayed, not followed, farther than this is ignored. */
		const val DISPLAYED_TRACK_MAX_DISTANCE = 2000.0

		/** Only used as the name of the converted route, never shown. */
		private const val ROUTE_TRACK_NAME = "route"
		/** Degrees: turn wording, slight below 60, sharp from 120. */
		private const val SLIGHT_TURN_MAX_ANGLE = 60.0
		private const val SHARP_TURN_MIN_ANGLE = 120.0
		/** Degrees between the walking direction and the track direction above which the user walks it backwards. */
		private const val OPPOSITE_DIRECTION_ANGLE = 120.0
		/** Metres: points farther ahead are not told as the next point. */
		private const val LOOK_AHEAD = 10000.0
		/** Metres: a junction this close after the next one is told with it, there would be no time after. */
		private const val FOLLOWING_JUNCTION_DISTANCE = 40.0
		/** Junctions looked at ahead of the user. */
		private const val JUNCTIONS_AHEAD = 6
		/** Metres: a turn farther than this is told at a later junction. */
		private const val NEXT_TURN_MAX_DISTANCE = 300.0
		/** Metres: a turn this close to a junction is the branch taken there, told with the junction. */
		private const val TURN_AT_JUNCTION_DISTANCE = 25.0
		/** Metres: this close to the destination, its side of the street is told. */
		private const val DESTINATION_SIDE_DISTANCE = 150.0
		/**
		 * Metres: a destination this close to the route lies on the street itself, so its side is not known: typically
		 * an address whose house number is missing from the map, placed on the street.
		 */
		private const val DESTINATION_ON_STREET_DISTANCE = 3.0
		/** Metres: farther than this from the end of the route, the destination is not its end. */
		private const val DESTINATION_ROUTE_END_DISTANCE = 200.0
	}
}
