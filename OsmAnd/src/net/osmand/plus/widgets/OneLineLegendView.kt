package net.osmand.plus.widgets

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities

/**
 * A color legend in one line, as on the web (`OneLineLegend`): what does not fit fades out, the active item
 * (under the chart cursor or pinned) pops out as a bubble on the right when it is cut off, and the chevron
 * opens the full list. While an item is active the others are dimmed.
 */
class OneLineLegendView(context: Context, private val nightMode: Boolean) : LinearLayout(context) {

	/** [details] follow the label in the line, [fullDetails] in the full list. */
	class Item(val id: String, val label: String, val color: Int, val details: String, val fullDetails: String)

	var onItemClick: ((String) -> Unit)? = null

	private val scroll = HorizontalScrollView(context)
	private val row = LinearLayout(context)
	private val fade = View(context)
	private val bubble = TextView(context)
	private val chevron = ImageView(context)
	private val list = LinearLayout(context)

	private var items: List<Item> = emptyList()
	private var activeId: String? = null
	private var expanded = false

	init {
		orientation = VERTICAL
		val padding = resources.getDimensionPixelSize(R.dimen.content_padding)
		val background = ColorUtilities.getListBgColor(context, nightMode)
		setPadding(padding, dp(2), padding - dp(8), dp(6))

		val line = LinearLayout(context)
		line.orientation = HORIZONTAL
		line.gravity = Gravity.CENTER_VERTICAL

		val frame = FrameLayout(context)
		frame.clipChildren = false
		frame.clipToPadding = false
		scroll.isHorizontalScrollBarEnabled = false
		scroll.overScrollMode = OVER_SCROLL_NEVER
		row.orientation = HORIZONTAL
		row.gravity = Gravity.CENTER_VERTICAL
		scroll.addView(row, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
		frame.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
			Gravity.CENTER_VERTICAL))

		fade.background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
			intArrayOf(ColorUtils.setAlphaComponent(background, 0), background))
		frame.addView(fade, FrameLayout.LayoutParams(dp(FADE_DP), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))

		bubble.textSize = 13f
		bubble.setPadding(dp(10), dp(3), dp(10), dp(3))
		bubble.background = GradientDrawable().apply {
			cornerRadius = dp(14).toFloat()
			setColor(background)
		}
		bubble.elevation = dp(3).toFloat()
		bubble.visibility = GONE
		frame.addView(bubble, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
			Gravity.END or Gravity.CENTER_VERTICAL))
		line.addView(frame, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

		chevron.scaleType = ImageView.ScaleType.CENTER
		chevron.contentDescription = context.getString(R.string.shared_string_more)
		chevron.setOnClickListener {
			expanded = !expanded
			update()
		}
		line.addView(chevron, LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT))
		// a fixed height: the fade has no content of its own and would take all the height it is offered
		addView(line, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(LINE_HEIGHT_DP)))

		list.orientation = VERTICAL
		addView(list, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

		scroll.setOnScrollChangeListener { _, _, _, _, _ -> updateOverflow() }
	}

	fun setItems(items: List<Item>) {
		this.items = items
		update()
	}

	/** The item under the cursor or pinned, null for none. */
	fun setActive(id: String?) {
		if (activeId != id) {
			activeId = id
			update()
		}
	}

	fun collapse() {
		expanded = false
	}

	private fun update() {
		val primary = ColorUtilities.getPrimaryTextColor(context, nightMode)
		val secondary = ColorUtilities.getSecondaryTextColor(context, nightMode)
		val activeBackground = ColorUtils.setAlphaComponent(ColorUtilities.getActiveColor(context, nightMode), 36)

		row.removeAllViews()
		list.removeAllViews()
		for (item in items) {
			val active = item.id == activeId
			val view = TextView(context)
			view.textSize = 13f
			view.maxLines = 1
			view.text = itemText(item, active, primary, secondary, false)
			view.setPadding(dp(6), dp(3), dp(6), dp(3))
			view.background = if (active) roundedBackground(activeBackground) else null
			view.alpha = if (activeId != null && !active) 0.5f else 1f
			view.tag = item.id
			view.setOnClickListener { onItemClick?.invoke(item.id) }
			row.addView(view, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
				.apply { marginEnd = dp(4) })

			if (expanded) {
				val full = TextView(context)
				full.textSize = 14f
				full.text = itemText(item, active, primary, secondary, true)
				full.setPadding(dp(6), dp(6), dp(6), dp(6))
				full.background = if (active) roundedBackground(activeBackground) else null
				full.setOnClickListener { onItemClick?.invoke(item.id) }
				list.addView(full)
			}
		}
		list.visibility = if (expanded) VISIBLE else GONE
		val app = context.applicationContext as OsmandApplication
		chevron.setImageDrawable(app.uiUtilities.getIcon(
			if (expanded) R.drawable.ic_action_arrow_up else R.drawable.ic_action_arrow_down,
			ColorUtilities.getDefaultIconColorId(nightMode)))
		val activeItem = items.firstOrNull { it.id == activeId }
		if (activeItem != null) {
			bubble.text = itemText(activeItem, true, primary, secondary, false)
		}
		row.post { updateOverflow() }
	}

	/** The fade at the end of a cut line, and the bubble when the active item is out of sight. */
	private fun updateOverflow() {
		val width = scroll.width
		if (width == 0) {
			return
		}
		val cut = row.width - scroll.scrollX > width + 1
		fade.visibility = if (cut) VISIBLE else GONE
		var hidden = false
		if (activeId != null && !expanded) {
			for (i in 0 until row.childCount) {
				val child = row.getChildAt(i)
				if (child.tag == activeId) {
					val left = child.left - scroll.scrollX
					val right = child.right - scroll.scrollX
					hidden = left < 0 || right > width - (if (cut) dp(FADE_DP) else 0)
				}
			}
		}
		bubble.visibility = if (hidden) VISIBLE else GONE
	}

	private fun itemText(item: Item, active: Boolean, primary: Int, secondary: Int, full: Boolean): CharSequence {
		val text = SpannableStringBuilder()
		text.append("■ ")
		text.setSpan(ForegroundColorSpan(ColorUtils.setAlphaComponent(item.color, 255)), 0, text.length,
			Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		val titleStart = text.length
		text.append(item.label)
		text.setSpan(ForegroundColorSpan(primary), titleStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		val detailsStart = text.length
		text.append(if (full) "  " + item.fullDetails else " " + item.details)
		text.setSpan(ForegroundColorSpan(secondary), detailsStart, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		if (active) {
			text.setSpan(StyleSpan(Typeface.BOLD), 0, detailsStart, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
		}
		return text
	}

	private fun roundedBackground(color: Int): Drawable = GradientDrawable().apply {
		cornerRadius = dp(8).toFloat()
		setColor(color)
	}

	private fun dp(value: Int): Int = AndroidUtils.dpToPx(context, value.toFloat())

	companion object {
		private const val FADE_DP = 24
		private const val LINE_HEIGHT_DP = 36
	}
}
