package net.osmand.plus.settings.fragments.search

import android.animation.ValueAnimator
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import net.osmand.plus.OsmandApplication
import net.osmand.plus.utils.ColorUtilities

/**
 * Shows the row a settings search result points to, like Android Settings does:
 * the row is scrolled near the top and its background fades in, stays and fades out.
 */
class SearchResultHighlight(private val app: OsmandApplication, private val nightMode: Boolean) {

	/** Scrolls the nearest scroll container so the row is near its top, then highlights it. */
	fun show(row: View) {
		var parent = row.parent
		while (parent is View) {
			if (parent is ScrollView || parent is NestedScrollView) {
				val scroll = parent as ViewGroup
				val rect = Rect(0, 0, row.width, row.height)
				scroll.offsetDescendantRectToMyCoords(row, rect)
				val y = maxOf(0, rect.top - scroll.height / 4)
				if (scroll is ScrollView) scroll.smoothScrollTo(0, y) else (scroll as NestedScrollView).smoothScrollTo(0, y)
				highlight(row)
				return
			}
			parent = parent.parent
		}
		row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), false)
		highlight(row)
	}

	/** Durations of HighlightablePreferenceGroupAdapter in Android Settings. */
	fun highlight(row: View) {
		val color = ColorUtilities.getColorWithAlpha(ColorUtilities.getActiveColor(app, nightMode), HIGHLIGHT_ALPHA)
		val overlay = ColorDrawable(Color.TRANSPARENT)
		row.foreground = overlay
		val fadeOut = ValueAnimator.ofArgb(color, Color.TRANSPARENT).apply {
			duration = FADE_OUT_MS
			startDelay = HIGHLIGHT_MS
			addUpdateListener { overlay.color = it.animatedValue as Int }
			addListener(object : android.animation.AnimatorListenerAdapter() {
				override fun onAnimationEnd(animation: android.animation.Animator) {
					if (row.foreground === overlay) {
						row.foreground = null
					}
				}
			})
		}
		ValueAnimator.ofArgb(Color.TRANSPARENT, color).apply {
			duration = FADE_IN_MS
			addUpdateListener { overlay.color = it.animatedValue as Int }
			addListener(object : android.animation.AnimatorListenerAdapter() {
				override fun onAnimationEnd(animation: android.animation.Animator) {
					fadeOut.start()
				}
			})
			start()
		}
	}

	companion object {
		private const val HIGHLIGHT_ALPHA = 0.2f
		private const val FADE_IN_MS = 200L
		private const val HIGHLIGHT_MS = 15000L
		private const val FADE_OUT_MS = 500L
	}
}
