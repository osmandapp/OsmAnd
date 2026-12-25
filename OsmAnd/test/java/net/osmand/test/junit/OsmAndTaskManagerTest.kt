package net.osmand.test.junit

import android.os.AsyncTask
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.MediumTest
import net.osmand.plus.OsmAndTaskManager
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.Executor
import kotlin.concurrent.thread

@MediumTest
@RunWith(AndroidJUnit4::class)
class OsmAndTaskManagerTest : AndroidTest() {

	@Test
	fun taskIsUnfinishedWhileQueuedAndRunning() {
		val queue = ArrayDeque<Runnable>()
		val executor = Executor { queue.add(it) }
		var unfinishedWhileRunning = false
		assumeTrue("Other tasks are running", waitForNoTasks())

		OsmAndTaskManager.executeTask(ActionTask {}, executor).cancel(true)
		OsmAndTaskManager.executeTask(ActionTask { unfinishedWhileRunning = OsmAndTaskManager.hasUnfinishedTasks() }, executor)
		val unfinishedWhileQueued = OsmAndTaskManager.hasUnfinishedTasks()
		thread { queue.forEach { it.run() } }.join()

		assertTrue("The tasks are queued", unfinishedWhileQueued)
		assertTrue("The last task is running", unfinishedWhileRunning)
		assertTrue("The finished tasks are still counted", waitForNoTasks())
	}

	private fun waitForNoTasks(): Boolean {
		val deadline = System.currentTimeMillis() + 30_000
		while (OsmAndTaskManager.hasUnfinishedTasks() && System.currentTimeMillis() < deadline) {
			Thread.sleep(50)
		}
		return !OsmAndTaskManager.hasUnfinishedTasks()
	}

	private class ActionTask(private val action: () -> Unit) : AsyncTask<Void, Void, Void>() {
		override fun doInBackground(vararg params: Void): Void? {
			action()
			return null
		}
	}
}
