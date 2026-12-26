package net.osmand.plus.myplaces.favorites.dialogs

import android.graphics.Typeface
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.snackbar.Snackbar
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.myplaces.favorites.FavoriteFolderFormatter
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.FontCache
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.utils.UiUtilities

class FavoriteFolderAppearance(private val app: OsmandApplication) {

	fun getDescription(lastModified: Long, pointsCount: Int, visible: Boolean): String {
		val empty = app.getString(R.string.shared_string_empty)
		val numberOfPoints = if (pointsCount > 0) {
			app.getString(R.string.gpx_selection_number_of_points, pointsCount.toString())
		} else {
			empty
		}
		val description = if (lastModified > 0) {
			val formattedDate = OsmAndFormatter.getFormattedDate(app, lastModified)
			app.getString(R.string.ltr_or_rtl_combine_via_comma, formattedDate, numberOfPoints)
		} else {
			numberOfPoints
		}
		if (!visible) {
			val hidden = app.getString(R.string.shared_string_hidden)
			return app.getString(R.string.ltr_or_rtl_combine_via_bold_point, hidden, description)
		}
		return description
	}

	fun bindTitleAndIcon(
		title: TextView,
		icon: ImageView,
		group: FavoriteGroup?,
		visible: Boolean,
		nightMode: Boolean
	) {
		title.maxLines = 2
		if (visible) {
			title.typeface = FontCache.getNormalFont()
		} else {
			title.setTypeface(Typeface.DEFAULT, Typeface.ITALIC)
		}
		val color = if (group == null || group.color == 0) {
			ColorUtilities.getColor(app, R.color.color_favorite)
		} else {
			group.color
		}
		val hiddenColor = ColorUtilities.getDefaultIconColor(app, nightMode)
		val uiUtilities = app.uiUtilities
		if (group != null && group.isPinned) {
			icon.setImageDrawable(
				uiUtilities.getPaintedIcon(R.drawable.ic_action_folder_pin, if (visible) color else hiddenColor)
			)
		} else if (visible) {
			icon.setImageDrawable(uiUtilities.getPaintedIcon(R.drawable.ic_action_folder, color))
		} else {
			icon.setImageDrawable(uiUtilities.getPaintedIcon(R.drawable.ic_action_folder_hidden, hiddenColor))
		}
	}

	fun showParentShownSnackbar(view: View?, parentPath: String?, nightMode: Boolean) {
		if (view == null || parentPath == null) {
			return
		}
		val folderName = FavoriteFolderFormatter.getBreadcrumb(app, parentPath)
		val snackbar = Snackbar.make(
			view,
			app.getString(R.string.favorite_parent_folder_shown, folderName),
			Snackbar.LENGTH_LONG
		)
		UiUtilities.setupSnackbar(snackbar, nightMode)
		snackbar.show()
	}
}
