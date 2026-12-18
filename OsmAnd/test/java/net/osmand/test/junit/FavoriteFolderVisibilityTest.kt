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
		assertFalse(app.favoriteFolderVisibility.isVisible(folderB))
		assertFalse("point b on the map", isOnMap("b"))

		helper.saveCurrentPointsIntoFile(false)
		helper.loadFavorites()

		assertPointsVisible(false, "a", "b", "b2", "c", "d")
		assertOwnVisible(folderB, true)
		assertOwnVisible(folderC, false)
		assertPointOwnVisible("b", true)
		assertPointOwnVisible("b2", false)

		helper.updateFolderVisibility(folderA, true, false)

		assertPointsVisible(true, "a", "b", "d")
		assertPointsVisible(false, "b2", "c")
		assertTrue(app.favoriteFolderVisibility.isVisible(folderB))
		assertTrue("point b on the map", isOnMap("b"))
		assertFalse(app.favoriteFolderVisibility.isVisible(folderC))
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
		helper.loadFavorites()

		helper.updateFolderVisibility(other, false, false)
		helper.saveCurrentPointsIntoFile(false)
		helper.loadFavorites()

		assertPointOwnVisible("alpha", true)
		assertPointOwnVisible("bravo", false)
		assertPointVisible("alpha", true)
		assertPointVisible("bravo", false)
		val gpx = SharedUtil.loadGpxFile(helper.fileHelper.getExternalFile(group(mix)))
		assertFalse(gpx.getPointsList().single { it.name == "$prefix-alpha" }.isHidden())
		assertTrue(gpx.getPointsList().single { it.name == "$prefix-bravo" }.isHidden())
	}

	@Test
	fun movedFavoriteKeepsItsOwnFlagUnlessTheFolderHasOne() {
		addPoint("alpha", "$prefix/Mix")
		addPoint("bravo", "$prefix/Mix")
		findPoint("bravo").isVisible = false
		helper.editFavouritesGroup(listOf(findPoint("bravo")), "$prefix/New")
		assertPointOwnVisible("bravo", false)
		assertOwnVisible("$prefix/New", false)
		assertPointVisible("alpha", true)

		addPoint("h", "$prefix/H")
		helper.updateFolderVisibility("$prefix/H", false, false)
		addPoint("q", "$prefix/V/Q")
		helper.editFavouritesGroup(listOf(findPoint("h")), "$prefix/V")
		assertOwnVisible("$prefix/V", true)
		assertPointsVisible(true, "h", "q")

		addPoint("p", "$prefix/P/D")
		helper.updateFolderVisibility("$prefix/P", false, false)
		helper.editFavouritesGroup(listOf(findPoint("p")), "$prefix/P/W")
		assertPointOwnVisible("p", true)
		assertPointVisible("p", false)

		helper.addFavoriteGroup("$prefix/T/", 0)
		addPoint("t", "$prefix/T/")
		addPoint("x", "$prefix/T/X")
		helper.updateFolderVisibility("$prefix/T", false, false)
		addPoint("m", "$prefix/M")
		helper.editFavouritesGroup(listOf(findPoint("m")), "$prefix/T")
		assertOwnVisible("$prefix/T", false)
		assertPointsVisible(false, "m", "x")
	}

	@Test
	fun importedFolderFlagAppliesToItsFavoritesAfterRestart() {
		createTree()
		for (visible in listOf(false, true)) {
			val case = if (visible) "import showing A" else "import hiding A"
			val imported = FavouritePoint(50.0, 30.0, "$prefix-i", folderA)
			imported.altitude = 10.0
			val pointsGroup = PointsGroup(folderA)
			pointsGroup.hidden = !visible
			helper.addFavourite(imported, pointsGroup, AddFavoriteOptions().setSortAndSave(false).setLookupAddress(false))
			assertImportedFlag(case, visible, "a", "b", "i")

			helper.deleteFavourite(findPoint("i"), false)
			helper.saveCurrentPointsIntoFile(false)
			helper.loadFavorites()
			assertImportedFlag("$case, after restart", visible, "a", "b", "c", "d")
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

		pointsGroup.points.remove(shownPoint)
		assertFalse(FavoriteGroup.fromPointsGroup(pointsGroup).isVisible)
	}

	@Test
	fun hidingParentResyncsSubfolderMarkers() {
		createTree()
		val markersHelper = app.mapMarkersHelper
		val markersGroup = markersHelper.addOrEnableGroup(group(folderB))
		waitUntil("markers of $folderB not synced") { markersGroup.markers.isNotEmpty() }
		assertTrue(markersGroup.isVisible)

		helper.updateFolderVisibility(folderA, false, false)

		waitUntil("markers of $folderB not resynced") { !markersGroup.isVisible && markersGroup.markers.isEmpty() }

		helper.deleteGroup(group(folderA), false)
		assertPointsVisible(true, "b", "d")

		waitUntil("markers of $folderB not restored") { markersGroup.isVisible && markersGroup.markers.isNotEmpty() }
	}

	@Test
	fun showingSubfolderShowsHiddenParents() {
		createTree()
		helper.updateFolderVisibility(folderC, false, false)
		helper.updateFolderVisibility(folderA, false, false)

		assertEquals(folderA, helper.updateFolderVisibility(folderB, true, false))

		assertOwnVisible(folderA, true)
		assertPointsVisible(true, "a", "b", "d")
		assertPointVisible("c", false)

		helper.updateFolderVisibility(folderB, false, false)
		helper.updateFolderVisibility(folderA, false, false)
		assertEquals(folderA, helper.updateFolderVisibility(folderC, true, false))
		assertOwnVisible(folderB, true)
		assertPointsVisible(true, "a", "b", "c", "d")
		assertNull(helper.updateFolderVisibility(folderD, true, false))
		assertNull(helper.updateFolderVisibility(folderD, false, false))
	}

	@Test
	fun folderWithOnlySubfoldersKeepsItsFlagInEmptyGroup() {
		createTree()
		assertFalse(helper.favoriteFolderRoot.hasOnlySubFolders())
		assertNull(helper.getGroup(prefix))
		assertTrue(app.favoriteFolderVisibility.canChange(prefix))

		helper.updateFolderVisibility(prefix, false, false)

		assertOwnVisible(prefix, false)
		assertPointsVisible(false, "a", "b", "c", "d")
		val folder = helper.getFavoriteFolder(prefix)
		assertNotNull(folder)
		assertTrue(folder!!.hasOnlySubFolders())

		helper.saveCurrentPointsIntoFile(false)
		val file = helper.fileHelper.getExternalFile(group(prefix))
		assertTrue(file.exists())
		helper.loadFavorites()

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
	fun emptyGroupIsRemovedOnlyWhenHidingCreatedIt() {
		createTree()
		helper.updateFolderVisibility(prefix, false, false)
		val placeholder = group(prefix)

		helper.updateGroupVisibility(placeholder, true, false)
		assertTrue("group shown through the API is kept", helper.favoriteGroups.contains(placeholder))
		assertPointVisible("a", true)

		helper.updateFolderVisibility(prefix, false, false)
		helper.updateGroupVisibility(group(folderA), true, false)
		assertNull("empty group of a parent shown on the way is removed", helper.getGroup(prefix))
		assertNotNull(helper.getGroup(folderA))
		assertPointVisible("a", true)

		helper.addFavoriteGroup("$prefix/P", 0xFFFF0000.toInt())
		addPoint("w", "$prefix/P/W")
		helper.updateFolderVisibility("$prefix/P", false, false)
		helper.updateFolderVisibility("$prefix/P", true, false)
		assertNotNull("coloured empty group is kept", helper.getGroup("$prefix/P"))
		assertPointVisible("w", true)

		helper.updateFolderVisibility(prefix, false, false)
		helper.updateGroupPin(group(prefix), true, false)
		helper.updateFolderVisibility(prefix, true, false)
		assertNotNull("pinned empty group is kept", helper.getGroup(prefix))

		helper.addFavoriteGroup("$prefix/E", 0)
		helper.updateFolderVisibility("$prefix/E", false, false)
		helper.updateFolderVisibility("$prefix/E", true, false)
		assertNotNull("empty group without subfolders is kept", helper.getGroup("$prefix/E"))
	}

	@Test
	fun addedFavoriteTakesVisibilityOfItsFolder() {
		createTree()
		helper.updateFolderVisibility(folderA, false, false)

		val point = addPoint("new", folderB)
		assertFalse(app.favoriteFolderVisibility.isShown(point))

		helper.updateFolderVisibility(folderA, true, false)
		assertTrue(app.favoriteFolderVisibility.isShown(point))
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
	fun groupWithTrailingSlashIsTheSameFolder() {
		helper.addFavoriteGroup("$prefix/T/", 0)
		addPoint("t", "$prefix/T/")
		addPoint("x", "$prefix/T/X")

		helper.updateFolderVisibility("$prefix/T", false, false)

		assertOwnVisible("$prefix/T/", false)
		assertNull(helper.getGroup("$prefix/T"))
		assertTrue(app.favoriteFolderVisibility.canChange("$prefix/T"))
		assertFalse(app.favoriteFolderVisibility.isVisible("$prefix/T/X"))
		assertPointsVisible(false, "t", "x")

		helper.saveCurrentPointsIntoFile(false)
		helper.loadFavorites()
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

		addPoint("r", folderR)
		addPoint("rc", folderRC)
		applyIncoming(incomingGroup(folderRC, true, "rc"))
		applyIncoming(incomingGroup(folderR, false, "r"))
		assertSyncedTreeHidden(folderR, folderRC)
		assertSyncedTreeHidden(folderS, folderSC)

		helper.updateFolderVisibility(folderS, true, false)
		helper.updateFolderVisibility(folderR, true, false)
		assertPointsVisible(true, "s", "sc", "r", "rc")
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
		assertTrue(group(parent).points.none { app.favoriteFolderVisibility.isShown(it) })
		assertTrue(group(child).points.none { app.favoriteFolderVisibility.isShown(it) })
		assertFalse(app.favoriteFolderVisibility.isVisible(child))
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
		suffixes.forEach { assertEquals("$case: point $it", visible, app.favoriteFolderVisibility.isShown(findPoint(it))) }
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
		return point
	}

	private fun findPoint(suffix: String): FavouritePoint {
		val name = "$prefix-$suffix"
		val point = helper.favouritePoints.firstOrNull { it.name == name }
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
		assertEquals("point $suffix visibility", expected, app.favoriteFolderVisibility.isShown(findPoint(suffix)))
	}

	private fun assertPointOwnVisible(suffix: String, expected: Boolean) {
		assertEquals("point $suffix own visibility", expected, findPoint(suffix).isVisible)
	}

	private fun assertPointsVisible(expected: Boolean, vararg suffixes: String) {
		suffixes.forEach { assertPointVisible(it, expected) }
	}

	private fun assertOwnVisible(path: String, expected: Boolean) {
		assertEquals("folder $path own visibility", expected, group(path).isVisible)
	}
}
