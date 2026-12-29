package net.osmand.plus.configmap

import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import net.osmand.plus.activities.MapActivity
import kotlin.math.hypot

class MapDragListener @JvmOverloads constructor(
	private val mapActivity: MapActivity,
	private val clickOnTap: Boolean = false
) : View.OnTouchListener {

	private val touchSlop = ViewConfiguration.get(mapActivity).scaledTouchSlop
	private var downEvent: MotionEvent? = null
	private var dragging = false

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouch(view: View, event: MotionEvent): Boolean {
		if (event.actionMasked == MotionEvent.ACTION_DOWN) {
			view.parent?.requestDisallowInterceptTouchEvent(true)
			downEvent?.recycle()
			downEvent = MotionEvent.obtain(event)
			dragging = false
			return true
		}
		val down = downEvent ?: return true
		if (!dragging && (event.pointerCount > 1 || hypot(event.x - down.x, event.y - down.y) > touchSlop)) {
			dragging = true
			sendToMap(view, down)
		}
		if (dragging) {
			sendToMap(view, event)
		}
		if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
			down.recycle()
			downEvent = null
			if (clickOnTap && !dragging && event.actionMasked == MotionEvent.ACTION_UP) {
				view.performClick()
			}
		}
		return true
	}

	private fun sendToMap(view: View, event: MotionEvent) {
		val location = IntArray(2)
		view.getLocationInWindow(location)
		val mapEvent = MotionEvent.obtain(event)
		mapEvent.offsetLocation(location[0].toFloat(), location[1].toFloat())
		mapActivity.mapView.onTouchEvent(mapEvent)
		mapEvent.recycle()
	}
}
