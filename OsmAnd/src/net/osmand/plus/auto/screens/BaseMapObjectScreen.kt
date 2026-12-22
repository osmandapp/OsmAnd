package net.osmand.plus.auto.screens

import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.text.SpannableString
import android.text.Spanned
import androidx.annotation.DrawableRes
import androidx.car.app.CarContext
import androidx.car.app.model.CarIcon
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.LifecycleOwner
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.auto.SurfaceRenderer
import net.osmand.plus.auto.TripUtils
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.OsmandMapTileView
import net.osmand.util.MapUtils

abstract class BaseMapObjectScreen(
	carContext: CarContext,
	private val markedObjects: List<CarMapObject>
) : BaseAndroidAutoScreen(carContext), SurfaceRenderer.SurfaceRendererCallback {

	private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
	private val pinBitmap by lazy {
		BitmapFactory.decodeResource(app.resources, R.drawable.map_pin_context_menu)
	}

	private val lastVisibleArea = Rect()
	private var mapCenterBeforeShift: LatLon? = null
	private var linkedBeforeShift = false

	init {
		lifecycle.addObserver(this)
	}

	override fun onResume(owner: LifecycleOwner) {
		super.onResume(owner)
		app.carNavigationSession?.navigationCarSurface?.setCallback(this)
		app.osmandMap.mapView.refreshMap()
	}

	override fun onPause(owner: LifecycleOwner) {
		super.onPause(owner)
		app.carNavigationSession?.navigationCarSurface?.removeCallback(this)
		app.osmandMap.mapView.refreshMap()
	}

	override fun onFrameRendered(canvas: Canvas, visibleArea: Rect, stableArea: Rect) {
		val mapView = app.carNavigationSession?.navigationCarSurface?.mapView ?: return
		val scale = app.osmandMap.carDensityScaleCoef
		val width = pinBitmap.width * scale
		val height = pinBitmap.height * scale
		val pinsRect = RectF()
		for (mapObject in markedObjects) {
			val pixel = NativeUtilities.getElevatedPixelFromLatLon(
				mapView.mapRenderer, mapView.rotatedTileBox, mapObject.latLon
			)
			val pinRect = RectF(pixel.x - width / 2, pixel.y - height, pixel.x + width / 2, pixel.y)
			canvas.drawBitmap(pinBitmap, null, pinRect, pinPaint)
			pinsRect.union(pinRect)
		}
		showHiddenPins(mapView, pinsRect, visibleArea)
	}

	override fun onElevationChanging(angle: Float) {
	}

	override fun onDestroy(owner: LifecycleOwner) {
		super.onDestroy(owner)
		val center = mapCenterBeforeShift ?: return
		if (!app.routingHelper.isRoutePlanningMode) {
			app.osmandMap.mapView.animatedDraggingThread.startMoving(center.latitude, center.longitude)
		}
		app.mapViewTrackingUtilities.isMapLinkedToLocation = linkedBeforeShift || app.routingHelper.isFollowingMode
	}

	private fun showHiddenPins(mapView: OsmandMapTileView, pinsRect: RectF, visibleArea: Rect) {
		val areaSettled = visibleArea == lastVisibleArea
		lastVisibleArea.set(visibleArea)
		if (!areaSettled || mapCenterBeforeShift != null || visibleArea.isEmpty || RectF(visibleArea).contains(pinsRect)) {
			return
		}
		mapCenterBeforeShift = LatLon(mapView.latitude, mapView.longitude)
		linkedBeforeShift = app.mapViewTrackingUtilities.isMapLinkedToLocation
		app.mapViewTrackingUtilities.isMapLinkedToLocation = false
		mapView.animatedDraggingThread.startMoving(
			markedObjects.map { it.latLon.latitude }.average(), markedObjects.map { it.latLon.longitude }.average()
		)
	}

	protected fun createRow(title: String, @DrawableRes iconId: Int, onClick: () -> Unit): Row.Builder {
		return Row.Builder()
			.setTitle(title)
			.setImage(CarIcon.Builder(IconCompat.createWithResource(carContext, iconId)).build())
			.setOnClickListener(onClick)
	}

	protected fun createDistanceText(mapObject: CarMapObject, vararg details: String?): CharSequence {
		val location = app.mapViewTrackingUtilities.defaultLocation
		val distance = MapUtils.getDistance(location, mapObject.latLon)
		val text = SpannableString((listOf(" ") + details.filterNotNull()).joinToString(" • "))
		text.setSpan(DistanceSpan.create(TripUtils.getDistance(app, distance)), 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
		return text
	}

	protected fun createMapTemplate(content: ListTemplate): Template {
		if (carContext.carAppApiLevel < MAP_WITH_CONTENT_API_LEVEL) {
			return content
		}
		return MapWithContentTemplate.Builder().setContentTemplate(content).build()
	}

	companion object {
		private const val MAP_WITH_CONTENT_API_LEVEL = 7
	}
}
