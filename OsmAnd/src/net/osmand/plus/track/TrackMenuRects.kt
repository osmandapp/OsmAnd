@file:JvmName("TrackMenuRects")

package net.osmand.plus.track

import android.graphics.Rect
import net.osmand.plus.base.ContextMenuFragment
import net.osmand.plus.utils.AndroidUtils

fun getSettledMenuRect(fragment: ContextMenuFragment): Rect? {
	val mainView = fragment.mainView ?: return null
	val rect = AndroidUtils.getViewBoundOnScreen(mainView)
	if (fragment.isPortrait) {
		rect.offset(0, fragment.getMenuStatePosY(fragment.currentMenuState) - fragment.viewY)
	}
	return rect
}
