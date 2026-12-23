package net.osmand.plus.widgets.ui

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.listitem.ListItemLayout
import net.osmand.PlatformUtil
import net.osmand.plus.R

/**
 * Rows of a settings group are separate surfaces with a small gap between them, not one card
 * with dividers. A row is a native ListItemLayout with a ListItemCardView inside: the card draws
 * the shape for the position of the row in its group, and this class tells each row its position.
 */
object SegmentedList {

	/**
	 * Sets the position and the gap of every direct child of [container].
	 * Children with visibility GONE are skipped, so hiding a row keeps the group shape correct.
	 */
	@JvmStatic
	fun apply(container: ViewGroup) {
		val visible = ArrayList<View>()
		for (i in 0 until container.childCount) {
			val child = container.getChildAt(i)
			if (child.visibility != View.GONE) {
				visible.add(child)
			}
		}
		val gap = container.resources.getDimensionPixelSize(R.dimen.ui_segment_gap)
		for ((index, child) in visible.withIndex()) {
			setPosition(child, index, visible.size)
			val params = child.layoutParams
			if (params is LinearLayout.LayoutParams) {
				params.topMargin = if (index == 0) 0 else gap
				child.layoutParams = params
			}
		}
	}

	/**
	 * Tells [row] that it is at [index] of [count] visible rows - for lists whose rows are not
	 * direct children of one container, such as a RecyclerView.
	 */
	@JvmStatic
	fun setPosition(row: View, index: Int, count: Int) {
		if (row is ListItemLayout) {
			row.updateAppearance(index, count)
		} else {
			/* any other view keeps the gap but gets no fill and no corners */
			LOG.warn("SegmentedList: " + row.javaClass.simpleName + " is not a ListItemLayout, the row gets no background")
		}
	}
}

private val LOG = PlatformUtil.getLog("SegmentedList")
