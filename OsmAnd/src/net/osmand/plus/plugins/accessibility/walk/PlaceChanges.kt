package net.osmand.plus.plugins.accessibility.walk

import net.osmand.PlatformUtil
import net.osmand.data.City
import net.osmand.data.City.CityType
import net.osmand.data.LatLon
import net.osmand.data.PlaceOutline
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.OsmAndFormatter
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToLong

/**
 * Tells the user walking about the places they enter or leave: named closed places (parks, cemeteries, campuses, car
 * parks...) read from the map outlines, and towns or villages, from the address of the position. A change is only
 * told once seen at two checks in a row, so that the GPS jumping across a boundary does not tell it again and again.
 * [check] reads map files: use it from the [WalkAssist] thread only.
 */
class PlaceChanges(private val app: OsmandApplication) {

	private val areas = MapAreas(app, PLACE_KINDS)

	/**
	 * Places the user is told to be in, by label; null before the first check, which tells nothing. By label, as a
	 * square or a park is often drawn in several pieces with the same name: walking from one to the next is not leaving.
	 */
	private var confirmedInside: MutableSet<String>? = null
	private var previousInside: Map<String, MapAreas.Area> = emptyMap()
	/** The confirmed places that are squares: leaving them is not told. */
	private val squares = mutableSetOf<String>()
	/** Position of the previous check: when an entry is confirmed, the first position seen inside, near the edge. */
	private var previousPosition: LatLon? = null

	private var confirmedLocality: String? = null
	private var previousLocality: String? = null

	/**
	 * @param describe also tell the side entered by, the shape and the size of a place
	 * @return the sentences to say: "Leaving: ..." first, then "Entering: ..."
	 */
	fun check(lat: Double, lon: Double, describe: Boolean): List<String> {
		val inside = try {
			areas.at(lat, lon)
				// Most unnamed places are left out: small squares and school yards would make too many announcements
				.filter { (it.name.isNotEmpty() || it.kind.value in UNNAMED_KINDS) && !isStreetSurface(it) }
				.associateBy { it.label(app) }
		} catch (e: IOException) {
			LOG.error("Place outlines could not be read", e)
			return emptyList()
		}
		val res = mutableListOf<String>()
		val confirmed = confirmedInside
		if (confirmed == null) {
			confirmedInside = inside.keys.toMutableSet()
		} else {
			for (label in confirmed.toList()) {
				if (label !in inside && label !in previousInside) {
					confirmed.remove(label)
					if (!squares.remove(label)) {
						res.add(app.getString(R.string.place_left, label))
					}
				}
			}
			for ((label, area) in inside) {
				if (label in previousInside && confirmed.add(label)) {
					res.add(when {
						// An open square is crossed, not entered: no side, shape nor leaving (user, 28/12/2026)
						area.isSquare -> {
							squares.add(label)
							app.getString(R.string.place_crossing, label)
						}
						describe -> describeEntry(label, area, previousPosition ?: LatLon(lat, lon))
						else -> app.getString(R.string.place_entered, label)
					})
				}
			}
		}
		previousInside = inside
		previousPosition = LatLon(lat, lon)
		return res
	}

	/**
	 * Takes the town, village or city district of the position address and tells whether a new one is entered.
	 * Districts of big cities are only told when they are an arrondissement: the address of the same street gives
	 * either its arrondissement or one of its quarters, both stored as districts, and the user
	 * only wants the arrondissement. A quarter keeps the previous locality.
	 *
	 * @return "Entering Springfield." or null
	 */
	fun checkLocality(city: City?): String? {
		if (city == null || (city.type in DISTRICT_TYPES && !city.name.lowercase(Locale.ROOT).contains("arrondissement"))) {
			return null
		}
		val locality = city.getName(app.settings.MAP_PREFERRED_LOCALE.get(), app.settings.MAP_TRANSLITERATE_NAMES.get())
		if (locality.isNullOrEmpty()) {
			return null
		}
		var res: String? = null
		if (confirmedLocality == null) {
			confirmedLocality = locality
		} else if (locality != confirmedLocality && locality == previousLocality) {
			confirmedLocality = locality
			res = app.getString(R.string.locality_entered, locality)
		}
		previousLocality = locality
		return res
	}

	/**
	 * A pedestrian area much longer than wide is the paved surface of a street drawn as an area, beside the street line
	 * with the same name (often 100 m by 10), not a square to enter.
	 */
	private fun isStreetSurface(area: MapAreas.Area): Boolean {
		return area.kind.tag == "area:highway" && PlaceOutline(area.outer).elongation >= STREET_AREA_ELONGATION
	}

	/** "Entering: Jardin Atlantique, from the north side. Square shape, about 150 m by 150." */
	private fun describeEntry(label: String, area: MapAreas.Area, at: LatLon): String {
		val outline = PlaceOutline(area.outer)
		val side = app.getString(COMPASS[outline.getSide(at.latitude, at.longitude)])
		val text = app.getString(R.string.place_entered_side, label, side)
		val shape = outline.shape ?: return text
		val length = rounded(outline.length)
		val width = rounded(outline.width).toString()
		val lengthText = OsmAndFormatter.getFormattedDistance(length.toFloat(), app)
		if (shape == PlaceOutline.Shape.IRREGULAR) {
			// "Irregular shape" told nothing to the user: the size alone
			return text + " " + app.getString(R.string.place_size, lengthText, width)
		}
		var shapeText = app.getString(SHAPE_NAMES.getValue(shape))
		if (outline.isElongated && shape != PlaceOutline.Shape.SQUARE) {
			val axis = AXES[(((outline.axis + 22.5) % 180) / 45).toInt()]
			shapeText = app.getString(R.string.place_shape_elongated, shapeText, app.getString(axis))
		}
		return text + " " + app.getString(R.string.place_shape_size, shapeText, lengthText, width)
	}

	/** Metres rounded to 10 below 100 m, to 50 above: the outline is not the fence to the metre. */
	private fun rounded(metres: Double): Long {
		return if (metres < 100) (metres / 10).roundToLong() * 10 else (metres / 50).roundToLong() * 50
	}

	private companion object {
		val LOG = PlatformUtil.getLog(PlaceChanges::class.java)

		/**
		 * Kinds of places told (OSM tag, then values): places with a limit the user enters and leaves, often closed by a
		 * fence or a wall, where the way around changes; and squares, which the maps store as area:highway=pedestrian.
		 */
		val PLACE_KINDS = mapOf(
			"leisure" to setOf("park", "garden", "nature_reserve"),
			"landuse" to setOf("cemetery"),
			"amenity" to setOf("grave_yard", "university", "college", "school", "hospital", PedestrianRoads.PARKING),
			"tourism" to setOf("zoo", "theme_park"),
			"place" to setOf("square"),
			"area:highway" to setOf("pedestrian"))

		/** Kinds told even without a name: a car park is worth knowing about, with cars moving around. */
		val UNNAMED_KINDS = setOf(PedestrianRoads.PARKING)

		/** Length over width from which a pedestrian area is a street surface. */
		const val STREET_AREA_ELONGATION = 4.0

		/** Address localities that are parts of a city rather than a town or village. */
		val DISTRICT_TYPES = setOf(CityType.SUBURB, CityType.BOROUGH, CityType.DISTRICT, CityType.NEIGHBOURHOOD,
			CityType.CENSUS)

		val COMPASS = intArrayOf(R.string.north, R.string.north_east, R.string.east, R.string.south_east,
			R.string.south, R.string.south_west, R.string.west, R.string.north_west)
		val AXES = intArrayOf(R.string.place_axis_north_south, R.string.place_axis_northeast_southwest,
			R.string.place_axis_east_west, R.string.place_axis_northwest_southeast)
		val SHAPE_NAMES = mapOf(
			PlaceOutline.Shape.ROUND to R.string.place_shape_round,
			PlaceOutline.Shape.OVAL to R.string.place_shape_oval,
			PlaceOutline.Shape.TRIANGLE to R.string.place_shape_triangle,
			PlaceOutline.Shape.SQUARE to R.string.place_shape_square,
			PlaceOutline.Shape.RECTANGLE to R.string.place_shape_rectangle,
			PlaceOutline.Shape.FOUR_SIDES to R.string.place_shape_four_sides,
			PlaceOutline.Shape.FIVE_SIDES to R.string.place_shape_five_sides,
			PlaceOutline.Shape.SIX_SIDES to R.string.place_shape_six_sides)
	}
}
