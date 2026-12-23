package net.osmand.plus.gallery.ui.holders

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.gallery.model.GalleryItem
import net.osmand.plus.utils.ColorUtilities

class UnattachedMediaHolder(itemView: View, private val app: OsmandApplication, onClick: () -> Unit) : RecyclerView.ViewHolder(itemView) {

	init {
		itemView.setOnClickListener { onClick() }
	}

	fun bind(item: GalleryItem.UnattachedMedia, nightMode: Boolean) {
		val iconColor = ColorUtilities.getDefaultIconColor(app, nightMode)
		itemView.findViewById<ImageView>(R.id.icon).setImageDrawable(app.uiUtilities.getPaintedIcon(R.drawable.ic_action_attachment_remove, iconColor))
		itemView.findViewById<ImageView>(R.id.arrow).setImageDrawable(app.uiUtilities.getPaintedIcon(R.drawable.ic_arrow_right_16, iconColor))
		itemView.findViewById<TextView>(R.id.title).setTextColor(ColorUtilities.getPrimaryTextColor(app, nightMode))
		itemView.findViewById<TextView>(R.id.description).apply {
			text = item.text
			setTextColor(ColorUtilities.getSecondaryTextColor(app, nightMode))
		}
	}
}
