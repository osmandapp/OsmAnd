package net.osmand.plus.auto.screens

import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.SearchTemplate.SearchCallback
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.map.WorldRegion
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads
import net.osmand.plus.download.DownloadActivityType
import net.osmand.plus.download.IndexItem
import java.util.Locale

/** Finds the map of a country or region by its name. The host shows the keyboard only while parked. */
class DownloadMapsSearchScreen(
	carContext: CarContext,
	private val downloads: CarMapDownloads
) : BaseAndroidAutoScreen(carContext) {

	private val handler = Handler(Looper.getMainLooper())
	private var query = ""
	private var items: List<IndexItem> = emptyList()

	/** Redraws the progress of the downloads started here. */
	private val refresh = object : Runnable {
		override fun run() {
			if (app.downloadThread.isDownloading) {
				invalidate()
			}
			handler.postDelayed(this, REFRESH_INTERVAL_MS)
		}
	}

	init {
		lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onStart(owner: LifecycleOwner) {
				handler.post(refresh)
			}

			override fun onStop(owner: LifecycleOwner) {
				handler.removeCallbacks(refresh)
			}
		})
	}

	override fun getTemplate(): Template {
		val list = ItemList.Builder()
		items.forEach { list.addItem(downloads.createRow(it)) }
		if (query.isNotEmpty()) {
			list.setNoItemsMessage(app.getString(R.string.nothing_found))
		}
		val builder = SearchTemplate.Builder(object : SearchCallback {
			override fun onSearchTextChanged(searchText: String) {
				search(searchText)
			}

			override fun onSearchSubmitted(searchText: String) {
				search(searchText)
			}
		})
			.setHeaderAction(Action.BACK)
			.setInitialSearchText(query)
			.setSearchHint(app.getString(R.string.search_map_hint))
			.setShowKeyboardByDefault(items.isEmpty())
		// a loading template can't have a list
		return if (downloads.isIndexesLoading) {
			builder.setLoading(true).build()
		} else {
			builder.setItemList(list.build()).build()
		}
	}

	private fun search(text: String) {
		query = text.trim()
		items = if (query.length < MIN_QUERY_LENGTH) emptyList() else findMaps(query)
		invalidate()
	}

	/**
	 * Regions whose name starts with the query come first, then those that contain it. A region without a
	 * map of its own, such as a country split into provinces, gives the maps of its parts.
	 */
	private fun findMaps(query: String): List<IndexItem> {
		val locale = Locale.getDefault()
		val lowerQuery = query.lowercase(locale)
		return app.regions.flattenedWorldRegions
			.mapNotNull { region ->
				val position = region.localeName?.lowercase(locale)?.indexOf(lowerQuery) ?: -1
				if (position < 0) null else Pair(if (position == 0) 0 else 1, region)
			}
			.sortedWith(compareBy({ it.first }, { it.second.localeName }))
			.flatMap { getMaps(it.second) }
			.distinctBy { it.fileName }
			.take(contentLimit)
	}

	private fun getMaps(region: WorldRegion): List<IndexItem> {
		val item = app.downloadThread.indexes.getIndexItems(region)
			.firstOrNull { it.type == DownloadActivityType.NORMAL_FILE }
		return if (item != null) {
			listOf(item)
		} else {
			region.subregions.sortedBy { it.localeName }.flatMap { getMaps(it) }
		}
	}

	companion object {
		private const val MIN_QUERY_LENGTH = 2
		private const val REFRESH_INTERVAL_MS = 1000L
	}
}
