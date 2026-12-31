package net.osmand.plus.auto

import android.annotation.SuppressLint
import android.util.Log
import androidx.car.app.OnDoneCallback
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.navigation.model.PlaceListNavigationTemplate
import androidx.car.app.testing.ScreenController
import androidx.car.app.testing.TestCarContext
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.data.FavouritePoint
import net.osmand.data.PointDescription
import net.osmand.data.SpecialPointType
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.auto.screens.FavoriteGroupsScreen
import net.osmand.plus.auto.screens.HistoryScreen
import net.osmand.plus.auto.screens.LandingScreen
import net.osmand.plus.auto.screens.ListPages
import net.osmand.plus.auto.screens.SearchScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SuppressLint("RestrictedApi")
class CarListPagesTest {

	private lateinit var app: OsmandApplication
	private lateinit var carContext: TestCarContext
	private val descriptions = mutableListOf<PointDescription>()
	private var addedHome: FavouritePoint? = null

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
		addedHome?.let { CarTestUtils.onMain { app.favoritesHelper.deleteFavourite(it) } }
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

	@Test
	fun homeIsSecondOnLandingAndFirstInFavorites() {
		assumeTrue(app.favoritesHelper.getSpecialPoint(SpecialPointType.HOME) == null)
		assumeTrue(!app.routingHelper.isRouteCalculated)
		val without = titlesOf(rows(open { LandingScreen(carContext, Action.APP_ICON) }))
		assertEquals(6, without.size)

		val home = FavouritePoint(10.0, 10.0, SpecialPointType.HOME.getName(), "personal")
		home.specialPointType = SpecialPointType.HOME
		addedHome = home
		CarTestUtils.onMain { app.favoritesHelper.addFavourite(home) }

		val landing = titlesOf(rows(open { LandingScreen(carContext, Action.APP_ICON) }))
		assertTrue(landing[1].startsWith(home.getDisplayName(app)))
		assertEquals(SpecialPointType.HOME.getName(), app.settings.AA_LAST_DESTINATION_TYPE.get())
		assertEquals(app.getString(R.string.free_ride), landing[0])
		assertTrue(landing.size == 6 && app.getString(R.string.map_markers_item) !in landing)
		val favorites = titlesOf(rows(open { FavoriteGroupsScreen(carContext, Action.APP_ICON) }))
		assertTrue(favorites[0].startsWith(home.getDisplayName(app)))

		CarTestUtils.onMain { app.favoritesHelper.deleteFavourite(home) }
		addedHome = null
		assertEquals(without, titlesOf(rows(open { LandingScreen(carContext, Action.APP_ICON) })))
		assertEquals("", app.settings.AA_LAST_DESTINATION_TYPE.get())
	}

	/** Needs an offline map of San Marino, or of the place given by the arguments lat, lon and queries. */
	@Test
	fun searchShowsNextPageAndNewResultsAfterRadiusIncrease() {
		val args = InstrumentationRegistry.getArguments()
		val lat = args.getString("lat", "43.9367").toDouble()
		val lon = args.getString("lon", "12.4467").toDouble()
		val queries = args.getString("queries", "via,ristorante,bar,farmacia,strada,chiesa,hotel").split(",")
		CarTestUtils.onMain { app.osmandMap.setMapLocation(lat, lon) }
		var paged = 0
		var withNewResults = 0
		for (query in queries) {
			val screen = open { SearchScreen(carContext, Action.APP_ICON) }
			CarTestUtils.onMain {
				val template = screen.onGetTemplate() as SearchTemplate
				template.searchCallbackDelegate.sendSearchSubmitted(query, object : OnDoneCallback {})
			}
			val seen = HashSet<String>()
			var page = readPages(query, screen, seen)
			if (seen.size > 6) {
				paged++
			}
			while (titlesOf(page).lastOrNull() == app.getString(R.string.increase_search_radius)) {
				val before = page.dropLast(1).map { keyOf(it) }
				click(page.last())
				page = searchRows(screen)
				if (before.isNotEmpty() && keyOf(page.first()) == before.first()) {
					assertEquals("$query: the same page may stay only without the button", before, page.map { keyOf(it) })
				} else {
					assertTrue("$query: old rows are first again", keyOf(page.first()) !in seen)
					withNewResults++
					page = readPages("$query, increased", screen, HashSet(), seen)
				}
			}
			Log.i(PREFIX, "$query: ${seen.size} results")
			CarTestUtils.onMain { carContext.getCarService(androidx.car.app.testing.TestScreenManager::class.java).reset() }
		}
		Log.i(PREFIX, "paged $paged, radius increased with new results $withNewResults")
		assumeTrue("No map with enough results", paged > 0)
	}

	@Test
	fun typingKeepsKeyboardAndSearchesAfterPause() {
		val screen = open { SearchScreen(carContext, Action.APP_ICON) }
		fun template() = CarTestUtils.onMain { screen.onGetTemplate() } as SearchTemplate
		val first = template()
		for (text in listOf("b", "ba", "bar")) {
			CarTestUtils.onMain { first.searchCallbackDelegate.sendSearchTextChanged(text, object : OnDoneCallback {}) }
			Thread.sleep(300)
			assertFalse("the loading state closes the keyboard", template().isLoading)
			assertTrue("the search is started before the pause", template().initialSearchText.isNullOrEmpty())
		}
		var searched = false
		for (i in 0 until 50) {
			assertFalse("the loading state closes the keyboard", template().isLoading)
			searched = template().initialSearchText == "bar"
			if (searched) break
			Thread.sleep(100)
		}
		assertTrue("the search is not started after the pause", searched)
	}

	private fun readPages(name: String, screen: Screen, pageKeys: HashSet<String>, all: HashSet<String> = pageKeys): List<Row> {
		var page = searchRows(screen)
		while (true) {
			assertTrue("$name: more than 6 rows", page.size <= 6)
			val hasMore = titlesOf(page).lastOrNull() == app.getString(R.string.shared_string_next)
			val hasIncrease = titlesOf(page).lastOrNull() == app.getString(R.string.increase_search_radius)
			(if (hasMore || hasIncrease) page.dropLast(1) else page).forEach {
				pageKeys.add(keyOf(it))
				all.add(keyOf(it))
			}
			if (!hasMore) {
				return page
			}
			click(page.last())
			page = searchRows(screen)
		}
	}

	private fun keyOf(row: Row) = row.title.toString() + row.metadata?.place?.location

	private fun searchRows(screen: Screen): List<Row> {
		repeat(400) {
			val template = CarTestUtils.onMain { screen.onGetTemplate() } as SearchTemplate
			val rows = template.itemList?.items?.map { it as Row }.orEmpty()
			if (!template.isLoading && titlesOf(rows) != listOf(app.getString(R.string.shared_string_loading))) {
				return rows
			}
			Thread.sleep(100)
		}
		throw AssertionError("The search is still running")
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
