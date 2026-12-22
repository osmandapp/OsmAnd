package net.osmand.plus.gallery.library

import androidx.fragment.app.FragmentActivity
import net.osmand.PlatformUtil
import net.osmand.data.FavouritePoint
import net.osmand.plus.OsmAndTaskManager.OsmAndTaskRunnable
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin
import net.osmand.plus.settings.mediastorage.MediaSource
import net.osmand.plus.settings.mediastorage.MediaStorageHelper
import net.osmand.plus.settings.mediastorage.MediaStorageLocation
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.CustomAlert

/** Create it before the favorites are deleted, call [offerToDelete] after. */
class DeletedFavoritesMedia(
	private val activity: FragmentActivity,
	private val nightMode: Boolean,
	points: Collection<FavouritePoint>
) {
	private val app = activity.application as OsmandApplication
	private val links = points.flatMap { it.links.orEmpty() }

	fun offerToDelete() {
		if (links.isEmpty()) return
		runInBackground(::findUnusedMedia) { unused ->
			if (unused.isNotEmpty() && AndroidUtils.isActivityNotDestroyed(activity)) showDialog(unused)
		}
	}

	private fun findUnusedMedia(): List<MediaSource> {
		val storage = MediaStorageHelper(app)
		val location = MediaStorageLocation.fromSettings(app)
		val basePath = app.getAppPath().absolutePath
		val notes = PluginsHelper.getPlugin(AudioVideoNotesPlugin::class.java)?.allRecordings.orEmpty()
			.mapTo(hashSetOf()) { it.fileName }
		val candidates = linkedMapOf<String, MediaSource>()
		for (link in links) {
			val key = MediaLibraryScanner.keyOf(link, basePath) ?: continue
			val source = storage.resolveManagedMediaSource(location, link.href) ?: continue
			if (source.fileName !in notes) candidates[key] = source
		}
		if (candidates.isEmpty()) return emptyList()
		val references = app.galleryHelper.mediaReferences.collect()
		return if (references.complete) candidates.filterKeys { !references.contains(it) }.values.toList() else emptyList()
	}

	private fun showDialog(unused: List<MediaSource>) {
		val size = AndroidUtils.formatSize(app, unused.sumOf { it.length })
		val data = AlertDialogData(activity, nightMode)
			.setIcon(app.uiUtilities.getPaintedIcon(R.drawable.ic_action_delete_outlined,
				ColorUtilities.getDefaultIconColor(activity, nightMode)))
			.setTitle(R.string.delete_unused_media_title)
			.setNegativeButton(R.string.shared_string_keep, null)
			.setNegativeButtonTextColor(ColorUtilities.getActiveColor(activity, nightMode))
			.setPositiveButton(R.string.shared_string_delete) { _, _ -> delete() }
			.setPositiveButtonTextColor(ColorUtilities.getWarningColor(activity, nightMode))
		CustomAlert.showSimpleMessage(data, activity.getString(R.string.delete_unused_media_descr, unused.size, size))
	}

	private fun delete() = runInBackground({
		findUnusedMedia().map { source ->
			runCatching { source.delete() }.onFailure { LOG.warn("Unable to delete media ${source.id}", it) }.isSuccess
		}
	}) { results ->
		if (results.any { !it }) app.showShortToastMessage(R.string.media_delete_failed)
		app.galleryHelper.mediaLibraryRepository.refresh()
	}

	private fun <T> runInBackground(action: () -> T, onFinished: (T) -> Unit) {
		app.taskManager.runInBackground(object : OsmAndTaskRunnable<Void, Void, T>() {
			override fun doInBackground(vararg params: Void?): T = action()
			override fun onPostExecute(result: T) = onFinished(result)
		})
	}

	companion object {
		private val LOG = PlatformUtil.getLog(DeletedFavoritesMedia::class.java)
	}
}
