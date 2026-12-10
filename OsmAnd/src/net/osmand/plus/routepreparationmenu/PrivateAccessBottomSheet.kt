package net.osmand.plus.routepreparationmenu

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.dialogbutton.DialogButton

/**
 * Asked when the destination can only be reached over roads with private access.
 *
 * - "Allow for this trip" enables private roads in every profile that had them off; they are
 *   switched off again when the navigation stops (see MapActions.stopNavigationWithoutConfirm).
 * - "Always allow" enables private roads permanently in the routing profile of this trip.
 * - "Find detour" (and closing the sheet) keeps private roads off: the route goes over
 *   public roads to the nearest reachable point.
 */
class PrivateAccessBottomSheet : BaseMaterialBottomSheetWithHeader() {

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		super.onCreateView(inflater, container, savedInstanceState)

		mainView.findViewById<TextView>(R.id.title).setText(R.string.private_access_sheet_title)
		val itemsContainer = mainView.findViewById<LinearLayout>(R.id.itemsContainer)
		val content = inflate(R.layout.bottom_sheet_private_access_content, itemsContainer, false)
		itemsContainer.addView(content)

		content.findViewById<DialogButton>(R.id.allowForTripButton).setOnClickListener {
			allowForThisTrip()
			dismiss()
		}
		content.findViewById<DialogButton>(R.id.alwaysAllowButton).setOnClickListener {
			alwaysAllow()
			dismiss()
		}
		content.findViewById<DialogButton>(R.id.findDetourButton).setOnClickListener {
			dismiss()
		}
		return mainView
	}

	private fun getRoutingAppMode(): ApplicationMode {
		val key = arguments?.getString(APP_MODE_KEY)
		return ApplicationMode.valueOfStringKey(key, null) ?: osmandApp.routingHelper.appMode
	}

	private fun allowForThisTrip() {
		osmandSettings.setAllowPrivateAccessAllModes(true)
		osmandApp.routingHelper.onSettingsChanged(null, true)
	}

	private fun alwaysAllow() {
		val appMode = getRoutingAppMode()
		osmandSettings.getAllowPrivatePreference(appMode).setModeValue(appMode, true)
		// Not a temporary permission: keep it when the navigation stops.
		osmandSettings.FORCE_PRIVATE_ACCESS_ROUTING_ASKED.setModeValue(appMode, false)
		osmandApp.routingHelper.onSettingsChanged(null, true)
	}

	override fun isUsedOnMap(): Boolean = true

	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun shouldSkipCollapsed(): Boolean = true

	override fun shouldShowDragHandle(): Boolean = false

	companion object {
		private val TAG = PrivateAccessBottomSheet::class.java.simpleName
		private const val APP_MODE_KEY = "app_mode_key"

		@JvmStatic
		fun showInstance(manager: FragmentManager, appMode: ApplicationMode) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG, true)) {
				val fragment = PrivateAccessBottomSheet()
				fragment.arguments = Bundle().apply { putString(APP_MODE_KEY, appMode.stringKey) }
				fragment.show(manager, TAG)
			}
		}
	}
}
