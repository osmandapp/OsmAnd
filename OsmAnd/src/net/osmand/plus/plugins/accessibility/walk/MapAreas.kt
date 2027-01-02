package net.osmand.plus.plugins.accessibility.walk

import com.vividsolutions.jts.algorithm.RayCrossingCounter
import com.vividsolutions.jts.geom.Coordinate
import com.vividsolutions.jts.geom.Location
import net.osmand.binary.BinaryMapIndexReader
import net.osmand.binary.BinaryMapIndexReader.MapIndex
import net.osmand.binary.BinaryMapIndexReader.TagValuePair
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.resources.ResourceManager.BinaryMapReaderResourceType
import net.osmand.util.MapUtils

/**
 * Outlines of areas of some kinds (parks, cemeteries, forests...) read from the maps around a position, to tell which
 * of them contain a point. Reads map files: use it from the [WalkAssist] thread only.
 *
 * @param kinds the kinds of areas kept: OSM tag, then values
 */
class MapAreas(private val app: OsmandApplication, private val kinds: Map<String, Set<String>>) {

	class Area(
		val id: Long,
		/** OSM tag and value giving the kind of area, like leisure=park. */
		val kind: TagValuePair,
		val name: String,
		/** Outline, {x0, y0, x1, y1...} in 31-bit tile coordinates. */
		val outer: IntArray,
		inner: Array<IntArray>?
	) {
		private val outerRing = toRing(outer)
		private val innerRings = inner?.map { toRing(it) } ?: emptyList()

		fun contains(x: Int, y: Int): Boolean {
			val p = Coordinate(x.toDouble(), y.toDouble())
			return RayCrossingCounter.locatePointInRing(p, outerRing) != Location.EXTERIOR
					&& innerRings.none { RayCrossingCounter.locatePointInRing(p, it) == Location.INTERIOR }
		}

		/** A square or a pedestrian area: its name says what it is ("Place Flora Tristan"), its tag would confuse. */
		val isSquare: Boolean
			get() = kind.tag == "place" || kind.tag == "area:highway"

		/** "Parc des Buttes" when the name says what it is, otherwise "cemetery, Saint-Jean"; "parking" without name. */
		fun label(app: OsmandApplication): String {
			if (name.isNotEmpty() && isSquare) {
				return name
			}
			// Some translations end with a (narrow) non-breaking space: "École\u202F"
			val type = app.poiTypes.getAnyPoiTypeByKey(kind.value)
			val what = (type?.translation ?: kind.value).trim { it.isWhitespace() || it == '\u00A0' || it == '\u202F' }
			return when {
				name.isEmpty() -> what
				what.isEmpty() || name.contains(what, ignoreCase = true) -> name
				else -> app.getString(R.string.ltr_or_rtl_combine_via_comma, what, name)
			}
		}

		private fun toRing(points: IntArray): Array<Coordinate> {
			val n = points.size / 2
			val closed = n > 0 && points[0] == points[2 * n - 2] && points[1] == points[2 * n - 1]
			return Array(if (closed) n else n + 1) { i ->
				val j = i % n
				Coordinate(points[2 * j].toDouble(), points[2 * j + 1].toDouble())
			}
		}
	}

	private val areas = mutableListOf<Area>()
	private var loadCentre: LatLon? = null

	/** The areas containing the point, reading the maps first when it is far from the last point asked. */
	fun at(lat: Double, lon: Double): List<Area> {
		val centre = loadCentre
		if (centre == null || MapUtils.getDistance(centre.latitude, centre.longitude, lat, lon) > RELOAD_DISTANCE) {
			load(lat, lon)
		}
		val x = MapUtils.get31TileNumberX(lon)
		val y = MapUtils.get31TileNumberY(lat)
		return areas.filter { it.contains(x, y) }
	}

	private fun load(lat: Double, lon: Double) {
		areas.clear()
		loadCentre = LatLon(lat, lon)
		val bbox = MapUtils.calculateLatLonBbox(lat, lon, LOAD_RADIUS)
		val left = MapUtils.get31TileNumberX(bbox.left)
		val right = MapUtils.get31TileNumberX(bbox.right)
		val top = MapUtils.get31TileNumberY(bbox.top)
		val bottom = MapUtils.get31TileNumberY(bbox.bottom)
		val filter = BinaryMapIndexReader.SearchFilter { types, root -> kindOf(types.toArray(), root) != null }
		val seen = HashSet<Long>()
		for (resource in app.resourceManager.fileReaders) {
			val shallow = if (resource.isClosed) null else resource.shallowReader
			if (shallow == null || shallow.isBasemap || !shallow.containsMapData(left, top, right, bottom, ZOOM)) {
				continue
			}
			val reader = resource.getReader(BinaryMapReaderResourceType.WALK_ASSIST) ?: continue
			val request = BinaryMapIndexReader.buildSearchRequest(left, right, top, bottom, ZOOM, filter)
			for (o in reader.searchMapIndex(request)) {
				val kind = kindOf(o.types, o.mapIndex)
				// Outlines may be stored as areas or as closed lines; a single point may report a closed line too
				if (!(o.isArea || o.isCycle) || o.pointsLength < 4 || kind == null || !seen.add(o.id)) {
					continue
				}
				val outer = IntArray(o.pointsLength * 2)
				for (i in 0 until o.pointsLength) {
					outer[2 * i] = o.getPoint31XTile(i)
					outer[2 * i + 1] = o.getPoint31YTile(i)
				}
				areas.add(Area(o.id, kind, o.name ?: "", outer, o.polygonInnerCoordinates))
			}
		}
	}

	private fun kindOf(types: IntArray?, root: MapIndex): TagValuePair? {
		types ?: return null
		for (t in types) {
			val pair = root.decodeType(t)
			if (pair != null && kinds[pair.tag]?.contains(pair.value) == true) {
				return pair
			}
		}
		return null
	}

	private companion object {
		/** Metres: the outlines are loaded around the asked point within this distance. */
		const val LOAD_RADIUS = 500
		/** Metres: they are loaded again when a point is asked this far from where they were loaded. */
		const val RELOAD_DISTANCE = 250.0
		/** Map zoom the outlines are read at: detailed enough for small parks. */
		const val ZOOM = 16
	}
}
