package net.osmand.plus.mapcontextmenu.editors

import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.utils.AndroidUtils
import net.osmand.shared.gpx.primitives.PointCircle

class PointCircleRow(
	fragment: Fragment,
	private val view: View,
	circle: PointCircle,
	private val colorProvider: () -> Int,
	private val onCircleSelected: (PointCircle) -> Unit
) {

	private val app = fragment.requireActivity().application as OsmandApplication

	var circle: PointCircle = circle
		set(value) {
			field = value
			updateView()
		}

	init {
		// a folder editor can be open above a point editor, each of them needs its own result
		val resultKey = "point_circle_" + fragment.javaClass.simpleName
		val manager = fragment.parentFragmentManager
		manager.setFragmentResultListener(resultKey, fragment) { _, result ->
			this.circle = PointCircleBottomSheet.readCircle(result)
			onCircleSelected(this.circle)
		}
		view.setOnClickListener {
			PointCircleBottomSheet.showInstance(manager, resultKey, this.circle, colorProvider())
		}
		updateView()
	}

	fun updateView() {
		val icon = view.findViewById<ImageView>(R.id.circle_icon)
		icon.isVisible = circle.isVisible()
		icon.setImageDrawable(PointCircleDrawable(circle, colorProvider(), AndroidUtils.dpToPxF(app, 1f)))
		view.findViewById<TextView>(R.id.circle_value).text =
			if (circle.isVisible()) PointCircleRadius(app).format(circle.radius) else app.getString(R.string.shared_string_none)
	}
}
