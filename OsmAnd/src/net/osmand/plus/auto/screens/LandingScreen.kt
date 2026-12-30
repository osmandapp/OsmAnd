package net.osmand.plus.auto.screens

import android.graphics.Canvas
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.car.app.CarContext
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Item
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import net.osmand.Location
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads
import net.osmand.plus.auto.HomeWorkPoints
import net.osmand.plus.auto.NavigationSession
import net.osmand.plus.auto.SurfaceRenderer.SurfaceRendererCallback
import net.osmand.plus.myplaces.favorites.FavoritesListener

class LandingScreen(
    carContext: CarContext,
    private val settingsAction: Action) : BaseAndroidAutoScreen(carContext), OsmAndLocationListener, SurfaceRendererCallback {
    @DrawableRes
    private var compassResId = R.drawable.ic_compass_niu

    /** Time of the first location with a speed above the threshold, 0 if the vehicle is not moving. */
    private var movingSinceTime = 0L
    private var autoFreeRideStarted = false

    private val homeWorkPoints = HomeWorkPoints(app)
    private val favoritesListener = object : FavoritesListener {
        override fun onFavoritesLoaded() {
            app.runInUIThread {
                invalidate()
                openPendingDestination()
            }
        }
    }

    private var pendingDestination: SpecialPointType? = null

    /** No map is downloaded where the car is, so the menu starts with the map downloads. */
    private var noMapHere = false
    private val downloads = CarMapDownloads(carContext)
    private val downloadsRefresh = object : Runnable {
        private var restored = false
        private var downloading = false

        override fun run() {
            if (lifecycle.currentState != Lifecycle.State.RESUMED) {
                return
            }
            if (!restored) {
                restored = downloads.restoreDownloads()
            }
            if (!locationChecked) {
                updateNoMapHere(app.locationProvider.lastKnownLocation)
            }
            val wasDownloading = downloading
            downloading = app.downloadThread.isDownloading
            if (downloading) {
                invalidate()
            } else if (wasDownloading) {
                updateNoMapHere(app.locationProvider.lastKnownLocation)
                invalidate()
            }
            handler.postDelayed(this, DOWNLOADS_REFRESH_MS)
        }
    }
    private val handler = Handler(Looper.getMainLooper())

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onResume(owner: LifecycleOwner) {
                app.carNavigationSession?.updateCarNavigation(app.locationProvider.lastKnownLocation)
                movingSinceTime = 0
                autoFreeRideStarted = false
                updateNoMapHere(app.locationProvider.lastKnownLocation)
                app.locationProvider.addLocationListener(this@LandingScreen)
                handler.postDelayed(downloadsRefresh, DOWNLOADS_REFRESH_MS)
                app.favoritesHelper.addListener(favoritesListener)
                app.carNavigationSession?.navigationCarSurface?.setCallback(this@LandingScreen)
            }

            override fun onPause(owner: LifecycleOwner) {
                app.locationProvider.removeLocationListener(this@LandingScreen)
                handler.removeCallbacks(downloadsRefresh)
                app.favoritesHelper.removeListener(favoritesListener)
                pendingDestination = null
                app.carNavigationSession?.navigationCarSurface?.removeCallback(this@LandingScreen)
                movingSinceTime = 0
            }
        })
    }

    /**
     * Starts the free ride mode automatically when the vehicle is driving for a while,
     * so the map is shown without any interaction with the head unit. See issue #25783.
     */
    override fun updateLocation(location: Location?) {
        if (location != null && !noMapHere && !locationChecked) {
            app.runInUIThread { updateNoMapHere(location) }
        }
        if (autoFreeRideStarted || app.routingHelper.isRouteCalculated
            || location == null || !location.hasSpeed() || location.speed < AUTO_FREE_RIDE_MIN_SPEED) {
            movingSinceTime = 0
            return
        }
        val time = System.currentTimeMillis()
        if (movingSinceTime == 0L) {
            movingSinceTime = time
        } else if (time - movingSinceTime >= AUTO_FREE_RIDE_DELAY) {
            movingSinceTime = 0
            app.runInUIThread { startFreeRide() }
        }
    }

    override fun onFrameRendered(canvas: Canvas, visibleArea: Rect, stableArea: Rect) {
    }

    override fun onElevationChanging(angle: Float) {
    }

    override fun onMapClick(x: Float, y: Float) {
        openMapObjects(x, y)
    }

    private var locationChecked = false

    private fun updateNoMapHere(location: Location?) {
        if (location == null || app.isApplicationInitializing) {
            return
        }
        locationChecked = true
        val indexes = app.downloadThread.indexes
        val noMap = !indexes.hasDownloadedMapsAt(LatLon(location.latitude, location.longitude), false)
        if (noMap != noMapHere) {
            noMapHere = noMap
            invalidate()
        }
    }

    private fun startFreeRide() {
        if (!autoFreeRideStarted && lifecycle.currentState == Lifecycle.State.RESUMED
            && !app.routingHelper.isRouteCalculated) {
            autoFreeRideStarted = true
            onCategoryClick(PlaceCategory.FREE_MODE)
        }
    }

    override fun getConstraintLimitType(): Int = ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST

    private fun getCategories(maxCount: Int): List<PlaceCategory> {
        val showMarkers = PlaceCategory.entries.size <= maxCount
        return PlaceCategory.entries.filter { it != PlaceCategory.MAP_MARKERS || showMarkers }
    }

    private fun openPendingDestination() {
        val type = pendingDestination ?: return
        if (app.favoritesHelper.isFavoritesLoaded && lifecycle.currentState == Lifecycle.State.RESUMED) {
            pendingDestination = null
            app.favoritesHelper.getSpecialPoint(type)?.let { openDestination(it) }
        }
    }

    private fun openDestination(point: FavouritePoint) {
        screenManager.pushForResult(
            RoutePreviewScreen(
                carContext, settingsAction, homeWorkPoints.createSearchResult(point), true,
                RoutePreviewScreen.CARD_COUNTDOWN_MS)
        ) { result ->
            if (result != null) {
                screenManager.popToRoot()
                startNavigation()
            }
        }
    }

    @Suppress("DEPRECATION") // PlaceListNavigationTemplate, needs migration to MapWithContentTemplate
    override fun getTemplate(): Template {
        val listBuilder = ItemList.Builder()
        val app = app
        val routeCalculated = app.routingHelper.isRouteCalculated
        val expectedType = if (routeCalculated) null else homeWorkPoints.getExpectedType()
        val destination = if (routeCalculated || expectedType != null) null else homeWorkPoints.getDestination()
        val mapsRow = createMapsRow()
        if (mapsRow != null) {
            listBuilder.addItem(mapsRow)
        }
        val extraRows = listOfNotNull(mapsRow, destination ?: expectedType).size
        for (category in getCategories(contentLimit - extraRows)) {
            if (category == PlaceCategory.FREE_MODE) {
                if (app.routingHelper.isRouteCalculated) {
                    listBuilder.addItem(createContinueNavigationItem())
                    continue
                }
            }
            val title = app.getString(category.titleId)
            val icon = CarIcon.Builder(IconCompat.createWithResource(app, category.iconId)).build()
            listBuilder.addItem(
                Row.Builder()
                    .setTitle(title)
                    .setImage(icon)
                    .setBrowsable(true)
	                .setOnClickListener { app.runInUIThread { onCategoryClick(category) } }
                    .build())
            if (category == PlaceCategory.FREE_MODE) {
                if (destination != null) {
                    listBuilder.addItem(homeWorkPoints.createRow(destination) { openDestination(destination) })
                } else if (expectedType != null) {
                    listBuilder.addItem(homeWorkPoints.createExpectedRow(expectedType) {
                        pendingDestination = expectedType
                        openPendingDestination()
                    })
                }
            }
        }
        val actionStripBuilder = ActionStrip.Builder()
        updateCompass()
        actionStripBuilder.addAction(settingsAction)
        actionStripBuilder.addAction(createSearchAction())
        val mapActionStripBuilder = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setIcon(
                        CarIcon.Builder(
                            IconCompat.createWithResource(carContext, R.drawable.ic_my_location)
                        ).build()
                    )
                    .setOnClickListener {
                        session?.navigationCarSurface?.handleRecenter()
                    }
                    .build())
            .addAction(
                Action.Builder()
                    .setIcon(
                        CarIcon.Builder(
                            IconCompat.createWithResource(carContext, R.drawable.ic_zoom_in)
                        ).build()
                    )
                    .setOnClickListener {
                        app.carNavigationSession?.navigationCarSurface?.handleScale(
	                        NavigationSession.INVALID_FOCAL_POINT_VAL,
	                        NavigationSession.INVALID_FOCAL_POINT_VAL,
	                        NavigationSession.ZOOM_IN_BUTTON_SCALE_FACTOR
                        )
                    }
                    .build())
            .addAction(
                Action.Builder()
                    .setIcon(
                        CarIcon.Builder(
                            IconCompat.createWithResource(
                                carContext,
                                R.drawable.ic_zoom_out))
                            .build())
                    .setOnClickListener {
                        app.carNavigationSession?.navigationCarSurface?.handleScale(
	                        NavigationSession.INVALID_FOCAL_POINT_VAL,
	                        NavigationSession.INVALID_FOCAL_POINT_VAL,
	                        NavigationSession.ZOOM_OUT_BUTTON_SCALE_FACTOR
                        )
                    }
                    .build())
            .build()
        return androidx.car.app.navigation.model.PlaceListNavigationTemplate.Builder()
            .setItemList(listBuilder.build())
            .setTitle(app.getString(R.string.app_name))
            .setHeaderAction(Action.APP_ICON)
            .setMapActionStrip(mapActionStripBuilder)
            .setActionStrip(actionStripBuilder.build())
            .build()
    }

    private fun createMapsRow(): Item? =
        downloads.createDownloadsRow() ?: if (noMapHere) createDownloadMapsItem() else null

    private fun createDownloadMapsItem(): Item {
        val icon = CarIcon.Builder(IconCompat.createWithResource(app, R.drawable.ic_action_import)).build()
        return Row.Builder()
            .setTitle(app.getString(R.string.welmode_download_maps))
            .setImage(icon)
            .setBrowsable(true)
            .setOnClickListener { screenManager.push(DownloadMapsScreen(carContext)) }
            .build()
    }

    private fun createContinueNavigationItem(): Item {
        val title = app.getString(R.string.continue_navigation)
        val icon = CarIcon.Builder(
            IconCompat.createWithResource(
                app,
                R.drawable.ic_action_gdirections_dark)).build()
        return Row.Builder()
            .setTitle(title)
            .setImage(icon)
            .setBrowsable(true)
            .setOnClickListener {
                app.runInUIThread {
	                app.carNavigationSession?.startNavigationScreen()
                }
            }
            .build()
    }

    private fun updateCompass() {
        val settings = app.settings
        val nightMode = app.daynightHelper.isNightModeForCar(carContext)
        val compassMode = settings.compassMode
        compassResId = compassMode.getIconId(nightMode)
    }


    private fun onCategoryClick(category: PlaceCategory) {
        when (category) {
            PlaceCategory.FREE_MODE ->
                app.carNavigationSession?.let {
                    screenManager.push(
                        NavigationScreen(
                            carContext,
                            settingsAction,
                            it
                        )
                    )
                }

            PlaceCategory.FAVORITES -> screenManager.push(
                FavoriteGroupsScreen(
                    carContext,
                    settingsAction
                )
            )

            PlaceCategory.HISTORY -> screenManager.push(
                HistoryScreen(
                    carContext,
                    settingsAction)
            )

            PlaceCategory.MAP_MARKERS -> screenManager.push(
                MapMarkersScreen(
                    carContext,
                    settingsAction)
            )

            PlaceCategory.POI -> screenManager.push(
                POICategoriesScreen(
                    carContext,
                    settingsAction)
            )

            PlaceCategory.TRACKS -> screenManager.push(
                TracksFoldersScreen(
                    carContext,
                    settingsAction)
            )
        }
    }

    internal enum class PlaceCategory(
        @DrawableRes val iconId: Int,
        @StringRes val titleId: Int) {
        FREE_MODE(R.drawable.ic_action_start_navigation, R.string.free_ride),
        HISTORY(R.drawable.ic_action_history, R.string.shared_string_history),
        POI(R.drawable.ic_action_info_dark, R.string.poi_categories),
        FAVORITES(R.drawable.ic_action_favorite, R.string.shared_string_favorites),
        MAP_MARKERS(R.drawable.ic_action_flag_stroke, R.string.map_markers_item),
        TRACKS(R.drawable.ic_action_polygom_dark, R.string.shared_string_gpx_tracks);
    }

    companion object {
        /** Minimal speed (m/s) to consider the vehicle moving, 5 km/h. */
        private const val AUTO_FREE_RIDE_MIN_SPEED = 5f / 3.6f

        /** How long the vehicle should move before the free ride mode is started automatically. */
        private const val AUTO_FREE_RIDE_DELAY = 15000L

        private const val DOWNLOADS_REFRESH_MS = 1000L
    }
}