package net.osmand.plus.auto.screens

import android.content.Intent
import android.net.Uri
import androidx.car.app.CarContext
import androidx.car.app.HostException
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import net.osmand.PlatformUtil
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.search.history.HistoryEntry
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import net.osmand.util.MapUtils

class MapObjectMenuScreen(
	carContext: CarContext,
	private val mapObject: CarMapObject
) : BaseMapObjectScreen(carContext, listOf(mapObject)) {

	override fun getTemplate(): Template {
		val listBuilder = ItemList.Builder()
		listBuilder.addItem(createInfoRow())
		val directionsRow = createRow(
			app.getString(R.string.context_menu_item_directions_to), R.drawable.ic_action_gdirections_dark
		) { openDirections() }.build()
		if (app.targetPointsHelper.pointToNavigate != null && !isTargetPoint()) {
			listBuilder.addItem(
				createRow(app.getString(R.string.add_intermediate_point), R.drawable.ic_action_intermediate) {
					addIntermediatePoint()
				}.build()
			)
		}
		listBuilder.addItem(directionsRow)
		mapObject.phone?.let { phone ->
			listBuilder.addItem(createRow(phone, R.drawable.ic_action_call_dark) { call(phone) }.build())
		}
		if (!isFavorite()) {
			listBuilder.addItem(
				createRow(app.getString(R.string.add_to_favorites), R.drawable.ic_action_favorite) {
					addFavorite()
				}.build()
			)
		}
		listBuilder.addItem(
			createRow(app.getString(R.string.shared_string_add_to_map_markers), R.drawable.ic_action_marker_dark) {
				addMapMarker()
			}.build()
		)
		val header = Header.Builder()
			.setTitle(mapObject.getTitle(app))
			.setStartHeaderAction(Action.BACK)
			.build()
		return createMapTemplate(
			ListTemplate.Builder().setHeader(header).setSingleList(listBuilder.build()).build()
		)
	}

	private fun createInfoRow(): Row {
		val distance = createDistanceText(mapObject, mapObject.openingHours)
		val type = mapObject.getType(app)?.takeIf { it != mapObject.getTitle(app) }
		val rowBuilder = Row.Builder()
		if (type != null) {
			rowBuilder.setTitle(type).addText(distance)
		} else {
			rowBuilder.setTitle(distance)
		}
		mapObject.address?.let { rowBuilder.addText(it) }
		return rowBuilder.build()
	}

	private fun call(phone: String) {
		try {
			carContext.startCarApp(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)))
		} catch (e: HostException) {
			LOG.error("Failed to open the dialer", e)
		} catch (e: SecurityException) {
			LOG.error("Failed to open the dialer", e)
		}
	}

	private fun openDirections() {
		val destination = app.targetPointsHelper.pointToNavigate
		if (app.routingHelper.isFollowingMode && destination != null) {
			val description = app.getString(R.string.new_destination_point_dialog) + " " + destination.onlyName
			screenManager.push(
				ConfirmScreen(carContext, app.getString(R.string.replace_destination_point), description, { showRoutePreview() })
			)
		} else {
			showRoutePreview()
		}
	}

	private fun showRoutePreview() {
		val settingsAction = app.carNavigationSession?.settingsAction ?: return
		val latLon = mapObject.latLon
		val result = SearchResult()
		result.location = latLon
		result.objectType = ObjectType.RECENT_OBJ
		result.`object` = HistoryEntry(latLon.latitude, latLon.longitude, mapObject.getNamedDescription(app), HistorySource.SEARCH)
		openRoutePreview(settingsAction, result)
	}

	private fun addIntermediatePoint() {
		val targets = app.targetPointsHelper
		targets.navigateToPoint(mapObject.latLon, true, targets.intermediatePoints.size, mapObject.getNamedDescription(app))
		closeWithToast()
	}

	private fun isTargetPoint(): Boolean {
		return app.targetPointsHelper.intermediatePointsWithTarget.any {
			MapUtils.areLatLonEqual(mapObject.latLon, it.latLon)
		}
	}

	private fun isFavorite(): Boolean {
		return app.favoritesHelper.favouritePoints.any {
			it.isVisible && MapUtils.areLatLonEqual(mapObject.latLon, LatLon(it.latitude, it.longitude))
		}
	}

	private fun addFavorite() {
		val latLon = mapObject.latLon
		val title = mapObject.getTitle(app)
		val name = app.favoritesHelper.getGroup("")?.getUniquePointName(title) ?: title
		val favorite = FavouritePoint(latLon.latitude, latLon.longitude, name, "")
		mapObject.address?.let { favorite.address = it }
		val amenity = mapObject.amenity
		val renderedObject = mapObject.renderedObject
		if (amenity != null) {
			favorite.amenityOriginName = amenity.toStringEn()
			favorite.iconId = RenderingIcons.getPreselectedIconId(app, amenity)
			favorite.setAmenityExtensions(amenity.getAmenityExtensions(app.poiTypes, true, true, app.language))
		} else if (renderedObject != null) {
			favorite.amenityOriginName = renderedObject.toStringEn()
			renderedObject.iconRes?.let { RenderingIcons.getResId(it) }?.let { favorite.iconId = it }
		}
		if (app.favoritesHelper.addFavourite(favorite)) {
			closeWithToast()
		} else {
			finishMenu()
		}
	}

	private fun addMapMarker() {
		app.mapMarkersHelper.addMapMarker(mapObject.latLon, mapObject.getNamedDescription(app), null)
		closeWithToast()
	}

	private fun closeWithToast() {
		app.toastHelper.showCarToast(app.getString(R.string.shared_string_added), false)
		finishMenu()
	}

	private fun finishMenu() {
		setResult(true)
		finish()
	}

	companion object {
		private val LOG = PlatformUtil.getLog(MapObjectMenuScreen::class.java)
	}
}
