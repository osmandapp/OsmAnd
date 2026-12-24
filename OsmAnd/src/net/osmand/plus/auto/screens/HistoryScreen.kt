package net.osmand.plus.auto.screens

import android.text.SpannableString
import android.text.Spanned
import android.util.Log
import androidx.car.app.CarContext
import androidx.car.app.constraints.ConstraintManager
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
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.shared.SharedUtil
import net.osmand.data.LatLon
import net.osmand.plus.OsmAndTaskManager
import net.osmand.plus.R
import net.osmand.plus.auto.TripUtils
import net.osmand.plus.search.history.HistoryEntry
import net.osmand.plus.settings.enums.HistorySource
import net.osmand.plus.search.QuickSearchHelper.SearchHistoryAPI
import net.osmand.plus.search.listitems.QuickSearchListItem
import net.osmand.plus.track.data.GPXInfo
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchPhrase
import net.osmand.search.core.SearchResult
import net.osmand.shared.extensions.kFile
import net.osmand.shared.gpx.GpxDataItem
import net.osmand.shared.gpx.GpxDbHelper
import net.osmand.util.Algorithms
import net.osmand.util.MapUtils

class HistoryScreen(
    carContext: CarContext,
    private val settingsAction: Action) : BaseAndroidAutoScreen(carContext) {
	private lateinit var updateItemsTask: UpdateHistoryItemsTask
	private var searchItems: List<QuickSearchListItem> = emptyList()
	private var historyEntries: List<HistoryEntry>? = null
	val gpxDbHelper: GpxDbHelper = app.gpxDbHelper

	override fun onFirstGetTemplate() {
		super.onFirstGetTemplate()
		loadPage()
	}

	override fun onPageChanged() {
		loadPage()
		super.onPageChanged()
	}

	private fun loadPage() {
		updateItemsTask = UpdateHistoryItemsTask()
		OsmAndTaskManager.executeTask(updateItemsTask)
	}

	@Suppress("DEPRECATION") // AsyncTask, needs migration
	private inner class UpdateHistoryItemsTask : android.os.AsyncTask<Unit, Unit, Unit>() {
		@Deprecated("Deprecated in Java")
		override fun doInBackground(vararg params: Unit?) {
			prepareHistoryItems()
		}

		@Deprecated("Deprecated in Java")
		override fun onPostExecute(result: Unit?) {
			invalidate()
		}
	}


    @Suppress("DEPRECATION") // PlaceListNavigationTemplate, needs migration to MapWithContentTemplate
    override fun getTemplate(): Template {
        val templateBuilder = androidx.car.app.navigation.model.PlaceListNavigationTemplate.Builder()
        val app = app
	    @Suppress("DEPRECATION") // AsyncTask, needs migration
	    val isLoading = pageLoading || updateItemsTask.status != android.os.AsyncTask.Status.FINISHED
	    if (!isLoading) {
		    prepareList(templateBuilder)
	    }
        val searchAction =
            Action.Builder()
                .setIcon(
                    CarIcon.Builder(
                        IconCompat.createWithResource(
                            carContext, R.drawable.ic_action_search_dark)).build())
                .setOnClickListener { openSearch() }
                .build()
        return templateBuilder
	        .setLoading(isLoading)
            .setTitle(app.getString(R.string.shared_string_history))
            .setHeaderAction(Action.BACK)
            .setActionStrip(ActionStrip.Builder().addAction(searchAction).build())
            .build()
    }

	private fun prepareHistoryItems() {
		val entries = historyEntries ?: loadHistoryEntries().also { historyEntries = it }
		val items = ArrayList<QuickSearchListItem>()
		for (result in pages.getPage(entries, contentLimit)) {
			val searchResult =
				SearchHistoryAPI.createSearchResult(app, result, SearchPhrase.emptyPhrase(app.getSearchUICore().getCore().getSearchSettings()))
			val listItem = QuickSearchListItem(app, searchResult)
			if (listItem.searchResult.objectType == ObjectType.GPX_TRACK && listItem.searchResult.location == null) {
				val gpxInfo = listItem.searchResult.relatedObject as GPXInfo
				val gpxFile = gpxInfo.gpxFile
				if (gpxFile == null) {
					gpxInfo.file?.let { file ->
						val item = gpxDbHelper.getItem(file.kFile()) { updateSearchResult(listItem.searchResult, it) }
						if (item != null) {
							updateSearchResult(listItem.searchResult, item)
						}
					}
				} else {
					val latLonStart = gpxFile.getAnalysis(0).getLatLonStart()
					listItem.searchResult.location = if (latLonStart != null) {
						SharedUtil.jLatLon(latLonStart)
					} else {
						null
					}
				}
			}
			items.add(listItem)
		}
		searchItems = items
	}

	private fun loadHistoryEntries(): List<HistoryEntry> {
		val entries = ArrayList(app.searchHistoryHelper.getHistoryEntries(true))
		for (marker in ArrayList(app.mapMarkersHelper.mapMarkers)) {
			val exists = entries.any {
				!it.name.isGpxFile && MapUtils.areLatLonEqual(it.lat, it.lon, marker.latitude, marker.longitude)
			}
			if (!exists) {
				val entry = HistoryEntry(
					marker.latitude, marker.longitude, marker.getPointDescription(app), HistorySource.SEARCH)
				entry.lastAccessTime = marker.creationDate
				entries.add(entry)
			}
		}
		return entries.sortedByDescending { it.lastAccessTime }
	}

	private fun updateSearchResult(searchResult: SearchResult, dataItem: GpxDataItem) {
		val latLonStart = dataItem.getAnalysis()?.getLatLonStart()
		searchResult.location = if (latLonStart != null) {
			SharedUtil.jLatLon(latLonStart)
		} else {
			null
		}
	}

	@Suppress("DEPRECATION") // PlaceListNavigationTemplate, needs migration to MapWithContentTemplate
	private fun prepareList(templateBuilder: androidx.car.app.navigation.model.PlaceListNavigationTemplate.Builder) {
		val listBuilder = ItemList.Builder()
		val location = app.mapViewTrackingUtilities.defaultLocation
		for (item in searchItems) {
			val historyEntry = item.historyEntry
			if (historyEntry != null) {
				val pointDescription = historyEntry.name
				var title = pointDescription.getSimpleName(app, false)
				val icon = CarIcon.Builder(
					IconCompat.createWithResource(app, pointDescription.itemIcon)).build()
				if (Algorithms.isEmpty(title)) {
					title = item.searchResult?.location?.toString() ?: ""
				}
				val rowBuilder = Row.Builder()
					.setTitle(title)
					.setImage(icon)
					.setOnClickListener { onClickHistoryItem(item) }
				val dist = if (item.searchResult.location == null) {
					0.0
				} else {
					val startLocation = item.searchResult.location
					rowBuilder.setMetadata(
						Metadata.Builder().setPlace(
							Place.Builder(
								CarLocation.create(
									startLocation.latitude,
									startLocation.longitude)).build()).build())
					MapUtils.getDistance(
						startLocation.latitude, startLocation.longitude,
						location.latitude, location.longitude)
				}
				val address = SpannableString(" ")
				val distanceSpan = DistanceSpan.create(TripUtils.getDistance(app, dist))
				address.setSpan(distanceSpan, 0, 1, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
				rowBuilder.addText(address)
				listBuilder.addItem(rowBuilder.build())
			}
		}
		if (pages.hasNext) {
			listBuilder.addItem(createNextPageRow())
		}
		templateBuilder.setItemList(listBuilder.build())
	}

    override fun getConstraintLimitType(): Int {
        return ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST
    }

    private fun onClickHistoryItem(historyItem: QuickSearchListItem) {
        val result = SearchResult()
	    if (historyItem.searchResult.location != null) {
		    result.location = LatLon(
			    historyItem.searchResult.location.latitude,
			    historyItem.searchResult.location.longitude)
	    }
        result.objectType = ObjectType.RECENT_OBJ
        result.`object` = historyItem.historyEntry
        openRoutePreview(settingsAction, result)
    }

    private fun openSearch() {
        screenManager.pushForResult(
	        SearchScreen(
		        carContext,
		        settingsAction
	        )
        ) { }
    }
}