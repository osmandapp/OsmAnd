package net.osmand.plus.auto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.DrawableRes
import androidx.car.app.CarContext
import androidx.car.app.ScreenManager
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Row
import androidx.core.graphics.drawable.IconCompat
import net.osmand.data.LatLon
import net.osmand.map.WorldRegion
import net.osmand.plus.OsmAndTaskManager
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.auto.screens.ConfirmScreen
import net.osmand.plus.auto.screens.DownloadsScreen
import net.osmand.plus.auto.screens.FreeRegionReplaceScreen
import net.osmand.plus.auto.screens.MapDetailsScreen
import net.osmand.plus.auto.screens.RegionMapsScreen
import net.osmand.plus.download.DownloadActivityType
import net.osmand.plus.download.DownloadBatch
import net.osmand.plus.download.DownloadIndexesThread
import net.osmand.plus.download.DownloadValidationManager
import net.osmand.plus.download.IndexItem
import net.osmand.plus.download.local.LocalOperationTask
import net.osmand.plus.download.local.OperationType
import net.osmand.plus.utils.AndroidUtils
import java.io.IOException

/**
 * Map downloads of the car screen: the rows of maps and regions with their state, and the downloads with
 * the checks of the phone - the free region, the internet connection and the space. The car has no phone
 * dialogs, so the questions are car screens and the errors are car toasts.
 */
class CarMapDownloads(private val carContext: CarContext) {

	private val app: OsmandApplication
		get() = carContext.applicationContext as OsmandApplication

	private val thread: DownloadIndexesThread
		get() = app.downloadThread

	private val screenManager: ScreenManager
		get() = carContext.getCarService(ScreenManager::class.java)

	private val validation: DownloadValidationManager
		get() = DownloadValidationManager(app)

	val isIndexesLoading: Boolean
		get() = !thread.indexes.isDownloadedFromInternet && thread.currentRunningTask != null

	/** Changes when the lists of maps change: the indexes are loaded, a download starts or ends. */
	val state: String
		get() = "${thread.indexes.isDownloadedFromInternet} $isIndexesLoading " +
				thread.currentDownloadingItems.joinToString { it.fileName }

	// Regions

	private fun getOwnMap(region: WorldRegion): IndexItem? =
		thread.indexes.getIndexItems(region).firstOrNull { it.type == DownloadActivityType.NORMAL_FILE }

	/** The map of the region, or the maps of its parts when it is split. */
	fun getMaps(region: WorldRegion): List<IndexItem> {
		val map = getOwnMap(region)
		return if (map != null) listOf(map) else getParts(region).flatMap { getMaps(it) }.distinctBy { it.fileName }
	}

	fun getParts(region: WorldRegion): List<WorldRegion> =
		WorldRegion.removeDuplicates(region.subregions)
			.filter { hasMaps(it) }
			.sortedBy { it.localeName }

	fun hasMaps(region: WorldRegion): Boolean =
		getOwnMap(region) != null || region.subregions.any { hasMaps(it) }

	/** The region of the free version: a country, or a state of a big federation. */
	fun getCountry(region: WorldRegion): WorldRegion? = thread.freeVersionMapDownloads.getFreeRegionOf(region)

	fun getCountry(item: IndexItem): WorldRegion? =
		app.regions.getRegionDataByDownloadName(item.basename)?.let { getCountry(it) }

	fun getParentName(region: WorldRegion): String? {
		val country = region.countryRegion
		return if (country == null || country == region) null else country.localeName
	}

	@Throws(IOException::class)
	fun getSmallestRegionAt(location: LatLon): WorldRegion? =
		app.regions.getWorldRegionsAt(location)
			.filter { getOwnMap(it) != null }
			.maxByOrNull { it.level }

	fun getDownloadedMaps(): List<IndexItem> =
		thread.indexes.getIndexItems(listOf(DownloadActivityType.NORMAL_FILE)).filter { it.isDownloaded }

	fun getOutdatedMaps(): List<IndexItem> =
		thread.indexes.outdatedItems.all.filter { it.type == DownloadActivityType.NORMAL_FILE && it.isOutdated }

	// Rows

	/** A region that is split opens its maps, a region with one map is the row of that map. */
	fun createRegionRow(region: WorldRegion, parentName: String? = null): Row {
		val map = getOwnMap(region)
		if (map != null) {
			return createMapRow(map, parentName)
		}
		val maps = getMaps(region)
		val progress = getProgress(maps)
		val downloaded = maps.count { it.isDownloaded }
		val outdated = maps.filter { it.isOutdated }
		val icon: CarIcon
		val text: String
		when {
			progress != null -> {
				icon = getProgressIcon(progress)
				text = getProgressText(progress)
			}
			downloaded == maps.size && outdated.isNotEmpty() -> {
				icon = createIcon(R.drawable.ic_action_update)
				text = "${app.getString(R.string.update_is_available)} • ${getSummary(outdated)}"
			}
			downloaded == maps.size -> {
				icon = createIcon(R.drawable.ic_action_done)
				text = "${app.getString(R.string.shared_string_download_successful)} • ${getDeviceSummary(maps)}"
			}
			else -> {
				icon = createIcon(R.drawable.ic_map)
				val count = if (downloaded > 0) app.getString(R.string.n_items_of_z, downloaded.toString(), getCount(maps.size))
				else getCount(maps.size)
				text = "$count • ${getSize(maps)}"
			}
		}
		return createRow(region.localeName, withParent(parentName, text), icon)
			.setBrowsable(true)
			.setOnClickListener { screenManager.push(RegionMapsScreen(carContext, this, region)) }
			.build()
	}

	/** A tap downloads the map, asks to cancel its download, or opens it when it is on the device. */
	fun createMapRow(item: IndexItem, parentName: String? = null): Row {
		val progress = getProgress(listOf(item))
		val name = getName(item)
		val size = getSize(listOf(item))
		return when {
			progress != null -> createRow(name, withParent(parentName, getProgressText(progress)), getProgressIcon(progress))
				.setOnClickListener { askCancel(listOf(item), name) }
			thread.batch.isFailed(item) -> createRow(name,
				withParent(parentName, "${app.getString(R.string.car_map_not_downloaded)} • ${app.getString(R.string.retry)}"),
				createIcon(R.drawable.ic_action_alert))
				.setOnClickListener { startDownload(listOf(item), name) }
			item.isDownloaded -> {
				val text = app.getString(if (item.isOutdated) R.string.update_is_available else R.string.shared_string_download_successful)
				createRow(name, withParent(parentName, "$text • ${if (item.isOutdated) size else getDeviceSize(listOf(item))}"),
					createIcon(if (item.isOutdated) R.drawable.ic_action_update else R.drawable.ic_action_done))
					.setBrowsable(true)
					.setOnClickListener { screenManager.push(MapDetailsScreen(carContext, this, item)) }
			}
			else -> createRow(name, withParent(parentName, "${app.getString(R.string.shared_string_download)} • $size"),
				createIcon(R.drawable.ic_action_import))
				.setOnClickListener { startDownload(listOf(item), name) }
		}.build()
	}

	/** The first row of a split region: downloads the maps that are left, then updates them, or cancels it. */
	fun createAllMapsRow(region: WorldRegion): Row =
		createAllMapsRow(app.getString(R.string.car_all_maps_of_region, region.localeName), region.localeName, getMaps(region))

	fun createAllMapsRow(title: String, name: String, maps: List<IndexItem>): Row {
		val missing = maps.filter { !it.isDownloaded && !thread.isDownloading(it) }
		val outdated = maps.filter { it.isOutdated }
		val progress = getProgress(maps)
		return when {
			missing.isNotEmpty() -> createRow(title, "${app.getString(R.string.shared_string_download)} • ${getSummary(missing)}",
				createIcon(R.drawable.ic_action_import))
				.setOnClickListener { startDownload(missing, name) }
			progress != null -> createRow(title, getProgressText(progress), getProgressIcon(progress))
				.setOnClickListener { askCancel(maps, name) }
			outdated.isNotEmpty() -> createRow(title, "${app.getString(R.string.update_is_available)} • ${getSummary(outdated)}",
				createIcon(R.drawable.ic_action_update))
				.setOnClickListener { startDownload(outdated, name) }
			else -> createRow(title, "${app.getString(R.string.shared_string_download_successful)} • ${getDeviceSummary(maps)}",
				createIcon(R.drawable.ic_action_done))
		}.build()
	}

	/** @return null when all the maps are up to date */
	fun createUpdateAllRow(): Row? {
		val title = app.getString(R.string.update_all_maps)
		val updates = thread.batch.getUpdates()
		val progress = getProgress(updates)
		if (progress != null) {
			return createRow(title, getProgressText(progress), getProgressIcon(progress))
				.setOnClickListener { askCancel(updates, title) }
				.build()
		}
		val outdated = getOutdatedMaps()
		if (outdated.isEmpty()) {
			return null
		}
		return createRow(title, getSummary(outdated), createIcon(R.drawable.ic_action_update))
			.setOnClickListener { startDownload(outdated, title) }
			.build()
	}

	/** One row for everything that is downloading, @return null when nothing is. */
	fun createDownloadsRow(): Row? {
		val progress = getProgress(thread.batch.getItems()) ?: return null
		val names = getQueuedByCountry().map { (country, items) -> getGroupName(country, items) }
		val title = if (names.size == 1) app.getString(R.string.shared_string_downloading_formatted, names.first())
		else app.getString(R.string.downloads)
		return createRow(title, getProgressText(progress), getProgressIcon(progress))
			.setBrowsable(true)
			.setOnClickListener { screenManager.push(DownloadsScreen(carContext, this)) }
			.build()
	}

	fun getQueuedByCountry(): Map<WorldRegion?, List<IndexItem>> = thread.batch.getQueuedItems().groupBy { getCountry(it) }

	private fun getGroupName(country: WorldRegion?, items: List<IndexItem>): String =
		if (items.size == 1 || country == null) getName(items.first()) else country.localeName

	fun createCancelAllRow(): Row = Row.Builder()
		.setTitle(app.getString(R.string.car_cancel_all_downloads))
		.setImage(createIcon(R.drawable.ic_action_remove_dark))
		.setOnClickListener { askCancel(thread.batch.getQueuedItems(), app.getString(R.string.downloads)) }
		.build()

	fun createDeleteRow(title: String, name: String, items: List<IndexItem>, onDeleted: () -> Unit): Row =
		createRow(title, getDeviceSummary(items), createIcon(R.drawable.ic_action_delete_dark))
			.setOnClickListener { askDelete(items, name, onDeleted) }
			.build()

	fun createRow(title: String, text: String, icon: CarIcon): Row.Builder =
		Row.Builder().setTitle(title).addText(text).setImage(icon)

	fun createIcon(@DrawableRes iconId: Int): CarIcon =
		CarIcon.Builder(IconCompat.createWithResource(carContext, iconId)).setTint(CarColor.DEFAULT).build()

	fun getName(item: IndexItem): String = item.getVisibleName(app, app.regions, false)

	fun getSize(items: List<IndexItem>): String = AndroidUtils.formatSize(app, items.sumOf { it.getSize() })

	fun getSummary(items: List<IndexItem>): String = "${getCount(items.size)} • ${getSize(items)}"

	/** The space the maps take on the device, they are bigger than their downloads. */
	fun getDeviceSize(items: List<IndexItem>): String =
		AndroidUtils.formatSize(app, items.sumOf { it.getExistedFile(app)?.length() ?: 0L })

	fun getDeviceSummary(items: List<IndexItem>): String = "${getCount(items.size)} • ${getDeviceSize(items)}"

	private fun getCount(count: Int): String = app.resources.getQuantityString(R.plurals.car_maps_count, count, count)

	private fun withParent(parentName: String?, text: String): String =
		if (parentName.isNullOrEmpty()) text else "$parentName • $text"

	// Progress

	private fun getProgress(items: Collection<IndexItem>): DownloadBatch.Progress? =
		thread.batch.getProgress(items, thread.currentDownloadingItem, thread.currentDownloadProgress)

	private fun getProgressText(progress: DownloadBatch.Progress): String {
		val total = AndroidUtils.formatSize(app, progress.totalBytes)
		if (!progress.started) {
			val waiting = app.getString(R.string.car_map_waiting)
			return if (progress.total > 1) "$waiting • ${getCount(progress.total)} • $total" else "$waiting • $total"
		}
		val percent = "${progress.percent}%"
		return if (progress.total > 1) {
			val count = app.getString(R.string.n_items_of_z, progress.done.toString(), getCount(progress.total))
			"$percent • $count • $total"
		} else {
			"$percent • $total"
		}
	}

	private fun getProgressIcon(progress: DownloadBatch.Progress): CarIcon {
		if (!progress.started) {
			return createIcon(R.drawable.ic_action_time_start)
		}
		val bitmap = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		val stroke = ICON_SIZE_PX / 8f
		val rect = RectF(stroke, stroke, ICON_SIZE_PX - stroke, ICON_SIZE_PX - stroke)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
			style = Paint.Style.STROKE
			strokeWidth = stroke
			color = Color.GRAY
		}
		canvas.drawOval(rect, paint)
		paint.color = app.getColor(R.color.active_color_primary_dark)
		canvas.drawArc(rect, -90f, 360f * progress.percent / 100, false, paint)
		return CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build()
	}

	// Actions

	fun startDownload(items: List<IndexItem>, name: String) {
		val check = thread.freeVersionMapDownloads.check(items.toTypedArray())
		val freeRegion = check.freeRegion
		if (check.isAllFree) {
			confirmDownload(items, name) { runDownload(items) }
		} else if (freeRegion != null && check.freeItems.isEmpty() && check.otherRegions.size == 1) {
			screenManager.push(FreeRegionReplaceScreen(carContext, this, freeRegion, check.otherRegions.first(), items))
		} else {
			app.toastHelper.showCarToast(app.getString(R.string.free_region_other_regions_need_maps_plus,
				check.otherRegions.joinToString { it.localeName }), true)
			val freeItems = check.freeItems
			if (freeItems.isNotEmpty()) {
				confirmDownload(freeItems, name) { runDownload(freeItems) }
			}
		}
	}

	/** The server allowed to make [region] the free region. */
	fun replaceFreeRegion(region: WorldRegion, items: List<IndexItem>) {
		val freeItems = validation.getFreeRegionItems(region, *items.toTypedArray()) ?: return
		confirmDownload(freeItems.toList(), region.localeName) {
			validation.replaceFreeRegionAndDownload(region, emptyList(), *freeItems)
			thread.batch.keepForNextStart(freeItems.toList())
		}
	}

	private fun runDownload(items: List<IndexItem>) {
		thread.runDownloadFiles(*items.toTypedArray())
		thread.batch.keepForNextStart(items)
	}

	/** Asks before several maps and before mobile internet, one map by Wi-Fi starts at once. */
	private fun confirmDownload(items: List<IndexItem>, name: String, onConfirmed: () -> Unit) {
		val notEnoughSpace = validation.getNotEnoughSpaceMessage(*items.toTypedArray())
		if (notEnoughSpace != null) {
			app.toastHelper.showCarToast(notEnoughSpace, true)
			return
		}
		val wifi = app.settings.isWifiConnected
		if (!wifi && !app.settings.isInternetConnectionAvailable) {
			app.toastHelper.showCarToast(app.getString(R.string.no_index_file_to_download), true)
			return
		}
		if (wifi && items.size == 1) {
			onConfirmed()
			return
		}
		val summary = "$name: ${getSummary(items)}"
		if (wifi) {
			val freeSpace = AndroidUtils.formatSize(app, AndroidUtils.getAvailableSpace(app))
			val question = "$summary. ${app.getString(R.string.car_free_space, freeSpace)}"
			screenManager.push(ConfirmScreen(carContext, app.getString(R.string.shared_string_download), question, onConfirmed))
		} else {
			// a narrow panel cuts the text after two lines, so the size goes to the title
			screenManager.push(ConfirmScreen(carContext, summary, app.getString(R.string.download_using_mobile_internet), onConfirmed))
		}
	}

	fun askCancel(items: List<IndexItem>, name: String) {
		screenManager.push(ConfirmScreen(carContext, name, app.getString(R.string.confirm_interrupt_download), {
			val current = thread.currentDownloadingItem
			thread.cancelDownload(items.filter { thread.isDownloading(it) }.sortedBy { it == current })
		}))
	}

	fun askDelete(items: List<IndexItem>, name: String, onDeleted: () -> Unit) {
		screenManager.push(ConfirmScreen(carContext, app.getString(R.string.shared_string_delete), "$name: ${getDeviceSummary(items)}", {
			val listener = object : LocalOperationTask.OperationListener {
				override fun onOperationFinished(type: OperationType, result: String) {
					onDeleted()
				}
			}
			OsmAndTaskManager.executeTask(LocalOperationTask(app, OperationType.DELETE_OPERATION, listener),
				*items.mapNotNull { it.toLocalItem(app) }.toTypedArray())
		}))
	}

	/**
	 * Goes on with the downloads the car started before it was switched off: at once by Wi-Fi, after a
	 * question by mobile internet.
	 *
	 * @return false when the list of maps is not loaded yet and the call has to be repeated
	 */
	fun restoreDownloads(): Boolean {
		val batch = thread.batch
		val files = batch.restorableFiles
		if (batch.restoreChecked || thread.isDownloading || files.isEmpty()) {
			batch.restoreChecked = true
			return true
		}
		if (!thread.indexes.isDownloadedFromInternet) {
			if (thread.shouldDownloadIndexes()) {
				thread.runReloadIndexFilesSilent()
			}
			return false
		}
		batch.restoreChecked = true
		val items = files.mapNotNull { thread.indexes.getIndexItem(it) }.filter { it.hasActualDataToDownload() }
		if (items.isEmpty()) {
			batch.clearRestorable()
		} else if (app.settings.isWifiConnected) {
			runDownload(items)
		} else {
			val question = "${getSummary(items)}. ${app.getString(R.string.download_using_mobile_internet)}"
			screenManager.push(ConfirmScreen(carContext, app.getString(R.string.downloads), question,
				{ runDownload(items) }, { batch.clearRestorable() }))
		}
		return true
	}

	companion object {
		private const val ICON_SIZE_PX = 96
	}
}
