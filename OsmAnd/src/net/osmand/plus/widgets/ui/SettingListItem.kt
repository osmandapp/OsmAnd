package net.osmand.plus.widgets.ui

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.core.view.ViewCompat
import com.google.android.material.materialswitch.MaterialSwitch
import net.osmand.plus.R

/**
 * Binds a row of a segmented settings list ([R.layout.item_ui_setting_list_item]).
 * A row without an icon starts its text at the same 16dp as the group header above it.
 */
class SettingListItem(val view: View) {

	/* the card is the click target and draws the pressed and focused states */
	private val card: View = view.findViewById(R.id.row_card)
	private val iconView: ImageView = view.findViewById(R.id.icon)
	private val titleView: TextView = view.findViewById(R.id.title)
	private val subtitleView: TextView = view.findViewById(R.id.subtitle)
	private val switchView: MaterialSwitch = view.findViewById(R.id.switch_widget)

	fun setIcon(@DrawableRes iconId: Int?, @ColorInt tint: Int? = null) {
		if (iconId == null) {
			iconView.visibility = View.GONE
		} else {
			iconView.visibility = View.VISIBLE
			iconView.setImageResource(iconId)
			tint?.let { iconView.setColorFilter(it) } ?: iconView.clearColorFilter()
		}
	}

	fun setTitle(title: CharSequence?) {
		titleView.text = title
	}

	fun setTitle(titleId: Int) {
		titleView.setText(titleId)
	}

	fun setTitleColor(@ColorInt color: Int) {
		titleView.setTextColor(color)
	}

	fun setSubtitle(subtitle: CharSequence?) {
		subtitleView.text = subtitle
		subtitleView.visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
	}

	fun setSubtitleColor(@ColorInt color: Int) {
		subtitleView.setTextColor(color)
	}

	fun setChecked(checked: Boolean) {
		switchView.isChecked = checked
		switchView.visibility = View.VISIBLE
	}

	fun hideSwitch() {
		switchView.visibility = View.GONE
	}

	fun setRowEnabled(enabled: Boolean) {
		card.isEnabled = enabled
		card.isClickable = enabled
		switchView.isEnabled = enabled
	}

	fun setOnClickListener(listener: View.OnClickListener?) {
		card.setOnClickListener(listener)
	}

	/**
	 * false for a row that only shows information: no click, no pressed state and no keyboard
	 * focus stop, the look stays that of a normal row. Call it after [setOnClickListener] and
	 * [setRowEnabled]: both make the card clickable again. isClickable on [view] has no effect:
	 * the card is the click target.
	 */
	fun setRowClickable(clickable: Boolean) {
		card.isClickable = clickable
		card.isFocusable = clickable
		/* TalkBack keeps reading the title and the subtitle as one item */
		ViewCompat.setScreenReaderFocusable(card, !clickable)
	}

	fun setContentDescription(description: CharSequence?) {
		card.contentDescription = description
	}
}
