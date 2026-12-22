package net.osmand.plus.widgets.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import net.osmand.plus.R
import kotlin.math.max

/**
 * One line of short values, the most important first. A value that does not fit is left out
 * together with everything after it, so a number is never cut in the middle. The first value is
 * always shown. With a separator color a dot is drawn between the values that are shown.
 */
class FittingRowLayout @JvmOverloads constructor(
	context: Context, attrs: AttributeSet? = null
) : ViewGroup(context, attrs) {

	private val gap = resources.getDimensionPixelSize(R.dimen.content_padding_small)
	private val separatorRadius = resources.displayMetrics.density
	private val separatorPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private var fittingCount = 0

	fun setSeparatorColor(color: Int) {
		separatorPaint.color = color
		setWillNotDraw(false)
		invalidate()
	}

	override fun onDraw(canvas: Canvas) {
		super.onDraw(canvas)
		val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
		for (i in 1 until fittingCount) {
			val child = getChildAt(i)
			val x = if (rtl) child.right + gap / 2f else child.left - gap / 2f
			canvas.drawCircle(x, (child.top + child.bottom) / 2f, separatorRadius, separatorPaint)
		}
	}

	override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
		val unlimited = MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED
		val available = if (unlimited) Int.MAX_VALUE
		else MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
		val unspecified = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
		var used = 0
		var height = 0
		fittingCount = 0
		for (i in 0 until childCount) {
			val child = getChildAt(i)
			child.measure(unspecified, unspecified)
			if (i == 0 && child.measuredWidth > available) {
				child.measure(MeasureSpec.makeMeasureSpec(max(available, 0), MeasureSpec.EXACTLY), unspecified)
			}
			val end = used + (if (i > 0) gap else 0) + child.measuredWidth
			if (i > 0 && end > available) {
				break
			}
			used = end
			height = max(height, child.measuredHeight)
			fittingCount++
		}
		setMeasuredDimension(resolveSize(used + paddingLeft + paddingRight, widthMeasureSpec),
			resolveSize(height + paddingTop + paddingBottom, heightMeasureSpec))
	}

	override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
		val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
		var x = if (rtl) width - paddingRight else paddingLeft
		for (i in 0 until childCount) {
			val child = getChildAt(i)
			if (i >= fittingCount) {
				child.layout(0, 0, 0, 0)
				continue
			}
			val left = if (rtl) x - child.measuredWidth else x
			child.layout(left, paddingTop, left + child.measuredWidth, paddingTop + child.measuredHeight)
			x += if (rtl) -(child.measuredWidth + gap) else child.measuredWidth + gap
		}
	}
}
