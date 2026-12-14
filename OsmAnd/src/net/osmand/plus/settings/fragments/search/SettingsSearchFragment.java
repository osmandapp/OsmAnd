package net.osmand.plus.settings.fragments.search;

import static net.osmand.aidlapi.OsmAndCustomizationConstants.DRAWER_SETTINGS_ID;

import android.content.res.Resources;
import android.graphics.Rect;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.widget.NestedScrollView;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.osmand.PlatformUtil;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.configmap.ConfigureMapFragment;
import net.osmand.plus.dashboard.DashboardType;
import net.osmand.plus.base.BaseFullScreenFragment;
import net.osmand.plus.plugins.OsmandPlugin;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.fragments.BaseSettingsFragment;
import net.osmand.plus.settings.fragments.SettingsScreenType;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.mapwidgets.configure.dialogs.ConfigureScreenFragment;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Search in settings (#13973). The index is built at compile time by the generateSettingsSearchIndex
 * Gradle task from res/xml/*.xml and holds string keys only, so it is shown in the app language.
 * Matching follows Android Settings (SettingsIntelligence DatabaseResultTask): the query is one phrase
 * that must start a word; title start ranks 1, start of another title word 3, a summary word 7.
 */
public class SettingsSearchFragment extends BaseFullScreenFragment {

	public static final String TAG = SettingsSearchFragment.class.getSimpleName();
	private static final Log LOG = PlatformUtil.getLog(SettingsSearchFragment.class);
	private static final String INDEX_FILE = "settings_search_index.json";
	private static final String BREADCRUMB_SEPARATOR = " › ";
	private static final String CONFIGURE_MAP = "configure_map";
	private static final String CONFIGURE_SCREEN = "configure_screen";
	private static final long SCROLL_DELAY_MS = 500;

	private final List<Item> items = new ArrayList<>();
	private final Map<SettingsScreenType, Item> parentLinks = new EnumMap<>(SettingsScreenType.class);
	private final List<Item> results = new ArrayList<>();

	private RecyclerView.Adapter<RecyclerView.ViewHolder> adapter;
	private View emptyView;

	private static class Item {
		SettingsScreenType screenType; // null for Configure map and Configure screen
		String mapScreen; // CONFIGURE_MAP or CONFIGURE_SCREEN, opened over the map
		String titleKey;
		String categoryKey;
		String category;
		SettingsScreenType targetType; // screen opened by this row, if it is a link to another screen
		String key;
		String title;
		String summary;
		String screenTitle;
		String breadcrumb;
		OsmandPlugin plugin;
		String normTitle;
		String normSummary;
		int rank;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		loadIndex();
	}

	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		View view = getThemedInflater().inflate(R.layout.fragment_settings_search, container, false);
		ImageView backButton = view.findViewById(R.id.back_button);
		backButton.setImageDrawable(getContentIcon(AndroidUtils.getNavigationIconResId(view.getContext())));
		backButton.setOnClickListener(v -> requireActivity().getOnBackPressedDispatcher().onBackPressed());

		EditText search = view.findViewById(R.id.searchEditText);
		ImageView clearButton = view.findViewById(R.id.clearButton);
		clearButton.setImageDrawable(getContentIcon(R.drawable.ic_action_remove_dark));
		clearButton.setOnClickListener(v -> search.setText(""));
		search.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				clearButton.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
				filter(s.toString());
			}
		});

		emptyView = view.findViewById(R.id.empty_view);
		RecyclerView recyclerView = view.findViewById(R.id.recycler_view);
		recyclerView.setLayoutManager(new LinearLayoutManager(view.getContext()));
		adapter = new ResultsAdapter();
		recyclerView.setAdapter(adapter);

		search.requestFocus();
		AndroidUtils.showSoftKeyboard(requireActivity(), search);
		return view;
	}

	private void loadIndex() {
		Resources res = app.getResources();
		String pkg = app.getPackageName();
		try (InputStream is = app.getAssets().open(INDEX_FILE)) {
			JSONArray array = new JSONArray(Algorithms.readFromInputStream(is).toString());
			for (int i = 0; i < array.length(); i++) {
				JSONObject o = array.getJSONObject(i);
				String screen = o.getString("screen");
				String mapScreen = CONFIGURE_MAP.equals(screen) || CONFIGURE_SCREEN.equals(screen) ? screen : null;
				SettingsScreenType type = mapScreen != null ? null : findScreenType(res.getIdentifier(screen, "xml", pkg));
				String title = getStr(res, pkg, o.optString("title"));
				if ((type == null && mapScreen == null) || Algorithms.isEmpty(title)) {
					continue; // a screen that cannot be opened directly, or a row without a title
				}
				Item item = new Item();
				item.screenType = type;
				item.mapScreen = mapScreen;
				item.category = getStr(res, pkg, o.optString("category"));
				item.titleKey = o.optString("title");
				item.categoryKey = o.optString("category", null);
				item.targetType = findScreenType(o.optString("fragment", null));
				item.key = o.isNull("key") ? null : o.getString("key");
				item.title = title;
				item.summary = getStr(res, pkg, o.optString("summary"));
				item.screenTitle = getStr(res, pkg, o.optString("screenTitle"));
				item.plugin = type != null ? findPlugin(type) : null;
				item.normTitle = normalize(item.title);
				item.normSummary = normalize(item.summary);
				items.add(item);
				if (item.targetType != null) {
					parentLinks.put(item.targetType, item);
				}
			}
			for (Item item : items) {
				item.breadcrumb = item.mapScreen != null
						? item.screenTitle + (Algorithms.isEmpty(item.category) ? "" : BREADCRUMB_SEPARATOR + item.category)
						: buildBreadcrumb(item.screenType, item.screenTitle);
			}
		} catch (Exception e) {
			LOG.error("Cannot read " + INDEX_FILE, e);
		}
	}

	/**
	 * Path to the screen without the root "Settings", like Android: "Browse map › Navigation › Screen alerts".
	 */
	@NonNull
	private String buildBreadcrumb(@NonNull SettingsScreenType type, @NonNull String screenTitle) {
		List<String> parts = new ArrayList<>();
		Set<SettingsScreenType> visited = new HashSet<>();
		SettingsScreenType current = type;
		String title = screenTitle;
		while (current != null && current != SettingsScreenType.MAIN_SETTINGS && visited.add(current)) {
			if (current == SettingsScreenType.CONFIGURE_PROFILE) {
				title = settings.getApplicationMode().toHumanString();
			}
			if (!Algorithms.isEmpty(title)) {
				parts.add(0, title);
			}
			Item link = parentLinks.get(current);
			SettingsScreenType parent = link != null ? link.screenType : getDefaultParent(current);
			title = parent != null ? getScreenTitle(parent) : null;
			current = parent;
		}
		return String.join(BREADCRUMB_SEPARATOR, parts);
	}

	@Nullable
	private SettingsScreenType getDefaultParent(@NonNull SettingsScreenType type) {
		if (type == SettingsScreenType.GLOBAL_SETTINGS || type == SettingsScreenType.CONFIGURE_PROFILE) {
			return SettingsScreenType.MAIN_SETTINGS;
		}
		return type.profileDependent || findPlugin(type) != null
				? SettingsScreenType.CONFIGURE_PROFILE : SettingsScreenType.GLOBAL_SETTINGS;
	}

	@Nullable
	private String getScreenTitle(@NonNull SettingsScreenType type) {
		Item link = parentLinks.get(type);
		if (link != null) {
			return link.title;
		}
		for (Item item : items) {
			if (item.screenType != null && item.screenType == type) {
				return item.screenTitle;
			}
		}
		return null;
	}

	@NonNull
	private static String normalize(@Nullable String s) {
		if (Algorithms.isEmpty(s)) {
			return "";
		}
		String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
		// words are split on spaces and punctuation, so "Auto-split" also matches "split"
		return n.toLowerCase(Locale.getDefault()).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
	}

	private static boolean startsWord(@NonNull String text, @NonNull String query) {
		return text.startsWith(query) || text.contains(" " + query);
	}

	private void filter(@NonNull String query) {
		results.clear();
		String q = normalize(query);
		if (!q.isEmpty()) {
			Set<String> seen = new HashSet<>();
			for (Item item : items) {
				int rank;
				if (item.normTitle.startsWith(q)) {
					rank = 1;
				} else if (item.normTitle.contains(" " + q)) {
					rank = 3;
				} else if (startsWord(item.normSummary, q)) {
					rank = 7;
				} else {
					continue;
				}
				if (seen.add(item.title + '\n' + item.breadcrumb)) {
					item.rank = rank;
					results.add(item);
				}
			}
			results.sort((a, b) -> a.rank != b.rank ? Integer.compare(a.rank, b.rank) : a.title.compareToIgnoreCase(b.title));
		}
		adapter.notifyDataSetChanged();
		emptyView.setVisibility(!q.isEmpty() && results.isEmpty() ? View.VISIBLE : View.GONE);
	}

	private void onItemClick(@NonNull Item item) {
		FragmentActivity activity = requireActivity();
		OsmandPlugin plugin = item.plugin;
		if (plugin != null && !plugin.isEnabled()) {
			new AlertDialog.Builder(getThemedInflater().getContext())
					.setTitle(plugin.getName())
					.setMessage(getString(R.string.settings_search_enable_plugin, plugin.getName()))
					.setPositiveButton(R.string.shared_string_enable, (d, w) -> {
						if (PluginsHelper.enablePlugin(activity, app, plugin, true)) {
							openScreen(item);
						}
					})
					.setNegativeButton(R.string.shared_string_cancel, null)
					.show();
		} else {
			openScreen(item);
		}
	}

	private void openScreen(@NonNull Item item) {
		FragmentActivity activity = requireActivity();
		if (item.mapScreen != null) {
			openMapScreen(activity, item);
			return;
		}
		Bundle args = new Bundle();
		SettingsScreenType type = item.targetType != null ? item.targetType : item.screenType;
		if (item.targetType == null) {
			args.putString(BaseSettingsFragment.SCROLL_TO_PREFERENCE_KEY, item.key);
		}
		AndroidUtils.hideSoftKeyboard(activity, getView() != null ? getView().findFocus() : null);
		activity.getSupportFragmentManager().popBackStack(TAG, FragmentManager.POP_BACK_STACK_INCLUSIVE);
		BaseSettingsFragment.showInstance(activity, type, type.profileDependent ? settings.getApplicationMode() : null, args, null);
	}

	private void openMapScreen(@NonNull FragmentActivity activity, @NonNull Item item) {
		String mapScreen = item.mapScreen;
		AndroidUtils.hideSoftKeyboard(activity, getView() != null ? getView().findFocus() : null);
		FragmentManager manager = activity.getSupportFragmentManager();
		for (int i = 0; i < manager.getBackStackEntryCount(); i++) {
			FragmentManager.BackStackEntry entry = manager.getBackStackEntryAt(i);
			if (DRAWER_SETTINGS_ID.equals(entry.getName()) || TAG.equals(entry.getName())) {
				manager.popBackStack(entry.getId(), FragmentManager.POP_BACK_STACK_INCLUSIVE); // close all settings
				break;
			}
		}
		if (activity instanceof MapActivity mapActivity) {
			if (CONFIGURE_SCREEN.equals(mapScreen)) {
				ConfigureScreenFragment.showInstance(mapActivity);
			} else {
				mapActivity.getDashboard().setDashboardVisibility(true, DashboardType.CONFIGURE_MAP);
			}
			// style properties and widgets live in dialogs and panels: scroll to their row (Details, Widgets)
			String targetKey = item.categoryKey != null ? item.categoryKey : item.titleKey;
			int titleId = app.getResources().getIdentifier(targetKey, "string", app.getPackageName());
			app.runInUIThread(() -> scrollToRow(mapActivity, mapScreen, titleId), SCROLL_DELAY_MS);
		}
	}

	private static void scrollToRow(@NonNull MapActivity mapActivity, @NonNull String mapScreen, int titleId) {
		if (titleId == 0 || !AndroidUtils.isActivityNotDestroyed(mapActivity)) {
			return;
		}
		View target = null;
		if (CONFIGURE_MAP.equals(mapScreen)) {
			ConfigureMapFragment fragment = ConfigureMapFragment.getVisibleInstance(mapActivity);
			target = fragment != null ? fragment.showItem(titleId) : null;
		} else {
			Fragment fragment = mapActivity.getSupportFragmentManager().findFragmentByTag(ConfigureScreenFragment.TAG);
			View root = fragment != null ? fragment.getView() : null;
			if (root != null) {
				ArrayList<View> found = new ArrayList<>();
				root.findViewsWithText(found, mapActivity.getString(titleId), View.FIND_VIEWS_WITH_TEXT);
				for (View v : found) {
					if (v.isShown()) {
						target = v;
						break;
					}
				}
			}
		}
		if (target != null) {
			View row = target;
			row.post(() -> scrollToTop(row));
		}
	}

	/**
	 * Scrolls the nearest scroll container so the row is near its top, like Android Settings does.
	 */
	private static void scrollToTop(@NonNull View row) {
		for (ViewParent p = row.getParent(); p instanceof View; p = p.getParent()) {
			if (p instanceof ScrollView || p instanceof NestedScrollView) {
				ViewGroup scroll = (ViewGroup) p;
				Rect rect = new Rect(0, 0, row.getWidth(), row.getHeight());
				scroll.offsetDescendantRectToMyCoords(row, rect);
				int y = Math.max(0, rect.top - scroll.getHeight() / 4);
				if (scroll instanceof ScrollView sv) {
					sv.smoothScrollTo(0, y);
				} else {
					((NestedScrollView) scroll).smoothScrollTo(0, y);
				}
				return;
			}
		}
		row.requestRectangleOnScreen(new Rect(0, 0, row.getWidth(), row.getHeight()), false);
	}

	private int getItemIcon(@NonNull Item item) {
		if (item.mapScreen != null) {
			return CONFIGURE_SCREEN.equals(item.mapScreen) ? R.drawable.ic_configure_screen_dark : R.drawable.ic_layer_top;
		}
		if (item.plugin != null) {
			return item.plugin.getLogoResourceId();
		}
		return item.screenType.profileDependent ? settings.getApplicationMode().getIconRes() : R.drawable.ic_action_settings;
	}

	private class ResultsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			View v = getThemedInflater().inflate(R.layout.preference_with_descr, parent, false);
			TypedValue tv = new TypedValue();
			parent.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
			v.findViewById(R.id.selectable_list_item).setBackgroundResource(tv.resourceId);
			return new RecyclerView.ViewHolder(v) {
			};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
			Item item = results.get(position);
			View v = holder.itemView;
			((TextView) v.findViewById(android.R.id.title)).setText(item.title);
			String summary = item.breadcrumb;
			if (item.plugin != null && !item.plugin.isEnabled()) {
				summary += BREADCRUMB_SEPARATOR + getString(R.string.plugin_disabled);
			}
			((TextView) v.findViewById(android.R.id.summary)).setText(summary);
			ImageView icon = v.findViewById(android.R.id.icon);
			ApplicationMode mode = settings.getApplicationMode();
			boolean profileIcon = item.plugin == null && (item.mapScreen != null || item.screenType.profileDependent);
			icon.setImageDrawable(profileIcon
					? getPaintedIcon(getItemIcon(item), mode.getProfileColor(nightMode))
					: getContentIcon(getItemIcon(item)));
			v.setOnClickListener(view -> onItemClick(item));
		}

		@Override
		public int getItemCount() {
			return results.size();
		}
	}

	@NonNull
	private static String getStr(@NonNull Resources res, @NonNull String pkg, @Nullable String key) {
		if (Algorithms.isEmpty(key) || "null".equals(key)) {
			return "";
		}
		int id = res.getIdentifier(key, "string", pkg);
		return id != 0 ? res.getString(id) : "";
	}

	@Nullable
	private static SettingsScreenType findScreenType(int xmlResId) {
		for (SettingsScreenType type : SettingsScreenType.values()) {
			if (xmlResId != 0 && type.preferencesResId == xmlResId) {
				return type;
			}
		}
		return null;
	}

	@Nullable
	private static SettingsScreenType findScreenType(@Nullable String fragmentName) {
		for (SettingsScreenType type : SettingsScreenType.values()) {
			if (type.fragmentName.equals(fragmentName)) {
				return type;
			}
		}
		return null;
	}

	@Nullable
	private static OsmandPlugin findPlugin(@NonNull SettingsScreenType type) {
		for (OsmandPlugin plugin : PluginsHelper.getAvailablePlugins()) {
			if (plugin.getSettingsScreenType() == type) {
				return plugin;
			}
		}
		return null;
	}

	public static void showInstance(@NonNull FragmentManager manager) {
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			manager.beginTransaction()
					.replace(R.id.fragmentContainer, new SettingsSearchFragment(), TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss();
		}
	}
}
