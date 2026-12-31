package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Template
import net.osmand.map.WorldRegion
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads

/** The maps of a region that is split: a country with its states or provinces, a state with its parts. */
class RegionMapsScreen(
	carContext: CarContext,
	downloads: CarMapDownloads,
	private val region: WorldRegion
) : BaseMapDownloadsScreen(carContext, downloads) {

	override fun getTemplate(): Template {
		val downloaded = downloads.getMaps(region).filter { it.isDownloaded }
		val deleteRows = if (downloaded.isEmpty()) 0 else 1
		val rows = mutableListOf(downloads.createAllMapsRow(region))
		pages.getPage(downloads.getParts(region), contentLimit - 1, deleteRows)
			.mapTo(rows) { downloads.createRegionRow(it) }
		if (pages.hasNext) {
			rows.add(createNextPageRow())
		} else if (downloaded.isNotEmpty()) {
			rows.add(downloads.createDeleteRow(app.getString(R.string.car_delete_downloaded_maps), region.localeName, downloaded) { invalidate() })
		}
		return createListTemplate(region.localeName, rows, app.getString(R.string.nothing_found))
	}
}
