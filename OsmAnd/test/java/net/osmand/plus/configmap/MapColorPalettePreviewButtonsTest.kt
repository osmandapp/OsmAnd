package net.osmand.plus.configmap

import android.view.View
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.appearance.PanelColorTarget
import net.osmand.plus.views.mapwidgets.configure.appearance.PanelColorController
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The widget panel colour screen previews the map widgets and does not register its own zoom and
 * My location buttons in MapControlsLayer, so they never get a MapActivity: a tap on one crashed
 * with a NullPointerException (MyLocationButton.moveBackToLocation, ZoomInButton). They must not be shown.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MapColorPalettePreviewButtonsTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	@Test
	fun panelColorPreviewShowsNoButtonsWithoutMapActivity() {
		scenarioRule.scenario.onActivity { activity ->
			PanelColorController.showDialog(activity, WidgetsPanel.LEFT, PanelColorTarget.TEXT, ApplicationMode.DEFAULT, null)
			val manager = activity.supportFragmentManager
			manager.executePendingTransactions()
			val fragment = manager.findFragmentByTag(ConfigureMapOptionFragment.TAG) as MapColorPaletteFragment
			try {
				assertTrue("Not the widget preview", fragment.shouldShowMapWidgets())
				val view = fragment.requireView()
				for (id in intArrayOf(R.id.map_zoom_in_button, R.id.map_zoom_out_button, R.id.map_my_location_button)) {
					assertFalse("${activity.resources.getResourceEntryName(id)} can be tapped but has no MapActivity",
						view.findViewById<View>(id).isShown)
				}
			} finally {
				MapColorPaletteController.getExistedInstance(app)?.onCloseScreen(activity)
			}
		}
	}
}
