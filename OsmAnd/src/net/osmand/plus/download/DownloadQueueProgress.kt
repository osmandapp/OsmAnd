package net.osmand.plus.download

import android.os.SystemClock
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import java.util.IdentityHashMap

/**
 * Progress of the whole download queue, weighted by file size, so a queue of maps
 * shows one bar that does not restart for every file.
 */
class DownloadQueueProgress {

	private val pendingItems = IdentityHashMap<IndexItem, Long>()
	private val finishedItems = IdentityHashMap<IndexItem, Long>()

	private var totalCount = 0
	private var finishedCount = 0
	private var totalBytes = 0L
	private var finishedBytes = 0L
	private var currentItem: IndexItem? = null
	private var currentPercent = 0f
	private var startTime = 0L
	private var startBytes = 0L

	@Synchronized
	fun onItemQueued(item: IndexItem) {
		if (!pendingItems.containsKey(item)) {
			val size = item.getSize().coerceAtLeast(0)
			pendingItems[item] = size
			totalCount++
			totalBytes += size
		}
	}

	/** The item left the queue without being downloaded (cancelled, skipped). */
	@Synchronized
	fun onItemRemoved(item: IndexItem) {
		pendingItems.remove(item)?.let { size ->
			totalCount--
			totalBytes -= size
		}
		clearCurrent(item)
	}

	@Synchronized
	fun onItemStarted(item: IndexItem) {
		currentItem = item
		currentPercent = 0f
	}

	@Synchronized
	fun onItemFinished(item: IndexItem) {
		pendingItems.remove(item)?.let { size ->
			finishedItems[item] = size
			finishedCount++
			finishedBytes += size
		}
		clearCurrent(item)
	}

	@Synchronized
	fun setCurrentPercent(percent: Float) {
		currentPercent = percent.coerceIn(0f, 100f)
		if (startTime == 0L) {
			startTime = SystemClock.elapsedRealtime()
			startBytes = getDownloadedBytes()
		}
	}

	@Synchronized
	fun reset() {
		pendingItems.clear()
		finishedItems.clear()
		totalCount = 0
		finishedCount = 0
		totalBytes = 0
		finishedBytes = 0
		currentItem = null
		currentPercent = 0f
		startTime = 0
		startBytes = 0
	}

	/** One bar for the queue makes sense only when more than one file was asked for. */
	@get:Synchronized
	val isMultiple: Boolean
		get() = totalCount > 1

	@Synchronized
	fun getPercent(): Float {
		return when {
			totalBytes > 0 -> (getDownloadedBytes() * 100f / totalBytes).coerceAtMost(100f)
			totalCount > 0 -> ((finishedCount + currentPercent / 100f) * 100f / totalCount).coerceAtMost(100f)
			else -> 0f
		}
	}

	/** "3 of 15 • 420 MB / 1.8 GB • 12 min" */
	@Synchronized
	fun getSummary(app: OsmandApplication): String {
		var text = app.getString(R.string.of, getCurrentNumber(), totalCount)
		if (totalBytes > 0) {
			val sizes = app.getString(R.string.ltr_or_rtl_combine_via_slash_with_space,
				AndroidUtils.formatSize(app, getDownloadedBytes()), AndroidUtils.formatSize(app, totalBytes))
			text = app.getString(R.string.ltr_or_rtl_combine_via_bold_point, text, sizes)
		}
		val seconds = getRemainingSeconds()
		if (seconds >= MIN_REMAINING_TIME_SHOWN_S) {
			text = app.getString(R.string.ltr_or_rtl_combine_via_bold_point, text,
				OsmAndFormatter.getFormattedDuration(seconds, app))
		}
		return text
	}

	/** Progress of a part of the queue (all regions of one map type), null when none of them is queued. */
	@Synchronized
	fun getProgress(items: Collection<IndexItem>): Part? {
		var total = 0L
		var downloaded = 0L
		var queued = false
		for (item in items) {
			pendingItems[item]?.let { size ->
				queued = true
				total += size
				if (item === currentItem) {
					downloaded += (size * currentPercent / 100f).toLong()
				}
			}
			finishedItems[item]?.let { size ->
				total += size
				downloaded += size
			}
		}
		return if (queued && total > 0) Part(downloaded, total) else null
	}

	class Part(val downloadedBytes: Long, val totalBytes: Long) {
		val percent: Float
			get() = downloadedBytes * 100f / totalBytes
	}

	/** Number of the file being downloaded, or of the last one done while the next one has not started. */
	private fun getCurrentNumber(): Int {
		val number = finishedCount + if (currentItem != null) 1 else 0
		return number.coerceIn(1, totalCount.coerceAtLeast(1))
	}

	private fun getDownloadedBytes(): Long {
		val size = currentItem?.let { pendingItems[it] } ?: 0L
		return finishedBytes + (size * currentPercent / 100f).toLong()
	}

	/** Average speed over the whole queue: steadier than the speed of the last seconds. */
	private fun getRemainingSeconds(): Long {
		if (startTime == 0L) {
			return -1
		}
		val time = SystemClock.elapsedRealtime() - startTime
		val bytes = getDownloadedBytes() - startBytes
		if (time < MIN_SPEED_TIME_MS || bytes <= 0) {
			return -1
		}
		val left = (totalBytes - getDownloadedBytes()).coerceAtLeast(0)
		return left * time / bytes / 1000
	}

	private fun clearCurrent(item: IndexItem) {
		if (item === currentItem) {
			currentItem = null
			currentPercent = 0f
		}
	}

	companion object {
		private const val MIN_SPEED_TIME_MS = 5_000L
		private const val MIN_REMAINING_TIME_SHOWN_S = 60L
	}
}
