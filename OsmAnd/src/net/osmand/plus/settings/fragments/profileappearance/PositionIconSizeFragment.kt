package net.osmand.plus.settings.fragments.profileappearance

import android.os.Bundle
import android.view.ViewGroup
import androidx.fragment.app.FragmentManager
import net.osmand.Location
import net.osmand.plus.R
import net.osmand.plus.configmap.ConfigureMapOptionFragment
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.views.layers.PositionIconPreview

class PositionIconSizeFragment : ConfigureMapOptionFragment() {

	private var controller: ProfileAppearanceController? = null
	private var navigation = false
	private var size: Float? = null
	private var previewLocation: Location? = null
	private lateinit var card: IconScaleCard

	private val iconScale: IconScale
		get() = IconScale(size, controller!!.inheritedIconSize, R.string.icon_size_as_map_icons)

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		navigation = requireArguments().getBoolean(NAVIGATION_KEY)
		controller = ProfileAppearanceController.getExistingInstance(app)
		if (controller == null) {
			parentFragmentManager.popBackStack()
			return
		}
		size = if (savedInstanceState != null) {
			savedInstanceState.getFloat(SIZE_KEY).takeIf { it > 0 }
		} else {
			controller?.getIconSize(navigation)
		}
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putFloat(SIZE_KEY, size ?: 0f)
	}

	override fun getToolbarTitle(): String = getString(R.string.icon_size)

	override fun setupMainContent(container: ViewGroup) {
		if (controller == null) {
			return
		}
		card = IconScaleCard(requireMapActivity(), iconScale) { onSizeChanged(it.ownScale) }
		container.addView(card.build())
	}

	private fun onSizeChanged(size: Float?) {
		this.size = size
		updateApplyButton(size != controller?.getIconSize(navigation))
		showPreview()
	}

	override fun resetToDefault() {
		onSizeChanged(null)
		card.setIconScale(iconScale)
	}

	override fun applyChanges() {
		controller?.setIconSize(navigation, size)
	}

	override fun onResume() {
		super.onResume()
		if (controller != null) {
			updateApplyButton(size != controller?.getIconSize(navigation))
			showPreview()
		}
	}

	override fun onPause() {
		super.onPause()
		app.osmandMap.mapLayers.locationLayer.setPreview(null)
	}

	private fun showPreview() {
		val controller = controller ?: return
		val location = previewLocation ?: createPreviewLocation().also { previewLocation = it }
		app.osmandMap.mapLayers.locationLayer.setPreview(
			PositionIconPreview(
				controller.getPositionIcon(navigation),
				controller.getActualColor(nightMode),
				iconScale.scale,
				navigation,
				location
			)
		)
	}

	private fun createPreviewLocation(): Location {
		val mapView = app.osmandMap.mapView
		val tileBox = mapView.currentRotatedTileBox
		val portrait = AndroidUiHelper.isPortrait(requireMapActivity())
		val x = tileBox.pixWidth * if (portrait) 0.5f else 0.7f
		val y = tileBox.pixHeight * if (portrait) 0.4f else 0.5f
		val latLon = NativeUtilities.getLatLonFromElevatedPixel(mapView.mapRenderer, tileBox, x, y)
		return Location("", latLon.latitude, latLon.longitude).apply {
			if (navigation) {
				bearing = -tileBox.rotate
			}
		}
	}

	override fun getAnalyticsScreen(): String = "position_icon_size"

	companion object {

		private const val NAVIGATION_KEY = "navigation"
		private const val SIZE_KEY = "size"

		@JvmStatic
		fun showInstance(manager: FragmentManager, navigation: Boolean) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = PositionIconSizeFragment()
				fragment.arguments = Bundle().apply { putBoolean(NAVIGATION_KEY, navigation) }
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, fragment, TAG)
					.addToBackStack(null)
					.commitAllowingStateLoss()
			}
		}
	}
}
