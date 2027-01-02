package net.osmand.plus.plugins.accessibility.walk

import androidx.annotation.StringRes
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.router.junction.Junction
import net.osmand.router.junction.Junction.Branch
import net.osmand.router.junction.JunctionShape
import net.osmand.util.MapUtils

/**
 * The sentences of a junction, built on the [WalkAssist] thread as they read the areas around unnamed ways.
 *
 * @param ahead said before reaching it: its shape, and its branches with their clock positions
 * @param near said when close, the same branches again as a reminder; null for a roundabout, whose branches are told ahead
 * @param nearWithShape the same, starting with the shape, for a junction found when already close
 */
class JunctionText(val junction: Junction, val ahead: String, val near: String?, val nearWithShape: String?)

/**
 * Words junctions for a blind walker: clock positions with 12 o'clock along the street they arrive by, streets by
 * their names, and the unnamed ways by what they are and where they go ("path of City Park", "passage along
 * Main Street"). Use it from the [WalkAssist] thread only.
 */
class JunctionWording(
	private val app: OsmandApplication,
	private val surroundings: MapAreas,
	private val shapeAnnounced: () -> Boolean
) {

	/** Junction of a track, a route or the way walked; for the latter, the branch taken is not known. */
	fun describe(junction: Junction): JunctionText {
		val descriptions = junction.branches.associateWith { describe(it) }
		return if (junction.isRoundabout) {
			JunctionText(junction, describeRoundabout(junction, descriptions), null, null)
		} else {
			JunctionText(junction, describeAhead(junction, descriptions), describeNear(junction, descriptions, false),
				describeNear(junction, descriptions, true))
		}
	}

	/** "Nearest intersection: 2 o'clock, 30 m away, 4 branches: ...", told from the user's [heading]. */
	fun describeNearest(junction: Junction, userLat: Double, userLon: Double, heading: Double): String {
		val location = junction.location
		val where = clockTowards(userLat, userLon, location.latitude, location.longitude, heading)
		val distance = OsmAndFormatter.getFormattedDistance(junction.distance.toFloat(), app)
		if (junction.isRoundabout) {
			val text = app.getString(R.string.nearest_roundabout, where, distance)
			val name = junction.roundaboutName
			return if (name.isNullOrEmpty()) text else app.getString(R.string.ltr_or_rtl_combine_via_comma, text, name)
		}
		val descriptions = junction.branches.associateWith { describe(it) }
		val list = branchList(junction, junction.branches, descriptions) { MapUtils.getClockHour(it.bearing, heading) }
		return app.getString(R.string.nearest_intersection, where, distance, junction.branches.size, list)
	}

	/** Whether the route turns at the junction: a roundabout, a branch taken not at 12 o'clock, or off the roads. */
	fun isTurn(junction: Junction): Boolean {
		val taken = junction.taken
		return when {
			junction.isRoundabout -> true
			taken != null -> junction.getClockHour(taken) != 12
			else -> !junction.departureBearing.isNaN()
		}
	}

	/** "Take 9 o'clock: Rue Victor Hugo", or the branch of a roundabout, or where the track leaves the roads. */
	fun describeTurn(junction: Junction): String {
		val taken = junction.taken
		return when {
			taken == null -> app.getString(R.string.intersection_track_off_road,
				clock(MapUtils.getClockHour(junction.departureBearing, junction.arrivalBearing)))
			else -> app.getString(if (junction.isRoundabout) R.string.roundabout_take else R.string.intersection_take,
				clock(junction.getClockHour(taken)), describe(taken))
		}
	}

	private fun describeAhead(junction: Junction, descriptions: Map<Branch, String>): String {
		val sentences = mutableListOf(title(junction))
		val taken = junction.taken
		if (junction.origin != null && taken == null && junction.departureBearing.isNaN()) {
			// Walking freely: the branch taken is not known, all the branches ahead are told
			val ahead = junction.branches.filter { it != junction.origin }
			sentences.add(app.getString(R.string.intersection_branch_list,
				branchList(junction, ahead, descriptions) { junction.getClockHour(it) }))
			return sentences.joinToString(SENTENCE_SEPARATOR)
		}
		if (taken != null) {
			sentences.add(app.getString(R.string.intersection_take, clock(junction.getClockHour(taken)),
				descriptions.getValue(taken)))
		} else {
			// The track leaves the roads here: only a clock position can say where
			sentences.add(app.getString(R.string.intersection_track_off_road,
				clock(MapUtils.getClockHour(junction.departureBearing, junction.arrivalBearing))))
		}
		val others = junction.others
		if (others.isNotEmpty()) {
			sentences.add(app.getString(R.string.intersection_other_branches,
				branchList(junction, others, descriptions) { junction.getClockHour(it) }))
		}
		return sentences.joinToString(SENTENCE_SEPARATOR)
	}

	private fun describeNear(junction: Junction, descriptions: Map<Branch, String>, withShape: Boolean): String? {
		val taken = junction.taken
		if (taken == null && !junction.departureBearing.isNaN()) {
			// Leaving the roads: already told ahead with its clock position
			return null
		}
		val sentences = mutableListOf<String>()
		if (withShape) {
			sentences.add(title(junction))
		}
		val others = junction.others
		if (taken != null) {
			sentences.add(app.getString(R.string.intersection_take, clock(junction.getClockHour(taken)),
				descriptions.getValue(taken)))
			if (others.isNotEmpty()) {
				sentences.add(app.getString(R.string.intersection_other_branches,
					branchList(junction, others, descriptions) { junction.getClockHour(it) }))
			}
		} else {
			sentences.add(app.getString(R.string.intersection_branch_list,
				branchList(junction, others, descriptions) { junction.getClockHour(it) }))
		}
		return app.getString(R.string.intersection_near, sentences.joinToString(SENTENCE_SEPARATOR))
	}

	private fun describeRoundabout(junction: Junction, descriptions: Map<Branch, String>): String {
		val name = junction.roundaboutName
		val count = junction.branches.size
		val sentences = mutableListOf(if (name.isNullOrEmpty()) app.getString(R.string.roundabout_branches, count)
		else app.getString(R.string.roundabout_branches_named, count, name))
		val taken = junction.taken
		val others = junction.others
		val hour: (Branch) -> Int = { junction.getClockHour(it) }
		if (taken != null) {
			sentences.add(app.getString(R.string.roundabout_take, clock(hour(taken)), descriptions.getValue(taken)))
			if (others.isNotEmpty()) {
				sentences.add(app.getString(R.string.intersection_other_branches,
					branchList(junction, others, descriptions, hour)))
			}
		} else if (others.isNotEmpty()) {
			sentences.add(app.getString(R.string.intersection_branch_list, branchList(junction, others, descriptions, hour)))
		}
		return sentences.joinToString(SENTENCE_SEPARATOR)
	}

	/** "crossroads", "goose-foot intersection with 5 branches"...; the number of branches when the shape is not clear. */
	private fun title(junction: Junction): String {
		val count = junction.branches.size
		val shape = if (shapeAnnounced()) junction.shape else null
		return when (shape) {
			null -> app.getString(R.string.intersection_branches, count)
			JunctionShape.FAN -> app.getString(R.string.intersection_shape_fan, count)
			JunctionShape.STAR -> app.getString(R.string.intersection_shape_star, count)
			else -> app.getString(SHAPE_NAMES.getValue(shape))
		}
	}

	/**
	 * "12 o'clock, Rue Victor Hugo; 3 o'clock, path", clockwise from straight ahead. The two carriageways of one street
	 * at the same hour are told once.
	 */
	private fun branchList(junction: Junction, branches: List<Branch>, descriptions: Map<Branch, String>,
	                       hour: (Branch) -> Int): String {
		return branches.sortedBy { hour(it) % 12 }
			.map { app.getString(R.string.ltr_or_rtl_combine_via_comma, clock(hour(it)), descriptions.getValue(it)) }
			.distinct()
			.joinToString(app.getString(R.string.intersection_branch_separator))
	}

	/** Name, otherwise what the way is: "Main Street", "path of City Park", "road, D 12". */
	private fun describe(branch: Branch): String {
		val name = branch.name
		// A name is enough, whatever the way: "Allée Jacques Rivette", not "footpath, Allée Jacques Rivette"
		if (!name.isNullOrEmpty()) {
			return name
		}
		var text = unnamedWayType(branch)
		if (text == null) {
			val type = app.getString(roadType(branch))
			text = if (branch.ref.isNullOrEmpty()) type else app.getString(R.string.ltr_or_rtl_combine_via_comma, type, branch.ref)
		}
		return when {
			branch.alongStreet != null -> app.getString(R.string.way_along, text, branch.alongStreet)
			branch.leadsTo != null -> app.getString(R.string.way_leading_to, text, branch.leadsTo)
			else -> text
		}
	}

	/**
	 * What an unnamed small way is, from where it goes: an alley of the park or cemetery it enters, the access to a car
	 * park, a forest or farm track, a passage between buildings. Null for the other ways, told by their type: a bare
	 * "footpath" or "service road" meant nothing to the user.
	 */
	private fun unnamedWayType(branch: Branch): String? {
		val highway = branch.highway
		val path = highway == "footway" || highway == "path" || highway == "pedestrian" || highway == "bridleway"
		val track = highway == "track"
		val service = highway == "service"
		val steps = highway == "steps"
		if (!path && !track && !service && !steps) {
			return null
		}
		val areas = surroundings.at(branch.probe.latitude, branch.probe.longitude)
		val ground = areas.filter { it.kind.value in PedestrianRoads.GROUNDS }.maxByOrNull { it.name.isNotEmpty() }
		val parking = areas.firstOrNull { it.kind.value == PedestrianRoads.PARKING }
		val values = areas.map { it.kind.value }
		val forest = values.any { it in FORESTS }
		val farm = values.any { it in FARMLAND }
		val builtUp = values.any { it in BUILT_UP }
		return when {
			steps -> ground?.let { comma(app.getString(R.string.way_type_steps), it.label(app)) }
				?: app.getString(R.string.way_type_steps)
			service && parking != null -> if (parking.name.isEmpty()) app.getString(R.string.way_type_parking_access)
			else comma(app.getString(R.string.way_type_parking_access), parking.name)
			ground != null -> comma(app.getString(R.string.way_type_alley_of), ground.label(app))
			service -> if (branch.service == "alley") app.getString(R.string.way_type_alley) else null
			track -> app.getString(when {
				forest -> R.string.way_type_forest_track
				farm -> R.string.way_type_farm_track
				else -> R.string.way_type_track
			})
			highway == "pedestrian" || highway == "bridleway" -> null
			forest -> app.getString(R.string.way_type_forest_path)
			// A footway is mostly a passage between buildings, a path a trail; the land use says where they are
			builtUp || (highway == "footway" && !farm) -> app.getString(R.string.way_type_passage)
			else -> app.getString(R.string.way_type_path)
		}
	}

	private fun comma(a: String, b: String) = app.getString(R.string.ltr_or_rtl_combine_via_comma, a, b)

	@StringRes
	private fun roadType(branch: Branch): Int {
		val highway = branch.highway ?: return R.string.way_type_other
		if (highway.endsWith("_link")) {
			return R.string.way_type_link
		}
		return when (highway) {
			"motorway" -> R.string.way_type_motorway
			"trunk" -> R.string.way_type_trunk
			"primary" -> R.string.way_type_primary
			"secondary" -> R.string.way_type_secondary
			"tertiary", "unclassified" -> R.string.way_type_minor
			"residential", "living_street" -> R.string.way_type_street
			"pedestrian" -> R.string.way_type_pedestrian
			"service" -> R.string.way_type_service
			"track" -> R.string.way_type_track
			"path" -> R.string.way_type_path
			"footway" -> R.string.way_type_footway
			"bridleway" -> R.string.way_type_bridleway
			"steps" -> R.string.way_type_steps
			else -> R.string.way_type_other
		}
	}

	fun clock(hour: Int): String = app.resources.getQuantityString(R.plurals.clock_position, hour, hour)

	/** Clock position of a point seen from another one, 12 o'clock towards [heading] in degrees. */
	fun clockTowards(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double, heading: Double): String =
		clock(MapUtils.getClockHour(MapUtils.getInitialBearing(fromLat, fromLon, toLat, toLon), heading))

	companion object {
		/** Areas read around the unnamed ways to say what they are (OSM tag, then values). */
		val SURROUNDING_KINDS = mapOf(
			"leisure" to setOf("park", "garden", "sports_centre"),
			"landuse" to setOf("cemetery", "forest", "farmland", "meadow", "orchard", "vineyard", "residential",
				"commercial", "retail", "industrial"),
			"natural" to setOf("wood"),
			"amenity" to setOf("grave_yard", "university", "college", "school", "hospital", PedestrianRoads.PARKING),
			"tourism" to setOf("zoo", "theme_park"))

		private const val SENTENCE_SEPARATOR = ". "
		private val FORESTS = setOf("forest", "wood")
		private val FARMLAND = setOf("farmland", "meadow", "orchard", "vineyard")
		private val BUILT_UP = setOf("residential", "commercial", "retail", "industrial")

		private val SHAPE_NAMES = mapOf(
			JunctionShape.CROSS to R.string.intersection_shape_cross,
			JunctionShape.X to R.string.intersection_shape_x,
			JunctionShape.T to R.string.intersection_shape_t,
			JunctionShape.FORK to R.string.intersection_shape_fork,
			JunctionShape.SIDE_RIGHT to R.string.intersection_shape_side_right,
			JunctionShape.SIDE_LEFT to R.string.intersection_shape_side_left,
			JunctionShape.BACK_RIGHT to R.string.intersection_shape_back_right,
			JunctionShape.BACK_LEFT to R.string.intersection_shape_back_left)
	}
}
