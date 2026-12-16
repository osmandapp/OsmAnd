package net.osmand.plus.configmap

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.fragment.app.FragmentActivity
import com.google.android.material.radiobutton.MaterialRadioButton
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.BaseMaterialFragment
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection
import net.osmand.plus.widgets.ui.GroupFooterView
import net.osmand.plus.widgets.ui.GroupHeaderView
import net.osmand.plus.widgets.ui.ScreenDescriptionView
import net.osmand.plus.widgets.ui.SegmentedList
import net.osmand.render.RenderingRuleProperty
import net.osmand.render.RenderingRuleProperty.PropertyValue
import net.osmand.render.RenderingRuleProperty.ValueGroup

/**
 * Child screen of Configure map for a string property of the current map style whose values the
 * style explains ([RenderingRuleProperty.hasValueDescriptions]): one radio row per value, in the
 * groups of the style. A tap saves the value for the profile and redraws the map; Back returns to
 * Configure map. Nothing here is specific to one style or property.
 */
class RenderingPropertyFragment : BaseMaterialFragment() {

	private var property: RenderingRuleProperty? = null
	private var texts: RenderingPropertyTexts? = null
	private lateinit var preference: CommonPreference<String>
	private val rows = ArrayList<Pair<PropertyValue, View>>()

	/* the screen is full screen on colorSurface, so the status bar takes the same colour */
	override fun getStatusBarColorId(): Int =
		if (nightMode) R.color.surface_dark else R.color.surface_light

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val attrName = requireArguments().getString(ATTR_NAME_KEY) ?: ""
		preference = osmandSettings.getCustomRenderProperty(attrName)
		/* the style may have changed while the screen was in the back stack */
		val property = ConfigureMapUtils.getPropertyForAttr(osmandApp, attrName)
		if (property != null && property.hasValueDescriptions()) {
			this.property = property
			texts = RenderingPropertyTexts(osmandApp, property)
		}

		val activity = requireActivity()
		activity.onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
			override fun handleOnBackPressed() = close()
		})
	}

	private fun close() {
		val activity = requireActivity()
		activity.supportFragmentManager.popBackStack()
		(activity as? MapActivity)?.dashboard
			?.setDashboardVisibility(true, DashboardType.CONFIGURE_MAP, false)
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		val view = inflater.inflate(R.layout.fragment_rendering_property, container, false)
		val texts = texts
		val property = property
		if (texts == null || property == null) {
			view.post { close() }
			return view
		}
		setupToolbar(view, texts.getTitle())
		view.findViewById<ScreenDescriptionView>(R.id.screen_description).setText(texts.getDescription())

		val content: LinearLayout = view.findViewById(R.id.content)
		rows.clear()
		for (group in property.valueGroups) {
			addGroup(inflater, content, texts, group)
		}
		bindRows()
		return view
	}

	private fun addGroup(
		inflater: LayoutInflater,
		content: LinearLayout,
		texts: RenderingPropertyTexts,
		group: ValueGroup
	) {
		val ctx = content.context
		val header = texts.getName(group)
		if (!header.isNullOrEmpty()) {
			content.addView(GroupHeaderView(ctx).apply { setTitle(header) })
		}
		val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
		val params = LinearLayout.LayoutParams(
			ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
		if (header.isNullOrEmpty()) {
			params.topMargin = resources.getDimensionPixelSize(R.dimen.ui_group_gap)
		}
		content.addView(list, params)

		for (value in group.values) {
			val row = inflater.inflate(R.layout.item_ui_radio_row, list, false)
			row.findViewById<TextView>(R.id.title).text = texts.getName(value)
			val description = texts.getDescription(value)
			row.findViewById<TextView>(R.id.subtitle).apply {
				text = description
				visibility = if (description.isNullOrEmpty()) View.GONE else View.VISIBLE
			}
			row.contentDescription = listOfNotNull(texts.getName(value), description).joinToString(", ")
			row.setOnClickListener { select(value) }
			list.addView(row)
			rows.add(value to row)
		}
		SegmentedList.apply(list)

		val footer = texts.getFooter(group)
		if (!footer.isNullOrEmpty()) {
			content.addView(GroupFooterView(ctx).apply { setText(footer) })
		}
	}

	private fun select(value: PropertyValue) {
		if (preference.getModeValue(currentAppMode) == value.value) {
			return
		}
		preference.setModeValue(currentAppMode, value.value)
		bindRows()
		(activity as? MapActivity)?.refreshMapComplete()
	}

	private fun bindRows() {
		val selected = texts?.getValue(preference.getModeValue(currentAppMode))
		for ((value, row) in rows) {
			val checked = value === selected
			row.findViewById<MaterialRadioButton>(R.id.radio).isChecked = checked
			row.isSelected = checked
		}
	}

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = InsetTargetsCollection()
		collection.add(InsetTarget.createRootInset())
		collection.add(InsetTarget.createHorizontalLandscape(R.id.toolbar))
		collection.add(InsetTarget.createScrollable(R.id.scroll_view))
		return collection
	}

	/* called from super.onCreate(), before the property is read */
	override fun getAnalyticsScreen(): String =
		"rendering_property_" + arguments?.getString(ATTR_NAME_KEY)

	companion object {
		private const val ATTR_NAME_KEY = "attr_name"
		private val TAG = RenderingPropertyFragment::class.java.name

		@JvmStatic
		fun showInstance(activity: FragmentActivity, property: RenderingRuleProperty) {
			val manager = activity.supportFragmentManager
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = RenderingPropertyFragment()
				fragment.arguments = Bundle().apply { putString(ATTR_NAME_KEY, property.attrName) }
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, fragment, TAG)
					.addToBackStack(null)
					.commitAllowingStateLoss()
			}
		}
	}
}
