package net.osmand.plus.plugins.audionotes

import android.graphics.drawable.Drawable
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.gallery.library.MediaLibraryEntry
import net.osmand.plus.mapcontextmenu.MenuBuilder
import net.osmand.plus.mapcontextmenu.MenuController
import net.osmand.shared.media.domain.MediaType

/** A media pin in the "What's here" list: named by its file, not by the street address. */
class MediaEntryMenuController(
	mapActivity: MapActivity,
	pointDescription: PointDescription,
	private var entry: MediaLibraryEntry
) : MenuController(MenuBuilder(mapActivity), pointDescription, mapActivity) {

	override fun setObject(`object`: Any?) {
		if (`object` is MediaLibraryEntry) entry = `object`
	}

	override fun getObject(): Any = entry

	override fun getNameStr(): String = entry.title

	override fun getCommonTypeStr(): String = mapActivity?.getString(R.string.shared_string_media).orEmpty()

	override fun getRightIcon(): Drawable? = getIcon(when (entry.type) {
		MediaType.PHOTO -> R.drawable.ic_action_photo_dark
		MediaType.AUDIO -> R.drawable.ic_action_micro_dark
		else -> R.drawable.ic_action_video_dark
	}, R.color.audio_video_icon_color)
}
