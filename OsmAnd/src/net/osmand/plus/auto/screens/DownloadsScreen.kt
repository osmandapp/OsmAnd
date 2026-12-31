package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Template
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads

/** Everything that is downloading: a row for a country with several maps, a row for a single map. */
class DownloadsScreen(
	carContext: CarContext,
	downloads: CarMapDownloads
) : BaseMapDownloadsScreen(carContext, downloads) {

	override fun onDownloadsChanged() {
		if (downloads.getQueuedByCountry().isEmpty()) {
			finish()
		} else {
			invalidate()
		}
	}

	override fun getTemplate(): Template {
		val groups = downloads.getQueuedByCountry().toList()
		val rows = pages.getPage(groups, contentLimit, 1).map { (country, items) ->
			if (country == null || items.size == 1) downloads.createMapRow(items.first())
			else downloads.createRegionRow(country)
		}.toMutableList()
		if (pages.hasNext) {
			rows.add(createNextPageRow())
		} else if (rows.isNotEmpty()) {
			rows.add(downloads.createCancelAllRow())
		}
		return createListTemplate(app.getString(R.string.downloads), rows, app.getString(R.string.nothing_found))
	}
}
