package net.osmand.plus.views.mapwidgets.widgets

import android.text.TextUtils
import android.util.TypedValue
import android.view.View
import net.osmand.Location
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.WidgetSize
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.OsmAndFormatterParams
import net.osmand.plus.views.DirectionDrawable
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.widgetstates.FixedMarkerPlace
import net.osmand.plus.views.mapwidgets.widgetstates.FixedMarkerWidgetState
import net.osmand.util.MapUtils
import kotlin.math.abs
import kotlin.math.max

class FixedMarkerWidget(
	mapActivity: MapActivity,
	private val fixedMarkerState: FixedMarkerWidgetState,
	customId: String?,
	panel: WidgetsPanel?
) : SimpleWidget(mapActivity, WidgetType.FIXED_MARKER, customId, panel) {

	private val arrow = DirectionDrawable(app, 0f, 0f)
	private var arrowColorId = 0
	private var arrowAngle = Float.NaN

	private var place: FixedMarkerPlace? = null
	private var cachedPlaceValue: String? = null
	private var cachedFavoritesTime = -1L
	private var cachedAppMode: ApplicationMode? = null
	private var cachedValue: Pair<String, String?>? = null

	override fun setupView(view: View) {
		super.setupView(view)
		setText(NO_VALUE, null)
	}

	override fun getOnClickListener() = View.OnClickListener { showPlaceOnMap() }

	override fun getWidgetState(): FixedMarkerWidgetState = fixedMarkerState

	override fun shouldShowIcon() = true

	override fun isMetricSystemDepended() = true

	override fun copySettingsFromMode(sourceAppMode: ApplicationMode, appMode: ApplicationMode, customId: String?) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId)
		fixedMarkerState.copyPrefsFromMode(sourceAppMode, appMode, customId)
	}

	override fun recreateViewInternal() {
		cachedValue = null
		super.recreateViewInternal()
	}

	override fun getWidgetName(): String? {
		val place = place ?: return super.getWidgetName()
		return if (isShowOnlyName()) "" else getPlaceName(place)
	}

	override fun updateSimpleWidgetInfo(drawSettings: DrawSettings?) {
		updatePlace()
		updateArrowIcon()
		updateDirection()

		val value = getValue()
		if (isUpdateNeeded || cachedValue != value) {
			cachedValue = value
			if (isShowOnlyName()) {
				applyNameStyle()
			}
			setText(value.first, value.second)
		}
		updateWidgetName()
	}

	private fun updatePlace() {
		val appMode = settings.applicationMode
		val placeValue = fixedMarkerState.placePref.get()
		val favoritesTime = app.favoritesHelper.lastModifiedTime
		if (cachedAppMode != appMode || cachedPlaceValue != placeValue || cachedFavoritesTime != favoritesTime) {
			place = fixedMarkerState.getPlace(appMode)
			cachedAppMode = appMode
			cachedPlaceValue = fixedMarkerState.placePref.get()
			cachedFavoritesTime = favoritesTime
		}
	}

	private fun getValue(): Pair<String, String?> {
		val place = place ?: return Pair(NO_VALUE, null)
		if (isShowOnlyName()) {
			return Pair(getPlaceName(place), null)
		}
		val distance = OsmAndFormatter.getFormattedDistanceValue(
			getDistanceAndBearing(place)[0], app, OsmAndFormatterParams.NO_TRAILING_ZEROS
		)
		return Pair(distance.value, distance.unit)
	}

	private fun updateArrowIcon() {
		if (place == null) {
			setImageDrawable(fixedMarkerState.getSettingsIconId(isNightMode))
			return
		}
		val colorId = ColorUtilities.getActiveColorId(isNightMode)
		if (arrowColorId != colorId) {
			arrowColorId = colorId
			arrow.setImage(R.drawable.ic_arrow_marker_diretion, colorId)
		}
		if (imageView.drawable !== arrow) {
			setImageDrawable(arrow)
		}
	}

	fun updateDirection() {
		val place = place ?: return
		val angle = getDistanceAndBearing(place)[1] + getDirectionOffset()
		if (arrowAngle.isNaN() || abs(MapUtils.degreesDiff(angle.toDouble(), arrowAngle.toDouble())) >= MIN_ANGLE_CHANGE) {
			arrowAngle = angle
			arrow.setAngle(angle)
			imageView.invalidate()
		}
	}

	private fun getDirectionOffset(): Float {
		val location = locationProvider.lastKnownLocation
		val heading = locationProvider.heading
		return when {
			location != null && location.hasBearing() && location.speed >= MIN_SPEED -> -location.bearing
			heading != null -> -heading
			else -> mapActivity.mapRotate
		}
	}

	private fun getDistanceAndBearing(place: FixedMarkerPlace): FloatArray {
		val result = FloatArray(2)
		val from = app.mapViewTrackingUtilities.defaultLocation
		Location.distanceBetween(from.latitude, from.longitude, place.latitude, place.longitude, result)
		return result
	}

	private fun applyNameStyle() {
		val sizeId = when (widgetSizePref.get()) {
			WidgetSize.LARGE -> R.dimen.simple_widget_value_medium_size
			WidgetSize.MEDIUM -> R.dimen.simple_widget_value_small_size
			else -> R.dimen.map_widget_text_size
		}
		textView.setTextSize(TypedValue.COMPLEX_UNIT_PX, app.resources.getDimension(sizeId))
		textView.setEllipsize(TextUtils.TruncateAt.END)
		if (!isVerticalWidget) {
			textView.setMaxWidth(app.resources.getDimensionPixelSize(R.dimen.side_widget_name_max_width_large))
		}
	}

	private fun isShowOnlyName() = fixedMarkerState.showOnlyNamePref.get()

	private fun getPlaceName(place: FixedMarkerPlace) =
		fixedMarkerState.getName(settings.applicationMode, place)

	private fun showPlaceOnMap() {
		val place = place ?: return
		val mapView = mapActivity.mapView
		mapView.animatedDraggingThread.startMoving(
			place.latitude, place.longitude, max(mapView.zoom, SHOW_PLACE_MIN_ZOOM)
		)
	}

	companion object {
		private const val MIN_SPEED = 1f
		private const val MIN_ANGLE_CHANGE = 1.0
		private const val SHOW_PLACE_MIN_ZOOM = 15
	}
}
