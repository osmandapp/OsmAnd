package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.PlatformUtil
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads
import net.osmand.plus.auto.NearbyMaps
import net.osmand.plus.download.DownloadActivityType
import net.osmand.plus.download.IndexItem
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Maps of the car without the phone: the downloads in progress, the updates, the maps the route misses,
 * the region and the country the car is in, the closest other ones and the maps on the device.
 * [DownloadMapsSearchScreen] finds any other region.
 */
class DownloadMapsScreen(carContext: CarContext) : BaseMapDownloadsScreen(carContext, CarMapDownloads(carContext)) {

	private val executor = Executors.newSingleThreadExecutor()
	private var nearby: NearbyMaps? = null
	private var searching = false

	init {
		lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onDestroy(owner: LifecycleOwner) {
				executor.shutdownNow()
			}
		})
	}

	override fun onRefresh() {
		if (nearby == null) {
			findNearby()
		}
	}

	private fun findNearby() {
		if (searching || executor.isShutdown || !app.downloadThread.indexes.isDownloadedFromInternet) {
			return
		}
		val location = app.locationProvider.lastKnownLocation ?: return
		searching = true
		executor.execute {
			val result = try {
				NearbyMaps.find(downloads, LatLon(location.latitude, location.longitude))
			} catch (e: IOException) {
				LOG.error(e)
				NearbyMaps.EMPTY
			}
			handler.post {
				searching = false
				nearby = result
				invalidate()
			}
		}
	}

	override fun getTemplate(): Template {
		val searchAction = Action.Builder()
			.setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_action_search_dark)).build())
			.setOnClickListener { screenManager.push(DownloadMapsSearchScreen(carContext, downloads, nearby)) }
			.build()
		val builder = ListTemplate.Builder().setHeader(
			createHeader(app.getString(R.string.shared_string_maps)).addEndHeaderAction(searchAction).build())
		if (downloads.isIndexesLoading || searching) {
			return builder.setLoading(true).build()
		}
		val downloaded = downloads.getDownloadedMaps()
		val top = listOfNotNull(downloads.createDownloadsRow(), downloads.createUpdateAllRow())
		val around = nearby ?: NearbyMaps.EMPTY
		val position = listOfNotNull(around.region, around.country).distinct()
		var rowsLeft = contentLimit - top.size - position.size - if (downloaded.isEmpty()) 0 else 1

		val route = createRouteRows(rowsLeft)
		rowsLeft -= route.size
		val others = (listOfNotNull(around.nearbyRegion) + around.nearbyCountries).take(rowsLeft.coerceAtLeast(0))

		val sections = mutableListOf<Pair<String, List<Row>>>()
		sections.add(app.getString(R.string.downloads) to top)
		sections.add(app.getString(R.string.route_calculation_missing_maps) to route)
		sections.add(app.getString(R.string.my_location) to position.map { downloads.createRegionRow(it) })
		sections.add(app.getString(R.string.car_maps_nearby) to others.map { downloads.createRegionRow(it, downloads.getParentName(it)) })
		if (downloaded.isNotEmpty()) {
			sections.add(app.getString(R.string.shared_string_local_maps) to listOf(createDownloadedRow(downloaded)))
		}
		val nonEmpty = sections.filter { it.second.isNotEmpty() }
		if (nonEmpty.isEmpty()) {
			return builder.setSingleList(ItemList.Builder()
				.setNoItemsMessage(app.getString(R.string.no_index_file_to_download))
				.build()).build()
		}
		for ((title, rows) in nonEmpty) {
			val list = ItemList.Builder()
			rows.forEach { list.addItem(it) }
			builder.addSectionedList(SectionedItemList.create(list.build(), title))
		}
		return builder.build()
	}

	private fun createDownloadedRow(maps: List<IndexItem>): Row =
		downloads.createRow(app.getString(R.string.car_downloaded_maps), downloads.getDeviceSummary(maps),
			downloads.createIcon(R.drawable.ic_action_done))
			.setBrowsable(true)
			.setOnClickListener { screenManager.push(DownloadedMapsScreen(carContext, downloads)) }
			.build()

	/** The maps the route misses: all together when there are several, then one by one while they fit. */
	private fun createRouteRows(limit: Int): List<Row> {
		val maps = getRouteMaps()
		if (maps.isEmpty() || limit <= 0) {
			return emptyList()
		}
		if (maps.size == 1) {
			return listOf(downloads.createMapRow(maps.first()))
		}
		val title = app.getString(R.string.route_calculation_missing_maps)
		return listOf(downloads.createAllMapsRow(title, title, maps)) + maps.take(limit - 1).map { downloads.createMapRow(it) }
	}

	private fun getRouteMaps(): List<IndexItem> {
		val routing = app.routingHelper
		val result = routing.route.missingMapsCalculationResult ?: routing.currentMissingMapsCalculationResult ?: return emptyList()
		val regions = result.missingMaps.orEmpty() + result.mapsToUpdate.orEmpty()
		return regions.flatMap { app.downloadThread.indexes.getIndexItems(it) }
			.filter { it.type == DownloadActivityType.NORMAL_FILE }
			.distinctBy { it.fileName }
	}

	companion object {
		private val LOG = PlatformUtil.getLog(DownloadMapsScreen::class.java)
	}
}
