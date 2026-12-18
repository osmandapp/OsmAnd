package net.osmand.plus.auto

import androidx.car.app.CarContext
import androidx.car.app.ScreenManager
import androidx.car.app.model.Row
import net.osmand.map.WorldRegion
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.auto.screens.ConfirmScreen
import net.osmand.plus.auto.screens.FreeRegionReplaceScreen
import net.osmand.plus.download.DownloadValidationManager
import net.osmand.plus.download.IndexItem

/**
 * Starts map downloads from the car screen with the checks of the phone: the free region, the internet
 * connection and the space. The car has no phone dialogs, so the questions are car screens and the
 * errors are car toasts.
 */
class CarMapDownloads(private val carContext: CarContext) {

	private val app: OsmandApplication
		get() = carContext.applicationContext as OsmandApplication

	private val screenManager: ScreenManager
		get() = carContext.getCarService(ScreenManager::class.java)

	private val validation: DownloadValidationManager
		get() = DownloadValidationManager(app)

	val isIndexesLoading: Boolean
		get() {
			val thread = app.downloadThread
			return !thread.indexes.isDownloadedFromInternet && thread.currentRunningTask != null
		}

	/** Changes when the lists of maps change: the indexes are loaded, a download starts or ends. */
	val state: String
		get() {
			val thread = app.downloadThread
			return "${thread.indexes.isDownloadedFromInternet} $isIndexesLoading " +
					thread.currentDownloadingItems.joinToString { it.fileName }
		}

	/**
	 * A map with its size and state. A tap downloads or updates it, or cancels its download;
	 * a map that is up to date has no action.
	 */
	fun createRow(item: IndexItem): Row {
		val thread = app.downloadThread
		val row = Row.Builder().setTitle(item.getVisibleName(app, app.regions, false))
		val size = item.getSizeDescription(app)
		when {
			thread.isCurrentDownloading(item) -> {
				row.addText("${app.getString(R.string.shared_string_downloading)} ${thread.currentDownloadProgress.toInt()}%")
				row.setOnClickListener { cancelDownload(item) }
			}
			thread.isDownloading(item) -> {
				row.addText(app.getString(R.string.shared_string_downloading))
				row.setOnClickListener { cancelDownload(item) }
			}
			item.isDownloaded && item.isOutdated -> {
				row.addText("${app.getString(R.string.shared_string_update)} • $size")
				row.setOnClickListener { startDownload(item) }
			}
			item.isDownloaded -> row.addText(app.getString(R.string.map_downloaded))
			else -> {
				row.addText("${app.getString(R.string.shared_string_download)} • $size")
				row.setOnClickListener { startDownload(item) }
			}
		}
		return row.build()
	}

	fun startDownload(item: IndexItem) {
		val check = app.downloadThread.freeVersionMapDownloads.check(arrayOf(item))
		val freeRegion = check.freeRegion
		if (!check.isAllFree && freeRegion != null) {
			screenManager.push(FreeRegionReplaceScreen(carContext, this, freeRegion,
				check.otherRegions.first(), item))
			return
		}
		checkConnection {
			if (isSpaceEnough(item)) {
				app.downloadThread.runDownloadFiles(item)
			}
		}
	}

	/** The server allowed to make [region] the free region. */
	fun replaceFreeRegion(region: WorldRegion, item: IndexItem) {
		val items = validation.getFreeRegionItems(region, item) ?: return
		checkConnection {
			if (isSpaceEnough(*items)) {
				validation.replaceFreeRegionAndDownload(region, emptyList(), *items)
			}
		}
	}

	fun cancelDownload(item: IndexItem) {
		screenManager.push(ConfirmScreen(carContext, app.getString(R.string.shared_string_cancel),
			app.getString(R.string.confirm_interrupt_download), {
				app.downloadThread.cancelDownload(item)
			}))
	}

	private fun checkConnection(onChecked: () -> Unit) {
		val settings = app.settings
		if (settings.isWifiConnected) {
			onChecked()
		} else if (settings.isInternetConnectionAvailable) {
			screenManager.push(ConfirmScreen(carContext, app.getString(R.string.shared_string_download),
				app.getString(R.string.download_using_mobile_internet), onChecked))
		} else {
			app.toastHelper.showCarToast(app.getString(R.string.no_index_file_to_download), true)
		}
	}

	private fun isSpaceEnough(vararg items: IndexItem): Boolean {
		val message = validation.getNotEnoughSpaceMessage(*items)
		if (message != null) {
			app.toastHelper.showCarToast(message, true)
			return false
		}
		return true
	}
}
