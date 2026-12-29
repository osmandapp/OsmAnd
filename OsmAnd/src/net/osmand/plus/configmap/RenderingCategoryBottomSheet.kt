package net.osmand.plus.configmap

import android.os.Bundle
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.configmap.ConfigureMapUtils.STREET_LIGHTING
import net.osmand.plus.configmap.ConfigureMapUtils.STREET_LIGHTING_NIGHT
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.ui.SettingRow
import net.osmand.render.RenderingRuleProperty

class RenderingCategoryBottomSheet : MapChoiceBottomSheet() {

	private val rows = LinkedHashMap<String, SettingRow>()
	private val properties: List<RenderingRuleProperty> by lazy {
		val category = requireArguments().getString(CATEGORY_KEY)
		ConfigureMapUtils.getCustomRules(osmandApp).filter { it.category == category && it.isBoolean }
	}

	override fun getTitle(): String = getString(requireArguments().getInt(TITLE_ID_KEY))

	override fun getPreferences(): List<OsmandPreference<*>> = properties.map { getPreference(it.attrName) }

	override fun createChoiceRows() {
		rows.clear()
		for (property in properties) {
			val row = SettingRow(addRow(R.layout.item_ui_setting_row))
			row.setIcon(null)
			row.setTitle(AndroidUtils.getRenderingStringPropertyName(osmandApp, property.attrName, property.name))
			row.setOnClickListener {
				val preference = getPreference(property.attrName)
				preview { preference.set(!preference.get()) }
			}
			rows[property.attrName] = row
		}
	}

	override fun bindRows() {
		rows.forEach { (attrName, row) -> row.setChecked(getPreference(attrName).get()) }
		rows[STREET_LIGHTING_NIGHT]?.view?.isVisible = getPreference(STREET_LIGHTING).get()
		updateGroups()
	}

	override fun refreshPreview(activity: MapActivity) {
		super.refreshPreview(activity)
		activity.mapLayers.updateLayers(activity)
	}

	private fun getPreference(attrName: String): CommonPreference<Boolean> =
		osmandSettings.getCustomRenderBooleanProperty(attrName)

	companion object {
		private val TAG: String = RenderingCategoryBottomSheet::class.java.simpleName
		private const val CATEGORY_KEY = "category"
		private const val TITLE_ID_KEY = "title_id"

		@JvmStatic
		fun showInstance(manager: FragmentManager, category: String, @StringRes titleId: Int) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = RenderingCategoryBottomSheet()
				fragment.arguments = Bundle().apply {
					putString(CATEGORY_KEY, category)
					putInt(TITLE_ID_KEY, titleId)
				}
				fragment.show(manager, TAG)
			}
		}
	}
}
