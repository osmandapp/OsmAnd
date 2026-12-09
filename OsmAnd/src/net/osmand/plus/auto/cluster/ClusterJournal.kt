package net.osmand.plus.auto.cluster

import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * A temporary diagnostic journal of the instrument cluster, kept in a file on the phone so that a whole
 * drive survives: the phone's log buffer holds only minutes. Two files of up to 30 MB each.
 * Collect with: adb pull /sdcard/Android/data/net.osmand.plus/files/aa_cluster.log
 * TODO remove before release
 */
class ClusterJournal(app: OsmandApplication) {

	private val file = app.getAppPath(FILE_NAME)
	private val previousFile = app.getAppPath("$FILE_NAME.1")
	private val executor = Executors.newSingleThreadExecutor()
	private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

	fun log(message: String) {
		LOG.info(message)
		val line = "${timeFormat.format(Date())} $message\n"
		executor.execute { append(line) }
	}

	private fun append(line: String) {
		try {
			if (file.length() > MAX_FILE_SIZE) {
				previousFile.delete()
				file.renameTo(previousFile)
			}
			FileWriter(file, true).use { it.write(line) }
		} catch (e: Exception) {
			LOG.error("Cluster journal write failed", e)
		}
	}

	companion object {
		private val LOG = PlatformUtil.getLog(ClusterJournal::class.java)
		private const val FILE_NAME = "aa_cluster.log"
		private const val MAX_FILE_SIZE = 30L * 1024 * 1024

		@Volatile
		private var instance: ClusterJournal? = null

		fun get(app: OsmandApplication): ClusterJournal {
			return instance ?: synchronized(this) {
				instance ?: ClusterJournal(app).also { instance = it }
			}
		}
	}
}