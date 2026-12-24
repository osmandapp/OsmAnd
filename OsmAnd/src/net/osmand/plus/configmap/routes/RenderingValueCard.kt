package net.osmand.plus.configmap.routes

import android.view.View
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.widgets.popup.PopUpMenu
import net.osmand.plus.widgets.popup.PopUpMenuDisplayData
import net.osmand.plus.widgets.popup.PopUpMenuItem
import net.osmand.plus.widgets.popup.PopUpMenuWidthMode

class RenderingValueCard(
	activity: MapActivity,
	private val attrName: String,
	private val values: List<String>,
	private val onValueSelected: (String) -> Unit
) : MapBaseCard(activity) {

	override fun getCardLayoutId(): Int = R.layout.rendering_value_card

	override fun updateContent() {
		val value = settings.getCustomRenderProperty(attrName).get()
		val color = ColorUtilities.getAppModeColor(app, nightMode)
		view.findViewById<TextView>(R.id.selected_value).apply {
			text = AndroidUtils.getRenderingStringPropertyValue(app, value)
			setTextColor(color)
		}
		view.findViewById<TextView>(R.id.description).text =
			AndroidUtils.getRenderingStringPropertyDescription(app, value)
		view.findViewById<View>(R.id.selector).setOnClickListener {
			showMenu(view.findViewById(R.id.selected_value), value, color)
		}
	}

	private fun showMenu(anchor: View, selected: String, color: Int) {
		val items = values.map { value ->
			PopUpMenuItem.Builder(app)
				.setTitle(AndroidUtils.getRenderingStringPropertyValue(app, value))
				.setSelected(value == selected)
				.showCompoundBtn(color)
				.setOnClickListener {
					onValueSelected(value)
					notifyCardPressed()
				}
				.create()
		}
		val data = PopUpMenuDisplayData()
		data.anchorView = anchor
		data.menuItems = items
		data.nightMode = nightMode
		data.widthMode = PopUpMenuWidthMode.STANDARD
		PopUpMenu.show(data)
	}
}
