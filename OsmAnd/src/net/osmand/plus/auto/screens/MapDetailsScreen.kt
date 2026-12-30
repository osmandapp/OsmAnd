package net.osmand.plus.auto.screens

import android.text.format.DateFormat
import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads
import net.osmand.plus.download.IndexItem

/** A map on the device: its size and date, the update and the delete. */
class MapDetailsScreen(
	carContext: CarContext,
	downloads: CarMapDownloads,
	private val item: IndexItem
) : BaseMapDownloadsScreen(carContext, downloads) {

	override fun getTemplate(): Template {
		val name = downloads.getName(item)
		val state = app.getString(if (item.isOutdated) R.string.update_is_available else R.string.shared_string_download_successful)
		val pane = Pane.Builder()
			.addRow(Row.Builder()
				.setTitle(state)
				.addText("${downloads.getDeviceSize(listOf(item))} • ${item.getDate(DateFormat.getMediumDateFormat(app), false)}")
				.build())
		if (item.isOutdated && !app.downloadThread.isDownloading(item)) {
			pane.addAction(Action.Builder()
				.setTitle(app.getString(R.string.shared_string_update))
				.setOnClickListener {
					finish()
					downloads.startDownload(listOf(item), name)
				}
				.build())
		}
		pane.addAction(Action.Builder()
			.setTitle(app.getString(R.string.shared_string_delete))
			.setOnClickListener { downloads.askDelete(listOf(item), name) { finish() } }
			.build())
		return PaneTemplate.Builder(pane.build())
			.setHeader(createHeader(name).build())
			.build()
	}
}
