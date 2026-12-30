package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.ItemList
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.model.SearchTemplate.SearchCallback
import androidx.car.app.model.Template
import net.osmand.map.WorldRegion
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads
import net.osmand.plus.auto.NearbyMaps

/** Finds a country or region by name. A split country opens its maps, it is not replaced by its parts. */
class DownloadMapsSearchScreen(
	carContext: CarContext,
	downloads: CarMapDownloads,
	nearby: NearbyMaps?
) : BaseMapDownloadsScreen(carContext, downloads) {

	private val suggestions = nearby?.let { listOfNotNull(it.country) + it.nearbyCountries }.orEmpty()
	private var query = ""
	private var regions = suggestions

	override fun getTemplate(): Template {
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
			.setShowKeyboardByDefault(query.isEmpty())
		if (downloads.isIndexesLoading) {
			return builder.setLoading(true).build()
		}
		val list = ItemList.Builder()
		if (pageLoading) {
			// the car host keeps the scroll position of a search list even after its loading state
			list.addItem(Row.Builder().setTitle(app.getString(R.string.shared_string_loading)).build())
		} else {
			pages.getPage(regions, contentLimit).forEach { list.addItem(downloads.createRegionRow(it, downloads.getParentName(it))) }
			if (pages.hasNext) {
				list.addItem(createNextPageRow())
			}
			if (query.isNotEmpty()) {
				list.setNoItemsMessage(app.getString(R.string.nothing_found))
			}
		}
		return builder.setItemList(list.build()).build()
	}

	private fun search(text: String) {
		val newQuery = text.trim()
		if (newQuery == query) {
			return
		}
		query = newQuery
		pages.reset()
		regions = if (query.length < MIN_QUERY_LENGTH) suggestions else findRegions(query)
		invalidate()
	}

	/** Names that start with the query first, countries before their parts. */
	private fun findRegions(query: String): List<WorldRegion> =
		app.regions.allRegionData
			.filter { !it.isContinent && it.localeName?.contains(query, ignoreCase = true) == true && downloads.hasMaps(it) }
			.sortedWith(compareBy({ !it.localeName.startsWith(query, ignoreCase = true) }, { it.level }, { it.localeName }))

	companion object {
		private const val MIN_QUERY_LENGTH = 2
	}
}
