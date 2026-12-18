package net.osmand.plus.plugins.tides

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.base.BaseFullScreenFragment
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.transport.TransportLinesFragment
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection

/** Tide gauges screen of Configure map: the layer switch and whether the heights are written under the gauges. */
class TideGaugesFragment : BaseFullScreenFragment() {

	private lateinit var plugin: TidesPlugin

	override fun isUsedOnMap() = true

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		plugin = PluginsHelper.requirePlugin(TidesPlugin::class.java)
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		updateNightMode()
		val view = inflate(R.layout.fragment_tide_gauges, container, false)
		TransportLinesFragment.setupButton(view.findViewById(R.id.main_toggle), R.drawable.ic_action_tide_clock,
			getString(R.string.tide_gauges), plugin.isLayerEnabled(), false) {
			val enabled = !plugin.isLayerEnabled()
			requireMapActivity().let { plugin.setLayerShown(it, enabled) }
			updateScreenMode(view, enabled)
		}
		TransportLinesFragment.setupButton(view.findViewById(R.id.heights_toggle), R.drawable.ic_action_altitude_average,
			getString(R.string.tide_heights_on_map), plugin.isHeightsShown(), false) {
			requireMapActivity().let { plugin.setHeightsShown(it, !plugin.isHeightsShown()) }
		}
		updateScreenMode(view, plugin.isLayerEnabled())
		return view
	}

	private fun updateScreenMode(view: View, enabled: Boolean) {
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.empty_screen), !enabled)
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.normal_screen), enabled)
	}

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = super.getInsetTargets()
		collection.replace(InsetTarget.createBottomContainer(R.id.main_container).landscapeLeftSided(true))
		collection.removeType(InsetTarget.Type.ROOT_INSET)
		return collection
	}

	override fun getAnalyticsScreen() = "tide_gauges"

	companion object {
		private val TAG: String = TideGaugesFragment::class.java.simpleName

		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				manager.beginTransaction()
					.replace(R.id.content, TideGaugesFragment(), TAG)
					.commitAllowingStateLoss()
			}
		}
	}
}
