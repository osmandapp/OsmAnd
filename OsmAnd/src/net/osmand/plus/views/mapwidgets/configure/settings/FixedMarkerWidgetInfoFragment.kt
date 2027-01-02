package net.osmand.plus.views.mapwidgets.configure.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import net.osmand.plus.R
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.UiUtilities
import net.osmand.plus.views.mapwidgets.widgetstates.FixedMarkerPlace
import net.osmand.plus.views.mapwidgets.widgetstates.FixedMarkerWidgetState
import net.osmand.plus.widgets.alert.AlertDialogData
import net.osmand.plus.widgets.alert.AlertDialogExtra
import net.osmand.plus.widgets.alert.CustomAlert
import net.osmand.plus.widgets.dialogbutton.DialogButton

class FixedMarkerWidgetInfoFragment : BaseResizableWidgetSettingFragment() {

	private lateinit var state: FixedMarkerWidgetState
	private lateinit var itemsContainer: LinearLayout

	private var place: FixedMarkerPlace? = null
	private var name = ""
	private var showOnlyName = false
	private var placeRequested = false
	private var detachedViewState: Bundle? = null

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		parentFragmentManager.setFragmentResultListener(SelectFixedMarkerPlaceBottomSheet.RESULT_KEY, this) { _, result ->
			place = FixedMarkerPlace.fromJson(result.getString(SelectFixedMarkerPlaceBottomSheet.PLACE_KEY))
			name = ""
			updateContent()
		}
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		return super.onCreateView(inflater, container, savedInstanceState ?: detachedViewState)
	}

	override fun onDestroyView() {
		if (widgetInfo != null) {
			detachedViewState = Bundle().also { onSaveInstanceState(it) }
		}
		super.onDestroyView()
	}

	override fun initParams(bundle: Bundle) {
		super.initParams(bundle)
		val widgetState = widgetInfo?.widgetState as? FixedMarkerWidgetState ?: return
		state = widgetState
		if (bundle.containsKey(SHOW_ONLY_NAME_KEY)) {
			place = FixedMarkerPlace.fromJson(bundle.getString(PLACE_KEY))
			name = bundle.getString(NAME_KEY, "")
			showOnlyName = bundle.getBoolean(SHOW_ONLY_NAME_KEY)
			placeRequested = bundle.getBoolean(PLACE_REQUESTED_KEY)
		} else {
			place = state.getPlace(appMode)
			name = state.namePref.getModeValue(appMode)
			showOnlyName = state.showOnlyNamePref.getModeValue(appMode)
		}
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(PLACE_KEY, place?.toJson())
		outState.putString(NAME_KEY, name)
		outState.putBoolean(SHOW_ONLY_NAME_KEY, showOnlyName)
		outState.putBoolean(PLACE_REQUESTED_KEY, placeRequested)
	}

	override fun setupMainContent(container: ViewGroup) {
		inflate(R.layout.map_marker_side_widget_settings_fragment, container)
		itemsContainer = container.findViewById(R.id.items_container)
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		if (widgetInfo == null) {
			return
		}
		updateContent()
		if (place == null && !placeRequested) {
			placeRequested = true
			selectPlace()
		}
	}

	private fun updateContent() {
		itemsContainer.removeAllViews()
		val place = place
		val placeView = addItem(R.drawable.ic_action_marker_dark, R.string.shared_string_location, getPlaceSummary(place), place != null) {
			selectPlace()
		}
		if (place != null) {
			if (isFavoriteDeleted(place)) {
				val errorColor = ColorUtilities.getColor(app, R.color.color_invalid)
				placeView.findViewById<TextView>(R.id.description).setTextColor(errorColor)
			}
			addItem(R.drawable.ic_action_name_field, R.string.shared_string_name, name.ifEmpty { place.name }, true) {
				showNameDialog(place)
			}
			addShowOnlyNameItem()
		}
		view.findViewById<DialogButton>(R.id.dismiss_button).isEnabled = place != null
	}

	private fun getPlaceSummary(place: FixedMarkerPlace?): String = when {
		place == null -> getString(R.string.shared_string_not_selected)
		isFavoriteDeleted(place) -> join(place.name, getString(R.string.fixed_marker_favorite_deleted))
		place.favoriteKey != null -> join(place.name, getString(R.string.shared_string_favorite))
		else -> place.name
	}

	private fun join(first: String, second: String) =
		getString(R.string.ltr_or_rtl_combine_via_bold_point, first, second)

	private fun isFavoriteDeleted(place: FixedMarkerPlace) = place.favoriteKey != null
			&& app.favoritesHelper.isFavoritesLoaded && place.findFavorite(app) == null

	private fun addShowOnlyNameItem() {
		val itemView = addItem(
			R.drawable.ic_action_hide, R.string.fixed_marker_show_only_name,
			getString(R.string.fixed_marker_show_only_name_desc), false
		) { view ->
			showOnlyName = !showOnlyName
			view.findViewById<SwitchCompat>(R.id.compound_button).isChecked = showOnlyName
		}
		val toggle = itemView.findViewById<SwitchCompat>(R.id.compound_button)
		toggle.isClickable = false
		toggle.isFocusable = false
		toggle.isChecked = showOnlyName
		UiUtilities.setupCompoundButton(nightMode, appMode.getProfileColor(nightMode), toggle)
		AndroidUiHelper.updateVisibility(toggle, true)
	}

	private fun addItem(iconId: Int, titleId: Int, summary: String, showDivider: Boolean, onClick: (View) -> Unit): View {
		val profileColor = appMode.getProfileColor(nightMode)
		val itemView = inflate(R.layout.configure_screen_list_item, itemsContainer, false)
		itemView.findViewById<ImageView>(R.id.icon).setImageDrawable(getPaintedIcon(iconId, profileColor))
		itemView.findViewById<TextView>(R.id.title).setText(titleId)

		val description = itemView.findViewById<TextView>(R.id.description)
		description.text = summary
		AndroidUiHelper.updateVisibility(description, true)
		AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.short_divider), showDivider)

		val button = itemView.findViewById<View>(R.id.button_container)
		AndroidUtils.setBackground(button, UiUtilities.getColoredSelectableDrawable(app, profileColor, 0.3f))
		button.setOnClickListener(onClick)
		itemsContainer.addView(itemView)
		return itemView
	}

	private fun selectPlace() {
		SelectFixedMarkerPlaceBottomSheet.showInstance(parentFragmentManager)
	}

	private fun showNameDialog(place: FixedMarkerPlace) {
		val activity = activity ?: return
		val dialogData = AlertDialogData(activity, nightMode)
			.setTitle(R.string.shared_string_name)
			.setControlsColor(ColorUtilities.getActiveColor(app, nightMode))
			.setNegativeButton(R.string.shared_string_cancel, null)
		dialogData.setPositiveButton(R.string.shared_string_apply) { _, _ ->
			val editText = dialogData.getExtra(AlertDialogExtra.EDIT_TEXT)
			if (editText is EditText) {
				val newName = editText.text.toString().trim()
				name = if (newName == place.name) "" else newName
				updateContent()
			}
		}
		CustomAlert.showInput(dialogData, activity, name.ifEmpty { place.name }, getString(R.string.fixed_marker_name_caption))
	}

	override fun applySettings() {
		state.placePref.setModeValue(appMode, place?.toJson() ?: "")
		state.namePref.setModeValue(appMode, name)
		state.showOnlyNamePref.setModeValue(appMode, showOnlyName)
		super.applySettings()
	}

	companion object {
		private const val PLACE_KEY = "fixed_marker_place"
		private const val NAME_KEY = "fixed_marker_name"
		private const val SHOW_ONLY_NAME_KEY = "fixed_marker_show_only_name"
		private const val PLACE_REQUESTED_KEY = "fixed_marker_place_requested"
	}
}
