package net.osmand.plus.auto.screens

import android.graphics.PointF
import net.osmand.NativeLibrary.RenderedObject
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.PointDescription
import net.osmand.osm.PoiType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.mapcontextmenu.controllers.AmenityMenuController
import net.osmand.plus.mapcontextmenu.controllers.RenderedObjectMenuController
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.plus.views.layers.POIMapLayer
import net.osmand.plus.views.layers.SelectedMapObject
import net.osmand.util.OpeningHoursParser

data class CarMapObject(
	val latLon: LatLon,
	val description: PointDescription,
	val amenity: Amenity?,
	val poiType: PoiType? = null,
	val renderedObject: RenderedObject? = null
) {
	val phone: String?
		get() = amenity?.phone?.split(";", ",")?.firstOrNull()?.trim()?.ifEmpty { null }

	val openingHours: String?
		get() = amenity?.openingHours?.let { OpeningHoursParser.getInfo(it) }?.firstOrNull()?.info

	val address: String?
		get() = listOfNotNull(
			amenity?.getAdditionalInfo(Amenity.ADDR_STREET),
			amenity?.getAdditionalInfo(Amenity.ADDR_HOUSENUMBER)
		).filter { it.isNotEmpty() }.joinToString(" ").ifEmpty { null }

	private fun isRoadObstacle(app: OsmandApplication): Boolean {
		val type = poiType ?: amenity?.subType?.substringBefore(';')?.let { app.poiTypes.getPoiTypeByKey(it) }
		return type != null && type.keyName != BORDER_CONTROL_TYPE
				&& (type.osmTag in ROAD_OBSTACLE_TAGS || type.keyName in ROAD_OBSTACLE_TYPES)
	}

	fun getTitle(app: OsmandApplication): String {
		return description.getSimpleName(app, false).ifEmpty {
			getType(app) ?: PointDescription.getLocationNamePlain(app, latLon.latitude, latLon.longitude)
		}
	}

	fun getNamedDescription(app: OsmandApplication): PointDescription {
		return if (description.name.isEmpty()) PointDescription(description.type, getTitle(app)) else description
	}

	fun getType(app: OsmandApplication): String? {
		val type = amenity?.let { AmenityMenuController.getTypeStr(app, it) } ?: description.typeName
		return type?.ifEmpty { null }
	}

	companion object {

		private const val BORDER_CONTROL_TYPE = "border_control"
		private val ROAD_OBSTACLE_TAGS = setOf("barrier", "hazard", "traffic_calming")
		private val ROAD_OBSTACLE_TYPES = setOf(
			"traffic_signals", "highway_crossing", "railway_level_crossing", "highway_steps",
			"mini_roundabout", "turning_circle", "street_lamp"
		)

		fun collect(app: OsmandApplication, mapView: OsmandMapTileView, point: PointF): List<CarMapObject> {
			val selectionHelper = app.osmandMap.mapLayers.contextMenuLayer.selectionHelper
			val result = selectionHelper.collectObjectsFromMap(point, mapView.rotatedTileBox, false)
			return result.processedObjects
				.mapNotNull { create(app, it) }
				.filterNot { it.isRoadObstacle(app) }
				.distinctBy { it.getTitle(app) to it.latLon }
		}

		private fun create(app: OsmandApplication, selected: SelectedMapObject): CarMapObject? {
			val poiLayer = app.osmandMap.mapLayers.poiMapLayer
			val selectedObject = selected.`object`
			if (selectedObject is RenderedObject) {
				return createFromRenderedObject(app, poiLayer, selectedObject)
			}
			val provider = selected.provider ?: return null
			val latLon = provider.getObjectLocation(selectedObject) ?: return null
			val description = provider.getObjectName(selectedObject) ?: return null
			return CarMapObject(latLon, description, poiLayer.getAmenity(selectedObject))
		}

		private fun createFromRenderedObject(
			app: OsmandApplication, poiLayer: POIMapLayer, renderedObject: RenderedObject
		): CarMapObject? {
			val resourceManager = app.resourceManager
			val details = resourceManager.amenitySearcher.searchDetailedObject(
				renderedObject, resourceManager.defaultAmenitySearchSettings
			)
			val latLon = renderedObject.latLon ?: details?.location ?: return null
			val amenity = details?.syntheticAmenity
			if (amenity != null) {
				val description = poiLayer.getObjectName(amenity) ?: return null
				return CarMapObject(latLon, description, amenity)
			}
			val type = renderedObject.tags.values.firstNotNullOfOrNull { app.poiTypes.getPoiTypeByKey(it) } ?: return null
			val settings = app.settings
			val name = RenderedObjectMenuController.getName(
				renderedObject, settings.MAP_PREFERRED_LOCALE.get().lowercase(), settings.MAP_TRANSLITERATE_NAMES.get()
			)
			return CarMapObject(
				latLon, PointDescription(PointDescription.POINT_TYPE_POI, type.translation, name), null, type, renderedObject
			)
		}
	}
}
