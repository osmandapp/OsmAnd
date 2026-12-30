package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads

/** The maps on the device by country, a map opens its update and delete actions. */
class DownloadedMapsScreen(
	carContext: CarContext,
	downloads: CarMapDownloads
) : BaseMapDownloadsScreen(carContext, downloads) {

	override fun getTemplate(): Template {
		val title = app.getString(R.string.car_downloaded_maps)
		val world = app.getString(R.string.shared_string_world)
		val byCountry = downloads.getDownloadedMaps()
			.groupBy { downloads.getCountry(it)?.localeName ?: world }
			.toSortedMap()
		if (byCountry.isEmpty() || pageLoading) {
			return createListTemplate(title, emptyList(), app.getString(R.string.nothing_found))
		}
		val maps = byCountry.flatMap { (country, items) ->
			items.sortedBy { downloads.getName(it) }.map { country to it }
		}
		val page = pages.getPage(maps, contentLimit).groupBy({ it.first }, { it.second })
		val builder = ListTemplate.Builder().setHeader(createHeader(title).build())
		page.entries.forEachIndexed { index, (country, items) ->
			val list = ItemList.Builder()
			items.forEach { list.addItem(downloads.createMapRow(it)) }
			if (pages.hasNext && index == page.size - 1) {
				list.addItem(createNextPageRow())
			}
			builder.addSectionedList(SectionedItemList.create(list.build(),
				"$country • ${downloads.getDeviceSummary(byCountry.getValue(country))}"))
		}
		return builder.build()
	}
}
