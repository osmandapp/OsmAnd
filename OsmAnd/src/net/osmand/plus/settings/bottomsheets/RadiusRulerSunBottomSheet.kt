package net.osmand.plus.settings.bottomsheets

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioButton
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.RadiusRulerSunMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.UiUtilities

/** Sun position of the radius ruler: off, only the sun, or its whole way of the day. */
class RadiusRulerSunBottomSheet : BaseMaterialBottomSheetWithHeader() {

	private lateinit var targetAppMode: ApplicationMode

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		targetAppMode = ApplicationMode.valueOfStringKey(arguments?.getString(ARG_APP_MODE_KEY), currentAppMode)
			?: currentAppMode
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<TextView>(R.id.title).setText(R.string.map_widget_sun_position)
		val items = mainView.findViewById<ViewGroup>(R.id.itemsContainer)
		val selected = osmandSettings.RADIUS_RULER_SUN_MODE.getModeValue(targetAppMode)
		for (mode in RadiusRulerSunMode.entries) {
			items.addView(createRow(items, mode, mode == selected))
		}
		return mainView
	}

	private fun createRow(parent: ViewGroup, mode: RadiusRulerSunMode, selected: Boolean): View {
		val row = inflate(R.layout.coordinate_format_selector_item, parent, false)
		row.findViewById<TextView>(R.id.title).setText(mode.titleId)
		val description = row.findViewById<TextView>(R.id.description)
		description.isVisible = mode.descriptionId != null
		mode.descriptionId?.let {
			description.setText(it)
			val padding = resources.getDimensionPixelSize(R.dimen.content_padding_half)
			row.findViewById<View>(R.id.textContent).setPadding(0, padding, 0, padding)
			row.findViewById<View>(R.id.itemContainer).minimumHeight = AndroidUtils.dpToPx(app, 64f)
		}
		val button = row.findViewById<RadioButton>(R.id.compound_button)
		button.isChecked = selected
		UiUtilities.setupCompoundButton(nightMode, targetAppMode.getProfileColor(nightMode), button)
		row.setOnClickListener {
			osmandSettings.RADIUS_RULER_SUN_MODE.setModeValue(targetAppMode, mode)
			app.osmandMap.mapView.refreshMap()
			parentFragmentManager.setFragmentResult(RESULT_KEY, Bundle.EMPTY)
			dismiss()
		}
		return row
	}

	companion object {
		val TAG: String = RadiusRulerSunBottomSheet::class.java.simpleName
		const val RESULT_KEY = "radius_ruler_sun_mode_result"

		private const val ARG_APP_MODE_KEY = "app_mode_key"

		fun showInstance(manager: FragmentManager, appMode: ApplicationMode) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = RadiusRulerSunBottomSheet()
				fragment.arguments = Bundle().apply { putString(ARG_APP_MODE_KEY, appMode.stringKey) }
				fragment.show(manager, TAG)
			}
		}
	}
}
