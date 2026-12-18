package net.osmand.plus.auto.screens

import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Header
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
import net.osmand.map.WorldRegion
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads
import net.osmand.plus.download.DownloadActivityType
import net.osmand.plus.download.DownloadResources
import net.osmand.plus.download.IndexItem
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Downloads the maps the car needs without the phone: the maps the route misses, the map where the car
 * is, the updates and the maps on the device. [DownloadMapsSearchScreen] finds any other region.
 */
class DownloadMapsScreen(carContext: CarContext) : BaseAndroidAutoScreen(carContext) {

	private val downloads = CarMapDownloads(carContext)
	private val executor = Executors.newSingleThreadExecutor()
	private val handler = Handler(Looper.getMainLooper())
	private var sections: List<MapsSection>? = null
	private var collecting = false
	private var refreshing = false

	/** Redraws the progress and collects the lists again when the indexes or a download change. */
	private val refresh = object : Runnable {
		private var lastState: String? = null

		override fun run() {
			val state = downloads.state
			if (state != lastState) {
				lastState = state
				collectSections()
			} else if (app.downloadThread.isDownloading) {
				invalidate()
			}
			handler.postDelayed(this, REFRESH_INTERVAL_MS)
		}
	}

	init {
		lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onStart(owner: LifecycleOwner) {
				val thread = app.downloadThread
				if (thread.shouldDownloadIndexes()) {
					thread.runReloadIndexFiles()
				}
				refreshing = true
				handler.post(refresh)
			}

			override fun onStop(owner: LifecycleOwner) {
				refreshing = false
				handler.removeCallbacks(refresh)
			}

			override fun onDestroy(owner: LifecycleOwner) {
				executor.shutdownNow()
			}
		})
	}

	override fun getTemplate(): Template {
		val searchAction = Action.Builder()
			.setIcon(CarIcon.Builder(IconCompat.createWithResource(carContext, R.drawable.ic_action_search_dark)).build())
			.setOnClickListener { screenManager.push(DownloadMapsSearchScreen(carContext, downloads)) }
			.build()
		val header = Header.Builder()
			.setTitle(app.getString(R.string.welmode_download_maps))
			.setStartHeaderAction(Action.BACK)
			.addEndHeaderAction(searchAction)
			.build()
		val builder = ListTemplate.Builder().setHeader(header)
		val sections = sections
		if (sections == null || downloads.isIndexesLoading) {
			return builder.setLoading(true).build()
		}
		val nonEmpty = sections.filter { it.items.isNotEmpty() }
		if (nonEmpty.isEmpty()) {
			return builder.setSingleList(ItemList.Builder()
				.setNoItemsMessage(app.getString(R.string.no_index_file_to_download))
				.build()).build()
		}
		var rowsLeft = contentLimit
		for (section in nonEmpty) {
			if (rowsLeft <= 0) {
				break
			}
			val list = ItemList.Builder()
			val items = section.items.take(rowsLeft)
			items.forEach { list.addItem(downloads.createRow(it)) }
			rowsLeft -= items.size
			builder.addSectionedList(SectionedItemList.create(list.build(), app.getString(section.titleId)))
		}
		return builder.build()
	}

	private fun collectSections() {
		if (collecting || executor.isShutdown) {
			return
		}
		collecting = true
		val location = app.locationProvider.lastKnownLocation?.let { LatLon(it.latitude, it.longitude) }
		executor.execute {
			val sections = collectSections(location)
			handler.post {
				collecting = false
				this.sections = sections
				if (refreshing) {
					invalidate()
				}
			}
		}
	}

	private fun collectSections(location: LatLon?): List<MapsSection> {
		val indexes = app.downloadThread.indexes
		val added = mutableSetOf<String>()
		fun List<IndexItem>.unique() = filter { it.type == DownloadActivityType.NORMAL_FILE && added.add(it.fileName) }

		val atLocation = if (location != null) {
			try {
				DownloadResources.findIndexItemsAt(app, location, DownloadActivityType.NORMAL_FILE, true)
			} catch (e: IOException) {
				LOG.error(e)
				emptyList()
			}
		} else {
			emptyList()
		}
		val routing = app.routingHelper
		val missingMaps = routing.route.missingMapsCalculationResult ?: routing.currentMissingMapsCalculationResult
		// Java lists that are null when not calculated
		val missingRegions: List<WorldRegion>? = missingMaps?.missingMaps
		val outdatedRegions: List<WorldRegion>? = missingMaps?.mapsToUpdate
		val routeRegions = missingRegions.orEmpty() + outdatedRegions.orEmpty()
		val routeItems = routeRegions.flatMap { region: WorldRegion -> indexes.getIndexItems(region) }

		return listOf(
			MapsSection(R.string.route_calculation_missing_maps, routeItems.unique()),
			MapsSection(R.string.my_location, atLocation.unique()),
			MapsSection(R.string.download_tab_updates, indexes.outdatedItems.all.unique()),
			MapsSection(R.string.shared_string_local_maps,
				indexes.getIndexItems(listOf(DownloadActivityType.NORMAL_FILE)).filter { it.isDownloaded }.unique()))
	}

	private class MapsSection(val titleId: Int, val items: List<IndexItem>)

	companion object {
		private val LOG = PlatformUtil.getLog(DownloadMapsScreen::class.java)
		private const val REFRESH_INTERVAL_MS = 1000L
	}
}
