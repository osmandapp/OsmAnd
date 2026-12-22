package net.osmand.plus.mapcontextmenu

import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.card.MaterialCardView
import net.osmand.data.PointDescription
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.mapcontextmenu.other.ShareMenu
import net.osmand.plus.settings.coordinates.CoordinateFormatFormatter
import net.osmand.plus.settings.coordinates.FormattedCoordinate
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.ui.SegmentedList
import net.osmand.plus.widgets.ui.SettingRow
import net.osmand.util.TextDirectionUtil

class CoordinatesBottomSheet : BaseMaterialBottomSheetWithHeader() {

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<MaterialCardView>(R.id.bottomSheetCard)
			.setCardBackgroundColor(AndroidUtils.getColorFromAttr(inflater.context, R.attr.colorSurface))
		mainView.findViewById<TextView>(R.id.title).setText(R.string.coordinates)

		val latitude = requireArguments().getDouble(ARG_LATITUDE)
		val longitude = requireArguments().getDouble(ARG_LONGITUDE)
		val itemsContainer = mainView.findViewById<LinearLayout>(R.id.itemsContainer)
		for (coordinate in PointDescription.getAllLocationData(requireMapActivity(), latitude, longitude)) {
			val view = inflater.inflate(R.layout.item_ui_setting_row, itemsContainer, false)
			bindRow(SettingRow(view), coordinate)
			itemsContainer.addView(view)
		}
		SegmentedList.apply(itemsContainer)
		return mainView
	}

	private fun bindRow(row: SettingRow, coordinate: FormattedCoordinate) {
		row.setIcon(null)
		row.setTitle(getFormatName(coordinate))
		row.setSubtitle(coordinate.text)
		if (TextDirectionUtil.clearDirectionMarks(coordinate.text) == CoordinateFormatFormatter.UNAVAILABLE_PLACEHOLDER) {
			row.setRowEnabled(false)
		} else {
			row.setOnClickListener { copyToClipboard(coordinate.text) }
		}
	}

	private fun getFormatName(coordinate: FormattedCoordinate): String {
		val format = coordinate.format
		val epsgCode = format.epsgCode
		return if (epsgCode != null && format.isResolved) {
			getString(R.string.ltr_or_rtl_combine_via_bold_point, format.title, "EPSG:$epsgCode")
		} else {
			format.title
		}
	}

	private fun copyToClipboard(text: String) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
			ShareMenu.copyToClipboardWithToast(requireContext(), text, false)
		} else {
			ShareMenu.copyToClipboard(requireContext(), text)
		}
	}

	override fun isUsedOnMap(): Boolean = true

	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun shouldSkipCollapsed(): Boolean = true

	companion object {
		private val TAG = CoordinatesBottomSheet::class.java.simpleName

		private const val ARG_LATITUDE = "latitude"
		private const val ARG_LONGITUDE = "longitude"

		@JvmStatic
		fun showInstance(manager: FragmentManager, latitude: Double, longitude: Double) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = CoordinatesBottomSheet()
				fragment.arguments = Bundle().apply {
					putDouble(ARG_LATITUDE, latitude)
					putDouble(ARG_LONGITUDE, longitude)
				}
				fragment.show(manager, TAG)
			}
		}
	}
}
