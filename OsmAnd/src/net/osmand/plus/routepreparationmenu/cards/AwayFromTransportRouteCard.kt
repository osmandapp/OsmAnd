package net.osmand.plus.routepreparationmenu.cards

import android.view.View
import android.widget.TextView
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.utils.AndroidUtils

class AwayFromTransportRouteCard(mapActivity: MapActivity) : MapBaseCard(mapActivity) {

	override fun getCardLayoutId() = R.layout.transport_away_from_route_card

	override fun updateContent() {
		if (!isTransparentBackground) {
			view.setBackgroundResource(AndroidUtils.resolveAttribute(view.context, R.attr.card_and_list_background_basic))
		}
		view.findViewById<TextView>(R.id.title).text = app.getString(R.string.ltr_or_rtl_combine_via_bold_point,
			app.getString(R.string.shared_string_my_location), app.getString(R.string.away_from_transport_route))
		view.findViewById<View>(R.id.recalculate_button).setOnClickListener { notifyButtonPressed(0) }
	}
}
