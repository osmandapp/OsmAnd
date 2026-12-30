package net.osmand.plus.plugins.accessibility.walk

import net.osmand.Location
import net.osmand.PlatformUtil
import net.osmand.data.City
import net.osmand.data.LatLon
import net.osmand.plus.GeocodingLookupService.AddressLookupRequest
import net.osmand.plus.GeocodingLookupService.OnAddressLookupResult
import net.osmand.plus.NavigationService
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.accessibility.AccessibilityPlugin
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.router.junction.FreeWalkJunctions
import net.osmand.router.junction.RoadNetwork
import net.osmand.router.junction.TrackJunctions
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.function.Consumer

/**
 * Walking assistance for blind users, owned by the [AccessibilityPlugin]: where the user is ("Where am I?"), and the
 * announcements made while walking (see [WalkAnnouncements]). All map reading runs on one background thread, as its
 * parts share the roads and areas they load and the map readers are not thread safe; results come back on the UI thread.
 */
class WalkAssist(private val app: OsmandApplication, private val plugin: AccessibilityPlugin) {

	private val executor: ExecutorService = Executors.newSingleThreadExecutor()

	private val surroundingAreas = MapAreas(app, JunctionWording.SURROUNDING_KINDS)
	private val wording = JunctionWording(app, surroundingAreas) { plugin.INTERSECTION_SHAPE_ANNOUNCE.get() }
	private val roads = PedestrianRoads(app, surroundingAreas)
	private val freeWalkJunctions = FreeWalkJunctions(RoadNetwork(roads))
	private val trackPosition = TrackPosition(app, TrackJunctions(RoadNetwork(roads)), wording)
	private val transitStops = TransitStops(app, wording)
	private val surroundings = Surroundings(app, freeWalkJunctions, wording, transitStops)
	private val placeChanges = PlaceChanges(app)
	private val announcements = WalkAnnouncements(app, plugin, this)

	fun start() {
		announcements.start()
		updateWalkModeService()
	}

	fun stop() {
		announcements.stop()
		executor.shutdownNow()
		app.navigationService?.let {
			if (it.isUsedBy(NavigationService.USED_BY_WALK)) {
				it.stopIfNeeded(app, NavigationService.USED_BY_WALK)
			}
		}
	}

	fun setWalkMode(on: Boolean) {
		plugin.WALK_MODE.set(on)
		updateWalkModeService()
	}

	/**
	 * Keeps the location running in the background while the walk mode is on, so that it also works with the screen
	 * off, as navigation and track recording do; Android shows a notification meanwhile. The service can only be
	 * started while the app is on screen: call it again when the map comes back.
	 */
	fun updateWalkModeService() {
		val service = app.navigationService
		val running = service != null && service.isUsedBy(NavigationService.USED_BY_WALK)
		val wanted = plugin.WALK_MODE.get() && plugin.isActive
		if (wanted && !running) {
			app.startNavigationService(NavigationService.USED_BY_WALK)
		} else if (!wanted && running) {
			service?.stopIfNeeded(app, NavigationService.USED_BY_WALK)
		}
	}

	/**
	 * Where the user is: on the route or track, its position and what comes next; otherwise the address, then the
	 * nearest junction and the places around. Then the GPS accuracy when that setting is on.
	 */
	fun whereAmI(callback: Consumer<String>) {
		val location = app.locationProvider.lastKnownLocation
		if (location == null) {
			callback.accept(app.getString(R.string.unknown_location))
			return
		}
		val heading = trackPosition.getHeading(location)
		run({
			val position = trackPosition.compute(location, TrackPosition.ON_TRACK_DISTANCE)
			if (position != null && (position.onTrack || position.followed)) {
				position.text to false
			} else {
				// Away from a track only displayed: where it is, then where the user is
				val around = surroundings.describe(location.latitude, location.longitude, heading)
				listOfNotNull(position?.text, around.ifEmpty { null }).joinToString(" ") to true
			}
		}) { (text, withAddress) ->
			val accuracy = if (plugin.GPS_ACCURACY_ANNOUNCE.get()) accuracyText(location) else null
			val told = listOfNotNull(text.ifEmpty { null }, accuracy).joinToString(" ")
			if (!withAddress) {
				callback.accept(told)
				return@run
			}
			lookupAddress(location) { address, _ ->
				val all = listOfNotNull(address?.ifEmpty { null }?.let { "$it." }, told.ifEmpty { null }).joinToString(" ")
				callback.accept(all.ifEmpty { app.getString(R.string.track_position_nothing_around) })
			}
		}
	}

	/** See [TrackPosition.getHeading]. */
	internal fun getHeading(location: Location) = trackPosition.getHeading(location)

	/** The displayed track nearest to the user, see [TrackPosition.findDisplayedTrack]; it reads no map file. */
	fun findDisplayedTrack(location: Location) = trackPosition.findDisplayedTrack(location)

	internal fun computeTrackPosition(location: Location, onTrackDistance: Double,
	                                  callback: (TrackPosition.Result?) -> Unit) {
		run({ trackPosition.compute(location, onTrackDistance) }, callback)
	}

	/** The next junction on the way walked, without route or track, and a close following one. */
	internal fun findWalkAhead(lat: Double, lon: Double, bearing: Double, callback: (List<JunctionText>) -> Unit) {
		run({ freeWalkJunctions.findAhead(lat, lon, bearing).map { wording.describe(it) } }, callback)
	}

	/** The parks and other places entered or left, as sentences to say. */
	internal fun checkPlaces(lat: Double, lon: Double, callback: (List<String>) -> Unit) {
		val describe = plugin.PLACE_SHAPE_ANNOUNCE.get()
		run({ placeChanges.check(lat, lon, describe) }, callback)
	}

	/** Whether the town or village of the address is a new one, from the same thread as [checkPlaces]. */
	internal fun checkLocality(city: City?, callback: (String?) -> Unit) {
		run({ placeChanges.checkLocality(city) }, callback)
	}

	/** The metro entrances and bus stops within [radius] metres, nearest first, with their sentence. */
	internal fun findTransitStops(lat: Double, lon: Double, radius: Double, heading: Float?,
	                              callback: (List<Pair<TransitStops.Found, String>>) -> Unit) {
		run({ transitStops.find(lat, lon, radius).map { it to transitStops.describe(it, lat, lon, heading) } }, callback)
	}

	internal fun lookupAddress(location: Location, callback: (String?, City?) -> Unit) {
		val latLon = LatLon(location.latitude, location.longitude)
		app.geocodingLookupService.lookupAddress(AddressLookupRequest(latLon, object : OnAddressLookupResult {
			override fun geocodingDone(address: String?) {
				callback(address, null)
			}

			override fun geocodingDone(address: String?, city: City?) {
				callback(address, city)
			}
		}, null))
	}

	/** "GPS accuracy: 25 m.", or null when the location has no accuracy. */
	internal fun accuracyText(location: Location): String? {
		return if (location.hasAccuracy()) {
			app.getString(R.string.gps_accuracy, OsmAndFormatter.getFormattedDistance(location.accuracy, app))
		} else {
			null
		}
	}

	/** Runs [task] on the map reading thread, then [callback] with its result on the UI thread. */
	private fun <T> run(task: () -> T, callback: (T) -> Unit) {
		if (executor.isShutdown) {
			return
		}
		executor.execute {
			val result = try {
				task()
			} catch (e: RuntimeException) {
				// A map file being updated, or the route changing meanwhile: skip this computation
				LOG.error("Walk assistance computation failed", e)
				return@execute
			}
			app.runInUIThread { callback(result) }
		}
	}

	private companion object {
		val LOG = PlatformUtil.getLog(WalkAssist::class.java)
	}
}
