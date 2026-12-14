package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.ResultMatcher
import net.osmand.aidl.search.SearchParams
import net.osmand.plus.OsmandApplication
import net.osmand.plus.auto.CarTestUtils
import net.osmand.plus.helpers.ExternalApiHelper
import net.osmand.search.SearchUICore
import net.osmand.search.core.ObjectType
import net.osmand.search.core.SearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * The external search (AIDL `search`, `navigate_search` intent) runs on the core shared with the
 * search screen and Android Auto. Its callback must answer its own search only, not later ones.
 */
@RunWith(AndroidJUnit4::class)
class ExternalSearchCallbackScopeTest {

	companion object {
		private const val QUERY = "zq26588callback"
		private const val TIMEOUT_SEC = 30L
	}

	@Test
	fun externalSearchCallbackDoesNotRunForLaterSearches() {
		val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		CarTestUtils.waitForAppInitialization(app)
		val core = app.searchUICore.core
		val savedSettings = core.searchSettings
		try {
			val calls = AtomicInteger()
			val answered = CountDownLatch(1)
			ExternalApiHelper.runSearch(app, QUERY, SearchParams.SEARCH_TYPE_ALL, 50.4501, 30.5234, 1, -1) {
				calls.incrementAndGet()
				answered.countDown()
			}
			assertTrue("external search callback was not called", answered.await(TIMEOUT_SEC, TimeUnit.SECONDS))

			// ordinary searches on the same core, as the search screen runs them; the second one also
			// makes sure everything the first one triggered on the search thread has already run
			repeat(2) { searchAndWait(core) }

			assertEquals("external search callback ran again for later searches", 1, calls.get())
		} finally {
			core.updateSettings(savedSettings)
		}
	}

	private fun searchAndWait(core: SearchUICore) {
		val finished = CountDownLatch(1)
		core.search(QUERY, false, object : ResultMatcher<SearchResult> {
			override fun publish(result: SearchResult): Boolean {
				if (result.objectType == ObjectType.SEARCH_FINISHED) {
					finished.countDown()
				}
				return true
			}

			override fun isCancelled() = false
		})
		assertTrue("search did not finish", finished.await(TIMEOUT_SEC, TimeUnit.SECONDS))
	}
}
