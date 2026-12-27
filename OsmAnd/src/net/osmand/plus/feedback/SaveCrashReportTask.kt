package net.osmand.plus.feedback

import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.shared.KAsyncTask
import org.apache.commons.logging.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

// writes the zip of the crash dialog's report to the share folder and attaches it to an email
class SaveCrashReportTask(private val app: OsmandApplication) : KAsyncTask<Unit, Unit, Boolean>(true) {

	companion object {
		private val LOG: Log = PlatformUtil.getLog(SaveCrashReportTask::class.java)
	}

	private val file = File(File(app.cacheDir, "share"), FeedbackHelper.CRASH_REPORT_ZIP)

	override suspend fun doInBackground(vararg params: Unit): Boolean {
		file.parentFile?.mkdirs()
		return try {
			FileOutputStream(file).use { app.feedbackHelper.writeCrashReport(it) }
			true
		} catch (e: IOException) {
			LOG.error("Cannot write the crash report", e)
			false
		}
	}

	override fun onPostExecute(result: Boolean) {
		if (result) {
			app.feedbackHelper.sendCrashLog(file)
		} else {
			app.showToastMessage(R.string.shared_string_io_error)
		}
	}
}
