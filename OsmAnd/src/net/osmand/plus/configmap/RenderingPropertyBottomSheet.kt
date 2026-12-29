package net.osmand.plus.configmap

import android.os.Bundle
import android.view.View
import androidx.fragment.app.FragmentManager
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.utils.AndroidUtils
import net.osmand.render.RenderingRuleProperty

class RenderingPropertyBottomSheet : MapChoiceBottomSheet() {

	private val rows = ArrayList<View>()
	private val property: RenderingRuleProperty? by lazy {
		ConfigureMapUtils.getPropertyForAttr(osmandApp, requireArguments().getString(ATTR_NAME_KEY)!!)
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		if (property == null) {
			dismissAllowingStateLoss()
		}
	}

	override fun getPreferences(): List<OsmandPreference<*>> =
		listOfNotNull(property?.let { osmandSettings.getCustomRenderProperty(it.attrName) })

	override fun getTitle(): String = property?.let {
		AndroidUtils.getRenderingStringPropertyDescription(osmandApp, it.attrName, it.name)
	}.orEmpty()

	override fun createChoiceRows() {
		rows.clear()
		val property = property ?: return
		val preference = osmandSettings.getCustomRenderProperty(property.attrName)
		ConfigureMapUtils.getRenderingPropertyPossibleValues(osmandApp, property).forEachIndexed { index, title ->
			rows.add(addRadioRow(title) {
				if (index != getSelectedIndex()) {
					preview { preference.set(if (index == 0) "" else property.possibleValues[index - 1]) }
				}
			})
		}
	}

	override fun getSelectedRow(): View? = rows.getOrNull(getSelectedIndex())

	override fun bindRows() {
		val selected = getSelectedIndex()
		rows.forEachIndexed { index, row -> bindRadioRow(row, index == selected) }
	}

	private fun getSelectedIndex(): Int =
		property?.let { AndroidUtils.getRenderPropertySelectedValueIndex(osmandApp, it) } ?: -1

	companion object {
		private val TAG: String = RenderingPropertyBottomSheet::class.java.simpleName
		private const val ATTR_NAME_KEY = "attr_name"

		@JvmStatic
		fun showInstance(manager: FragmentManager, property: RenderingRuleProperty) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = RenderingPropertyBottomSheet()
				fragment.arguments = Bundle().apply { putString(ATTR_NAME_KEY, property.attrName) }
				fragment.show(manager, TAG)
			}
		}
	}
}
