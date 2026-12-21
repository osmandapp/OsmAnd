package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.plus.myplaces.favorites.add.AddFavoriteOptions
import net.osmand.plus.settings.backend.backup.items.FavoritesSettingsItem
import net.osmand.plus.shared.SharedUtil
import net.osmand.shared.gpx.GpxUtilities.PointsGroup
import net.osmand.shared.gpx.primitives.WptPt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class FavoriteFolderVisibilityTest {

	private lateinit var app: OsmandApplication
	private lateinit var helper: FavouritesHelper
	private var showFavoritesBefore = true
	private var pointsByName: Map<String, FavouritePoint>? = null
	private val prefix = "test-26433-${UUID.randomUUID()}"

	private val folderA get() = "$prefix/A"
	private val folderB get() = "$prefix/A/B"
	private val folderC get() = "$prefix/A/B/C"
	private val folderD get() = "$prefix/A/D"
	private val folderS get() = "$prefix/S"
	private val folderSC get() = "$prefix/S/C"
	private val folderR get() = "$prefix/R"
	private val folderRC get() = "$prefix/R/C"

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(2)
		while (app.isApplicationInitializing && System.currentTimeMillis() < deadline) {
			Thread.sleep(200)
		}
		assertFalse("application initialization timed out", app.isApplicationInitializing)
		helper = app.favoritesHelper
		pointsByName = null
		showFavoritesBefore = app.settings.SHOW_FAVORITES.get()
	}

	@After
	fun cleanup() {
		if (!::helper.isInitialized) {
			return
		}
		for (group in helper.favoriteGroups.toList()) {
			val created = group.name.startsWith(prefix)
			group.points.toList()
				.filter { created || it.name.startsWith(prefix) }
				.forEach { helper.deleteFavourite(it, false) }
			if (created) {
				helper.deleteGroup(group, false)
			}
		}
		helper.saveCurrentPointsIntoFile(false)
		app.settings.SHOW_FAVORITES.set(showFavoritesBefore)
	}

	@Test
	fun hidingFolderHidesSubtreeAndShowingRestoresOwnStates() {
		app.settings.SHOW_FAVORITES.set(true)
		createTree()
		addPoint("b2", folderB)
		findPoint("b2").isVisible = false
		helper.updateFolderVisibility(folderC, false, false)
		helper.updateFolderVisibility(folderA, false, false)

		assertPointsVisible(false, "a", "b", "b2", "c", "d")
		assertOwnVisible(folderA, false)
		assertOwnVisible(folderB, true)
		assertOwnVisible(folderC, false)
		assertOwnVisible(folderD, true)
		assertPointOwnVisible("b", true)
		assertPointOwnVisible("b2", false)
		assertFalse(helper.isFolderVisible(folderB))
		assertFalse("point b on the map", isOnMap("b"))

		helper.saveCurrentPointsIntoFile(false)
		reloadFavorites()

		assertPointsVisible(false, "a", "b", "b2", "c", "d")
		assertOwnVisible(folderB, true)
		assertOwnVisible(folderC, false)
		assertPointOwnVisible("b", true)
		assertPointOwnVisible("b2", false)

		helper.updateFolderVisibility(folderA, true, false)

		assertPointsVisible(true, "a", "b", "d")
		assertPointsVisible(false, "b2", "c")
		assertTrue(helper.isFolderVisible(folderB))
		assertTrue("point b on the map", isOnMap("b"))
		assertFalse(helper.isFolderVisible(folderC))
	}

	@Test
	fun fullSaveKeepsPointFlagsOfUntouchedFolders() {
		val mix = "$prefix/Mix"
		val other = "$prefix/Other"
		addPoint("alpha", mix)
		addPoint("bravo", mix)
		addPoint("o", other)
		findPoint("bravo").isVisible = false
		helper.saveCurrentPointsIntoFile(false)
		reloadFavorites()

		helper.updateFolderVisibility(other, false, false)
		helper.saveCurrentPointsIntoFile(false)
		reloadFavorites()

		assertPointOwnVisible("alpha", true)
		assertPointOwnVisible("bravo", false)
		assertPointVisible("alpha", true)
		assertPointVisible("bravo", false)
		val gpx = SharedUtil.loadGpxFile(helper.fileHelper.getExternalFile(group(mix)))
		assertEquals(2, gpx.getPointsList().size)
		val hiddenByName = gpx.getPointsList().associate { it.name to it.isHidden() }
		assertEquals(mapOf("$prefix-alpha" to false, "$prefix-bravo" to true), hiddenByName)
	}

	@Test
	fun movedFavoriteKeepsItsOwnFlagUnlessTheFolderHasOne() {
		addPoint("hidden", "$prefix/Mix")
		findPoint("hidden").isVisible = false
		helper.editFavouritesGroup(listOf(findPoint("hidden")), "$prefix/New")
		assertMoved("hidden", "$prefix/Mix", "$prefix/New")
		assertPointOwnVisible("hidden", false)
		assertOwnVisible("$prefix/New", false)

		addPoint("h", "$prefix/H")
		helper.updateFolderVisibility("$prefix/H", false, false)
		addPoint("q", "$prefix/V/Q")
		helper.editFavouritesGroup(listOf(findPoint("h")), "$prefix/V")
		assertMoved("h", "$prefix/H", "$prefix/V")
		assertOwnVisible("$prefix/V", true)
		assertPointsVisible(true, "h", "q")

		addPoint("p", "$prefix/P/D")
		helper.updateFolderVisibility("$prefix/P", false, false)
		helper.editFavouritesGroup(listOf(findPoint("p")), "$prefix/P/W")
		assertMoved("p", "$prefix/P/D", "$prefix/P/W")
		assertPointOwnVisible("p", true)
		assertPointVisible("p", false)
	}

	@Test
	fun hiddenFavoriteAddedToFolderWithoutGroupKeepsSubfoldersShown() {
		val cases = listOf("added directly", "added in a bulk update", "imported before its subfolder in one file")
		for ((index, case) in cases.withIndex()) {
			val folder = "$prefix/Y$index"
			val hidden = FavouritePoint(50.1, 30.0, "$prefix-yh$index", folder)
			hidden.altitude = 10.0
			hidden.isVisible = false
			val options = AddFavoriteOptions().setSortAndSave(false).setLookupAddress(false)
			when (index) {
				0 -> {
					addPoint("y$index", "$folder/Z")
					helper.addFavourite(hidden, options)
				}
				1 -> {
					addPoint("y$index", "$folder/Z")
					helper.runBulkUpdate { helper.addFavourite(hidden, options) }
				}
				else -> {
					val child = FavouritePoint(50.0, 30.0, "$prefix-y$index", "$folder/Z")
					child.altitude = 10.0
					helper.importFavourites(listOf(hidden, child), emptyMap())
				}
			}
			pointsByName = null
			assertTrue(case, helper.getGroup(folder)!!.isVisible)
			assertPointsVisible(true, "y$index", "yh$index")

			helper.saveCurrentPointsIntoFile(false)
			reloadFavorites()
			assertTrue("$case, after restart", helper.getGroup(folder)!!.isVisible)
			assertPointsVisible(true, "y$index", "yh$index")
		}
	}

	@Test
	fun importedFolderFlagAppliesToItsFavoritesAfterRestart() {
		createTree()
		val cases = listOf(
			"import hiding A" to false,
			"import showing A" to true,
			"import showing a shown A with all favorites hidden" to true,
			"import showing a shown A with mixed favorites keeps the hidden one hidden" to true
		)
		for ((index, row) in cases.withIndex()) {
			val (case, visible) = row
			helper.updateFolderVisibility(folderA, index != 1, false)
			if (index == 2) {
				findPoint("a").isVisible = false
			}
			if (index == 3) {
				addPoint("a2", folderA, 50.2).isVisible = false
			}
			val imported = FavouritePoint(50.0, 30.0, "$prefix-i", folderA)
			imported.altitude = 10.0
			val pointsGroup = PointsGroup(folderA)
			pointsGroup.hidden = !visible
			helper.importFavourites(listOf(imported), mapOf(folderA to pointsGroup))
			pointsByName = null
			assertImportedFlag(case, visible, "a", "b", "i")
			assertPointOwnVisible("a", visible)
			if (index == 3) {
				assertPointOwnVisible("a2", false)
			}

			helper.saveCurrentPointsIntoFile(false)
			reloadFavorites()
			assertImportedFlag("$case, after restart", visible, "a", "b", "c", "d", "i")
			assertPointOwnVisible("a", visible)
			if (index == 3) {
				assertPointOwnVisible("a2", false)
				helper.deleteFavourite(findPoint("a2"), false)
			}
			helper.deleteFavourite(findPoint("i"), false)
			pointsByName = null
			helper.updateFolderVisibility(folderA, true, false)
		}
	}

	@Test
	fun folderFileIsShownWhenAnyFavoriteIsShown() {
		val pointsGroup = PointsGroup("$prefix/L")
		val hiddenPoint = WptPt()
		hiddenPoint.name = "$prefix-first"
		hiddenPoint.setHidden("true")
		val shownPoint = WptPt()
		shownPoint.name = "$prefix-second"
		pointsGroup.points.add(hiddenPoint)
		pointsGroup.points.add(shownPoint)
		assertTrue(FavoriteGroup.fromPointsGroup(pointsGroup).isVisible)
	}

	@Test
	fun hidingParentResyncsSubfolderMarkers() {
		createTree()
		val markersHelper = app.mapMarkersHelper
		val markersGroup = markersHelper.addOrEnableGroup(group(folderB))
		try {
			waitUntil("markers of $folderB not synced") { markersGroup.markers.isNotEmpty() }
			assertTrue(markersGroup.isVisible)

			helper.updateFolderVisibility(folderA, false, false)

			waitUntil("markers of $folderB not resynced") { !markersGroup.isVisible && markersGroup.markers.isEmpty() }

			helper.deleteGroup(group(folderA), false)
			assertPointsVisible(true, "b", "d")

			waitUntil("markers of $folderB not restored") { markersGroup.isVisible && markersGroup.markers.isNotEmpty() }
		} finally {
			markersHelper.removeMarkersGroup(markersGroup)
		}
	}

	@Test
	fun showingSubfolderShowsHiddenParents() {
		createTree()
		helper.updateFolderVisibility(folderD, false, false)
		helper.updateFolderVisibility(folderB, false, false)
		helper.updateFolderVisibility(folderA, false, false)

		assertEquals(folderA, helper.updateFolderVisibility(folderC, true, false))

		assertOwnVisible(folderA, true)
		assertOwnVisible(folderB, true)
		assertPointsVisible(true, "a", "b", "c")
		assertPointVisible("d", false)
		assertNull(helper.updateFolderVisibility(folderD, true, false))
		assertPointVisible("d", true)
	}

	@Test
	fun renamingHiddenFolderShowsItsSubfolders() {
		createTree()
		helper.updateFolderVisibility(folderA, false, false)

		helper.updateGroupName(group(folderA), "$prefix/Renamed", false)

		assertPointVisible("a", false)
		assertPointsVisible(true, "b", "c", "d")
	}

	@Test
	fun folderWithOnlySubfoldersKeepsItsFlagInEmptyGroup() {
		createTree()
		assertNull(helper.getGroup(prefix))
		assertTrue(helper.canChangeFolderVisibility(prefix))

		helper.updateFolderVisibility(prefix, false, false)

		assertOwnVisible(prefix, false)
		assertPointsVisible(false, "a", "b", "c", "d")
		val folder = helper.getFavoriteFolder(prefix)
		assertNotNull(folder)
		assertTrue(folder!!.hasOnlySubFolders())

		helper.saveCurrentPointsIntoFile(false)
		val file = helper.fileHelper.getExternalFile(group(prefix))
		assertTrue(file.exists())
		reloadFavorites()

		assertOwnVisible(prefix, false)
		assertOwnVisible(folderA, true)
		assertPointVisible("a", false)

		helper.updateFolderVisibility(prefix, true, false)

		assertNull(helper.getGroup(prefix))
		assertPointsVisible(true, "a", "b", "c", "d")
		helper.saveCurrentPointsIntoFile(false)
		assertFalse(file.exists())
	}

	@Test
	fun emptyFolderWithOwnLookIsKeptWhenShown() {
		val color = 0xFF336699.toInt()
		helper.addFavoriteGroup(folderA, color)
		addPoint("b", folderB)

		helper.updateFolderVisibility(folderA, false, false)
		assertOwnVisible(folderA, false)
		helper.updateFolderVisibility(folderA, true, false)

		assertNotNull("empty folder with its own look is kept", helper.getGroup(folderA))
		assertEquals(color, group(folderA).color)
		assertOwnVisible(folderA, true)
		assertPointVisible("b", true)
	}

	@Test
	fun emptyFolderGroupIsRemovedWhenShownWithSubfolders() {
		createTree()
		helper.updateFolderVisibility(prefix, false, false)
		val placeholder = group(prefix)

		helper.updateGroupVisibility(placeholder, true, false)
		assertSame("group shown through the API is kept", placeholder, helper.getGroup(prefix))
		assertPointVisible("a", true)

		helper.updateFolderVisibility(prefix, false, false)
		helper.updateGroupVisibility(group(folderA), true, false)
		assertNull("empty group of a parent shown on the way is removed", helper.getGroup(prefix))
		assertNotNull(helper.getGroup(folderA))
		assertPointVisible("a", true)

		helper.updateFolderVisibility(prefix, false, false)
		helper.updateGroupPin(group(prefix), true, false)
		helper.updateFolderVisibility(prefix, true, false)
		assertOwnVisible(prefix, true)

		helper.addFavoriteGroup("$prefix/N", 0)
		helper.updateFolderVisibility("$prefix/N", false, false)
		helper.updateFolderVisibility("$prefix/N", true, false)
		assertOwnVisible("$prefix/N", true)

		helper.addFavoriteGroup("$folderA/E", 0)
		addPoint("f", "$folderA/E/F")
		helper.updateFolderVisibility(folderA, false, false)
		helper.updateFolderVisibility("$folderA/E", true, false)
		assertNull("empty group shown through its hidden parent is removed", helper.getGroup("$folderA/E"))
	}

	@Test
	fun groupWithTrailingSlashIsTheSameFolder() {
		helper.addFavoriteGroup("$prefix/T/", 0)
		addPoint("t", "$prefix/T/")
		addPoint("x", "$prefix/T/X")

		helper.updateFolderVisibility("$prefix/T", false, false)

		assertOwnVisible("$prefix/T/", false)
		assertNull(helper.getGroup("$prefix/T"))
		assertTrue(helper.canChangeFolderVisibility("$prefix/T"))
		assertFalse(helper.isFolderVisible("$prefix/T/X"))
		assertPointsVisible(false, "t", "x")

		helper.saveCurrentPointsIntoFile(false)
		reloadFavorites()
		assertOwnVisible("$prefix/T/X", true)
		assertPointsVisible(false, "t", "x")

		helper.updateFolderVisibility("$prefix/T", true, false)
		assertPointsVisible(true, "t", "x")
		assertNull(helper.getGroup("$prefix/T"))
	}

	@Test
	fun editorSeesVisibilityOfFoldersWithoutOwnGroup() {
		createTree()

		assertTrue(helper.isGroupVisible(prefix))
		assertTrue(helper.isGroupVisible("$folderA/New"))

		helper.updateFolderVisibility(folderA, false, false)

		assertFalse(helper.isGroupVisible(folderB))
		assertFalse(helper.isGroupVisible("$folderA/New"))
		assertTrue(helper.isGroupVisible(prefix))
	}

	@Test
	fun syncedHiddenParentHidesChildInAnyOrder() {
		addPoint("s", folderS)
		addPoint("sc", folderSC)
		applyIncoming(incomingGroup(folderS, false, "s"))
		applyIncoming(incomingGroup(folderSC, true, "sc"))
		assertSyncedTreeHidden(folderS, folderSC)

		addPoint("rc", folderRC)
		applyIncoming(incomingGroup(folderRC, true, "rc"))
		applyIncoming(FavoriteGroup(folderR, arrayListOf(), 0, false, false))
		assertTrue(group(folderR).points.isEmpty())
		assertOwnVisible(folderR, false)
		assertOwnVisible(folderRC, true)
		assertPointVisible("rc", false)

		helper.updateFolderVisibility(folderS, true, false)
		helper.updateFolderVisibility(folderR, true, false)
		assertPointsVisible(true, "s", "sc", "rc")
	}

	private fun incomingGroup(path: String, ownVisible: Boolean, pointSuffix: String): FavoriteGroup {
		val point = FavouritePoint(50.0, 30.0, "$prefix-$pointSuffix", path, 10.0, 1_000L)
		point.isVisible = false
		return FavoriteGroup(path, arrayListOf(point), 0, ownVisible, false)
	}

	private fun applyIncoming(group: FavoriteGroup) {
		val item = FavoritesSettingsItem(app, mutableListOf(group))
		item.setShouldReplace(true)
		item.processDuplicateItems()
		item.apply()
	}

	private fun assertSyncedTreeHidden(parent: String, child: String) {
		assertOwnVisible(parent, false)
		assertOwnVisible(child, true)
		assertTrue(group(parent).points.isNotEmpty())
		assertTrue(group(child).points.isNotEmpty())
		assertTrue(group(parent).points.none { helper.isFavouriteVisible(it) })
		assertTrue(group(child).points.none { helper.isFavouriteVisible(it) })
		assertFalse(helper.isFolderVisible(child))
	}

	private fun waitUntil(message: String, condition: () -> Boolean) {
		val deadline = System.currentTimeMillis() + TimeUnit.SECONDS.toMillis(15)
		while (!condition() && System.currentTimeMillis() < deadline) {
			Thread.sleep(100)
		}
		assertTrue(message, condition())
	}

	private fun assertImportedFlag(case: String, visible: Boolean, vararg suffixes: String) {
		assertEquals("$case: folder A", visible, group(folderA).isVisible)
		assertEquals("$case: folder B", true, group(folderB).isVisible)
		suffixes.forEach { assertEquals("$case: point $it", visible, helper.isFavouriteVisible(findPoint(it))) }
	}

	private fun createTree() {
		addPoint("a", folderA)
		addPoint("b", folderB, 50.1)
		addPoint("c", folderC)
		addPoint("d", folderD)
	}

	private fun addPoint(suffix: String, category: String, latitude: Double = 50.0): FavouritePoint {
		val point = FavouritePoint(latitude, 30.0, "$prefix-$suffix", category)
		point.altitude = 10.0
		helper.addFavourite(point, AddFavoriteOptions().setSortAndSave(false).setLookupAddress(false))
		pointsByName = null
		return point
	}

	private fun reloadFavorites() {
		pointsByName = null
		helper.loadFavorites()
	}

	private fun findPoint(suffix: String): FavouritePoint {
		val name = "$prefix-$suffix"
		val points = pointsByName ?: helper.favouritePoints.associateBy { it.name }.also { pointsByName = it }
		val point = points[name]
		assertNotNull("point $name not found", point)
		return point!!
	}

	private fun isOnMap(suffix: String): Boolean {
		val point = findPoint(suffix)
		return app.osmandMap.mapLayers.favouritesLayer.hasPointOnMapAt(LatLon(point.latitude, point.longitude))
	}

	private fun group(name: String): FavoriteGroup {
		val group = helper.getGroup(name)
		assertNotNull("group $name not found", group)
		return group!!
	}

	private fun assertPointVisible(suffix: String, expected: Boolean) {
		assertEquals("point $suffix visibility", expected, helper.isFavouriteVisible(findPoint(suffix)))
	}

	private fun assertPointOwnVisible(suffix: String, expected: Boolean) {
		assertEquals("point $suffix own visibility", expected, findPoint(suffix).isVisible)
	}

	private fun assertPointsVisible(expected: Boolean, vararg suffixes: String) {
		suffixes.forEach { assertPointVisible(it, expected) }
	}

	private fun assertMoved(suffix: String, from: String, to: String) {
		val point = findPoint(suffix)
		assertEquals(to, point.category)
		assertTrue("point $suffix not in $to", group(to).points.contains(point))
		assertFalse("point $suffix still in $from", helper.getGroup(from)?.points?.contains(point) == true)
	}

	private fun assertOwnVisible(path: String, expected: Boolean) {
		assertEquals("folder $path own visibility", expected, group(path).isVisible)
	}
}
