package net.osmand.plus.auto

import android.annotation.SuppressLint
import android.util.Log
import androidx.car.app.HandshakeInfo
import androidx.car.app.OnDoneCallback
import androidx.car.app.Screen
import androidx.car.app.ScreenManager
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SearchTemplate
import androidx.car.app.navigation.model.MapWithContentTemplate
import androidx.car.app.testing.ScreenController
import androidx.car.app.testing.TestCarContext
import androidx.car.app.versioning.CarAppApiLevels
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.Location
import net.osmand.data.LatLon
import net.osmand.map.WorldRegion
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.auto.screens.ConfirmScreen
import net.osmand.plus.auto.screens.DownloadMapsScreen
import net.osmand.plus.auto.screens.DownloadMapsSearchScreen
import net.osmand.plus.auto.screens.DownloadedMapsScreen
import net.osmand.plus.auto.screens.RegionMapsScreen
import net.osmand.plus.download.DownloadActivityType
import net.osmand.plus.download.DownloadBatch
import net.osmand.plus.download.IndexItem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SuppressLint("RestrictedApi")
class CarMapDownloadsTest {

	private lateinit var app: OsmandApplication
	private lateinit var carContext: TestCarContext
	private lateinit var downloads: CarMapDownloads
	private var unfinishedBackup = ""
	private var purchasedBackup = false

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		CarTestUtils.waitForAppInitialization(app)
		unfinishedBackup = app.settings.UNFINISHED_MAP_DOWNLOADS.get()
		purchasedBackup = app.settings.FULL_VERSION_PURCHASED.get()
		app.settings.FULL_VERSION_PURCHASED.set(true)
		carContext = CarTestUtils.onMain {
			TestCarContext.createCarContext(app).apply {
				updateHandshakeInfo(HandshakeInfo(CarTestUtils.TEST_HOST_PACKAGE, CarAppApiLevels.LEVEL_5))
			}
		}
		downloads = CarMapDownloads(carContext)
	}

	@After
	fun tearDown() {
		app.settings.UNFINISHED_MAP_DOWNLOADS.set(unfinishedBackup)
		app.settings.FULL_VERSION_PURCHASED.set(purchasedBackup)
	}

	@Test
	fun batchCountsMapsAndBytes() {
		val batch = DownloadBatch(app.settings)
		val a = item("A_europe_2.obf.zip", 100)
		val b = item("B_europe_2.obf.zip", 300)
		val c = item("C_europe_2.obf.zip", 600)
		val all = listOf(a, b, c)
		assertNull(batch.getProgress(all, null, 0f))
		all.forEach { batch.add(it) }
		batch.keepForNextStart(all)

		assertFalse(batch.getProgress(all, null, 0f)!!.started)
		batch.onFinished(a, true)
		val progress = batch.getProgress(all, b, 50f)!!
		assertEquals(1, progress.done)
		assertEquals(3, progress.total)
		assertEquals(25, progress.percent)
		assertEquals(listOf(b.fileName, c.fileName), batch.restorableFiles)

		batch.remove(b)
		assertEquals(2, batch.getProgress(all, null, 0f)!!.total)
		batch.onFinished(c, false)
		assertNull(batch.getProgress(all, null, 0f))
		assertTrue(batch.isFailed(c))
		assertEquals(listOf(c.fileName), batch.restorableFiles)
	}

	@Test
	fun splitCountryShowsEveryPartOnceByPages() {
		loadIndexes()
		for (id in listOf(WorldRegion.GERMANY_REGION_ID, WorldRegion.FRANCE_REGION_ID)) {
			val region = app.regions.getRegionData(id)
			val screen = open { RegionMapsScreen(carContext, downloads, region) }
			val parts = downloads.getParts(region).map { it.localeName }
			val all = app.getString(R.string.car_all_maps_of_region, region.localeName)
			val seen = ArrayList<String>()
			var rows = listRows(screen)
			while (true) {
				assertTrue("${rows.size} rows", rows.size <= 6)
				assertEquals(all, rows.first().title.toString())
				seen.addAll(rows.map { it.title.toString() }.filter { it in parts })
				val next = rows.last().takeIf { it.title.toString() == app.getString(R.string.shared_string_next) } ?: break
				click(next)
				rows = listRows(screen)
			}
			assertEquals(parts, seen)
			Log.i(TAG, "${region.localeName}: ${parts.size} parts, ${downloads.getSummary(downloads.getMaps(region))}")
		}
	}

	@Test
	fun searchFindsCountryAndPart() {
		loadIndexes()
		val screen = open { DownloadMapsSearchScreen(carContext, downloads, null) }
		for ((query, expected) in listOf("germ" to "Germany", "calif" to "California", "bava" to "Bavaria", "monac" to "Monaco")) {
			val rows = search(screen, query)
			Log.i(TAG, "$query: ${rows.map { "${it.title} (${it.texts})" }}")
			assertTrue("$query: ${rows.map { it.title }}", rows.any { it.title.toString().startsWith(expected) })
			assertTrue(rows.size <= 6)
		}
		assertTrue(search(screen, "qqqq").isEmpty())
	}

	@Test
	fun nearbyFindsRegionCountryAndNeighbours() {
		loadIndexes()
		for ((name, point) in listOf("Amsterdam" to LatLon(52.37, 4.89), "Munich" to LatLon(48.14, 11.58),
			"San Marino" to LatLon(43.9367, 12.4467), "Los Angeles" to LatLon(34.05, -118.24), "Kyiv" to LatLon(50.45, 30.52))) {
			val start = System.currentTimeMillis()
			val nearby = NearbyMaps.find(downloads, point)
			Log.i(TAG, "$name: region ${nearby.region?.localeName}, country ${nearby.country?.localeName}, " +
					"nearby ${nearby.nearbyRegion?.localeName}, countries ${nearby.nearbyCountries.map { it.localeName }}, " +
					"${System.currentTimeMillis() - start} ms")
			assertTrue(name, nearby.region != null && nearby.country != null)
			assertTrue(name, nearby.nearbyCountries.isNotEmpty() && nearby.country !in nearby.nearbyCountries)
		}
	}

	@Test
	fun mapsScreenFitsTheRowLimit() {
		loadIndexes()
		Log.i(TAG, "on the device: ${downloads.getDownloadedMaps().map { downloads.getName(it) + (if (it.isOutdated) " (old)" else "") }}")
		for ((name, lat, lon) in listOf(Triple("Berlin", 52.52, 13.40), Triple("Amsterdam", 52.37, 4.89), Triple("San Marino", 43.9367, 12.4467))) {
			CarTestUtils.onMain { app.locationProvider.setLocationFromSimulation(Location("test", lat, lon).apply { time = System.currentTimeMillis() }) }
			Thread.sleep(500)
			Log.i(TAG, "$name: ${app.locationProvider.lastKnownLocation}")
			val screen = open { DownloadMapsScreen(carContext) }
			Thread.sleep(2000)
			val sections = sectionsOf(screen)
			sections.forEach { (title, rows) -> Log.i(TAG, "$name [$title] ${rows.map { "${it.title} ${it.texts}" }}") }
			assertTrue(name, sections.isNotEmpty() && sections.sumOf { it.second.size } <= 6)
		}
		val downloaded = open { DownloadedMapsScreen(carContext, downloads) }
		sectionsOf(downloaded).forEach { (title, rows) -> Log.i(TAG, "downloaded [$title] ${rows.map { "${it.title} ${it.texts}" }}") }
	}

	/** Downloads three maps of a few MB, which are not on the device before, and deletes them. */
	@Test
	fun downloadCancelRestoreAndDelete() {
		loadIndexes()
		val thread = app.downloadThread
		val maps = listOf("Monaco_europe", "Andorra_europe", "Bermuda_northamerica", "Liechtenstein_europe")
			.mapNotNull { name -> thread.indexes.getIndexItem("${name}_2.obf.zip") }
			.filter { !it.isDownloaded && !it.getTargetFile(app).exists() && it.getSize() < MAX_TEST_MAP_BYTES }
			.take(3)
		assumeTrue("maps ${maps.map { it.fileName }}", maps.size == 3 && !thread.isDownloading)
		try {
			CarTestUtils.onMain {
				downloads.startDownload(maps, "Test")
				answerYes()
			}
			val texts = LinkedHashSet<String>()
			for (i in 0 until 1200) {
				CarTestUtils.onMain { downloads.createDownloadsRow() }?.let { texts.add("${it.title} ${it.texts}") }
				if (!thread.isDownloading) break
				Thread.sleep(50)
			}
			texts.forEach { Log.i(TAG, "progress: $it") }
			assertTrue(texts.isNotEmpty())
			assertTrue(maps.all { it.getTargetFile(app).exists() && it.isDownloaded })
			assertTrue(thread.batch.restorableFiles.isEmpty())

			delete(maps)
			assertTrue(maps.none { it.getTargetFile(app).exists() || it.isDownloaded })

			CarTestUtils.onMain {
				downloads.startDownload(maps, "Test")
				answerYes()
				assertEquals(3, thread.batch.restorableFiles.size)
				downloads.askCancel(maps, "Test")
				answerYes()
			}
			waitForQueue()
			assertTrue(thread.batch.restorableFiles.isEmpty())
			assertNull(CarTestUtils.onMain { downloads.createDownloadsRow() })
			assertTrue("canceled maps are downloaded", maps.count { it.getTargetFile(app).exists() } == 0)

			app.settings.UNFINISHED_MAP_DOWNLOADS.set(maps.take(2).joinToString("\n") { it.fileName })
			thread.batch.restoreChecked = false
			assertTrue(CarTestUtils.onMain { downloads.restoreDownloads() })
			if (!app.settings.isWifiConnected) {
				CarTestUtils.onMain { answerYes() }
			}
			waitForQueue()
			assertEquals(maps.take(2), maps.filter { it.getTargetFile(app).exists() })
			assertTrue(thread.batch.restorableFiles.isEmpty())
		} finally {
			waitForQueue()
			delete(maps)
		}
	}

	private fun delete(maps: List<IndexItem>) {
		CarTestUtils.onMain {
			downloads.askDelete(maps, "Test") {}
			answerYes()
		}
		for (i in 0 until 100) {
			if (maps.none { it.getTargetFile(app).exists() || it.isDownloaded }) break
			Thread.sleep(100)
		}
	}

	private fun waitForQueue() {
		for (i in 0 until 600) {
			if (!app.downloadThread.isDownloading && app.downloadThread.currentRunningTask == null) break
			Thread.sleep(100)
		}
	}

	private fun answerYes() {
		val screen = carContext.getCarService(ScreenManager::class.java).top
		assertTrue("$screen", screen is ConfirmScreen)
		ScreenController(screen).moveToState(Lifecycle.State.STARTED)
		val template = screen.onGetTemplate()
		val pane = (if (template is MapWithContentTemplate) template.contentTemplate else template) as PaneTemplate
		Log.i(TAG, "question: ${pane.pane.rows.map { it.title }}")
		pane.pane.actions.first().onClickDelegate!!.sendClick(object : OnDoneCallback {})
	}

	private fun sectionsOf(screen: Screen): List<Pair<String, List<Row>>> {
		repeat(100) {
			val template = CarTestUtils.onMain { screen.onGetTemplate() } as ListTemplate
			if (!template.isLoading) {
				return template.sectionedLists.map { it.header.toString() to it.itemList.items.map { row -> row as Row } }
			}
			Thread.sleep(100)
		}
		throw AssertionError("The list is still loading")
	}

	private fun item(fileName: String, size: Long) =
		IndexItem(fileName, "", 1, "1", size, size, DownloadActivityType.NORMAL_FILE, false, null)

	private fun loadIndexes() {
		val thread = app.downloadThread
		if (!thread.indexes.isDownloadedFromInternet) {
			CarTestUtils.onMain { thread.runReloadIndexFilesSilent() }
		}
		for (i in 0 until 300) {
			if (thread.indexes.isDownloadedFromInternet && thread.currentRunningTask == null) break
			Thread.sleep(200)
		}
		assumeTrue("The list of maps is not loaded", thread.indexes.isDownloadedFromInternet)
	}

	private fun search(screen: Screen, query: String): List<Row> {
		CarTestUtils.onMain {
			(screen.onGetTemplate() as SearchTemplate).searchCallbackDelegate.sendSearchTextChanged(query, object : OnDoneCallback {})
		}
		Thread.sleep(200)
		return (CarTestUtils.onMain { screen.onGetTemplate() } as SearchTemplate).itemList!!.items.map { it as Row }
	}

	private fun open(create: () -> Screen): Screen = CarTestUtils.onMain {
		val screen = create()
		ScreenController(screen).moveToState(Lifecycle.State.STARTED)
		screen
	}

	private fun listRows(screen: Screen): List<Row> {
		repeat(100) {
			val template = CarTestUtils.onMain { screen.onGetTemplate() } as ListTemplate
			if (!template.isLoading) {
				return template.singleList!!.items.map { it as Row }
			}
			Thread.sleep(100)
		}
		throw AssertionError("The list is still loading")
	}

	private fun click(row: Row) = CarTestUtils.onMain {
		row.onClickDelegate!!.sendClick(object : OnDoneCallback {})
	}

	companion object {
		private const val TAG = "15981-test"
		private const val MAX_TEST_MAP_BYTES = 10_000_000L
	}
}
