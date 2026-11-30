package net.osmand.plus.settings.datastorage

import android.view.View
import android.widget.EditText
import androidx.activity.BackEventCompat
import androidx.lifecycle.Lifecycle
import androidx.preference.Preference
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.bottomsheets.SelectFolderBottomSheet
import net.osmand.plus.settings.datastorage.DataStorageHelper.MANUALLY_SPECIFIED
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.settings.fragments.SettingsScreenType
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A tap on "Manually specified" in Data storage that reaches the screen together with a Back gesture:
 * the folder sheet was added after the gesture had removed its target screen, and the app crashed with
 * "declared target fragment DataStorageFragment ... that does not belong to this FragmentManager".
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class DataStorageFolderSheetTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Test
	fun folderSheetOpenedDuringBackGestureDoesNotCrash() {
		skipAppStartDialogs(app)
		assertNotEquals("Tapping the current storage opens nothing", MANUALLY_SPECIFIED, DataStorageHelper(app).currentStorage.key)
		onMain { BaseSettingsFragment.showInstance(it, SettingsScreenType.DATA_STORAGE) }
		var storage: DataStorageFragment? = null
		onMain { storage = it.supportFragmentManager.findFragmentByTag(SettingsScreenType.DATA_STORAGE.fragmentName) as? DataStorageFragment }
		assertNotNull("Data storage is not open", storage)

		onMain {
			val back = it.onBackPressedDispatcher
			back.dispatchOnBackStarted(BackEventCompat(10f, 500f, 0f, BackEventCompat.EDGE_LEFT))
			storage!!.onPreferenceChange(storage!!.findPreference<Preference>(MANUALLY_SPECIFIED)!!, true)
			back.onBackPressed()
		}
		// Fragments move with the activity: before the fix the folder sheet crashed here
		scenarioRule.scenario.moveToState(Lifecycle.State.STARTED)
		scenarioRule.scenario.moveToState(Lifecycle.State.RESUMED)

		// A sheet left open over the map: Apply of another folder must not reach the closed screen
		onMain {
			val sheet = it.supportFragmentManager.findFragmentByTag(SelectFolderBottomSheet.TAG) ?: return@onMain
			val view = sheet.requireView()
			val path = view.findViewById<View>(R.id.edit_text_otfb).findViewById<EditText>(R.id.text)
			path.setText(app.getAppPath("folder-sheet-test").absolutePath)
			val apply = view.findViewById<View>(R.id.right_bottom_button).findViewById<View>(R.id.button_wrapper)
			apply.performClick()
		}
	}

	private fun onMain(action: (MapActivity) -> Unit) {
		scenarioRule.scenario.onActivity(action)
		Espresso.onIdle()
	}
}
