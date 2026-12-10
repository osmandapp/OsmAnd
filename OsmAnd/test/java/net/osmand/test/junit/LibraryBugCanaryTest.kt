package net.osmand.test.junit

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ComposeView
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.RangeSlider
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.test.common.AndroidTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Bugs of libraries that OsmAnd works around. Each test passes while the library still has its bug
 * and fails once a newer version fixes it: then remove the workaround it names together with the
 * test. Run this class after updating Material or Compose.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class LibraryBugCanaryTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	/**
	 * Material 1.14 `BaseSlider.getClampedValue` negates minSeparation in RTL, so a range slider
	 * handle passes the other one by it. Workaround: `bounds` in `SliderListItem.setRange` sorts the
	 * values (Travel speed crashed in `coerceIn` with a lower bound above the upper one).
	 */
	@Test
	fun materialRangeSliderHandlesCrossInRtl() {
		lateinit var slider: RangeSlider
		scenarioRule.scenario.onActivity { activity ->
			slider = RangeSlider(ContextThemeWrapper(activity, R.style.OsmandMaterialLightTheme)).apply {
				layoutDirection = View.LAYOUT_DIRECTION_RTL
				labelBehavior = LabelFormatter.LABEL_GONE
				valueFrom = 0f
				valueTo = 100f
				stepSize = 1f
				setMinSeparationValue(1f)
				values = listOf(40f, 50f)
			}
			activity.findViewById<ViewGroup>(android.R.id.content).addView(slider,
				ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
		}
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()

		lateinit var values: List<Float>
		scenarioRule.scenario.onActivity {
			// drag the lower handle from 40 to 60 over the upper one at 50; in RTL 0 is at the right end
			fun xOf(value: Float) = slider.trackSidePadding + (1 - value / 100f) * slider.trackWidth
			val downTime = SystemClock.uptimeMillis()
			for ((action, value) in listOf(MotionEvent.ACTION_DOWN to 40f,
					MotionEvent.ACTION_MOVE to 60f, MotionEvent.ACTION_UP to 60f)) {
				val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, xOf(value),
					slider.height / 2f, 0)
				slider.dispatchTouchEvent(event)
				event.recycle()
			}
			values = slider.values
			(slider.parent as ViewGroup).removeView(slider)
		}
		assertEquals("Material no longer lets the handles cross in RTL: remove `bounds` in"
				+ " SliderListItem.setRange and this test", listOf(51f, 50f), values)
	}

	/**
	 * Compose 1.11 `AndroidComposeViewAccessibilityDelegateCompat.onViewDetachedFromWindow` reads
	 * `View.getHandler()` with `!!`, and a list item that `AbsListView.RecycleBin` detached and put
	 * back with `attachViewToParent()` has none, so its next detach throws (#25667, b/486235925,
	 * fixed in compose-ui 1.13.0).
	 * Workaround: `OsmandApplication.applyComposeWorkarounds()` turns the view-based semantics
	 * handler off; the test turns it on.
	 */
	@OptIn(ExperimentalComposeUiApi::class)
	@Test
	fun composeCrashesOnSecondDetachOfRecycledView() {
		val enabled = AndroidComposeUiFlags.isViewBasedSemanticsHandlerEnabled
		AndroidComposeUiFlags.isViewBasedSemanticsHandlerEnabled = true
		var error: Throwable? = null
		try {
			scenarioRule.scenario.onActivity { activity ->
				val content = activity.findViewById<ViewGroup>(android.R.id.content)
				val list = ScrapContainer(activity)
				content.addView(list, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
				try {
					val item = ComposeView(activity).apply { setContent { BasicText("canary") } }
					list.addView(item) // composes as soon as it is attached to the window
					list.recycleThroughScrapHeap(item)
					list.resetList()
				} catch (e: Throwable) {
					error = e
				} finally {
					content.removeView(list)
				}
			}
		} finally {
			AndroidComposeUiFlags.isViewBasedSemanticsHandlerEnabled = enabled
		}
		assertTrue("Compose no longer throws ($error): remove OsmandApplication.applyComposeWorkarounds()"
				+ " and this test", error is NullPointerException)
	}

	/** Replays the parts of `AbsListView` and `ViewGroup` that detach a list item twice. */
	private class ScrapContainer(context: Context) : FrameLayout(context) {

		/** `RecycleBin` detaches an item from the window and puts it back with `attachViewToParent()`. */
		fun recycleThroughScrapHeap(child: View) {
			val params = child.layoutParams
			detachViewFromParent(child)
			removeDetachedView(child, false)
			attachViewToParent(child, 0, params)
		}

		/** `AbsListView.resetList()`. */
		fun resetList() = removeAllViewsInLayout()
	}
}
