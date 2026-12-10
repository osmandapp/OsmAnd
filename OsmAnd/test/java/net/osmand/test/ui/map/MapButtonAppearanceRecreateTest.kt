package net.osmand.test.ui.map

import android.view.View
import android.view.ViewGroup
import androidx.annotation.IdRes
import androidx.fragment.app.DialogFragment
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.aidlapi.OsmAndCustomizationConstants.QUICK_SEARCH_HUD_ID
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.card.icon.IIconsPaletteController.ALL_ICONS_PROCESS_ID
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconController.ACTIVITIES_KEY
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconController.SPECIAL_KEY
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconPaletteFragment
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconScreenController
import net.osmand.plus.quickaction.MapButtonAppearanceFragment
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.views.mapwidgets.configure.buttons.MapButtonState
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

/**
 * The appearance screen of a map button recreated as on a rotation (#27357): the icon category
 * browsed before it stays, and an icon picked in "All icons" afterwards is applied.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MapButtonAppearanceRecreateTest : AndroidTest() {

	companion object {
		private const val START_ICON = "special_star"
		private const val PICKED_ICON = "special_house"
	}

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private lateinit var buttonState: MapButtonState
	private val restorePrefs = mutableListOf<() -> Unit>()

	@Before
	fun pinIcons() {
		skipAppStartDialogs(app)
		val state = app.mapButtonsHelper.getMapButtonStateById(QUICK_SEARCH_HUD_ID)
		assertNotNull("No Search button", state)
		buttonState = state!!
		// Apply writes the icon, size, opacity and corner radius
		restorePrefs += keep(buttonState.iconPref)
		restorePrefs += keep(buttonState.sizePref)
		restorePrefs += keep(buttonState.opacityPref)
		restorePrefs += keep(buttonState.cornerRadiusPref)
		restorePrefs += keep(settings.LAST_USED_FAV_ICONS)
		buttonState.iconPref.set(START_ICON) // the screen opens on "Special"
		settings.LAST_USED_FAV_ICONS.set(null) // no "Last used" category
	}

	@After
	fun restore() {
		scenarioRule.scenario.onActivity { activity ->
			val manager = activity.supportFragmentManager
			(manager.findFragmentByTag(EditorIconPaletteFragment.TAG) as? DialogFragment)?.dismiss()
			if (manager.findFragmentByTag(MapButtonAppearanceFragment.TAG) != null) {
				manager.popBackStack()
			}
		}
		restorePrefs.forEach { it() }
	}

	@Test
	fun iconCategoryBrowsedBeforeRecreateStays() {
		val appearance = openAppearance()
		selectCategory(appearance, ACTIVITIES_KEY)

		val recreated = recreate(appearance)
		assertEquals("The browsed icon category", ACTIVITIES_KEY, recreated.iconController!!.selectedCategory.key)
	}

	@Test
	fun iconPickedInAllIconsAfterRecreateIsApplied() {
		val appearance = openAppearance()
		selectCategory(appearance, SPECIAL_KEY)
		openAllIcons(appearance)
		val recreated = recreate(appearance)
		onMain {
			assertNotNull("All icons is not restored", it.supportFragmentManager.findFragmentByTag(EditorIconPaletteFragment.TAG))
			(app.dialogManager.findController(ALL_ICONS_PROCESS_ID) as EditorIconScreenController)
				.onIconSelectedFromPalette(PICKED_ICON, SPECIAL_KEY)
		}
		onMain {
			val apply = recreated.requireView().findViewById<View>(R.id.apply_button)
			assertTrue("The recreated screen did not get the pick: Apply is disabled", apply.isEnabled)
			apply.findViewById<View>(R.id.button_wrapper).performClick()
		}
		assertEquals("The icon picked in All icons", PICKED_ICON, buttonState.iconPref.get())
	}

	/**
	 * Returns what puts the preference back as it was, unset included.
	 */
	private fun <T> keep(pref: CommonPreference<T>): () -> Unit {
		val wasSet = pref.isSet
		val value = pref.get()
		return { if (wasSet) pref.set(value) else pref.resetToDefault() }
	}

	private fun openAppearance(): MapButtonAppearanceFragment {
		onMain { MapButtonAppearanceFragment.showInstance(it.supportFragmentManager, buttonState) }
		return findAppearance()
	}

	/**
	 * Picks the category in the screen's icon card, as its category list does.
	 */
	private fun selectCategory(appearance: MapButtonAppearanceFragment, key: String) {
		onMain {
			val controller = appearance.iconController!!
			controller.setSelectedCategory(controller.categories.first { it.key == key })
		}
	}

	private fun openAllIcons(appearance: MapButtonAppearanceFragment) {
		onMain {
			val button = findShown(appearance.requireView(), R.id.button_all_icons)
			assertNotNull("No All icons button", button)
			button!!.performClick()
		}
		onMain { assertNotNull("All icons is not open", it.supportFragmentManager.findFragmentByTag(EditorIconPaletteFragment.TAG)) }
	}

	/**
	 * Recreates the activity and returns the new appearance screen; fails when the screen did not
	 * come back as a new fragment, the state the test is about.
	 */
	private fun recreate(appearance: MapButtonAppearanceFragment): MapButtonAppearanceFragment {
		scenarioRule.scenario.recreate()
		Espresso.onIdle()
		val recreated = findAppearance()
		assertNotSame("The appearance screen was not recreated", appearance, recreated)
		return recreated
	}

	private fun findAppearance(): MapButtonAppearanceFragment {
		var fragment: MapButtonAppearanceFragment? = null
		onMain { fragment = it.supportFragmentManager.findFragmentByTag(MapButtonAppearanceFragment.TAG) as? MapButtonAppearanceFragment }
		assertNotNull("The appearance screen is not open", fragment)
		return fragment!!
	}

	private fun findShown(view: View, @IdRes id: Int): View? {
		if (view.id == id && view.isShown) {
			return view
		}
		if (view is ViewGroup) {
			for (i in 0 until view.childCount) {
				findShown(view.getChildAt(i), id)?.let { return it }
			}
		}
		return null
	}

	private fun onMain(action: (MapActivity) -> Unit) {
		scenarioRule.scenario.onActivity(action)
		Espresso.onIdle()
	}
}
