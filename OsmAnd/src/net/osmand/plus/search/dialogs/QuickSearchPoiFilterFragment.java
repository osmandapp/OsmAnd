package net.osmand.plus.search.dialogs;

import static net.osmand.data.Amenity.OPENING_HOURS;

import android.content.DialogInterface;
import android.graphics.drawable.Drawable;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.osmand.data.Amenity;
import net.osmand.data.QuadRect;
import net.osmand.osm.AbstractPoiType;
import net.osmand.osm.MapPoiTypes;
import net.osmand.osm.PoiAdditionalLabels;
import net.osmand.osm.PoiCategory;
import net.osmand.osm.PoiFilter;
import net.osmand.osm.PoiType;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.base.BaseFullScreenDialogFragment;
import net.osmand.plus.dialogs.DirectionsDialogs;
import net.osmand.plus.poi.PoiFilterUtils.AmenityNameFilter;
import net.osmand.plus.poi.PoiUIFilter;
import net.osmand.plus.render.RenderingIcons;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.widgets.TextViewEx;
import net.osmand.plus.widgets.tools.SimpleTextWatcher;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.TopIndexFilter;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

public class QuickSearchPoiFilterFragment extends BaseFullScreenDialogFragment {

	public static final String TAG = "QuickSearchPoiFilterFragment";

	private static final String QUICK_SEARCH_POI_FILTER_ID_KEY = "quick_search_poi_filter_id_key";
	private static final String QUICK_SEARCH_POI_FILTER_BY_NAME_KEY = "quick_search_poi_filter_by_name_key";
	private static final String QUICK_SEARCH_POI_FILTER_SELECTED_ADDITIONALS = "quick_search_poi_filter_selected_additionals";
	private static final String QUICK_SEARCH_POI_FILTER_COLLAPSED_CATEGORIES = "quick_search_poi_filter_collapsed_categories";
	private static final String QUICK_SEARCH_POI_FILTER_SHOW_ALL_CATEGORIES = "quick_search_poi_filter_show_all_categories";
	// Radius of the first category search, see SearchAmenityByTypeAPI
	private static final int PLACES_COUNT_RADIUS = 10000;
	private static final long RECOUNT_DELAY_MS = 500;
	private static final int MAX_VALUES_WITH_PLACES = 5;
	// Collapsible section at the end with the categories that no place around has
	private static final String OTHER_CATEGORIES = "quick_search_poi_filter_other_categories";

	private View view;
	private ListView listView;
	private PoiFilterListAdapter adapter;
	private PoiUIFilter filter;
	private String filterId;
	private String nameFilterText = "";
	private String nameFilterTextOrig = "";
	private EditText editText;
	private TextView applyFilterButton;
	private View applyFilterButtonShadow;
	private View bottomButtonContainer;
	private Toolbar toolbar;
	private final Set<String> selectedPoiAdditionals = new TreeSet<>();
	private Set<String> selectedPoiAdditionalsOrig = new TreeSet<>();
	private final ArrayList<String> collapsedCategories = new ArrayList<>();
	private final ArrayList<String> showAllCategories = new ArrayList<>();
	private final Set<String> showAllCountedCategories = new TreeSet<>();
	// Groups a count collapsed for having no places: expanded again when a recount (another typed name) finds places
	private final Set<String> countCollapsedCategories = new HashSet<>();
	private final Map<PoiType, String> poiAdditionalsTranslations = new HashMap<>();
	// Places around with a value (by key name) and with any value of a category, null until counted
	private Map<String, Integer> placesCounts;
	private Map<String, Integer> categoryPlacesCounts;
	private int countGeneration;
	private final Handler recountHandler = new Handler(Looper.getMainLooper());
	private final Runnable recountTask = this::countPlaces;

	@Override
	public View onCreateView(@NonNull LayoutInflater inflater,
	                         @Nullable ViewGroup container,
							 @Nullable Bundle savedInstanceState) {
		updateNightMode();
		if (getArguments() != null) {
			filterId = getArguments().getString(QUICK_SEARCH_POI_FILTER_ID_KEY);
			nameFilterText = getArguments().getString(QUICK_SEARCH_POI_FILTER_BY_NAME_KEY);
		} else if (savedInstanceState != null) {
			filterId = savedInstanceState.getString(QUICK_SEARCH_POI_FILTER_ID_KEY);
			nameFilterText = savedInstanceState.getString(QUICK_SEARCH_POI_FILTER_BY_NAME_KEY);
			ArrayList<String> selectedList = savedInstanceState.getStringArrayList(QUICK_SEARCH_POI_FILTER_SELECTED_ADDITIONALS);
			if (selectedList != null) {
				selectedPoiAdditionals.addAll(selectedList);
			}
			ArrayList<String> collapsedList = savedInstanceState.getStringArrayList(QUICK_SEARCH_POI_FILTER_COLLAPSED_CATEGORIES);
			if (collapsedList != null) {
				collapsedCategories.addAll(collapsedList);
			}
			ArrayList<String> showAllList = savedInstanceState.getStringArrayList(QUICK_SEARCH_POI_FILTER_SHOW_ALL_CATEGORIES);
			if (showAllList != null) {
				showAllCategories.addAll(showAllList);
			}
		}

		nameFilterTextOrig = "" + nameFilterText;

		if (filterId != null) {
			filter = app.getPoiFilters().getFilterById(filterId);
		}
		if (filter == null) {
			filter = app.getPoiFilters().getCustomPOIFilter();
			filter.clearFilter();
		}
		if (selectedPoiAdditionals.isEmpty()) {
			processFilterFields();
			initListItems();
		}
		selectedPoiAdditionalsOrig = new TreeSet<>(selectedPoiAdditionals);

		view = inflater.inflate(R.layout.search_poi_filter, container, false);

		toolbar = view.findViewById(R.id.toolbar);
		toolbar.setSubtitle(filter.getName());

		int colorId = ColorUtilities.getActiveButtonsAndLinksTextColorId(nightMode);
		Drawable icClose = getIcon(R.drawable.ic_action_remove_dark, colorId);
		toolbar.setNavigationIcon(icClose);
		toolbar.setNavigationContentDescription(R.string.shared_string_close);
		toolbar.setNavigationOnClickListener(v -> dismiss());
		toolbar.setBackgroundColor(ColorUtilities.getAppBarColor(app, nightMode));

		MenuItem moreItem = toolbar.getMenu().add(Menu.NONE, R.id.toolbar_more_action, Menu.NONE, R.string.shared_string_more_actions);
		moreItem.setIcon(getIcon(R.drawable.ic_overflow_menu_white));
		moreItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
		moreItem.setOnMenuItemClickListener(menuItem -> {
			View anchor = toolbar.findViewById(R.id.toolbar_more_action);
			PopupMenu optionsMenu = new PopupMenu(requireContext(), anchor != null ? anchor : toolbar);
			DirectionsDialogs.setupPopUpMenuIcon(optionsMenu);
			MenuItem item;

			if (!filter.isStandardFilter()) {
				item = optionsMenu.getMenu().add(R.string.edit_filter).setIcon(
						getContentIcon(R.drawable.ic_action_edit_dark));
				item.setOnMenuItemClickListener(_item -> {
					editFilter();
					return true;
				});
			}

			if (!filter.isStandardFilter()) {
				item = optionsMenu.getMenu().add(R.string.edit_filter_save_as_menu_item).setIcon(
						getContentIcon(R.drawable.ic_action_save));
			} else {
				item = optionsMenu.getMenu().add(R.string.save_filter).setIcon(
						getContentIcon(R.drawable.ic_action_save));
			}
			item.setOnMenuItemClickListener(_item -> {
				saveFilter();
				return true;
			});

			if (!filter.isStandardFilter()) {
				item = optionsMenu.getMenu().add(R.string.delete_filter)
						.setIcon(getContentIcon(R.drawable.ic_action_delete_dark));
				item.setOnMenuItemClickListener(_item -> {
					deleteFilter();
					return true;
				});
			}

			optionsMenu.show();
			return true;
		});

		listView = view.findViewById(android.R.id.list);
		listView.setBackgroundColor(ColorUtilities.getActivityBgColor(app, nightMode));

		View editTextView = inflater.inflate(R.layout.poi_filter_list_item, listView, false);
		editText = editTextView.findViewById(R.id.editText);
		editTextView.findViewById(R.id.divider).setVisibility(View.GONE);
		editText.setText(nameFilterText);
		editText.addTextChangedListener(new SimpleTextWatcher() {
			@Override
			public void afterTextChanged(Editable s) {
				nameFilterText = s.toString();
				updateApplyButton();
				// the counts follow the typed name
				recountHandler.removeCallbacks(recountTask);
				recountHandler.postDelayed(recountTask, RECOUNT_DELAY_MS);
			}
		});

		editText.setVisibility(View.VISIBLE);
		ImageView textEditIcon = editTextView.findViewById(R.id.icon);
		textEditIcon.setImageDrawable(getContentIcon(R.drawable.ic_action_search_dark));
		textEditIcon.setVisibility(View.VISIBLE);
		editTextView.findViewById(R.id.titleBold).setVisibility(View.GONE);
		editTextView.findViewById(R.id.titleButton).setVisibility(View.GONE);
		editTextView.findViewById(R.id.expandItem).setVisibility(View.GONE);
		editTextView.findViewById(R.id.titleRegular).setVisibility(View.GONE);
		editTextView.findViewById(R.id.switchItem).setVisibility(View.GONE);
		editTextView.findViewById(R.id.checkboxItem).setVisibility(View.GONE);
		listView.addHeaderView(editTextView);

		View bottomShadowView = inflater.inflate(R.layout.list_shadow_footer, listView, false);
		listView.addFooterView(bottomShadowView, null, false);
		adapter = new PoiFilterListAdapter(app, getListItems());
		listView.setAdapter(adapter);
		countPlaces();
		listView.setOnItemClickListener((parent, view, position, id) -> {
			PoiFilterListItem item = adapter.getItem(position - listView.getHeaderViewsCount());
			if (item != null) {
				switch (item.type) {
					case GROUP_HEADER:
						if (item.category != null) {
							if (collapsedCategories.contains(item.category)) {
								collapsedCategories.remove(item.category);
							} else {
								collapsedCategories.add(item.category);
							}
							updateListView();
						}
						break;
					case CHECKBOX_ITEM:
						CheckBox checkBox = view.findViewById(R.id.checkboxItem);
						adapter.toggleCheckbox(item, checkBox, !checkBox.isChecked());
						break;
					case BUTTON_ITEM:
						if (item.category != null) {
							if (placesCounts != null) {
								showAllCountedCategories.add(item.category);
							} else {
								showAllCategories.add(item.category);
							}
							updateListView();
						}
						break;
				}
			}
		});

		applyFilterButtonShadow = view.findViewById(R.id.bottomButtonShadow);
		applyFilterButton = view.findViewById(R.id.bottomButton);
		bottomButtonContainer = view.findViewById(R.id.bottom_buttons_container);
		applyFilterButton.setText(getString(R.string.apply_filters));
		applyFilterButton.setOnClickListener(v -> {
			applyFilterFields();
			QuickSearchDialogFragment fragment = (QuickSearchDialogFragment) getParentFragment();
			if (fragment != null) {
				fragment.replaceQueryWithUiFilter(filter, nameFilterText.trim());
			}
			dismiss();
		});
		updateApplyButton();

		return view;
	}

	private void updateApplyButton() {
		boolean hasChanges = !nameFilterText.equals(nameFilterTextOrig) || !selectedPoiAdditionals.equals(selectedPoiAdditionalsOrig);
		bottomButtonContainer.setVisibility(hasChanges ? View.VISIBLE : View.GONE);
		applyFilterButtonShadow.setVisibility(hasChanges ? View.VISIBLE : View.GONE);
	}

	private void countPlaces() {
		SearchPhrase phrase = app.getSearchUICore().getCore().getPhrase();
		QuadRect rect = phrase != null ? phrase.getRadiusBBoxToSearch(PLACES_COUNT_RADIUS) : null;
		Map<String, PoiType> poiAdditionals = filter.getPoiAdditionals();
		if (rect == null || poiAdditionals == null || filter.isEmpty()) {
			return;
		}
		Set<String> excludedPoiAdditionalCategories = getExcludedPoiAdditionalCategories();
		List<PoiType> otherAdditionalCategories = app.getPoiTypes().getOtherMapCategory().getPoiAdditionalsCategorized();
		Map<String, List<PoiType>> additionalsMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
		extractPoiAdditionals(poiAdditionals.values(), additionalsMap, excludedPoiAdditionalCategories, true);
		extractPoiAdditionals(otherAdditionalCategories, additionalsMap, excludedPoiAdditionalCategories, true);

		Map<String, Integer> counts = new HashMap<>();
		Map<String, Integer> categoryCounts = new HashMap<>();
		int generation = ++countGeneration;
		// as the list: a saved filter keeps the name in its own name filter; Apply puts the name of a standard
		// filter into the query too, and a word that names a value ("Pizza") then also requires that value
		AmenityNameFilter savedNameFilter = filter.getNameFilter(nameFilterText);
		AmenityNameFilter queryNameFilter = filter.getNameTextFilter(nameFilterText);
		AmenityNameFilter nameFilter = filter.isStandardFilter()
				? amenity -> queryNameFilter.accept(amenity) && savedNameFilter.accept(amenity) : savedNameFilter;
		OsmAndTaskManager.executeTask(new AsyncTask<Void, Void, Integer>() {
			@Override
			protected Integer doInBackground(Void... params) {
				List<Amenity> amenities = app.getResourceManager().getAmenitySearcher().searchAmenities(filter, filter.getAdditionalFilter(),
						MapUtils.get31LatitudeY((int) rect.top), MapUtils.get31LongitudeX((int) rect.left),
						MapUtils.get31LatitudeY((int) rect.bottom), MapUtils.get31LongitudeX((int) rect.right),
						-1, false, null, null);
				List<PoiType> allPoiAdditionals = new ArrayList<>();
				for (List<PoiType> categoryPoiAdditionals : additionalsMap.values()) {
					allPoiAdditionals.addAll(categoryPoiAdditionals);
				}
				Map<PoiType, PoiType> textPoiAdditionals = filter.getTextPoiAdditionals(allPoiAdditionals);
				int placesCount = 0;
				for (Amenity amenity : amenities) {
					if (!nameFilter.accept(amenity)) {
						continue;
					}
					placesCount++;
					for (Entry<String, List<PoiType>> entry : additionalsMap.entrySet()) {
						boolean accepted = false;
						for (PoiType poiType : entry.getValue()) {
							if (filter.acceptedPoiAdditional(amenity, poiType, textPoiAdditionals)) {
								counts.merge(poiType.getKeyName(), 1, Integer::sum);
								accepted = true;
							}
						}
						if (accepted) {
							categoryCounts.merge(entry.getKey(), 1, Integer::sum);
						}
					}
				}
				return placesCount;
			}

			@Override
			protected void onPostExecute(Integer placesCount) {
				if (generation != countGeneration || !isAdded()) {
					return;
				}
				if (placesCount == 0) {
					if (placesCounts != null) {
						// the typed name matches nothing around: the list as without counts
						placesCounts = null;
						categoryPlacesCounts = null;
						toolbar.setSubtitle(filter.getName());
						updateListView();
					}
				} else {
					placesCounts = counts;
					categoryPlacesCounts = categoryCounts;
					for (Entry<String, List<PoiType>> entry : additionalsMap.entrySet()) {
						String category = entry.getKey();
						if (category.isEmpty()) {
							continue;
						}
						if (getCategoryPlacesCount(category) == 0 && getPoiAdditionalsWithPlaces(entry.getValue()).isEmpty()) {
							if (!countCollapsedCategories.contains(category) && !collapsedCategories.contains(category)) {
								collapsedCategories.add(category);
								countCollapsedCategories.add(category);
							}
						} else if (countCollapsedCategories.remove(category)) {
							collapsedCategories.remove(category);
						}
					}
					// Other starts collapsed, a recount keeps it as the user left it
					if (countCollapsedCategories.add(OTHER_CATEGORIES) && !collapsedCategories.contains(OTHER_CATEGORIES)) {
						collapsedCategories.add(OTHER_CATEGORIES);
					}
					String places = getString(R.string.ltr_or_rtl_combine_via_colon,
							getString(R.string.shared_string_places), String.valueOf(placesCount));
					toolbar.setSubtitle(getString(R.string.ltr_or_rtl_combine_via_bold_point, filter.getName(), places));
					updateListView();
				}
			}
		});
	}

	private int getPlacesCount(@NonNull PoiType poiType) {
		Integer count = placesCounts != null ? placesCounts.get(poiType.getKeyName()) : null;
		return count != null ? count : 0;
	}

	private int getCategoryPlacesCount(@NonNull String category) {
		Integer count = categoryPlacesCounts != null ? categoryPlacesCounts.get(category) : null;
		return count != null ? count : 0;
	}

	// Selected values count as values with places, so they are never behind Show all
	@NonNull
	private List<PoiType> getPoiAdditionalsWithPlaces(@NonNull List<PoiType> poiAdditionals) {
		List<PoiType> withPlaces = new ArrayList<>();
		for (PoiType poiType : poiAdditionals) {
			String keyName = poiType.getKeyName().replace('_', ':').toLowerCase(Locale.ROOT);
			if (getPlacesCount(poiType) > 0 || selectedPoiAdditionals.contains(keyName)) {
				withPlaces.add(poiType);
			}
		}
		return withPlaces;
	}

	private void deleteFilter() {
		AlertDialog.Builder builder = new AlertDialog.Builder(requireContext());
		builder.setMessage(R.string.edit_filter_delete_dialog_title);
		builder.setNegativeButton(R.string.shared_string_no, null);
		builder.setPositiveButton(R.string.shared_string_yes, (dialog, which) -> {
			if (app.getPoiFilters().removePoiFilter(filter)) {
				app.showShortToastMessage(R.string.edit_filter_delete_message, filter.getName());
				app.getSearchUICore().refreshCustomPoiFilters();
				QuickSearchDialogFragment quickSearchDialogFragment = (QuickSearchDialogFragment) getParentFragment();
				quickSearchDialogFragment.reloadCategories();
				quickSearchDialogFragment.clearLastWord();
				QuickSearchPoiFilterFragment.this.dismiss();
			}
		});
		builder.create().show();
	}

	private void editFilter() {
		QuickSearchCustomPoiFragment.showInstance(this, filter.getFilterId());
	}

	private void saveFilter() {
		AlertDialog.Builder builder = new AlertDialog.Builder(requireContext());
		builder.setTitle(R.string.access_hint_enter_name);

		TopIndexFilter topIndexFilter = filter.getTopIndexFilter();
		EditText editText = new EditText(getContext());
		editText.setHint(R.string.new_filter);
		editText.setText(filter.getName());

		TextView textView = new TextView(getContext());
		textView.setText(getString(R.string.new_filter_desc));
		textView.setTextAppearance(R.style.TextAppearance_ContextMenuSubtitle);
		LinearLayout ll = new LinearLayout(getContext());
		ll.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
		ll.setOrientation(LinearLayout.VERTICAL);
		ll.setPadding(dpToPx(20f), dpToPx(12f), dpToPx(20f), dpToPx(12f));
		ll.addView(editText, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
		textView.setPadding(dpToPx(4f), dpToPx(6f), dpToPx(4f), dpToPx(4f));
		ll.addView(textView, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

		builder.setView(ll);

		builder.setNegativeButton(R.string.shared_string_cancel, null);
		builder.setPositiveButton(R.string.shared_string_save, (dialog, which) -> {
			String filterName = editText.getText().toString();
			PoiUIFilter nFilter = new PoiUIFilter(filterName, null, filter.getAcceptedTypes(), app);
			if (topIndexFilter != null) {
				nFilter.setTopIndexFilter(topIndexFilter.getTag(), topIndexFilter.getValue());
			}
			applyFilterFields();
			if (!Algorithms.isEmpty(filter.getFilterByName())) {
				nFilter.setSavedFilterByName(filter.getFilterByName());
			}
			if (app.getPoiFilters().createPoiFilter(nFilter, false)) {
				app.showShortToastMessage(R.string.edit_filter_create_message, filterName);
				app.getSearchUICore().refreshCustomPoiFilters();
				QuickSearchDialogFragment fragment = (QuickSearchDialogFragment) getParentFragment();
				if (fragment != null) {
					fragment.replaceQueryWithUiFilter(nFilter, "");
					fragment.reloadCategories();
				}
				dismiss();
			}
		});
		builder.create().show();
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString(QUICK_SEARCH_POI_FILTER_ID_KEY, filterId);
		outState.putString(QUICK_SEARCH_POI_FILTER_BY_NAME_KEY, nameFilterText);
		outState.putStringArrayList(QUICK_SEARCH_POI_FILTER_SELECTED_ADDITIONALS, new ArrayList<>(selectedPoiAdditionals));
		outState.putStringArrayList(QUICK_SEARCH_POI_FILTER_COLLAPSED_CATEGORIES, collapsedCategories);
		outState.putStringArrayList(QUICK_SEARCH_POI_FILTER_SHOW_ALL_CATEGORIES, showAllCategories);
	}

	@Override
	public void onDestroyView() {
		recountHandler.removeCallbacks(recountTask);
		super.onDestroyView();
	}

	@Override
	public void onDismiss(@NonNull DialogInterface dialog) {
		hideKeyboard();
		super.onDismiss(dialog);
		QuickSearchDialogFragment fragment = (QuickSearchDialogFragment) getParentFragment();
		if (fragment != null) {
			fragment.updateContent(null);
		}
	}

	private void hideKeyboard() {
		FragmentActivity activity = getActivity();
		if (activity != null && editText.hasFocus()) {
			AndroidUtils.hideSoftKeyboard(activity, editText);
		}
	}

	public void refreshList() {
		// The edited filter has other types: drop the old counts and count again
		placesCounts = null;
		categoryPlacesCounts = null;
		toolbar.setSubtitle(filter.getName());
		initListItems();
		updateListView();
		countPlaces();
	}

	private void updateListView() {
		adapter.setListItems(getListItems());
	}

	private void applyFilterFields() {
		StringBuilder builder = new StringBuilder();
		if (!Algorithms.isEmpty(nameFilterText)) {
			builder.append(nameFilterText);
		}
		for (String param : selectedPoiAdditionals) {
			if (!Algorithms.isEmpty(builder)) {
				builder.append(" ");
			}
			builder.append(param);
		}
		filter.setFilterByName(builder.toString());
	}

	private void processFilterFields() {
		String filterByName = filter.getFilterByName();
		if (!Algorithms.isEmpty(filterByName)) {
			int index;
			MapPoiTypes poiTypes = app.getPoiTypes();
			Map<String, PoiType> poiAdditionals = filter.getPoiAdditionals();
			Set<String> excludedPoiAdditionalCategories = getExcludedPoiAdditionalCategories();
			List<PoiType> otherAdditionalCategories = poiTypes.getOtherMapCategory().getPoiAdditionalsCategorized();

			if (!excludedPoiAdditionalCategories.contains(OPENING_HOURS)) {
				String keyNameOpen = getString(R.string.shared_string_is_open).replace(' ', '_').toLowerCase(Locale.ROOT);
				String keyNameOpen24 = getString(R.string.shared_string_is_open_24_7).replace(' ', '_').toLowerCase(Locale.ROOT);
				index = filterByName.indexOf(keyNameOpen24);
				if (index != -1) {
					selectedPoiAdditionals.add(keyNameOpen24);
					filterByName = filterByName.replaceAll(keyNameOpen24, "");
				}
				index = filterByName.indexOf(keyNameOpen);
				if (index != -1) {
					selectedPoiAdditionals.add(keyNameOpen);
					filterByName = filterByName.replaceAll(keyNameOpen, "");
				}
			}
			if (poiAdditionals != null) {
				Map<String, List<PoiType>> additionalsMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
				extractPoiAdditionals(poiAdditionals.values(), additionalsMap, excludedPoiAdditionalCategories, true);
				extractPoiAdditionals(otherAdditionalCategories, additionalsMap, excludedPoiAdditionalCategories, true);

				if (!additionalsMap.isEmpty()) {
					List<String> filters = new ArrayList<>(Arrays.asList(filterByName.split(" ")));
					for (Entry<String, List<PoiType>> entry : additionalsMap.entrySet()) {
						for (PoiType poiType : entry.getValue()) {
							String keyName = poiType.getKeyName().replace('_', ':').toLowerCase(Locale.ROOT);
							index = filters.indexOf(keyName);
							if (index != -1) {
								selectedPoiAdditionals.add(keyName);
								filters.remove(index);
							}
						}
					}
					filterByName = TextUtils.join(" ", filters);
				}
			}
			if (!filterByName.trim().isEmpty() && Algorithms.isEmpty(nameFilterText)) {
				nameFilterText = filterByName.trim();
			}
		}
	}

	@NonNull
	private Set<String> getExcludedPoiAdditionalCategories() {
		Set<String> excludedPoiAdditionalCategories = new LinkedHashSet<>();
		if (filter.getAcceptedTypes().isEmpty()) {
			return excludedPoiAdditionalCategories;
		}
		MapPoiTypes poiTypes = app.getPoiTypes();
		PoiCategory topCategory = null;
		for (Entry<PoiCategory, LinkedHashSet<String>> entry : filter.getAcceptedTypes().entrySet()) {
			if (topCategory == null) {
				topCategory = entry.getKey();
			}
			if (entry.getValue() != null) {
				Set<String> excluded = new LinkedHashSet<>();
				for (String keyName : entry.getValue()) {
					PoiType poiType = poiTypes.getPoiTypeByKeyInCategory(topCategory, keyName);
					if (poiType != null) {
						collectExcludedPoiAdditionalCategories(poiType, excluded);
						if (!poiType.isReference()) {
							PoiFilter poiFilter = poiType.getFilter();
							if (poiFilter != null) {
								collectExcludedPoiAdditionalCategories(poiFilter, excluded);
							}
							PoiCategory poiCategory = poiType.getCategory();
							if (poiCategory != null) {
								collectExcludedPoiAdditionalCategories(poiCategory, excluded);
							}
						}
					}
					if (excludedPoiAdditionalCategories.isEmpty()) {
						excludedPoiAdditionalCategories.addAll(excluded);
					} else {
						excludedPoiAdditionalCategories.retainAll(excluded);
					}
					excluded.clear();
				}
			}
		}
		if (topCategory != null && topCategory.getExcludedPoiAdditionalCategories() != null) {
			excludedPoiAdditionalCategories.addAll(topCategory.getExcludedPoiAdditionalCategories());
		}

		return excludedPoiAdditionalCategories;
	}

	private void collectExcludedPoiAdditionalCategories(AbstractPoiType abstractPoiType,
														Set<String> excludedPoiAdditionalCategories) {
		List<String> categories = abstractPoiType.getExcludedPoiAdditionalCategories();
		if (categories != null) {
			excludedPoiAdditionalCategories.addAll(categories);
		}
	}

	private List<PoiFilterListItem> getListItems() {
		MapPoiTypes poiTypes = app.getPoiTypes();

		int groupId = 0;
		List<PoiFilterListItem> items = new ArrayList<>();

		Map<String, PoiType> poiAdditionals = filter.getPoiAdditionals();
		Set<String> excludedPoiAdditionalCategories = getExcludedPoiAdditionalCategories();
		List<PoiType> otherAdditionalCategories = poiTypes.getOtherMapCategory().getPoiAdditionalsCategorized();

		if (!excludedPoiAdditionalCategories.contains(OPENING_HOURS)) {
			items.add(new PoiFilterListItem(PoiFilterListItemType.DIVIDER, 0, null, -1, false, false, false, null, null));
			String keyNameOpen = getString(R.string.shared_string_is_open).replace(' ', '_').toLowerCase(Locale.ROOT);
			items.add(new PoiFilterListItem(PoiFilterListItemType.SWITCH_ITEM,
					R.drawable.ic_action_time, getString(R.string.shared_string_is_open), ++groupId,
					false, false, selectedPoiAdditionals.contains(keyNameOpen), null, keyNameOpen));
			String keyNameOpen24 = getString(R.string.shared_string_is_open_24_7).replace(' ', '_').toLowerCase(Locale.ROOT);
			items.add(new PoiFilterListItem(PoiFilterListItemType.SWITCH_ITEM,
					0, getString(R.string.shared_string_is_open_24_7), groupId, false, false,
					selectedPoiAdditionals.contains(keyNameOpen24), null, keyNameOpen24));
		}
		if (poiAdditionals != null) {
			Map<String, List<PoiType>> additionalsMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
			extractPoiAdditionals(poiAdditionals.values(), additionalsMap, excludedPoiAdditionalCategories, false);
			extractPoiAdditionals(otherAdditionalCategories, additionalsMap, excludedPoiAdditionalCategories, false);
			// labels depend on all values of a category, not only on the visible ones
			Map<String, List<PoiType>> allAdditionalsMap = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
			extractPoiAdditionals(poiAdditionals.values(), allAdditionalsMap, excludedPoiAdditionalCategories, true);
			extractPoiAdditionals(otherAdditionalCategories, allAdditionalsMap, excludedPoiAdditionalCategories, true);

			if (!additionalsMap.isEmpty()) {
				Comparator<PoiType> poiAdditionalsComparator = (p1, p2) -> {
					if (placesCounts != null) {
						int compare = Integer.compare(getPlacesCount(p2), getPlacesCount(p1));
						if (compare != 0) {
							return compare;
						}
					}
					String firstPoiTypeTranslation = poiAdditionalsTranslations.get(p1);
					String secondPoiTypeTranslation = poiAdditionalsTranslations.get(p2);
					if (firstPoiTypeTranslation != null && secondPoiTypeTranslation != null) {
						return firstPoiTypeTranslation.compareTo(secondPoiTypeTranslation);
					} else {
						return 0;
					}
				};
				List<String> categories = new ArrayList<>(additionalsMap.keySet());
				if (placesCounts != null) {
					categories.sort((c1, c2) -> Integer.compare(getCategoryPlacesCount(c2), getCategoryPlacesCount(c1)));
					List<String> otherCategories = new ArrayList<>();
					for (String category : categories) {
						List<PoiType> all = allAdditionalsMap.get(category);
						if (getCategoryPlacesCount(category) == 0
								&& (all == null || getPoiAdditionalsWithPlaces(all).isEmpty())) {
							otherCategories.add(category);
						}
					}
					if (!otherCategories.isEmpty()) {
						categories.removeAll(otherCategories);
						categories.add(OTHER_CATEGORIES);
						if (!collapsedCategories.contains(OTHER_CATEGORIES)) {
							categories.addAll(otherCategories);
						}
					}
				}
				for (String category : categories) {
					if (OTHER_CATEGORIES.equals(category)) {
						items.add(new PoiFilterListItem(PoiFilterListItemType.DIVIDER, 0, null, -1, false, false, false, null, null));
						items.add(new PoiFilterListItem(PoiFilterListItemType.GROUP_HEADER, R.drawable.ic_action_folder_stroke,
								getString(R.string.shared_string_other), ++groupId, true,
								!collapsedCategories.contains(OTHER_CATEGORIES), false, OTHER_CATEGORIES, null));
						continue;
					}
					List<PoiType> categoryValues = additionalsMap.get(category);
					String categoryLocalizedName = poiTypes.getPoiTranslation(category);
					boolean expanded = !collapsedCategories.contains(category);
					boolean showAll = showAllCategories.contains(category);
					items.add(new PoiFilterListItem(PoiFilterListItemType.DIVIDER, 0, null, -1, false, false, false, null, null));

					String categoryIconStr = poiTypes.getPoiAdditionalCategoryIconName(category);
					int categoryIconId = 0;
					if (!Algorithms.isEmpty(categoryIconStr)) {
						categoryIconId = RenderingIcons.getBigIconResourceId(categoryIconStr);
					}
					if (categoryIconId == 0) {
						categoryIconId = getResources().getIdentifier("mx_" + category, "drawable", app.getPackageName());
					}
					if (categoryIconId == 0) {
						categoryIconId = R.drawable.ic_action_folder_stroke;
					}

					List<PoiType> allCategoryPoiAdditionals = allAdditionalsMap.get(category);
					if (allCategoryPoiAdditionals == null) {
						allCategoryPoiAdditionals = categoryValues;
					}
					List<String> translations = new ArrayList<>();
					List<String> osmValues = new ArrayList<>();
					for (PoiType poiType : allCategoryPoiAdditionals) {
						translations.add(poiAdditionalsTranslations.get(poiType));
						osmValues.add(poiType.getOsmValue());
					}
					if (PoiAdditionalLabels.isSingleYes(osmValues)) {
						PoiType poiType = allCategoryPoiAdditionals.get(0);
						String keyName = poiType.getKeyName().replace('_', ':').toLowerCase(Locale.ROOT);
						String label = PoiAdditionalLabels.getSwitchLabel(translations.get(0), categoryLocalizedName);
						items.add(new PoiFilterListItem(PoiFilterListItemType.SWITCH_ITEM, categoryIconId, label,
								++groupId, false, false, selectedPoiAdditionals.contains(keyName), category, keyName,
								placesCounts != null ? getCategoryPlacesCount(category) : -1));
						continue;
					}
					List<String> labels = PoiAdditionalLabels.getGroupLabels(translations, osmValues);
					Map<PoiType, String> poiAdditionalLabels = new HashMap<>();
					for (int i = 0; i < allCategoryPoiAdditionals.size(); i++) {
						poiAdditionalLabels.put(allCategoryPoiAdditionals.get(i), labels.get(i));
					}

					items.add(new PoiFilterListItem(PoiFilterListItemType.GROUP_HEADER,
							categoryIconId, categoryLocalizedName, ++groupId, true, expanded, false, category, null,
							placesCounts != null ? getCategoryPlacesCount(category) : -1));
					List<PoiType> categoryPoiAdditionals = new ArrayList<>(categoryValues);
					boolean hasMore = !showAll && !categoryPoiAdditionals.isEmpty();
					if (placesCounts != null) {
						// up to 5 values with places, the others after Show all; selected values stay
						List<PoiType> sorted = new ArrayList<>(allCategoryPoiAdditionals);
						Collections.sort(sorted, poiAdditionalsComparator);
						boolean showAllCounted = showAllCountedCategories.contains(category);
						List<PoiType> visible = new ArrayList<>();
						for (PoiType poiType : sorted) {
							String keyName = poiType.getKeyName().replace('_', ':').toLowerCase(Locale.ROOT);
							if (showAllCounted || selectedPoiAdditionals.contains(keyName)
									|| (getPlacesCount(poiType) > 0 && visible.size() < MAX_VALUES_WITH_PLACES)) {
								visible.add(poiType);
							}
						}
						if (visible.isEmpty()) {
							visible = sorted;
						}
						categoryPoiAdditionals = expanded ? visible : new ArrayList<>();
						hasMore = expanded && visible.size() < sorted.size();
					}
					Collections.sort(categoryPoiAdditionals, poiAdditionalsComparator);
					for (PoiType poiType : categoryPoiAdditionals) {
						String keyName = poiType.getKeyName().replace('_', ':').toLowerCase(Locale.ROOT);
						String label = poiAdditionalLabels.get(poiType);
						if (label == null) {
							label = poiAdditionalsTranslations.get(poiType);
						}
						items.add(new PoiFilterListItem(PoiFilterListItemType.CHECKBOX_ITEM,
								0, label, groupId, false, false, selectedPoiAdditionals.contains(keyName), category, keyName,
								placesCounts != null ? getPlacesCount(poiType) : -1));
					}
					if (hasMore) {
						items.add(new PoiFilterListItem(PoiFilterListItemType.BUTTON_ITEM,
								0, getString(R.string.shared_string_show_all).toUpperCase(), groupId, false, false, false, category, null));
					}
				}
			}
		}
		return items;
	}

	private void extractPoiAdditionals(Collection<PoiType> poiAdditionals,
									   Map<String, List<PoiType>> additionalsMap,
									   Set<String> excludedPoiAdditionalCategories,
									   boolean extractAll) {
		for (PoiType poiType : poiAdditionals) {
			String category = poiType.getPoiAdditionalCategory();
			if (category == null) {
				category = "";
			}
			if (excludedPoiAdditionalCategories != null && excludedPoiAdditionalCategories.contains(category)) {
				continue;
			}
			if (collapsedCategories.contains(category) && !extractAll) {
				if (!additionalsMap.containsKey(category)) {
					additionalsMap.put(category, new ArrayList<>());
				}
				continue;
			}
			boolean showAll = showAllCategories.contains(category) || extractAll;
			String keyName = poiType.getKeyName().replace('_', ':').toLowerCase(Locale.ROOT);
			if (!poiAdditionalsTranslations.containsKey(poiType)) {
				poiAdditionalsTranslations.put(poiType, poiType.getTranslation());
			}
			if (showAll || poiType.isTopVisible() || selectedPoiAdditionals.contains(keyName.replace(' ', ':'))) {
				List<PoiType> adds = additionalsMap.get(category);
				if (adds == null) {
					adds = new ArrayList<>();
					additionalsMap.put(category, adds);
				}
				if (!adds.contains(poiType)) {
					adds.add(poiType);
				}
			}
		}
	}

	private void initListItems() {
		Map<String, PoiType> poiAdditionals = filter.getPoiAdditionals();
		Set<String> excludedPoiAdditionalCategories = getExcludedPoiAdditionalCategories();
		List<PoiType> otherAdditionalCategories = app.getPoiTypes().getOtherMapCategory().getPoiAdditionalsCategorized();
		if (poiAdditionals != null) {
			initPoiAdditionals(poiAdditionals.values(), excludedPoiAdditionalCategories);
			initPoiAdditionals(otherAdditionalCategories, excludedPoiAdditionalCategories);
		}
	}

	private void initPoiAdditionals(Collection<PoiType> poiAdditionals,
									Set<String> excludedPoiAdditionalCategories) {
		Set<String> selectedCategories = new LinkedHashSet<>();
		Set<String> topTrueOnlyCategories = new LinkedHashSet<>();
		Set<String> topFalseOnlyCategories = new LinkedHashSet<>();
		for (PoiType poiType : poiAdditionals) {
			String category = poiType.getPoiAdditionalCategory();
			if (category != null) {
				topTrueOnlyCategories.add(category);
				topFalseOnlyCategories.add(category);
			}
		}
		for (PoiType poiType : poiAdditionals) {
			String category = poiType.getPoiAdditionalCategory();
			if (category == null) {
				category = "";
			}
			if (excludedPoiAdditionalCategories != null && excludedPoiAdditionalCategories.contains(category)) {
				topTrueOnlyCategories.remove(category);
				topFalseOnlyCategories.remove(category);
				continue;
			}
			if (!poiType.isTopVisible()) {
				topTrueOnlyCategories.remove(category);
			} else {
				topFalseOnlyCategories.remove(category);
			}
			String keyName = poiType.getKeyName().replace('_', ':').replace(' ', ':').toLowerCase(Locale.ROOT);
			if (selectedPoiAdditionals.contains(keyName)) {
				selectedCategories.add(category);
			}
		}
		for (String category : topTrueOnlyCategories) {
			if (!showAllCategories.contains(category)) {
				showAllCategories.add(category);
			}
		}
		for (String category : topFalseOnlyCategories) {
			if (!collapsedCategories.contains(category) && !showAllCategories.contains(category)) {
				if (!selectedCategories.contains(category)) {
					collapsedCategories.add(category);
				}
				showAllCategories.add(category);
			}
		}
	}

	public static void showInstance(@NonNull DialogFragment parentFragment,
	                                @Nullable String filterByName, @Nullable String filterId) {
		FragmentManager manager = parentFragment.getChildFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			Bundle bundle = new Bundle();
			if (filterByName != null) {
				bundle.putString(QUICK_SEARCH_POI_FILTER_BY_NAME_KEY, filterByName);
			}
			if (filterId != null) {
				bundle.putString(QUICK_SEARCH_POI_FILTER_ID_KEY, filterId);
			}
			QuickSearchPoiFilterFragment fragment = new QuickSearchPoiFilterFragment();
			fragment.setArguments(bundle);
			fragment.show(manager, TAG);
		}
	}

	private class PoiFilterListAdapter extends ArrayAdapter<PoiFilterListItem> {
		private final OsmandApplication app;

		PoiFilterListAdapter(OsmandApplication app, List<PoiFilterListItem> items) {
			super(app, R.layout.poi_filter_list_item, items);
			this.app = app;
		}

		public void setListItems(List<PoiFilterListItem> items) {
			setNotifyOnChange(false);
			clear();
			for (PoiFilterListItem item : items) {
				add(item);
			}
			setNotifyOnChange(true);
			notifyDataSetChanged();
		}

		@Override
		public int getItemViewType(int position) {
			PoiFilterListItem item = getItem(position);
			return item != null && item.type == PoiFilterListItemType.DIVIDER ? 1 : 0;
		}

		@Override
		public int getViewTypeCount() {
			return 2;
		}

		public void toggleSwitch(PoiFilterListItem item, boolean isChecked) {
			item.checked = isChecked;
			if (item.checked) {
				selectedPoiAdditionals.add(item.keyName);
			} else {
				selectedPoiAdditionals.remove(item.keyName);
			}
			updateApplyButton();
		}

		public void toggleCheckbox(PoiFilterListItem item, CheckBox checkBox, boolean isChecked) {
			if (checkBox != null) {
				checkBox.setChecked(isChecked);
			}
			item.checked = isChecked;
			if (item.checked) {
				selectedPoiAdditionals.add(item.keyName);
			} else {
				selectedPoiAdditionals.remove(item.keyName);
			}
			updateApplyButton();
		}

		@NonNull
		@Override
		public View getView(int position, View convertView, ViewGroup parent) {
			PoiFilterListItem item = getItem(position);
			PoiFilterListItem nextItem = position < getCount() - 1 ? getItem(position + 1) : null;

			int viewType = getItemViewType(position);

			View view;
			if (convertView == null) {
				if (viewType == 0) {
					view = inflate(R.layout.poi_filter_list_item);
				} else {
					view = inflate(R.layout.list_item_divider);
					view.setOnClickListener(null);
				}
			} else {
				view = convertView;
			}

			if (viewType == 1) {
				return view;
			}

			ImageView icon = view.findViewById(R.id.icon);
			TextViewEx titleRegular = view.findViewById(R.id.titleRegular);
			TextViewEx titleBold = view.findViewById(R.id.titleBold);
			TextViewEx titleButton = view.findViewById(R.id.titleButton);
			SwitchCompat switchItem = view.findViewById(R.id.switchItem);
			CheckBox checkBoxItem = view.findViewById(R.id.checkboxItem);
			ImageView expandItem = view.findViewById(R.id.expandItem);
			TextView countView = view.findViewById(R.id.count);
			View divider = view.findViewById(R.id.divider);

			if (item != null) {
				if (nextItem != null && nextItem.groupIndex == item.groupIndex) {
					divider.setVisibility(View.VISIBLE);
				} else {
					divider.setVisibility(View.GONE);
				}

				if (item.iconId != 0) {
					icon.setImageDrawable(getIcon(item.iconId, nightMode
							? R.color.card_and_list_background_light
							: R.color.icon_color_default_light));
					icon.setVisibility(View.VISIBLE);
				} else {
					icon.setVisibility(View.GONE);
				}
				switchItem.setOnCheckedChangeListener(null);
				checkBoxItem.setOnCheckedChangeListener(null);
				countView.setText(String.valueOf(item.count));
				countView.setVisibility(item.count > 0 ? View.VISIBLE : View.GONE);
				switch (item.type) {
					case GROUP_HEADER:
						titleBold.setText(item.text);
						if (item.expandable) {
							expandItem.setImageDrawable(item.expanded ?
									app.getUIUtilities().getThemedIcon(R.drawable.ic_action_arrow_up) :
									app.getUIUtilities().getThemedIcon(R.drawable.ic_action_arrow_down));
							expandItem.setVisibility(View.VISIBLE);
						} else {
							expandItem.setVisibility(View.GONE);
						}
						titleBold.setVisibility(View.VISIBLE);
						titleButton.setVisibility(View.GONE);
						titleRegular.setVisibility(View.GONE);
						switchItem.setVisibility(View.GONE);
						checkBoxItem.setVisibility(View.GONE);
						break;
					case SWITCH_ITEM:
						titleRegular.setText(item.text);
						titleRegular.setVisibility(View.VISIBLE);
						switchItem.setVisibility(View.VISIBLE);
						switchItem.setChecked(item.checked);
						switchItem.setOnCheckedChangeListener((buttonView, isChecked) -> {
							toggleSwitch(item, isChecked);
						});
						titleBold.setVisibility(View.GONE);
						titleButton.setVisibility(View.GONE);
						expandItem.setVisibility(View.GONE);
						checkBoxItem.setVisibility(View.GONE);
						break;
					case CHECKBOX_ITEM:
						titleRegular.setText(item.text);
						titleRegular.setVisibility(View.VISIBLE);
						checkBoxItem.setVisibility(View.VISIBLE);
						checkBoxItem.setChecked(item.checked);
						checkBoxItem.setOnCheckedChangeListener((buttonView, isChecked) -> {
							toggleCheckbox(item, checkBoxItem, isChecked);
						});
						switchItem.setVisibility(View.GONE);
						titleBold.setVisibility(View.GONE);
						titleButton.setVisibility(View.GONE);
						expandItem.setVisibility(View.GONE);
						break;
					case BUTTON_ITEM:
						titleButton.setText(item.text);
						titleButton.setVisibility(View.VISIBLE);
						checkBoxItem.setVisibility(View.GONE);
						switchItem.setVisibility(View.GONE);
						titleBold.setVisibility(View.GONE);
						titleRegular.setVisibility(View.GONE);
						expandItem.setVisibility(View.GONE);
						break;
				}
			}
			return view;
		}
	}

	public enum PoiFilterListItemType {
		DIVIDER,
		GROUP_HEADER,
		SWITCH_ITEM,
		CHECKBOX_ITEM,
		BUTTON_ITEM
	}

	public static class PoiFilterListItem {
		private final PoiFilterListItemType type;
		private final int iconId;
		private final String text;
		private final int groupIndex;
		private final boolean expandable;
		private final boolean expanded;
		private boolean checked;
		private final String category;
		private final String keyName;
		private final int count;

		public PoiFilterListItem(PoiFilterListItemType type, int iconId, String text, int groupIndex,
								 boolean expandable, boolean expanded, boolean checked, String category,
								 String keyName) {
			this(type, iconId, text, groupIndex, expandable, expanded, checked, category, keyName, -1);
		}

		public PoiFilterListItem(PoiFilterListItemType type, int iconId, String text, int groupIndex,
								 boolean expandable, boolean expanded, boolean checked, String category,
								 String keyName, int count) {
			this.type = type;
			this.iconId = iconId;
			this.text = text;
			this.groupIndex = groupIndex;
			this.expandable = expandable;
			this.expanded = expanded;
			this.checked = checked;
			this.category = category;
			this.keyName = keyName;
			this.count = count;
		}
	}

	@Override
	public String getAnalyticsScreen() {
		return "quick_search_poi_filter";
	}
}
