package net.osmand.test.ui.profile

import android.content.Context
import androidx.fragment.app.DialogFragment
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.card.icon.IIconsPaletteController.ALL_ICONS_PROCESS_ID
import net.osmand.plus.card.icon.IconsPaletteController
import net.osmand.plus.profiles.LocationIcon
import net.osmand.plus.settings.fragments.profileappearance.IconsPaletteFragment
import net.osmand.plus.settings.fragments.profileappearance.elements.LocationIconPaletteElements
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "All icons" of Profile appearance restored after process death: the new process has no
 * controller registered for it, so the screen closes instead of failing MapActivity.onStart() with
 * a NullPointerException in IconsPaletteFragment.onCreateView().
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class IconsPaletteRestoreTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@After
	fun closeScreen() {
		scenarioRule.scenario.onActivity {
			(it.supportFragmentManager.findFragmentByTag(IconsPaletteFragment.TAG) as? DialogFragment)?.dismiss()
		}
	}

	@Test
	fun allIconsRestoredWithoutControllerCloses() {
		skipAppStartDialogs(app)
		scenarioRule.scenario.onActivity { activity ->
			val icon = LocationIcon.STATIC_DEFAULT.name
			IconsPaletteFragment.showInstance(activity, object : IconsPaletteController<String>(app, listOf(icon), icon) {
				override fun getPaletteElements(context: Context, nightMode: Boolean) =
					LocationIconPaletteElements(context, nightMode)

				override fun getPaletteTitle() = "Test"
			})
		}
		Espresso.onIdle()
		scenarioRule.scenario.onActivity {
			assertNotNull("All icons is not open", it.supportFragmentManager.findFragmentByTag(IconsPaletteFragment.TAG))
			// The registry is kept in memory only, so after process death it is empty
			app.dialogManager.unregister(ALL_ICONS_PROCESS_ID)
		}
		scenarioRule.scenario.recreate()
		Espresso.onIdle()
		scenarioRule.scenario.onActivity {
			assertNull("All icons stayed open without a controller",
				it.supportFragmentManager.findFragmentByTag(IconsPaletteFragment.TAG))
		}
	}
}
