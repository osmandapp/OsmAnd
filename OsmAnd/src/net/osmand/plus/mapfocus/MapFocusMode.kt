package net.osmand.plus.mapfocus

import androidx.annotation.IdRes
import net.osmand.plus.R

enum class MapFocusMode(@IdRes val buttonId: Int) {
	HIDE(R.id.hide_button),
	SELECTED(R.id.selected_button),
	NO_CHANGE(R.id.no_change_button)
}
