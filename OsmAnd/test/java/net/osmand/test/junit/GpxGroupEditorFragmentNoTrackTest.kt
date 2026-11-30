package net.osmand.test.junit

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.mapcontextmenu.editors.GroupEditorFragment
import net.osmand.plus.mapcontextmenu.editors.WptPtEditor
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Add group" in the waypoint template of the "Add GPX waypoint" quick action opens the track
 * group editor without a track (`WptPtEditor.addWaypointTemplate(from, categoryColor)` has none),
 * and its `onCreate()` threw a `NullPointerException` on `gpxFile.getPointsGroups()`.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class GpxGroupEditorFragmentNoTrackTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Test
	fun addGroupToWaypointTemplateOpensEditor() {
		scenarioRule.scenario.onActivity { activity ->
			activity.contextMenu.wptPtPointEditor!!.addWaypointTemplate(null, 0)
			activity.supportFragmentManager.executePendingTransactions()
		}
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
		scenarioRule.scenario.onActivity { activity ->
			val manager = activity.supportFragmentManager
			val pointEditor = manager.findFragmentByTag(WptPtEditor.TAG)!!.requireView()
			val addGroup = findButton(pointEditor, app.getString(R.string.add_group))
			assertNotNull("No \"Add group\" in the waypoint template editor", addGroup)
			addGroup!!.performClick()
			manager.executePendingTransactions()
			assertNotNull("The group editor is not shown", manager.findFragmentByTag(GroupEditorFragment.TAG))
		}
	}

	/** The clickable outline of the item whose label has this text. */
	private fun findButton(view: View, text: String): View? {
		if (view is TextView && text == view.text.toString()) {
			var parent = view.parent as? View
			while (parent != null) {
				val button = parent.findViewById<View>(R.id.outlineRect)
				if (button != null) {
					return button
				}
				parent = parent.parent as? View
			}
		}
		if (view is ViewGroup) {
			for (i in 0 until view.childCount) {
				findButton(view.getChildAt(i), text)?.let { return it }
			}
		}
		return null
	}
}
