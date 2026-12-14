package net.osmand.test.junit

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.data.FavouritePoint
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
		assertFalse(app.favoriteFolderVisibility.isVisible(folderC))
	}

	@Test
	fun filesKeepOwnFlagOfEachFolder() {
		createTree()
		helper.saveCurrentPointsIntoFile(false)
		helper.loadFavorites()
		helper.updateFolderVisibility(folderA, false, false)
		helper.saveCurrentPointsIntoFile(false)

		// Older builds and iOS take a folder's flag from its first favorite
		val gpxB = SharedUtil.loadGpxFile(helper.fileHelper.getExternalFile(group(folderB)))
		assertFalse(gpxB.getPointsList().single { it.name == "$prefix-b" }.isHidden())
		val pointsGroupB = gpxB.pointsGroups.values.single()
		assertFalse(pointsGroupB.isHidden())
		assertTrue(FavoriteGroup.fromPointsGroup(pointsGroupB).isVisible)
		val gpxA = SharedUtil.loadGpxFile(helper.fileHelper.getExternalFile(group(folderA)))
		assertTrue(gpxA.getPointsList().single { it.name == "$prefix-a" }.isHidden())
		assertTrue(gpxA.pointsGroups.values.single().isHidden())
		val olderGroup = PointsGroup("$prefix/L")
		val olderPoint = WptPt()
		olderPoint.name = "$prefix-l"
		olderPoint.setHidden("true")
		olderGroup.points.add(olderPoint)
		assertFalse(FavoriteGroup.fromPointsGroup(olderGroup).isVisible)

		// Add to track uses the same own flag
		assertFalse(findPoint("b").toWpt(app).isHidden())
		assertTrue(findPoint("a").toWpt(app).isHidden())
		assertPointVisible("b", false)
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

		// The topmost of several hidden parents is named, and nothing when no parent was shown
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

		helper.updateFolderVisibility(prefix, false, false)

		assertOwnVisible(prefix, false)
		assertPointsVisible(false, "a", "b", "c", "d")
		val folder = helper.getFavoriteFolder(prefix)
		assertNotNull(folder)
		assertTrue(folder!!.hasOnlySubFolders())
		assertEquals(4, folder.subtreePointsCount)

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

		// The API and Map markers keep the group they were asked to show...
		helper.updateGroupVisibility(placeholder, true, false)
		assertTrue(helper.favoriteGroups.contains(placeholder))
		assertPointVisible("a", true)

		// ...but remove the empty group of a parent they show on the way
		helper.updateFolderVisibility(prefix, false, false)
		helper.updateFolderVisibility(folderA, true, false, false)
		assertNull(helper.getGroup(prefix))
		assertNotNull(helper.getGroup(folderA))
		assertPointVisible("a", true)

		// A coloured or pinned empty group, or one without subfolders, is the user's own
		helper.addFavoriteGroup("$prefix/P", 0xFFFF0000.toInt())
		addPoint("w", "$prefix/P/W")
		helper.updateFolderVisibility("$prefix/P", false, false)
		helper.updateFolderVisibility("$prefix/P", true, false)
		assertNotNull(helper.getGroup("$prefix/P"))
		assertPointVisible("w", true)

		helper.updateFolderVisibility(prefix, false, false)
		helper.updateGroupPin(group(prefix), true, false)
		helper.updateFolderVisibility(prefix, true, false)
		assertNotNull(helper.getGroup(prefix))

		helper.addFavoriteGroup("$prefix/E", 0)
		helper.updateFolderVisibility("$prefix/E", false, false)
		helper.updateFolderVisibility("$prefix/E", true, false)
		assertNotNull(helper.getGroup("$prefix/E"))
	}

	@Test
	fun addedAndMovedFavoritesTakeVisibilityOfTheirFolder() {
		createTree()
		addPoint("a2", folderA)
		addPoint("q", "$prefix/V/Q")
		helper.updateFolderVisibility(folderA, false, false)

		val point = addPoint("new", folderB)
		assertFalse(app.favoriteFolderVisibility.isShown(point))

		// Into a new folder: a favorite hidden only by a parent stays visible, one of a hidden folder stays hidden
		helper.editFavouritesGroup(listOf(findPoint("d")), "$prefix/W")
		assertOwnVisible("$prefix/W", true)
		assertPointVisible("d", true)
		helper.editFavouritesGroup(listOf(findPoint("a")), "$prefix/H")
		assertOwnVisible("$prefix/H", false)
		assertPointVisible("a", false)

		// Into a folder that has only subfolders: it gets a visible group, so the subfolders stay visible
		helper.editFavouritesGroup(listOf(findPoint("a2")), "$prefix/V")
		assertOwnVisible("$prefix/V", true)
		assertPointsVisible(true, "a2", "q")

		helper.updateFolderVisibility(folderA, true, false)
		assertTrue(app.favoriteFolderVisibility.isShown(point))
	}

	@Test
	fun movingAndRenamingFoldersRecalculatesVisibility() {
		createTree()
		addPoint("e", "$prefix/E")
		helper.updateFolderVisibility(folderC, false, false)
		helper.updateFolderVisibility(folderA, false, false)

		assertTrue(helper.moveFavoriteFolderSubtrees(listOf("$prefix/E"), folderA, false))
		assertOwnVisible("$folderA/E", true)
		assertPointVisible("e", false)

		assertTrue(helper.moveFavoriteFolderSubtrees(listOf(folderB), prefix, false))
		assertPointVisible("b", true)
		assertPointVisible("c", false)
		assertPointVisible("a", false)

		helper.updateGroupName(group(folderA), "$prefix/Renamed", false)
		assertPointVisible("a", false)
		assertPointsVisible(true, "d", "e")
	}

	@Test
	fun deletingHiddenFolderShowsItsSubfolders() {
		createTree()
		addPoint("s", folderS)
		addPoint("sc", folderSC)
		helper.updateFolderVisibility(folderC, false, false)
		helper.updateFolderVisibility(folderA, false, false)
		helper.updateFolderVisibility(folderS, false, false)

		helper.deleteGroup(group(folderA), false)
		assertPointsVisible(true, "b", "d")
		assertPointVisible("c", false)
		assertTrue(app.favoriteFolderVisibility.isVisible(folderB))

		helper.delete(setOf(group(folderS)), null)
		assertPointVisible("sc", true)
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

		// A favorite moved into the same folder takes its flag
		helper.updateFolderVisibility("$prefix/T", false, false)
		addPoint("m", "$prefix/M")
		helper.editFavouritesGroup(listOf(findPoint("m")), "$prefix/T")
		assertOwnVisible("$prefix/T", false)
		assertPointsVisible(false, "m", "x")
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

		helper.saveCurrentPointsIntoFile(false)
		helper.loadFavorites()
		assertSyncedTreeHidden(folderS, folderSC)
		assertSyncedTreeHidden(folderR, folderRC)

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
		addPoint("b", folderB)
		addPoint("c", folderC)
		addPoint("d", folderD)
	}

	private fun addPoint(suffix: String, category: String): FavouritePoint {
		val point = FavouritePoint(50.0, 30.0, "$prefix-$suffix", category)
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
