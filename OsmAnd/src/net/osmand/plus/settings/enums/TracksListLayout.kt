package net.osmand.plus.settings.enums

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import net.osmand.plus.R

enum class TracksListLayout(@StringRes val titleId: Int, @DrawableRes val iconId: Int) {

	LIST(R.string.tracks_layout_list, R.drawable.ic_action_list_flat),
	PREVIEW(R.string.tracks_layout_preview, R.drawable.ic_action_list_preview),
	CARDS(R.string.tracks_layout_cards, R.drawable.ic_action_list_cards);

	fun hasPreview(): Boolean = this != LIST

	fun next(): TracksListLayout = entries[(ordinal + 1) % entries.size]
}
