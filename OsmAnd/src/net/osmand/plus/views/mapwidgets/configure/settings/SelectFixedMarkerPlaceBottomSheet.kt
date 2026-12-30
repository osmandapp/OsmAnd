package net.osmand.plus.views.mapwidgets.configure.settings

import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import net.osmand.data.FavouritePoint
import net.osmand.data.LatLon
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.dialogs.selectlocation.ILocationSelectionHandler
import net.osmand.plus.dialogs.selectlocation.SelectLocationController
import net.osmand.plus.dialogs.selectlocation.extractor.CenterMapLatLonExtractor
import net.osmand.plus.mapcontextmenu.other.SelectFavouriteBottomSheet
import net.osmand.plus.mapmarkers.MapMarker
import net.osmand.plus.routepreparationmenu.AddPointBottomSheetDialog
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment.QuickSearchTab
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment.QuickSearchType
import net.osmand.plus.settings.coordinates.CoordinateFormatFormatter
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.mapwidgets.widgetstates.FixedMarkerPlace

class SelectFixedMarkerPlaceBottomSheet : AddPointBottomSheetDialog() {

	override fun getTitle(): String = getString(R.string.choose_location)

	override fun createPointItems() {
		createSelectOnTheMapItem()
		createFavoritesScrollItem()
		createMarkersScrollItem()
	}

	override fun openSearch() {
		showSearch(QuickSearchTab.HISTORY)
	}

	override fun openAddressSearch() {
		showSearch(QuickSearchTab.ADDRESS)
	}

	private fun showSearch(tab: QuickSearchTab) {
		callMapActivity { activity ->
			QuickSearchDialogFragment.showInstance(activity, "", null, QuickSearchType.FIXED_MARKER, tab, null)
		}
	}

	override fun selectOnMap() {
		callMapActivity { activity ->
			SelectLocationController.showDialog(activity, CenterMapLatLonExtractor(), PlaceOnMapHandler())
		}
	}

	override fun onScrollItemClicked(mapActivity: MapActivity, item: Any): Boolean {
		when (item) {
			is FavouritePoint -> {
				setResult(mapActivity, FixedMarkerPlace(app, item))
				dismiss()
			}
			is MapMarker -> {
				setResult(mapActivity, LatLon(item.latitude, item.longitude), item.getName(mapActivity))
				dismiss()
			}
			FAVORITES -> {
				FavoritesList.showInstance(mapActivity.supportFragmentManager)
				dismiss()
			}
		}
		return true
	}

	class FavoritesList : SelectFavouriteBottomSheet() {

		override fun onFavouriteSelected(favourite: FavouritePoint) {
			setResult(requireActivity(), FixedMarkerPlace(app, favourite))
			dismiss()
		}

		companion object {
			fun showInstance(manager: FragmentManager) {
				if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
					FavoritesList().show(manager, TAG)
				}
			}
		}
	}

	private class PlaceOnMapHandler : ILocationSelectionHandler<LatLon> {

		override fun getCenterPointIcon(mapActivity: MapActivity): Any? = null

		override fun getCenterPointLabel(mapActivity: MapActivity): String? = null

		override fun onLocationSelected(mapActivity: MapActivity, location: LatLon) {
			setResult(mapActivity, location, null)
		}

		override fun onScreenClosed(mapActivity: MapActivity, selected: Boolean) {
		}

		override fun getDialogTitle(mapActivity: MapActivity): String =
			mapActivity.getString(R.string.shared_string_select_on_map)
	}

	companion object {
		private const val TAG = "SelectFixedMarkerPlaceBottomSheet"

		const val RESULT_KEY = "fixed_marker_place_result"
		const val PLACE_KEY = "place"

		@JvmStatic
		fun setResult(activity: FragmentActivity, latLon: LatLon, name: String?) {
			val app = activity.applicationContext as OsmandApplication
			val placeName = if (name.isNullOrBlank()) {
				CoordinateFormatFormatter.formatPrimary(app, latLon.latitude, latLon.longitude)
			} else {
				name
			}
			setResult(activity, FixedMarkerPlace(latLon.latitude, latLon.longitude, placeName))
		}

		private fun setResult(activity: FragmentActivity, place: FixedMarkerPlace) {
			val result = Bundle()
			result.putString(PLACE_KEY, place.toJson())
			activity.supportFragmentManager.setFragmentResult(RESULT_KEY, result)
		}

		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				SelectFixedMarkerPlaceBottomSheet().show(manager, TAG)
			}
		}
	}
}
