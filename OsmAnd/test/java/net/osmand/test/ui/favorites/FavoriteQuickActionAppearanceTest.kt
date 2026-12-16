package net.osmand.test.ui.favorites

import android.graphics.Color
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.data.Amenity
import net.osmand.data.BackgroundType
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.editors.FavoritePointEditor
import net.osmand.plus.mapcontextmenu.editors.FavoritePointEditorFragment
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.quickaction.actions.FavoriteAction
import net.osmand.plus.render.RenderingIcons
import net.osmand.shared.gpx.GpxUtilities.DEFAULT_ICON_NAME
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@LargeTest
@RunWith(AndroidJUnit4::class)
class FavoriteQuickActionAppearanceTest : AndroidTest() {

	companion object {
		private const val POI_TYPES_INIT_TIMEOUT_MS = 30_000L
		private const val SAVE_TIMEOUT_MS = 15_000L
		private const val EDITOR_TIMEOUT_MS = 10_000L
		private const val KEY_ICON = "category_icon"
		private const val KEY_SHAPE = "category_background_icon"
		private const val HOUSE_ICON = "special_house"
		private const val SQUARE_SHAPE = "square"
		private const val FLAG_ICON = "special_flag"
		private val POINT_LOCATION = LatLon(50.0, 30.0)
	}

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private val groups = mutableListOf<FavoriteGroup>()
	private var savedLastCategory: String? = null
	private var savedLastUsedIcons: String? = null
	private var savedShowFavorites = true

	@Before
	fun rememberSettings() {
		savedLastCategory = app.settings.LAST_FAV_CATEGORY_ENTERED.get()
		savedLastUsedIcons = app.settings.LAST_USED_FAV_ICONS.get()
		savedShowFavorites = app.settings.SHOW_FAVORITES.get()
	}

	@After
	fun deleteTestGroupsAndRestoreSettings() {
		app.favoritesHelper.delete(groups.toSet(), null)
		app.settings.LAST_FAV_CATEGORY_ENTERED.set(savedLastCategory)
		app.settings.LAST_USED_FAV_ICONS.set(savedLastUsedIcons)
		app.settings.SHOW_FAVORITES.set(savedShowFavorites)
	}

	@Test
	fun silentAddSavesButtonIconAndShape() {
		val folder = prepareFolder()
		val title = "Test 27236 silent ${System.currentTimeMillis()}"

		runAction(folder, title, false, HOUSE_ICON, SQUARE_SHAPE)

		val point = waitForPoint(folder, title)
		assertEquals("The saved favorite has the button icon", HOUSE_ICON, point.iconName)
		assertEquals("The saved favorite has the button shape", BackgroundType.SQUARE, point.backgroundType)
	}

	@Test
	fun editorShowsButtonLookOnceAndNextFavoritesGetFolderLook() {
		val folder = prepareFolder()
		val starFolder = addGroup("Test 27236 G", Color.BLUE, DEFAULT_ICON_NAME, BackgroundType.COMMENT)
		app.settings.LAST_FAV_CATEGORY_ENTERED.set(folder.name)
		val pub = app.poiTypes.getPoiTypeByKey("pub")
		assertNotNull("No POI type pub", pub)
		val amenity = Amenity().apply {
			type = pub.category
			subType = pub.keyName
			location = POINT_LOCATION
		}

		runAction(folder, "Test 27236 look", true, HOUSE_ICON, SQUARE_SHAPE)
		var editor = findEditor()
		assertEquals("The button icon wins over the folder icon", HOUSE_ICON, editor.iconName)
		assertEquals("Select icon shows the button icon", HOUSE_ICON, selectedIcon(editor))
		assertEquals("The button shape wins over the folder shape", BackgroundType.SQUARE, editor.backgroundType)

		scenarioRule.scenario.onActivity { editor.setPointsGroup(starFolder.toPointsGroup(app), true) }
		Espresso.onIdle()
		assertEquals("A folder without a chosen icon gives the star", DEFAULT_ICON_NAME, editor.iconName)
		assertEquals("Select icon shows the star", DEFAULT_ICON_NAME, selectedIcon(editor))
		assertEquals("A folder switch applies the folder shape", BackgroundType.COMMENT, editor.backgroundType)

		editor = reopenEditor(editor) { runAction(folder, "Test 27236 plain", true, null, null) }
		assertEquals("A button without a look gives the folder icon", FLAG_ICON, editor.iconName)
		assertEquals("Select icon shows the folder icon", FLAG_ICON, selectedIcon(editor))
		assertEquals("A button without a look gives the folder shape", BackgroundType.OCTAGON, editor.backgroundType)

		editor = reopenEditor(editor) {
			scenarioRule.scenario.onActivity {
				requireNotNull(it.contextMenu.favoritePointEditor).add(POINT_LOCATION, "Pub", "", amenity)
			}
			Espresso.onIdle()
		}
		assertEquals("A favorite from a POI gets the folder icon", FLAG_ICON, editor.iconName)
		assertEquals("A favorite from a POI gets the folder shape", BackgroundType.OCTAGON, editor.backgroundType)
	}

	private fun prepareFolder(): FavoriteGroup {
		skipAppStartDialogs(app)
		waitForPoiTypes()
		assertTrue("No icon $HOUSE_ICON", RenderingIcons.containsBigIcon(HOUSE_ICON))
		assertTrue("No icon $FLAG_ICON", RenderingIcons.containsBigIcon(FLAG_ICON))
		return addGroup("Test 27236 F", Color.RED, FLAG_ICON, BackgroundType.OCTAGON)
	}

	private fun addGroup(name: String, color: Int, icon: String, shape: BackgroundType): FavoriteGroup {
		val group = app.favoritesHelper.addFavoriteGroup(name, color, icon, shape)
		groups.add(group)
		return group
	}

	private fun runAction(folder: FavoriteGroup, title: String, showDialog: Boolean, icon: String?, shape: String?) {
		val action = FavoriteAction()
		val params = mutableMapOf(
			FavoriteAction.KEY_NAME to title,
			FavoriteAction.KEY_DIALOG to showDialog.toString(),
			FavoriteAction.KEY_CATEGORY_NAME to folder.name,
			FavoriteAction.KEY_CATEGORY_COLOR to folder.color.toString()
		)
		if (icon != null) {
			params[KEY_ICON] = icon
		}
		if (shape != null) {
			params[KEY_SHAPE] = shape
		}
		action.setParams(params)
		action.setUseManualSelection(false)
		scenarioRule.scenario.onActivity { action.execute(it, null) }
		Espresso.onIdle()
	}

	private fun reopenEditor(previous: FavoritePointEditorFragment, open: () -> Unit): FavoritePointEditorFragment {
		scenarioRule.scenario.onActivity { it.supportFragmentManager.popBackStackImmediate() }
		open()
		val editor = findEditor()
		assertNotSame("A new Add Favorite is not open", previous, editor)
		return editor
	}

	private fun selectedIcon(editor: FavoritePointEditorFragment): String? {
		var iconKey: String? = null
		scenarioRule.scenario.onActivity {
			iconKey = editor.iconController.selectedIconKey
		}
		return iconKey
	}

	private fun findEditor(): FavoritePointEditorFragment {
		val deadline = System.currentTimeMillis() + EDITOR_TIMEOUT_MS
		var fragment: FavoritePointEditorFragment? = null
		while (fragment == null && System.currentTimeMillis() < deadline) {
			scenarioRule.scenario.onActivity {
				fragment = it.supportFragmentManager.findFragmentByTag(FavoritePointEditor.TAG) as? FavoritePointEditorFragment
			}
			if (fragment == null) {
				Thread.sleep(100)
			}
		}
		assertNotNull("Add Favorite is not open", fragment)
		return fragment!!
	}

	private fun waitForPoint(folder: FavoriteGroup, title: String): FavouritePoint {
		val deadline = System.currentTimeMillis() + SAVE_TIMEOUT_MS
		var point: FavouritePoint? = null
		while (point == null && System.currentTimeMillis() < deadline) {
			point = app.favoritesHelper.favouritePoints.firstOrNull { it.name == title && it.category == folder.name }
			if (point == null) {
				Thread.sleep(100)
			}
		}
		assertNotNull("The favorite $title was not saved", point)
		return point!!
	}

	private fun waitForPoiTypes() {
		val deadline = System.currentTimeMillis() + POI_TYPES_INIT_TIMEOUT_MS
		while (!app.poiTypes.isInit && System.currentTimeMillis() < deadline) {
			Thread.sleep(50)
		}
		assertTrue("POI types are not initialized", app.poiTypes.isInit)
	}
}
