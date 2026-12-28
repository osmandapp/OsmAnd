package net.osmand.plus.configmap

import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.settings.fragments.profileappearance.IconScale
import net.osmand.plus.settings.fragments.profileappearance.IconScaleCard
import net.osmand.plus.utils.AndroidUtils

class MapIconSizeFragment : ConfigureMapOptionFragment() {

	private var originalScale: Float? = null
	private lateinit var card: IconScaleCard

	private val savedScale: Float?
		get() = if (settings.ICON_SCALE.isSet) settings.ICON_SCALE.get() else null

	private val iconScale: IconScale
		get() = IconScale(savedScale, settings.TEXT_SCALE.get())

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		originalScale = if (savedInstanceState != null) {
			savedInstanceState.getFloat(ORIGINAL_SCALE_KEY).takeIf { it > 0 }
		} else {
			savedScale
		}
		val activity = requireMapActivity()
		activity.onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() {
				activity.supportFragmentManager.popBackStack()
				activity.dashboard.setDashboardVisibility(true, DashboardType.CONFIGURE_MAP, false)
			}
		})
	}

	override fun onDestroy() {
		if (activity?.isChangingConfigurations != true && savedScale != originalScale) {
			saveScale(originalScale)
		}
		super.onDestroy()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putFloat(ORIGINAL_SCALE_KEY, originalScale ?: 0f)
	}

	override fun getToolbarTitle(): String = getString(R.string.icon_size)

	override fun setupMainContent(container: ViewGroup) {
		card = IconScaleCard(requireMapActivity(), iconScale) {
			saveScale(it.ownScale)
			updateApplyButton(savedScale != originalScale)
		}
		container.addView(card.build())
		updateApplyButton(savedScale != originalScale)
	}

	private fun saveScale(scale: Float?) {
		if (scale != null) {
			settings.ICON_SCALE.set(scale)
		} else {
			settings.ICON_SCALE.resetToDefault()
		}
		mapActivity?.refreshMapComplete()
	}

	override fun resetToDefault() {
		saveScale(null)
		card.setIconScale(iconScale)
		updateApplyButton(savedScale != originalScale)
	}

	override fun applyChanges() {
		originalScale = savedScale
	}

	override fun getAnalyticsScreen(): String = "map_icon_size"

	companion object {

		private const val ORIGINAL_SCALE_KEY = "original_scale"

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, MapIconSizeFragment(), TAG)
					.addToBackStack(null)
					.commitAllowingStateLoss()
			}
		}
	}
}
