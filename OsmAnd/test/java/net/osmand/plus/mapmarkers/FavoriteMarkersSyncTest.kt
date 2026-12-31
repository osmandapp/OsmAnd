package net.osmand.plus.mapmarkers

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.mapmarkers.SyncGroupTask.OnGroupSyncedListener
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.addTestFavorite
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class FavoriteMarkersSyncTest : AndroidTest() {

	private lateinit var helper: FavouritesHelper
	private var showFavoritesBefore = true
	private val parent = "test-26433-${UUID.randomUUID()}"
	private val child = "$parent/B"

	@Before
	fun addFavorites() {
		helper = app.favoritesHelper
		showFavoritesBefore = settings.SHOW_FAVORITES.get()
		addTestFavorite(helper, "a", parent, 50.0)
		addTestFavorite(helper, "b", child, 50.1)
		addTestFavorite(helper, "hidden", child, 50.2).isVisible = false
	}

	@After
	fun removeFavorites() {
		if (!::helper.isInitialized) {
			return
		}
		for (group in helper.favoriteGroups.filter { it.name.startsWith(parent) }) {
			app.mapMarkersHelper.removeMarkersGroup(app.mapMarkersHelper.getMarkersGroup(group))
			group.points.toList().forEach { helper.deleteFavourite(it, false) }
			helper.deleteGroup(group, false)
		}
		helper.saveCurrentPointsIntoFile(false)
		settings.SHOW_FAVORITES.set(showFavoritesBefore)
	}

	@Test
	fun subfolderMarkersFollowParentAndSkipHiddenFavorites() {
		assertMarkersAfterSync(listOf("b")) { app.mapMarkersHelper.addOrEnableGroup(requireNotNull(helper.getGroup(child))) }
		assertMarkersAfterSync(emptyList()) { helper.updateFolderVisibility(parent, false, false) }
		assertMarkersAfterSync(listOf("b")) { helper.deleteGroup(requireNotNull(helper.getGroup(parent)), false) }
	}

	private fun assertMarkersAfterSync(names: List<String>, action: () -> Unit) {
		val synced = CountDownLatch(1)
		val listener = object : OnGroupSyncedListener {
			override fun onSyncStarted() {
			}

			override fun onSyncDone() {
				val group = app.mapMarkersHelper.getMarkersGroup(helper.getGroup(child))
				if (group?.isVisible == names.isNotEmpty() && group.markers.map { it.onlyName } == names) {
					synced.countDown()
				}
			}
		}
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		instrumentation.runOnMainSync { app.mapMarkersHelper.addSyncListener(listener) }
		try {
			action()
			assertTrue("markers of the subfolder are not $names", synced.await(SYNC_TIMEOUT_SEC, TimeUnit.SECONDS))
		} finally {
			instrumentation.runOnMainSync { app.mapMarkersHelper.removeSyncListener(listener) }
		}
	}

	private companion object {
		const val SYNC_TIMEOUT_SEC = 15L
	}
}
