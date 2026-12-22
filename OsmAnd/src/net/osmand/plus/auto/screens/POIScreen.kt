package net.osmand.plus.auto.screens

import android.text.SpannableString
import android.text.Spanned
import androidx.appcompat.content.res.AppCompatResources
import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.CarLocation
import androidx.car.app.model.DistanceSpan
import androidx.car.app.model.ItemList
import androidx.car.app.model.Metadata
import androidx.car.app.model.Place
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.LifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.data.Amenity
import net.osmand.data.LatLon
import net.osmand.data.QuadRect
import net.osmand.plus.R
import net.osmand.plus.auto.TripUtils
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.settings.enums.CompassMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchCoreFactory
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchResult
import net.osmand.util.Algorithms
import net.osmand.util.MapUtils
import net.osmand.util.OpeningHoursParser

class POIScreen(
    carContext: CarContext,
    private val settingsAction: Action,
    private val categoryResult: SearchResult
) : BaseSearchScreen(carContext), LifecycleObserver {
    private lateinit var itemList: ItemList
    private var points: List<SearchResult> = emptyList()
    private var searchRadius = 0.0
    private var initialCompassMode: CompassMode? = null

    init {
        lifecycle.addObserver(this)
    }

    override fun shouldRestoreMapState() = true

    override fun onFirstGetTemplate() {
        super.onFirstGetTemplate()
        loadPOI()
    }

    @Suppress("DEPRECATION") // PlaceListNavigationTemplate, needs migration to MapWithContentTemplate
    override fun getTemplate(): Template {
        val templateBuilder = androidx.car.app.navigation.model.PlaceListNavigationTemplate.Builder()
        if (loading || pageLoading) {
            templateBuilder.setLoading(true)
        } else {
            templateBuilder.setLoading(false)
            templateBuilder.setItemList(itemList)
        }
        var title = QuickSearchListItem.getName(app, categoryResult)
        if (Algorithms.isEmpty(title)) {
            title = QuickSearchListItem.getTypeName(app, categoryResult)
        }
        return templateBuilder
            .setTitle(title)
            .setActionStrip(ActionStrip.Builder()
                .addAction(createSearchAction())
                .build())
            .setHeaderAction(Action.BACK)
            .build()
    }

    private fun withNoResults(builder: ItemList.Builder): ItemList.Builder {
        return builder.setNoItemsMessage(carContext.getString(R.string.no_poi_for_category))
    }

    override fun onClickSearchMore() {
        invalidate()
    }

    override fun onSearchDone(
        phrase: SearchPhrase,
        searchResults: List<SearchResult>?,
        itemList: ItemList?,
        resultsCount: Int) {
        if(resultsCount < contentLimit && searchRadius < SearchCoreFactory.MAX_DEFAULT_SEARCH_RADIUS) {
            searchRadius++
            loadPOI()
        } else {
            loading = false
            if (resultsCount == 0) {
                this.itemList = withNoResults(ItemList.Builder()).build()
            } else {
                points = searchResults?.filter { it.location != null } ?: emptyList()
                pages.reset()
                showPage()
            }
            invalidate()
        }
    }

    private fun showPage() {
        val builder = ItemList.Builder()
        setupPOI(builder, pages.getPage(points, contentLimit))
        if (pages.hasNext) {
            builder.addItem(createNextPageRow())
        }
        itemList = builder.build()
    }

    override fun onPageChanged() {
        showPage()
        super.onPageChanged()
    }

    private fun setupPOI(listBuilder: ItemList.Builder, searchResults: List<SearchResult>) {
        val location = app.mapViewTrackingUtilities.defaultLocation
        val mapPoint = ArrayList<Amenity>()
        val mapRect = QuadRect()
        searchResults.let {
            var counter = 0
            for (point in searchResults) {
                var description = ""
                var openHour = ""
                if (point.`object` is Amenity) {
                    val amenity = point.`object` as Amenity
                    mapPoint.add(amenity)
                    val latLon = amenity.location
                    Algorithms.extendRectToContainPoint(mapRect, latLon.longitude, latLon.latitude)
                    val openHourInfo = OpeningHoursParser.getInfo(amenity.openingHours)
                    if(openHourInfo != null && openHourInfo.isNotEmpty()) {
                        openHour = " • ${openHourInfo[0].shortInfo}"
                    }
                    if(!Algorithms.isEmpty(amenity.streetName)) {
                        description = " • ${amenity.streetName}"
                    }
                }
                val title = point.localeName
                var groupIcon = QuickSearchListItem.getIcon(app, point)
                if (groupIcon == null) {
                    groupIcon = AppCompatResources.getDrawable(app, R.drawable.mx_special_custom_category)
                }
                val icon = if (groupIcon != null) CarIcon.Builder(
                    IconCompat.createWithBitmap(AndroidUtils.drawableToBitmap(groupIcon)))
                    .build() else null
                val dist = MapUtils.getDistance(
                    point.location.latitude, point.location.longitude,
                    location.latitude, location.longitude)
                val address =
                    SpannableString(" $openHour$description")
                val distanceSpan = DistanceSpan.create(TripUtils.getDistance(app, dist))
                address.setSpan(distanceSpan, 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
                val rowBuilder = Row.Builder()
                    .setTitle(title)
                    .addText(address)
                    .setOnClickListener { onClickSearchResult(point) }
                    .setMetadata(
                        Metadata.Builder().setPlace(
                            Place.Builder(
                                CarLocation.create(
                                    point.location.latitude,
                                    point.location.longitude)).build()).build())
                icon?.let { rowBuilder.setImage(it) }
                listBuilder.addItem(rowBuilder.build())
                counter++
            }
            if (counter > 0 && initialCompassMode == null) {
                initialCompassMode = app.settings.compassMode
                app.mapViewTrackingUtilities.switchCompassModeTo(CompassMode.NORTH_IS_UP)
            }
        }
        adjustMapToRect(location, mapRect)
        app.osmandMap.mapLayers.poiMapLayer.setCustomMapObjects(mapPoint)
    }

    private fun loadPOI() {
        categoryResult.priorityDistance = searchRadius
        searchHelper?.completeQueryWithObject(categoryResult)
        loading = true
    }

    override fun onClickSearchResult(point: SearchResult) {
        val result = SearchResult()
        result.location = LatLon(point.location.latitude, point.location.longitude)
        result.objectType = ObjectType.POI
        result.`object` = point.`object`
        openRoutePreview(settingsAction, result)
    }

	override fun onDestroy(owner: LifecycleOwner) {
		super.onDestroy(owner)
		app.osmandMap.mapLayers.poiMapLayer.setCustomMapObjects(null)
		app.osmandMap.mapLayers.poiMapLayer.customObjectsDelegate = null
		app.osmandMap.mapView.backToLocation()
		initialCompassMode?.let {
			app.mapViewTrackingUtilities.switchCompassModeTo(it)
		}
	}

	override fun onCreate(owner: LifecycleOwner) {
		super.onCreate(owner)
		val poiMapLayer = app.osmandMap.mapLayers.poiMapLayer
		poiMapLayer.customObjectsDelegate = OsmandMapLayer.CustomMapObjects()
		// drop the POI overlay results cached by the layer, the screen shows only its own results
		poiMapLayer.setCustomMapObjects(emptyList())
	}
}