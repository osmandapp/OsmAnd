package net.osmand.plus.auto

import android.annotation.SuppressLint
import androidx.car.app.OnDoneCallback
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Row
import androidx.car.app.navigation.model.PlaceListNavigationTemplate
import androidx.car.app.testing.ScreenController
import androidx.car.app.testing.TestCarContext
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.data.PointDescription
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.auto.screens.HistoryScreen
import net.osmand.plus.auto.screens.ListPages
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SuppressLint("RestrictedApi")
class CarListPagesTest {

	private lateinit var app: OsmandApplication
	private lateinit var carContext: TestCarContext
	private val descriptions = mutableListOf<PointDescription>()

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		CarTestUtils.waitForAppInitialization(app)
		CarTestUtils.assumeHistoryHasRoom(app)
		carContext = CarTestUtils.onMain { TestCarContext.createCarContext(app) }
	}

	@After
	fun tearDown() {
		CarTestUtils.cleanupHistoryEntries(app, PREFIX, descriptions)
	}

	@Test
	fun pagesCoverEveryItemOnce() {
		for (limit in listOf(2, 6, 12)) {
			for (extra in 0..1) {
				for (size in 0..40) {
					val pages = ListPages()
					val items = (0 until size).toList()
					val shown = ArrayList<Int>()
					var first = true
					while (first || pages.hasNext) {
						if (!first) {
							pages.showNext()
						}
						first = false
						val page = pages.getPage(items, limit, extra)
						assertTrue(page.size + (if (pages.hasNext) 1 else extra) <= limit)
						shown.addAll(page)
					}
					assertEquals("limit $limit, extra $extra, size $size", items, shown)
				}
			}
		}
	}

	@Test
	fun pageIsClampedWhenListShrinks() {
		val pages = ListPages()
		pages.getPage((0 until 20).toList(), 6)
		pages.showNext()
		pages.getPage((0 until 20).toList(), 6)
		pages.showNext()
		assertEquals(listOf(0, 1, 2), pages.getPage(listOf(0, 1, 2), 6))
		assertFalse(pages.hasNext)
	}

	@Test
	fun historyShowsAllEntriesByPages() {
		repeat(14) { i ->
			val pd = PointDescription(PointDescription.POINT_TYPE_LOCATION, "$PREFIX$i")
			CarTestUtils.addNewestEntry(app, pd, 43.9 + i * 0.001, 12.4, descriptions)
		}
		val screen = open { HistoryScreen(carContext, Action.APP_ICON) }
		val first = rows(screen)
		val titles = ArrayList<String>()
		var page = first
		while (true) {
			titles.addAll(titlesOf(page).filter { it.startsWith(PREFIX) })
			val more = page.last().takeIf { it.title.toString() == app.getString(R.string.shared_string_next) } ?: break
			click(more)
			page = rows(screen)
		}
		assertEquals((13 downTo 0).map { "$PREFIX$it" }, titles)

		assertTrue("one page is not enough for the test", titlesOf(first) != titlesOf(page))
		assertFalse(CarTestUtils.onMain { carContext.onBackPressedDispatcher.hasEnabledCallbacks() })
	}

	private fun open(create: () -> Screen): Screen = CarTestUtils.onMain {
		val screen = create()
		ScreenController(screen).moveToState(Lifecycle.State.STARTED)
		screen
	}

	private fun rows(screen: Screen): List<Row> {
		repeat(50) {
			val template = CarTestUtils.onMain { screen.onGetTemplate() } as PlaceListNavigationTemplate
			if (!template.isLoading) {
				return template.itemList!!.items.map { it as Row }
			}
			Thread.sleep(100)
		}
		throw AssertionError("The list is still loading")
	}

	private fun titlesOf(rows: List<Row>) = rows.map { it.title.toString() }

	private fun click(row: Row) = CarTestUtils.onMain {
		row.onClickDelegate!!.sendClick(object : OnDoneCallback {})
	}

	companion object {
		private const val PREFIX = "2632-test-"
	}
}
