package net.osmand.plus.download

import net.osmand.plus.settings.backend.OsmandSettings

/**
 * The maps requested since the download queue was last empty. The queue itself forgets a map once it is
 * downloaded, so the progress of a country is counted here.
 */
class DownloadBatch(private val settings: OsmandSettings) {

	private enum class State { QUEUED, DONE, FAILED }

	private class Entry(val item: IndexItem, val update: Boolean, var state: State = State.QUEUED)

	class Progress(val done: Int, val total: Int, val bytes: Long, val totalBytes: Long, val started: Boolean) {
		val percent: Int
			get() = if (totalBytes > 0) (bytes * 100 / totalBytes).toInt().coerceIn(0, 100) else 0
	}

	private val entries = LinkedHashMap<String, Entry>()
	private val restorable = LinkedHashSet<String>()

	/** The downloads of the previous start are restored once per start. */
	var restoreChecked = false

	@Synchronized
	fun startNew() {
		entries.values.removeAll { it.state == State.DONE }
	}

	@Synchronized
	fun add(item: IndexItem) {
		entries[item.fileName] = Entry(item, item.isDownloaded)
	}

	@Synchronized
	fun remove(item: IndexItem) {
		entries.remove(item.fileName)
		if (restorable.remove(item.fileName)) {
			save()
		}
	}

	@Synchronized
	fun onFinished(item: IndexItem, success: Boolean) {
		val entry = entries[item.fileName] ?: return
		entry.state = if (success) State.DONE else State.FAILED
		if (success && restorable.remove(item.fileName)) {
			save()
		}
	}

	@Synchronized
	fun isFailed(item: IndexItem): Boolean = entries[item.fileName]?.state == State.FAILED

	@Synchronized
	fun getQueuedItems(): List<IndexItem> =
		entries.values.filter { it.state == State.QUEUED }.map { it.item }

	/** The updates of the maps on the device, the finished ones too. */
	@Synchronized
	fun getUpdates(): List<IndexItem> = entries.values.filter { it.update }.map { it.item }

	@Synchronized
	fun getItems(): List<IndexItem> = entries.values.map { it.item }

	/** @return null when none of the [items] is waiting or downloading */
	@Synchronized
	fun getProgress(items: Collection<IndexItem>, current: IndexItem?, currentPercent: Float): Progress? {
		val requested = items.mapNotNull { entries[it.fileName] }.filter { it.state != State.FAILED }
		if (requested.none { it.state == State.QUEUED }) {
			return null
		}
		val done = requested.filter { it.state == State.DONE }
		val running = requested.firstOrNull { it.state == State.QUEUED && it.item == current }
		val runningBytes = running?.let { (it.item.getSize() * currentPercent.coerceIn(0f, 100f) / 100).toLong() } ?: 0L
		return Progress(done.size, requested.size, done.sumOf { it.item.getSize() } + runningBytes,
			requested.sumOf { it.item.getSize() }, running != null || done.isNotEmpty())
	}

	/** The unfinished maps of the [items] are requested again at the next start, see [restorableFiles]. */
	@Synchronized
	fun keepForNextStart(items: Collection<IndexItem>) {
		restorable.addAll(items.map { it.fileName }.filter { entries[it]?.state != State.DONE })
		save()
	}

	val restorableFiles: List<String>
		get() = settings.UNFINISHED_MAP_DOWNLOADS.get().split(SEPARATOR).filter { it.isNotEmpty() }

	@Synchronized
	fun clearRestorable() {
		restorable.clear()
		save()
	}

	private fun save() {
		settings.UNFINISHED_MAP_DOWNLOADS.set(restorable.joinToString(SEPARATOR))
	}

	companion object {
		private const val SEPARATOR = "\n"
	}
}
