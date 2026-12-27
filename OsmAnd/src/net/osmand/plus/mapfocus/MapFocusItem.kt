package net.osmand.plus.mapfocus

import androidx.annotation.ColorInt
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.osmand.plus.R

enum class MapFocusItemType(@StringRes val titleId: Int, @DrawableRes val iconId: Int) {
	FAVORITES(R.string.map_focus_favorites_groups, R.drawable.ic_action_favorite),
	TRACK_FOLDERS(R.string.map_focus_track_folders, R.drawable.ic_action_folder),
	SMART_FOLDERS(R.string.map_focus_track_folders, R.drawable.ic_action_folder),
	TRACKS(R.string.shared_string_tracks, R.drawable.ic_action_polygom_dark)
}

data class MapFocusItem(
	val type: MapFocusItemType,
	val id: String,
	val name: String,
	val description: String,
	@DrawableRes val iconId: Int,
	@ColorInt val color: Int
)
