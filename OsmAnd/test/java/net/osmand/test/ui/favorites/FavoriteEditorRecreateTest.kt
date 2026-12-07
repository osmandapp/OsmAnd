package net.osmand.test.ui.favorites

import android.view.View
import androidx.annotation.IdRes
import androidx.fragment.app.DialogFragment
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.data.LatLon
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.card.color.palette.solid.ColorsPaletteFragment
import net.osmand.plus.card.color.palette.solid.SolidPaletteController
import net.osmand.plus.card.icon.IIconsPaletteController.ALL_ICONS_PROCESS_ID
import net.osmand.plus.mapcontextmenu.editors.FavoritePointEditor
import net.osmand.plus.mapcontextmenu.editors.FavoritePointEditorFragment
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconController.SPECIAL_KEY
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconPaletteFragment
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconScreenController
import net.osmand.plus.palette.contract.IPaletteController.Companion.ALL_PALETTE_ITEMS_PROCESS_ID
import net.osmand.shared.palette.data.PaletteSortMode
import net.osmand.shared.palette.domain.PaletteItem
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Add Favorite with "All colors" or "All icons" open over it while the activity is recreated, as
 * on a rotation (#27357): what is picked there afterwards reaches the recreated editor.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class FavoriteEditorRecreateTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@After
	fun closeScreens() {
		scenarioRule.scenario.onActivity { activity ->
			val manager = activity.supportFragmentManager
			for (tag in listOf(ColorsPaletteFragment.TAG, EditorIconPaletteFragment.TAG)) {
				(manager.findFragmentByTag(tag) as? DialogFragment)?.dismiss()
			}
			findEditor(activity)?.dismiss()
		}
	}

	@Test
	fun colorPickedInAllColorsAfterRecreateReachesTheEditor() {
		val editor = openAddFavorite()
		clickInEditor(editor, R.id.button_all_colors)
		val recreated = recreate(editor, ColorsPaletteFragment.TAG)

		var picked = 0
		scenarioRule.scenario.onActivity {
			val controller = app.dialogManager.findController(ALL_PALETTE_ITEMS_PROCESS_ID) as SolidPaletteController
			val item = controller.getPaletteItems(PaletteSortMode.ORIGINAL_ORDER)
				.filterIsInstance<PaletteItem.Solid>()
				.first { it.colorInt != recreated.color }
			picked = item.colorInt
			controller.onPaletteItemClick(item, false)
		}
		Espresso.onIdle()
		assertEquals("The colour picked in All colors", picked, recreated.color)
	}

	@Test
	fun iconPickedInAllIconsAfterRecreateReachesTheEditor() {
		val editor = openAddFavorite()
		clickInEditor(editor, R.id.button_all_icons)
		val recreated = recreate(editor, EditorIconPaletteFragment.TAG)

		var picked = ""
		scenarioRule.scenario.onActivity {
			val controller = app.dialogManager.findController(ALL_ICONS_PROCESS_ID) as EditorIconScreenController
			// "Special" rather than the selected category, which may be "Last used" with the one icon
			val special = recreated.iconController.categories.first { it.key == SPECIAL_KEY }
			picked = special.iconKeys.first { it != recreated.iconName }
			controller.onIconSelectedFromPalette(picked, SPECIAL_KEY)
		}
		Espresso.onIdle()
		assertEquals("The icon picked in All icons", picked, recreated.iconName)
	}

	/**
	 * "All colors" restored after process death: the new process has no controller registered for
	 * it, so the screen closes instead of failing MapActivity.onCreate() with a NullPointerException
	 * in ColorsPaletteFragment.onDestroy().
	 */
	@Test
	fun allColorsRestoredWithoutControllerCloses() {
		val editor = openAddFavorite()
		clickInEditor(editor, R.id.button_all_colors)
		scenarioRule.scenario.onActivity {
			assertNotNull("All colors is not open", it.supportFragmentManager.findFragmentByTag(ColorsPaletteFragment.TAG))
			// The registry is kept in memory only, so after process death it is empty
			app.dialogManager.unregister(ALL_PALETTE_ITEMS_PROCESS_ID)
		}
		scenarioRule.scenario.recreate()
		Espresso.onIdle()
		scenarioRule.scenario.onActivity {
			assertNull("All colors stayed open without a controller",
				it.supportFragmentManager.findFragmentByTag(ColorsPaletteFragment.TAG))
		}
	}

	private fun openAddFavorite(): FavoritePointEditorFragment {
		skipAppStartDialogs(app)
		scenarioRule.scenario.onActivity {
			it.contextMenu.favoritePointEditor?.add(LatLon(50.45269, 30.50240), "Test 27357", "", null)
		}
		Espresso.onIdle()
		var editor: FavoritePointEditorFragment? = null
		scenarioRule.scenario.onActivity { editor = findEditor(it) }
		assertNotNull("Add Favorite is not open", editor)
		return editor!!
	}

	private fun clickInEditor(editor: FavoritePointEditorFragment, @IdRes buttonId: Int) {
		scenarioRule.scenario.onActivity { editor.requireView().findViewById<View>(buttonId).performClick() }
		Espresso.onIdle()
	}

	/**
	 * Recreates the activity with the palette screen open and returns the new editor; fails when the
	 * palette screen did not come back over a new editor, the state the test is about.
	 */
	private fun recreate(editor: FavoritePointEditorFragment, paletteTag: String): FavoritePointEditorFragment {
		scenarioRule.scenario.onActivity {
			assertNotNull("The palette screen is not open", it.supportFragmentManager.findFragmentByTag(paletteTag))
		}
		scenarioRule.scenario.recreate()
		Espresso.onIdle()
		var recreated: FavoritePointEditorFragment? = null
		scenarioRule.scenario.onActivity {
			assertNotNull("The palette screen is not restored", it.supportFragmentManager.findFragmentByTag(paletteTag))
			recreated = findEditor(it)
		}
		assertNotNull("Add Favorite is not restored", recreated)
		assertNotSame("The editor was not recreated", editor, recreated)
		return recreated!!
	}

	private fun findEditor(activity: MapActivity): FavoritePointEditorFragment? {
		return activity.supportFragmentManager.findFragmentByTag(FavoritePointEditor.TAG) as? FavoritePointEditorFragment
	}
}
