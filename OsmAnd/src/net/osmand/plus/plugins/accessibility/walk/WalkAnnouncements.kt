package net.osmand.plus.plugins.accessibility.walk

import android.os.SystemClock
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.accessibility.AccessibilityPlugin
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.shared.gpx.GpxFile
import net.osmand.util.MapUtils
import kotlin.math.max
import kotlin.math.min

/**
 * Speaks while the user walks, without any action, each part having its own setting: the position on the route or
 * track (when leaving it, when coming back, regularly while off it and every chosen period while on it), each junction
 * when coming near it, on the route or track or along the way walked (walk mode), the places entered or left, the
 * metro entrances and bus stops passed by, and the GPS accuracy becoming poor or good again. Use it from the UI thread.
 */
class WalkAnnouncements(
	private val app: OsmandApplication,
	private val plugin: AccessibilityPlugin,
	private val assist: WalkAssist
) : OsmAndLocationListener {

	private val speech = AnnouncementSpeech(app)

	/** Last state told, on or off the track; null until the first position on a track. */
	private var onTrack: Boolean? = null
	private var lastCheckTime = 0L
	private var lastAnnounceTime = 0L
	private var stateChangeSince = 0L
	/** The route or track of the last result, and when OsmAnd last calculated a new route. */
	private var lastTrack: GpxFile? = null
	private var newRouteTime = 0L
	/**
	 * Distances along the track of the first and last junctions of the last announcement, which can give two: they are
	 * not told again while ahead, but are if the user turns back and comes to them again.
	 */
	private var announcedFirstAlong = -1.0
	private var announcedLastAlong = -1.0
	/** The last junction told near it, with its clock positions, on the track or walking freely. */
	private var nearAnnouncedId = 0L
	/** Walk mode: the last junction told ahead, and the following one told with it. */
	private var walkAnnouncedId = 0L
	private var walkAnnouncedFollowingId = 0L
	/** The destination whose side has been told, to tell it once. */
	private var announcedDestination: LatLon? = null
	/** Entrances and stops told and still near, with their position, to tell each once while near. */
	private val announcedTransit = mutableMapOf<String, LatLon>()
	private var lastLocalityCheckTime = 0L
	/** Last accuracy state told: true good, false poor, null not yet known; and since when it differs. */
	private var accuracyGood: Boolean? = null
	private var accuracyChangeSince = 0L

	/** Computations running in the background: no other one of the same kind is queued meanwhile. */
	private var trackComputing = false
	private var walkComputing = false
	private var placesComputing = false
	private var transitComputing = false

	fun start() {
		app.locationProvider.addLocationListener(this)
	}

	fun stop() {
		app.locationProvider.removeLocationListener(this)
		resetTrackState()
		speech.shutdown()
	}

	private fun isEnabled(): Boolean {
		return plugin.TRACK_POSITION_AUTO_ANNOUNCE.get() || plugin.TRACK_INTERSECTION_ANNOUNCE.get()
				|| plugin.WALK_MODE.get() || plugin.PLACE_CHANGE_ANNOUNCE.get() || plugin.TRANSIT_STOP_ANNOUNCE.get()
	}

	private fun resetTrackState() {
		onTrack = null
		stateChangeSince = 0
		announcedFirstAlong = -1.0
		announcedLastAlong = -1.0
	}

	override fun updateLocation(location: Location?) {
		checkAccuracy(location)
		if (!isEnabled()) {
			resetTrackState()
			return
		}
		if (location == null || (location.hasAccuracy() && location.accuracy > MAX_LOCATION_ACCURACY)) {
			return
		}
		val now = SystemClock.elapsedRealtime()
		if (now - lastCheckTime < CHECK_INTERVAL_MS || trackComputing) {
			return
		}
		lastCheckTime = now
		checkPlaces(location, now)
		checkTransit(location)
		trackComputing = true
		val onTrackDistance = if (onTrack == false) JOIN_TRACK_DISTANCE else LEAVE_TRACK_DISTANCE
		assist.computeTrackPosition(location, onTrackDistance) { result ->
			trackComputing = false
			if (isEnabled()) {
				onTrackPosition(result, location)
			}
		}
	}

	private fun onTrackPosition(result: TrackPosition.Result?, location: Location) {
		val speed = if (location.hasSpeed()) location.speed else 0f
		if (result == null) {
			resetTrackState()
			// No route nor track to follow: the walk mode tells the junctions of the way walked
			if (plugin.WALK_MODE.get()) {
				walkAhead(location, speed)
			}
			return
		}
		if (!result.followed && onTrack == false && plugin.WALK_MODE.get()) {
			// Off a track only displayed: walking freely
			walkAhead(location, speed)
		}
		val now = SystemClock.elapsedRealtime()
		var spoken = updatePosition(result, now)
		val junctionsOn = plugin.TRACK_INTERSECTION_ANNOUNCE.get() && onTrack == true
		val next = result.nextJunction
		val close = next != null && result.junctionDistance <= JUNCTION_NEAR_DISTANCE
		if (spoken && result.textIncludesJunction) {
			// The position sentence already gave this junction as the next point
			announcedFirstAlong = result.junctionAlong
			announcedLastAlong = result.junctionAlong
		} else if (!spoken && junctionsOn) {
			spoken = if (close && !isAnnounced(result.junctionAlong)) {
				// Found when already close: only the near sentence, with the shape, not "In 8 m" then the clock positions
				announcedFirstAlong = result.junctionAlong
				announcedLastAlong = result.junctionAlong
				announceNear(next!!, true)
			} else {
				announceJunction(result, speed)
			}
		}
		if (junctionsOn && close) {
			spoken = announceNear(next!!, false) || spoken
		}
		val destination = result.destination
		if (!spoken && plugin.TRACK_INTERSECTION_ANNOUNCE.get() && result.destinationText != null && destination != null
			&& destination != announcedDestination && result.destinationDistance <= announceDistance(speed)) {
			announcedDestination = destination
			announce(result.destinationText!!)
		}
	}

	/** Follows the state on or off the track, and says the position when that setting is on; whether it spoke. */
	private fun updatePosition(result: TrackPosition.Result, now: Long): Boolean {
		val speak = plugin.TRACK_POSITION_AUTO_ANNOUNCE.get()
		if (result.track != lastTrack) {
			if (lastTrack != null && result.calculatedRoute) {
				newRouteTime = now
			}
			lastTrack = result.track
		}
		val state = onTrack
		if (state == true && !result.onTrack && result.calculatedRoute && now - newRouteTime < NEW_ROUTE_GRACE_MS) {
			// Off a route OsmAnd has just calculated again: wait for the next one rather than tell it
			stateChangeSince = 0
			return false
		}
		when {
			state == null -> {
				onTrack = result.onTrack
				return speak && announce(result.text)
			}
			state != result.onTrack -> {
				if (stateChangeSince == 0L) {
					stateChangeSince = now
				} else if (now - stateChangeSince >= STATE_CHANGE_DELAY_MS) {
					onTrack = result.onTrack
					stateChangeSince = 0
					val text = if (result.onTrack) app.getString(R.string.track_position_back_on_track) + " " + result.text
					else result.text
					return speak && announce(text)
				}
			}
			else -> {
				stateChangeSince = 0
				val period = if (state) plugin.TRACK_POSITION_ANNOUNCE_PERIOD.get().toLong() else OFF_TRACK_REPEAT_MS
				if (speak && now - lastAnnounceTime >= period) {
					return announce(result.text)
				}
			}
		}
		return false
	}

	private fun isAnnounced(along: Double) = along >= announcedFirstAlong && along <= announcedLastAlong

	private fun announceJunction(result: TrackPosition.Result, speed: Float): Boolean {
		val text = result.junctionText
		if (text == null || isAnnounced(result.junctionAlong) || result.junctionDistance > announceDistance(speed)) {
			return false
		}
		// The text may give the following junction too: it is not told again
		announcedFirstAlong = result.junctionAlong
		announcedLastAlong = result.junctionLastAlong
		return announce(text)
	}

	/** Tells once the branches of a close junction with their clock positions. */
	private fun announceNear(junction: JunctionText, withShape: Boolean): Boolean {
		if (junction.junction.id == nearAnnouncedId) {
			return false
		}
		nearAnnouncedId = junction.junction.id
		val text = (if (withShape) junction.nearWithShape else junction.near) ?: return false
		return announce(text)
	}

	/** Walk mode: the next junction on the way walked, without route or track. */
	private fun walkAhead(location: Location, speed: Float) {
		// Below this speed the GPS direction of movement, so the way walked, is not known
		if (walkComputing || !location.hasBearing() || speed < WALK_MIN_SPEED) {
			return
		}
		walkComputing = true
		assist.findWalkAhead(location.latitude, location.longitude, location.bearing.toDouble()) { found ->
			walkComputing = false
			val first = found.firstOrNull()
			if (first == null || !plugin.WALK_MODE.get()) {
				return@findWalkAhead
			}
			val id = first.junction.id
			val announced = id == walkAnnouncedId || id == walkAnnouncedFollowingId
			if (first.junction.distance <= JUNCTION_NEAR_DISTANCE) {
				// Found when already close: only the near sentence, with the shape
				if (!announced) {
					walkAnnouncedId = id
					walkAnnouncedFollowingId = 0
				}
				announceNear(first, !announced)
				return@findWalkAhead
			}
			if (announced || first.junction.distance > announceDistance(speed)) {
				return@findWalkAhead
			}
			var text = app.getString(R.string.track_position_next, formatDistance(first.junction.distance), first.ahead)
			walkAnnouncedId = id
			walkAnnouncedFollowingId = 0
			val following = found.getOrNull(1)
			if (following != null) {
				text += " " + app.getString(R.string.intersection_then,
					formatDistance(following.junction.distance - first.junction.distance), following.ahead)
				walkAnnouncedFollowingId = following.junction.id
			}
			announce(text)
		}
	}

	/** Parks and other places every check; the town or village less often, as it needs an address lookup. */
	private fun checkPlaces(location: Location, now: Long) {
		if (!plugin.PLACE_CHANGE_ANNOUNCE.get()) {
			return
		}
		val precise = !location.hasAccuracy() || location.accuracy <= PLACE_MAX_ACCURACY
		if (!placesComputing && precise) {
			placesComputing = true
			assist.checkPlaces(location.latitude, location.longitude) { sentences ->
				placesComputing = false
				sentences.forEach { announce(it) }
			}
		}
		if (now - lastLocalityCheckTime >= LOCALITY_CHECK_INTERVAL_MS) {
			lastLocalityCheckTime = now
			assist.lookupAddress(location) { _, city ->
				assist.checkLocality(city) { sentence -> sentence?.let { announce(it) } }
			}
		}
	}

	/** The metro entrances and bus stops passed by, each once while the user stays near it. */
	private fun checkTransit(location: Location) {
		if (!plugin.TRANSIT_STOP_ANNOUNCE.get() || transitComputing) {
			return
		}
		val lat = location.latitude
		val lon = location.longitude
		announcedTransit.values.removeAll { MapUtils.getDistance(lat, lon, it.latitude, it.longitude) > TRANSIT_FORGET_DISTANCE }
		// The clock position needs the walking direction: the GPS one when moving, otherwise the compass
		val heading = assist.getHeading(location)
		transitComputing = true
		assist.findTransitStops(lat, lon, TRANSIT_ANNOUNCE_DISTANCE, heading) { found ->
			transitComputing = false
			if (!plugin.TRANSIT_STOP_ANNOUNCE.get()) {
				return@findTransitStops
			}
			val text = found.filter { (f, _) -> announcedTransit.put(f.key, LatLon(f.lat, f.lon)) == null }
				.joinToString(" ") { it.second }
			if (text.isNotEmpty()) {
				announce(text)
			}
		}
	}

	/**
	 * Tells when the accuracy becomes poor, then good again: the position, so the announcements, can be off by that
	 * much. Two thresholds, so that an accuracy around one of them is not told at every change, and a new state must
	 * last [ACCURACY_STEADY_MS], so that a single bad fix is not told.
	 */
	private fun checkAccuracy(location: Location?) {
		if (!plugin.GPS_ACCURACY_ANNOUNCE.get() || location == null || !location.hasAccuracy()) {
			return
		}
		val accuracy = location.accuracy
		val state = when {
			accuracy > PLACE_MAX_ACCURACY -> false
			accuracy <= ACCURACY_GOOD -> true
			else -> null
		}
		if (state == null || state == accuracyGood) {
			accuracyChangeSince = 0
			return
		}
		val now = SystemClock.elapsedRealtime()
		if (accuracyChangeSince == 0L) {
			accuracyChangeSince = now
			return
		}
		if (now - accuracyChangeSince < ACCURACY_STEADY_MS) {
			return
		}
		val first = accuracyGood == null
		accuracyGood = state
		accuracyChangeSince = 0
		// At start, only a poor accuracy is worth telling
		if (!first || !state) {
			val distance = OsmAndFormatter.getFormattedDistance(accuracy, app)
			announce(app.getString(if (state) R.string.gps_accuracy_good else R.string.gps_accuracy_poor, distance))
		}
	}

	/** Metres before a junction or the destination it is told at: about half a minute ahead at the user's speed. */
	private fun announceDistance(speed: Float): Double {
		return min(JUNCTION_ANNOUNCE_MAX_DISTANCE, max(JUNCTION_ANNOUNCE_DISTANCE, speed * JUNCTION_ANNOUNCE_TIME))
	}

	/** @return true, for the callers that report whether something was spoken */
	private fun announce(text: String): Boolean {
		lastAnnounceTime = SystemClock.elapsedRealtime()
		speech.speak(text)
		return true
	}

	private fun formatDistance(metres: Double) = OsmAndFormatter.getFormattedDistance(metres.toFloat(), app)

	private companion object {
		/** Metres from the track, with hysteresis so that GPS noise near the limit does not toggle the state. */
		const val LEAVE_TRACK_DISTANCE = 40.0
		const val JOIN_TRACK_DISTANCE = 25.0
		/** Metres: less precise fixes (network location indoors) are ignored, they would give false alerts. */
		const val MAX_LOCATION_ACCURACY = 50f
		/** Location updates come every second; the position computation is not needed that often. */
		const val CHECK_INTERVAL_MS = 3000L
		/**
		 * Metres: with a less precise position, places are not checked, and the GPS is told as poor. At 25 m the user was
		 * told in turn entering and leaving a 10 m wide pedestrian street while standing still.
		 */
		const val PLACE_MAX_ACCURACY = 15f
		/** Metres: at or under this accuracy, a poor GPS is told as good again. */
		const val ACCURACY_GOOD = 10f
		/** Milliseconds a new accuracy state must last before it is told. */
		const val ACCURACY_STEADY_MS = 5000L
		/** Milliseconds a change between on and off the track must last before it is told. */
		const val STATE_CHANGE_DELAY_MS = 10000L
		/** While off the track, the distance and direction to it are repeated at this interval. */
		const val OFF_TRACK_REPEAT_MS = 60000L
		/**
		 * Milliseconds after OsmAnd calculated a new route during which leaving it is not told. OsmAnd calculates it
		 * from a position a little behind the user, then again: on a walk of 28/12/2026 the user, on the right way,
		 * heard "Off the route, nearest point 42 m behind" then "Back on the route" four times, and a junction
		 * announcement was lost each time.
		 */
		const val NEW_ROUTE_GRACE_MS = 30000L
		/**
		 * Metres: a junction is told this close, about half a minute ahead at walking speed, which leaves time to
		 * listen to its branches before reaching it.
		 */
		const val JUNCTION_ANNOUNCE_DISTANCE = 40.0
		/** Seconds ahead a junction is told at higher speeds (cycling), when that is farther than the distance above. */
		const val JUNCTION_ANNOUNCE_TIME = 20.0
		/** Metres: upper limit of the announcement distance, as a GPS jump can give an absurd speed. */
		const val JUNCTION_ANNOUNCE_MAX_DISTANCE = 100.0
		/**
		 * Metres: the clock positions of the branches are told this close to the junction, just before turning. Closer,
		 * with a check every 3 s, a third of the junctions of a replayed walk were passed before a check fell in.
		 */
		const val JUNCTION_NEAR_DISTANCE = 10.0
		/** Metres per second: below this speed the GPS direction of movement is unreliable. */
		const val WALK_MIN_SPEED = 0.5f
		/**
		 * Metres: a metro entrance or bus stop is told when passing this close, about the width of a street, so that
		 * the ones across a wide avenue or around the corner are not.
		 */
		const val TRANSIT_ANNOUNCE_DISTANCE = 20.0
		/** Metres: once this far, a told entrance or stop may be told again when coming back to it. */
		const val TRANSIT_FORGET_DISTANCE = 60.0
		/** Milliseconds between two lookups of the town or village: a walker takes minutes to cross a boundary. */
		const val LOCALITY_CHECK_INTERVAL_MS = 30000L
	}
}
