package net.osmand.plus.plugins.osmedit.fragments.holders

import android.text.InputFilter
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.PopupWindow
import androidx.appcompat.widget.TooltipCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.RecyclerView
import net.osmand.osm.edit.OSMSettings.OSMTagKey
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.osmedit.dialogs.BasicInfoListener
import net.osmand.plus.plugins.osmedit.dialogs.BasicInfoView
import net.osmand.plus.plugins.osmedit.helpers.StreetCandidate
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.OsmAndFormatter
import net.osmand.plus.widgets.popup.PopUpMenu
import net.osmand.plus.widgets.popup.PopUpMenuDisplayData
import net.osmand.plus.widgets.popup.PopUpMenuItem
import java.util.function.Consumer

class BasicInfoHolder(
	itemView: View,
	private val app: OsmandApplication,
	private val nightMode: Boolean
) : RecyclerView.ViewHolder(itemView), BasicInfoView {

	private val street: EditText = itemView.findViewById(R.id.streetEditText)
	private val lookupButton: ImageButton = itemView.findViewById(R.id.streetFromMapButton)
	private val lookupProgress: View = itemView.findViewById(R.id.streetFromMapProgress)
	private val fields = mapOf(
		OSMTagKey.ADDR_STREET.value to street,
		OSMTagKey.ADDR_HOUSE_NUMBER.value to itemView.findViewById<EditText>(R.id.houseNumberEditText),
		OSMTagKey.PHONE.value to itemView.findViewById<EditText>(R.id.phoneEditText),
		OSMTagKey.WEBSITE.value to itemView.findViewById<EditText>(R.id.webSiteEditText),
		OSMTagKey.DESCRIPTION.value to itemView.findViewById<EditText>(R.id.descriptionEditText)
	)
	private var listener: BasicInfoListener? = null
	private var rendering = false
	private var menu: PopupWindow? = null

	init {
		for ((tag, field) in fields) {
			AndroidUtils.setTextHorizontalGravity(field, Gravity.START)
			field.doAfterTextChanged { text ->
				if (!rendering) {
					listener?.onFieldChanged(tag, text?.toString().orEmpty())
				}
			}
		}
		lookupButton.setOnClickListener { listener?.onLookupRequested() }
	}

	fun bindView(tags: Map<String, String>, lengthLimit: Array<InputFilter>, listener: BasicInfoListener) {
		this.listener = listener
		fields.values.forEach { it.filters = lengthLimit }
		renderFields(tags)
	}

	override fun renderFields(tags: Map<String, String>) {
		rendering = true
		try {
			for ((tag, field) in fields) {
				val value = tags[tag].orEmpty()
				if (!TextUtils.equals(field.text, value)) {
					field.setText(value)
					field.setSelection(field.length())
				}
			}
		} finally {
			rendering = false
		}
	}

	override fun renderLookup(loading: Boolean, includeHouseNumber: Boolean) {
		lookupButton.isEnabled = !loading
		lookupButton.imageAlpha = if (loading) 0 else 255
		lookupProgress.isVisible = loading
		val label = when {
			loading -> R.string.searching_address
			includeHouseNumber -> R.string.street_name_and_number_from_map
			else -> R.string.street_name_from_map
		}
		lookupButton.contentDescription = itemView.context.getString(label)
		TooltipCompat.setTooltipText(lookupButton, lookupButton.contentDescription)
	}

	override fun showCandidates(candidates: List<StreetCandidate>, onSelected: Consumer<StreetCandidate>) {
		dismissCandidates()
		if (!street.isAttachedToWindow) {
			return
		}
		val displayData = PopUpMenuDisplayData().apply {
			anchorView = street
			nightMode = this@BasicInfoHolder.nightMode
			itemTitleMaxLines = Int.MAX_VALUE
			menuItems = candidates.map { candidate ->
				val title = candidate.houseNumber?.let { number ->
					itemView.context.getString(R.string.ltr_or_rtl_combine_via_comma, candidate.name, number)
				} ?: candidate.name
				PopUpMenuItem.Builder(itemView.context)
					.setTitle(title)
					.setTrailingText(OsmAndFormatter.getFormattedDistance(candidate.distanceMeters.toFloat(), app))
					.setOnClickListener { onSelected.accept(candidate) }
					.create()
			}
		}
		menu = PopUpMenu.showAndGet(displayData)
		menu?.setOnDismissListener { menu = null }
	}

	override fun dismissCandidates() {
		menu?.dismiss()
		menu = null
	}

	fun unbind() {
		dismissCandidates()
		listener = null
	}
}
