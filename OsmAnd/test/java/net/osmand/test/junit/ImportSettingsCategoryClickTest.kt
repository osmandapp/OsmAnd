package net.osmand.test.junit

import android.view.View
import android.widget.ExpandableListView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.backup.items.ProfileSettingsItem
import net.osmand.plus.settings.backend.backup.items.SettingsItem
import net.osmand.plus.settings.fragments.FileImportSettingsFragment
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * "Import from file" clears its list when Continue starts the duplicates check
 * (`FileImportSettingsFragment.updateUi()` -> `ExportSettingsAdapter.clearSettingsList()`), and
 * that also clears the fragment's own `dataList`. A category tap already queued behind Continue -
 * two fingers lifted in one frame - then reached `onCategorySelected()` with no data for its
 * category and threw a `NullPointerException`.
 *
 * Both taps run in one main-thread block, before the list is laid out again, as they do when they
 * arrive in one frame. The profile is a duplicate of an existing one, so nothing is imported.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class ImportSettingsCategoryClickTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Test
	fun categoryTapAfterContinueIsIgnored() {
		scenarioRule.scenario.onActivity { activity ->
			val items = listOf<SettingsItem>(ProfileSettingsItem(app, ApplicationMode.CAR))
			val file = File(app.cacheDir, "import_settings_category_click_test.osf")
			FileImportSettingsFragment.showInstance(activity.supportFragmentManager, items, file)
			activity.supportFragmentManager.executePendingTransactions()
		}
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()

		scenarioRule.scenario.onActivity { activity ->
			val screen = activity.supportFragmentManager.findFragmentByTag(FileImportSettingsFragment.TAG)!!.requireView()
			val list = screen.findViewById<ExpandableListView>(R.id.list)
			val category = list.findViewById<View>(R.id.check_box_container)
			category.performClick()
			assertTrue("The category tap selected nothing", screen.findViewById<View>(R.id.continue_button).isEnabled)

			screen.findViewById<View>(R.id.continue_button_container).performClick()
			assertEquals("Continue did not clear the list", 0, list.expandableListAdapter.groupCount)
			category.performClick()
		}
	}
}
