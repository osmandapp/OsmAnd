package net.osmand.aidl

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.auto.CarTestUtils
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.test.common.addTestFavorite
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

@RunWith(AndroidJUnit4::class)
class OsmandAidlApiFavoriteGroupTest {

	private lateinit var app: OsmandApplication
	private lateinit var helper: FavouritesHelper
	private var showFavoritesBefore = true
	private val prefix = "test-aidl-26433-${UUID.randomUUID()}"
	private val aidlLocation = LatLon(50.264331, 30.264332)

	@Before
	fun setup() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		CarTestUtils.waitForAppInitialization(app)
		helper = app.favoritesHelper
		showFavoritesBefore = app.settings.SHOW_FAVORITES.get()
	}

	@After
	fun cleanup() {
		if (!::helper.isInitialized) {
			return
		}
		app.geocodingLookupService.cancel(aidlLocation)
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
		for (group in helper.favoriteGroups.toList()) {
			if (group.name.startsWith(prefix)) {
				group.points.toList().forEach { helper.deleteFavourite(it, false) }
				helper.deleteGroup(group, false)
			}
		}
		helper.saveCurrentPointsIntoFile(false)
		app.settings.SHOW_FAVORITES.set(showFavoritesBefore)
	}

	@Test
	fun movedFolderShowsParentsOfItsNewPath() {
		addPoint("a", "$prefix/A")
		addPoint("b", "$prefix/A/B")
		addPoint("d", "$prefix/A/D")
		addPoint("c", "$prefix/C")
		helper.updateGroupVisibility(helper.getGroup("$prefix/A/B")!!, false, false)
		helper.updateGroupVisibility(helper.getGroup("$prefix/A")!!, false, false)
		helper.updateGroupVisibility(helper.getGroup("$prefix/C")!!, false, false)

		assertTrue(app.aidlApi.addFavoriteGroup("$prefix/C/N", "", true))
		assertTrue(helper.getGroup("$prefix/C/N")!!.isVisible)
		assertFalse("creating a group keeps its hidden parent", helper.isFolderVisible("$prefix/C/N"))

		assertTrue(app.aidlApi.updateFavoriteGroup("$prefix/A/B", "$prefix/C/B", "", true))

		assertNotNull(helper.getGroup("$prefix/C/B"))
		assertFalse(helper.getGroup("$prefix/A")!!.isVisible)
		assertTrue(helper.getGroup("$prefix/C")!!.isVisible)
		assertPointVisible("b", true)
		assertPointVisible("c", true)
		assertPointVisible("a", false)
		assertPointVisible("d", false)
	}

	@Test
	fun aidlAddHiddenFavoriteToVirtualFolderKeepsItShown() {
		addPoint("p", "$prefix/A/B")
		assertNull(helper.getGroup("$prefix/A"))

		assertTrue(app.aidlApi.addFavorite(aidlLocation.latitude, aidlLocation.longitude, "$prefix-h", "$prefix/A", "", "", false))
		assertTrue(helper.getGroup("$prefix/A")!!.isVisible)
		assertPointVisible("h", true)
		assertPointVisible("p", true)

		helper.saveCurrentPointsIntoFile(false)
		helper.loadFavorites()
		assertTrue(helper.getGroup("$prefix/A")!!.isVisible)
		assertPointVisible("h", true)
		assertPointVisible("p", true)
		assertTrue(helper.getGroup("$prefix/A/B")!!.points.any { it.name == "$prefix-p" })
	}

	private fun addPoint(suffix: String, category: String) {
		addTestFavorite(helper, "$prefix-$suffix", category)
	}

	private fun assertPointVisible(suffix: String, expected: Boolean) {
		val point = helper.favouritePoints.firstOrNull { it.name == "$prefix-$suffix" }
		assertNotNull(point)
		assertEquals("point $suffix visibility", expected, helper.isFavouriteVisible(point!!))
	}
}
