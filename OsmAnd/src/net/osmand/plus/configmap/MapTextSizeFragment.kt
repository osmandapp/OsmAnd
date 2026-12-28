package net.osmand.plus.configmap

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.core.view.isVisible
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.settings.fragments.profileappearance.IconScale
import net.osmand.plus.settings.fragments.profileappearance.IconScaleCard
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.UiUtilities

class MapTextSizeFragment : ConfigureMapOptionFragment() {

	private var originalTextScale: Float? = null
	private var originalIconScale: Float? = null
	private lateinit var textCard: IconScaleCard
	private var iconCard: IconScaleCard? = null
	private var iconCardView: View? = null
	private var syncSwitch: CompoundButton? = null

	private val synced: Boolean
		get() = !settings.ICON_SCALE.isSet

	private val textScale: IconScale
		get() = IconScale.forMap(settings.TEXT_SCALE.get())

	private val iconScale: IconScale
		get() = if (synced) textScale else IconScale.forMap(settings.ICON_SCALE.get())

	private val textCardTitleId: Int
		get() = if (synced && app.useOpenGlRenderer()) R.string.map_text_and_icons else R.string.rendering_attr_hideText_name

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (savedInstanceState != null) {
			originalTextScale = savedInstanceState.getFloat(ORIGINAL_TEXT_SCALE_KEY).takeIf { it > 0 }
			originalIconScale = savedInstanceState.getFloat(ORIGINAL_ICON_SCALE_KEY).takeIf { it > 0 }
		} else {
			originalTextScale = getSavedScale(settings.TEXT_SCALE)
			originalIconScale = getSavedScale(settings.ICON_SCALE)
		}
		val activity = requireMapActivity()
		activity.onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() {
				restoreOriginalScales()
				activity.supportFragmentManager.popBackStack()
				activity.dashboard.setDashboardVisibility(true, DashboardType.CONFIGURE_MAP, false)
			}
		})
	}

	override fun onDestroy() {
		if (activity?.isChangingConfigurations != true) {
			restoreOriginalScales()
		}
		super.onDestroy()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putFloat(ORIGINAL_TEXT_SCALE_KEY, originalTextScale ?: 0f)
		outState.putFloat(ORIGINAL_ICON_SCALE_KEY, originalIconScale ?: 0f)
	}

	override fun getToolbarTitle(): String = getString(R.string.text_size)

	override fun setupMainContent(container: ViewGroup) {
		val activity = requireMapActivity()
		val content = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
		textCard = IconScaleCard(activity, textScale, textCardTitleId) {
			saveScale(settings.TEXT_SCALE, it.scale)
			onScalesChanged()
		}
		content.addView(textCard.build())
		if (app.useOpenGlRenderer()) {
			val card = IconScaleCard(activity, iconScale, R.string.map_icons_size) {
				saveScale(settings.ICON_SCALE, it.scale)
				onScalesChanged()
			}
			iconCard = card
			val cardView = card.build()
			cardView.isVisible = !synced
			iconCardView = cardView
			content.addView(cardView)
			content.addView(createSyncRow(content))
		}
		container.addView(NestedScrollView(activity).apply { addView(content) })
		updateApplyButton(hasChanges())
	}

	private fun createSyncRow(container: ViewGroup): View {
		val row = inflate(R.layout.bottom_sheet_item_with_switch_no_icon, container, false)
		row.findViewById<TextView>(R.id.title).setText(R.string.map_icons_same_size_as_text)
		val button = row.findViewById<CompoundButton>(R.id.compound_button)
		UiUtilities.setupCompoundButton(nightMode, ColorUtilities.getActiveColor(app, nightMode), button)
		button.isChecked = synced
		syncSwitch = button
		row.setOnClickListener {
			saveScale(settings.ICON_SCALE, if (synced) settings.TEXT_SCALE.get() else null)
			onScalesChanged()
		}
		return row
	}

	private fun onScalesChanged() {
		textCard.setTitle(textCardTitleId)
		textCard.setIconScale(textScale)
		iconCard?.setIconScale(iconScale)
		iconCardView?.isVisible = !synced
		syncSwitch?.isChecked = synced
		updateApplyButton(hasChanges())
		mapActivity?.refreshMapComplete()
	}

	private fun hasChanges(): Boolean =
		getSavedScale(settings.TEXT_SCALE) != originalTextScale || getSavedScale(settings.ICON_SCALE) != originalIconScale

	private fun getSavedScale(preference: CommonPreference<Float>): Float? =
		if (preference.isSet) preference.get() else null

	private fun saveScale(preference: CommonPreference<Float>, scale: Float?) {
		if (scale != null) {
			preference.set(scale)
		} else {
			preference.resetToDefault()
		}
	}

	private fun restoreOriginalScales() {
		if (hasChanges()) {
			saveScale(settings.TEXT_SCALE, originalTextScale)
			saveScale(settings.ICON_SCALE, originalIconScale)
			mapActivity?.refreshMapComplete()
		}
	}

	override fun resetToDefault() {
		saveScale(settings.TEXT_SCALE, null)
		saveScale(settings.ICON_SCALE, null)
		onScalesChanged()
	}

	override fun applyChanges() {
		originalTextScale = getSavedScale(settings.TEXT_SCALE)
		originalIconScale = getSavedScale(settings.ICON_SCALE)
	}

	override fun getAnalyticsScreen(): String = "map_text_size"

	companion object {

		private const val ORIGINAL_TEXT_SCALE_KEY = "original_text_scale"
		private const val ORIGINAL_ICON_SCALE_KEY = "original_icon_scale"

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, MapTextSizeFragment(), TAG)
					.addToBackStack(null)
					.commitAllowingStateLoss()
			}
		}
	}
}
