package net.osmand.plus.settings.fragments.search

import android.content.res.Resources
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import net.osmand.PlatformUtil
import net.osmand.aidlapi.OsmAndCustomizationConstants.DRAWER_SETTINGS_ID
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.base.BaseFullScreenFragment
import net.osmand.plus.configmap.ConfigureMapFragment
import net.osmand.plus.dashboard.DashboardType
import net.osmand.plus.plugins.OsmandPlugin
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.settings.fragments.BaseSettingsFragment
import net.osmand.plus.settings.fragments.SettingsScreenType
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.mapwidgets.configure.dialogs.ConfigureScreenFragment
import net.osmand.util.Algorithms
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.EnumMap
import java.util.Locale

/**
 * Search in settings (#13973). The index is built at compile time by the generateSettingsSearchIndex
 * Gradle task and holds string keys only, so it is shown in the app language.
 * Matching follows Android Settings (SettingsIntelligence DatabaseResultTask): the query is one phrase
 * that must start a word; title start ranks 1, start of another title word 3, a summary word 7.
 */
class SettingsSearchFragment : BaseFullScreenFragment() {

	private class Item(
		val screenType: SettingsScreenType?, // null for Configure map and Configure screen
		val mapScreen: String?, // CONFIGURE_MAP or CONFIGURE_SCREEN, opened over the map
		val targetType: SettingsScreenType?, // screen opened by this row, if it links to another screen
		val key: String?,
		val title: String,
		val titleKey: String,
		val summary: String,
		val screenTitle: String,
		val category: String,
		val categoryKey: String?,
		val plugin: OsmandPlugin?
	) {
		val normTitle = normalize(title)
		val normSummary = normalize(summary)
		var breadcrumb = ""
		var rank = 0
	}

	private val items = mutableListOf<Item>()
	private val parentLinks = EnumMap<SettingsScreenType, Item>(SettingsScreenType::class.java)
	private val results = mutableListOf<Item>()
	private lateinit var adapter: ResultsAdapter
	private lateinit var emptyView: View

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		loadIndex()
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val view = themedInflater.inflate(R.layout.fragment_settings_search, container, false)
		val backButton = view.findViewById<ImageView>(R.id.back_button)
		backButton.setImageDrawable(getContentIcon(AndroidUtils.getNavigationIconResId(view.context)))
		backButton.setOnClickListener { requireActivity().onBackPressedDispatcher.onBackPressed() }

		val search = view.findViewById<EditText>(R.id.searchEditText)
		val clearButton = view.findViewById<ImageView>(R.id.clearButton)
		clearButton.setImageDrawable(getContentIcon(R.drawable.ic_action_remove_dark))
		clearButton.setOnClickListener { search.setText("") }
		search.addTextChangedListener(object : TextWatcher {
			override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
			override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
			override fun afterTextChanged(s: Editable) {
				clearButton.visibility = if (s.isNotEmpty()) View.VISIBLE else View.GONE
				filter(s.toString())
			}
		})

		emptyView = view.findViewById(R.id.empty_view)
		val recyclerView = view.findViewById<RecyclerView>(R.id.recycler_view)
		recyclerView.layoutManager = LinearLayoutManager(view.context)
		adapter = ResultsAdapter()
		recyclerView.adapter = adapter

		search.requestFocus()
		AndroidUtils.showSoftKeyboard(requireActivity(), search)
		return view
	}

	private fun loadIndex() {
		val res = app.resources
		try {
			val json = app.assets.open(INDEX_FILE).use { Algorithms.readFromInputStream(it).toString() }
			val array = JSONArray(json)
			for (i in 0 until array.length()) {
				val o = array.getJSONObject(i)
				val screen = o.getString("screen")
				val mapScreen = screen.takeIf { it == CONFIGURE_MAP || it == CONFIGURE_SCREEN }
				val type = if (mapScreen == null) findScreenType(getResId(res, screen, "xml")) else null
				val title = getStr(res, o.optKey("title"))
				if ((type == null && mapScreen == null) || title.isEmpty()) {
					continue // a screen that cannot be opened directly, or a row without a title
				}
				val item = Item(
					screenType = type,
					mapScreen = mapScreen,
					targetType = findScreenType(o.optKey("fragment")),
					key = o.optKey("key"),
					title = title,
					titleKey = o.getString("title"),
					summary = getStr(res, o.optKey("summary")),
					screenTitle = getStr(res, o.optKey("screenTitle")),
					category = getStr(res, o.optKey("category")),
					categoryKey = o.optKey("category"),
					plugin = type?.let { findPlugin(it) }
				)
				items.add(item)
				item.targetType?.let { parentLinks[it] = item }
			}
			for (item in items) {
				item.breadcrumb = if (item.mapScreen != null) {
					listOf(item.screenTitle, item.category).filter { it.isNotEmpty() }.joinToString(SEPARATOR)
				} else {
					buildBreadcrumb(item.screenType!!, item.screenTitle)
				}
			}
		} catch (e: Exception) {
			LOG.error("Cannot read $INDEX_FILE", e)
		}
	}

	/** Path to the screen without the root "Settings", like Android: "Browse map › Navigation › Screen alerts". */
	private fun buildBreadcrumb(type: SettingsScreenType, screenTitle: String): String {
		val parts = mutableListOf<String>()
		val visited = mutableSetOf<SettingsScreenType>()
		var current: SettingsScreenType? = type
		var title: String? = screenTitle
		while (current != null && current != SettingsScreenType.MAIN_SETTINGS && visited.add(current)) {
			if (current == SettingsScreenType.CONFIGURE_PROFILE) {
				title = settings.applicationMode.toHumanString()
			}
			if (!title.isNullOrEmpty()) {
				parts.add(0, title)
			}
			val parent = parentLinks[current]?.screenType ?: getDefaultParent(current)
			title = parent?.let { getScreenTitle(it) }
			current = parent
		}
		return parts.joinToString(SEPARATOR)
	}

	private fun getDefaultParent(type: SettingsScreenType): SettingsScreenType = when {
		type == SettingsScreenType.GLOBAL_SETTINGS || type == SettingsScreenType.CONFIGURE_PROFILE -> SettingsScreenType.MAIN_SETTINGS
		type.profileDependent || findPlugin(type) != null -> SettingsScreenType.CONFIGURE_PROFILE
		else -> SettingsScreenType.GLOBAL_SETTINGS
	}

	private fun getScreenTitle(type: SettingsScreenType): String? =
		parentLinks[type]?.title ?: items.firstOrNull { it.screenType == type }?.screenTitle

	private fun filter(query: String) {
		results.clear()
		val q = normalize(query)
		if (q.isNotEmpty()) {
			val seen = mutableSetOf<String>()
			for (item in items) {
				item.rank = when {
					item.normTitle.startsWith(q) -> 1
					item.normTitle.contains(" $q") -> 3
					item.normSummary.startsWith(q) || item.normSummary.contains(" $q") -> 7
					else -> continue
				}
				if (seen.add(item.title + '\n' + item.breadcrumb)) {
					results.add(item)
				}
			}
			results.sortWith(compareBy<Item> { it.rank }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title })
		}
		adapter.notifyDataSetChanged()
		emptyView.visibility = if (q.isNotEmpty() && results.isEmpty()) View.VISIBLE else View.GONE
	}

	private fun onItemClick(item: Item) {
		val activity = requireActivity()
		val plugin = item.plugin
		if (plugin != null && !plugin.isEnabled) {
			AlertDialog.Builder(themedInflater.context)
				.setTitle(plugin.name)
				.setMessage(getString(R.string.settings_search_enable_plugin, plugin.name))
				.setPositiveButton(R.string.shared_string_enable) { _, _ ->
					if (PluginsHelper.enablePlugin(activity, app, plugin, true)) {
						openScreen(item)
					}
				}
				.setNegativeButton(R.string.shared_string_cancel, null)
				.show()
		} else {
			openScreen(item)
		}
	}

	private fun openScreen(item: Item) {
		val activity = requireActivity()
		AndroidUtils.hideSoftKeyboard(activity, view?.findFocus())
		if (item.mapScreen != null) {
			openMapScreen(activity, item)
			return
		}
		val type = item.targetType ?: item.screenType!!
		val args = Bundle()
		if (item.targetType == null) {
			args.putString(BaseSettingsFragment.SCROLL_TO_PREFERENCE_KEY, item.key)
		}
		activity.supportFragmentManager.popBackStack(TAG, FragmentManager.POP_BACK_STACK_INCLUSIVE)
		BaseSettingsFragment.showInstance(activity, type, if (type.profileDependent) settings.applicationMode else null, args, null)
	}

	private fun openMapScreen(activity: FragmentActivity, item: Item) {
		val manager = activity.supportFragmentManager
		for (i in 0 until manager.backStackEntryCount) {
			val entry = manager.getBackStackEntryAt(i)
			if (entry.name == DRAWER_SETTINGS_ID || entry.name == TAG) {
				manager.popBackStack(entry.id, FragmentManager.POP_BACK_STACK_INCLUSIVE) // close all settings
				break
			}
		}
		val mapActivity = activity as? MapActivity ?: return
		if (item.mapScreen == CONFIGURE_SCREEN) {
			ConfigureScreenFragment.showInstance(mapActivity)
		} else {
			mapActivity.dashboard.setDashboardVisibility(true, DashboardType.CONFIGURE_MAP)
		}
		// style properties and widgets live in dialogs and panels: show their row (Details, Widgets)
		val titleId = getResId(app.resources, item.categoryKey ?: item.titleKey, "string")
		val highlight = SearchResultHighlight(app, nightMode)
		app.runInUIThread({ showMapScreenRow(mapActivity, item.mapScreen!!, titleId, highlight) }, SCROLL_DELAY_MS)
	}

	private fun showMapScreenRow(mapActivity: MapActivity, mapScreen: String, titleId: Int, highlight: SearchResultHighlight) {
		if (titleId == 0 || !AndroidUtils.isActivityNotDestroyed(mapActivity)) {
			return
		}
		val row = if (mapScreen == CONFIGURE_MAP) {
			ConfigureMapFragment.getVisibleInstance(mapActivity)?.showItem(titleId)
		} else {
			val root = mapActivity.supportFragmentManager.findFragmentByTag(ConfigureScreenFragment.TAG)?.view
			val found = ArrayList<View>()
			root?.findViewsWithText(found, mapActivity.getString(titleId), View.FIND_VIEWS_WITH_TEXT)
			found.firstOrNull { it.isShown }?.let { rowOf(it) }
		}
		row?.post { highlight.show(row) }
	}

	/** The clickable row that holds a title text view. */
	private fun rowOf(view: View): View {
		var current = view
		while (!current.isClickable && current.parent is View) {
			current = current.parent as View
		}
		return current
	}

	private fun getItemIcon(item: Item): Int = when {
		item.mapScreen != null -> if (item.mapScreen == CONFIGURE_SCREEN) R.drawable.ic_configure_screen_dark else R.drawable.ic_layer_top
		item.plugin != null -> item.plugin.logoResourceId
		item.screenType!!.profileDependent -> settings.applicationMode.iconRes
		else -> R.drawable.ic_action_settings
	}

	private inner class ResultsAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

		override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
			val v = themedInflater.inflate(R.layout.preference_with_descr, parent, false)
			val tv = TypedValue()
			parent.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
			v.findViewById<View>(R.id.selectable_list_item).setBackgroundResource(tv.resourceId)
			return object : RecyclerView.ViewHolder(v) {}
		}

		override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
			val item = results[position]
			val v = holder.itemView
			v.findViewById<TextView>(android.R.id.title).text = item.title
			var summary = item.breadcrumb
			if (item.plugin != null && !item.plugin.isEnabled) {
				summary += SEPARATOR + getString(R.string.plugin_disabled)
			}
			v.findViewById<TextView>(android.R.id.summary).text = summary
			val profileIcon = item.plugin == null && (item.mapScreen != null || item.screenType!!.profileDependent)
			v.findViewById<ImageView>(android.R.id.icon).setImageDrawable(
				if (profileIcon) getPaintedIcon(getItemIcon(item), settings.applicationMode.getProfileColor(nightMode))
				else getContentIcon(getItemIcon(item))
			)
			v.setOnClickListener { onItemClick(item) }
		}

		override fun getItemCount() = results.size
	}

	private fun getResId(res: Resources, name: String?, type: String): Int =
		if (name.isNullOrEmpty()) 0 else res.getIdentifier(name, type, app.packageName)

	private fun getStr(res: Resources, key: String?): String {
		val id = getResId(res, key, "string")
		return if (id != 0) res.getString(id) else ""
	}

	private fun findScreenType(xmlResId: Int): SettingsScreenType? =
		if (xmlResId == 0) null else SettingsScreenType.entries.firstOrNull { it.preferencesResId == xmlResId }

	private fun findScreenType(fragmentName: String?): SettingsScreenType? =
		SettingsScreenType.entries.firstOrNull { it.fragmentName == fragmentName }

	private fun findPlugin(type: SettingsScreenType): OsmandPlugin? =
		PluginsHelper.getAvailablePlugins().firstOrNull { it.settingsScreenType == type }

	companion object {
		val TAG: String = SettingsSearchFragment::class.java.simpleName
		private val LOG = PlatformUtil.getLog(SettingsSearchFragment::class.java)
		private const val INDEX_FILE = "settings_search_index.json"
		private const val SEPARATOR = " › "
		private const val CONFIGURE_MAP = "configure_map"
		private const val CONFIGURE_SCREEN = "configure_screen"
		private const val SCROLL_DELAY_MS = 500L

		/** A JSON value as a string; null when the key is missing or JSON null. */
		private fun JSONObject.optKey(name: String): String? = if (isNull(name)) null else optString(name)

		/** Lower case, no diacritics, punctuation as spaces: "Auto-split" also matches "split". */
		private fun normalize(s: String?): String {
			if (s.isNullOrEmpty()) return ""
			val n = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
			return n.lowercase(Locale.getDefault()).replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
		}

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				manager.beginTransaction()
					.replace(R.id.fragmentContainer, SettingsSearchFragment(), TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss()
			}
		}
	}
}
