package net.osmand.test.ui.favorites

import android.graphics.Color
import androidx.recyclerview.widget.RecyclerView
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.data.BackgroundType
import net.osmand.data.FavouritePoint
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.editors.FavoritePointEditor
import net.osmand.plus.mapcontextmenu.editors.FavoritePointEditorFragment
import net.osmand.plus.mapcontextmenu.editors.FavouriteGroupEditorFragment
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconController
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.shared.gpx.GpxUtilities.DEFAULT_ICON_NAME
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Edit Favorite and "Add new folder" opened over it share one icon picker. Another icon category chosen
 * in the folder screen must not change the icons under the row of the editor below it: that row kept
 * its old item count and crashed RecyclerView ("Inconsistency detected") when it was scrolled.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class FavoriteEditorIconRowTest : AndroidTest() {

	companion object {
		private const val SCROLL_PX = 100_000
	}

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private var group: FavoriteGroup? = null
	private var lastUsedIcons: String? = null

	@After
	fun restore() {
		group?.let { app.favoritesHelper.deleteGroup(it, true) }
		settings.LAST_USED_FAV_ICONS.set(lastUsedIcons)
	}

	@Test
	fun categoryChosenInAddFolderKeepsTheEditorIconRow() {
		lastUsedIcons = settings.LAST_USED_FAV_ICONS.get()
		settings.LAST_USED_FAV_ICONS.set(null) // no "Last used" category
		skipAppStartDialogs(app)

		val editor = openEditor(addFavorite())
		val controller = app.dialogManager.findController(EditorIconController.PROCESS_ID) as EditorIconController
		val large = controller.categories.maxBy { it.iconKeys.size }
		val small = controller.categories.filter { it !== large }.minBy { it.iconKeys.size }
		assertTrue("No smaller category", small.iconKeys.size < large.iconKeys.size)

		onMain { controller.setSelectedCategory(large) }
		lateinit var row: RecyclerView
		onMain { row = editor.requireView().findViewById(R.id.icons_list) }
		onMain { row.scrollBy(SCROLL_PX, 0) }
		onMain { row.scrollBy(-SCROLL_PX, 0) }

		// "Add new folder" from the editor opens over it and shows another icon category
		onMain { FavouriteGroupEditorFragment.showInstance(it.supportFragmentManager, null, null, false) }
		onMain { controller.setSelectedCategory(small) }
		onMain { it.supportFragmentManager.popBackStack() }

		onMain { row.scrollBy(SCROLL_PX, 0) }
		onMain { assertEquals("The editor's icon row changed", large.iconKeys.size, row.adapter!!.itemCount) }
	}

	private fun addFavorite(): FavouritePoint {
		val folder = app.favoritesHelper.addFavoriteGroup("Test icon row ${System.currentTimeMillis()}", Color.RED, DEFAULT_ICON_NAME, BackgroundType.CIRCLE)
		group = folder
		val favorite = FavouritePoint(50.0, 30.0, "Icon row", folder.name)
		assertTrue("The favorite was not added", app.favoritesHelper.addFavourite(favorite))
		return favorite
	}

	private fun openEditor(favorite: FavouritePoint): FavoritePointEditorFragment {
		var fragment: FavoritePointEditorFragment? = null
		onMain { it.contextMenu.favoritePointEditor?.edit(favorite) }
		onMain {
			fragment = it.supportFragmentManager.findFragmentByTag(FavoritePointEditor.TAG) as? FavoritePointEditorFragment
		}
		assertNotNull("Edit Favorite is not open", fragment)
		return fragment!!
	}

	private fun onMain(action: (MapActivity) -> Unit) {
		scenarioRule.scenario.onActivity(action)
		Espresso.onIdle()
	}
}
