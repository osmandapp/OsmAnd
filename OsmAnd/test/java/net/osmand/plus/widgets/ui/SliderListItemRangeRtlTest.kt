package net.osmand.plus.widgets.ui

import android.os.SystemClock
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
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
 * Travel speed crashed with `IllegalArgumentException` from `coerceIn` in
 * `DefaultSpeedFragment.bindSpeedRange` when, in an RTL language, the lower handle of Speed range
 * was dragged over the upper one: the screen got a lower bound above the upper bound.
 *
 * The test drags the lower handle of the real row ([R.layout.item_ui_slider_list_item]) from 40 to
 * 60 on a 0..100 scale while the upper handle stays at 50.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class SliderListItemRangeRtlTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private class DragResult(
		val committed: List<Pair<Float, Float>>,
		val sliderValues: List<Float>,
		val text: CharSequence
	)

	@Test
	fun boundsStayInOrderWhenHandlesCrossInRtl() {
		val result = dragLowerHandleOverUpperInRtl()
		assertTrue("No bounds were committed", result.committed.isNotEmpty())
		assertTrue("Lower bound above upper bound: ${result.committed}",
			result.committed.all { (start, end) -> start <= end })
		assertEquals(50f to 51f, result.committed.last())
		assertEquals("50-51", result.text.toString())
	}

	/**
	 * Keeps the test above from passing for nothing, and says when the workaround can go: Material
	 * 1.14 `BaseSlider.getClampedValue` turns minSeparation negative in RTL, so the handles pass
	 * each other by it. Once this fails, Material has fixed it: remove `bounds` in
	 * [SliderListItem.setRange] together with this test.
	 */
	@Test
	fun materialStillLetsHandlesCrossInRtl() {
		val result = dragLowerHandleOverUpperInRtl()
		assertEquals(listOf(51f, 50f), result.sliderValues)
	}

	private fun dragLowerHandleOverUpperInRtl(): DragResult {
		val committed = mutableListOf<Pair<Float, Float>>()
		lateinit var row: View
		scenarioRule.scenario.onActivity { activity ->
			val themed = ContextThemeWrapper(activity, R.style.OsmandMaterialLightTheme)
			val content = activity.findViewById<ViewGroup>(android.R.id.content)
			row = LayoutInflater.from(themed).inflate(R.layout.item_ui_slider_list_item, content, false)
			row.layoutDirection = View.LAYOUT_DIRECTION_RTL
			content.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
				ViewGroup.LayoutParams.WRAP_CONTENT))
			SliderListItem(row).setRange(0f, 100f, 1f, 1f, 40f, 50f,
				{ start, end -> "${start.toInt()}-${end.toInt()}" }) { start, end -> committed.add(start to end) }
		}
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()

		lateinit var result: DragResult
		scenarioRule.scenario.onActivity { activity ->
			val slider = row.findViewById<RangeSlider>(R.id.slider)
			assertEquals(View.LAYOUT_DIRECTION_RTL, slider.layoutDirection)
			assertTrue("Slider is not laid out", slider.trackWidth > 0)

			/* in RTL the scale runs from the right: 0 at the right end of the track */
			fun xOf(value: Float) = slider.trackSidePadding + (1 - value / 100f) * slider.trackWidth
			val y = slider.height / 2f
			val downTime = SystemClock.uptimeMillis()
			for ((action, value) in listOf(MotionEvent.ACTION_DOWN to 40f,
					MotionEvent.ACTION_MOVE to 60f, MotionEvent.ACTION_UP to 60f)) {
				val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, xOf(value), y, 0)
				slider.dispatchTouchEvent(event)
				event.recycle()
			}
			result = DragResult(committed.toList(), slider.values,
				row.findViewById<TextView>(R.id.value).text)
			(row.parent as ViewGroup).removeView(row)
		}
		return result
	}
}
