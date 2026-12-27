package net.osmand.plus.search.dialogs;

import static net.osmand.plus.search.listitems.QuickSearchBannerListItem.ButtonItem;
import static net.osmand.plus.search.listitems.QuickSearchBannerListItem.INVALID_ID;
import static net.osmand.plus.search.listitems.QuickSearchListItemType.BOTTOM_SHADOW;
import static net.osmand.plus.search.listitems.QuickSearchListItemType.CARD_DIVIDER;
import static net.osmand.plus.search.listitems.QuickSearchListItemType.HEADER;
import static net.osmand.plus.search.listitems.QuickSearchListItemType.SEARCH_MORE;
import static net.osmand.plus.search.listitems.QuickSearchListItemType.TOP_SHADOW;
import static net.osmand.search.core.ObjectType.POI_TYPE;

import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentActivity;

import net.osmand.data.Amenity;
import net.osmand.data.LatLon;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.chooseplan.ChoosePlanFragment;
import net.osmand.plus.chooseplan.OsmAndFeature;
import net.osmand.plus.download.DownloadIndexesThread;
import net.osmand.plus.download.IndexItem;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.plugins.accessibility.AccessibilityAssistant;
import net.osmand.plus.poi.PoiUIFilter;
import net.osmand.plus.search.MapObjectViewHolder;
import net.osmand.plus.search.SearchResultViewHolder;
import net.osmand.plus.search.SearchTrackData;
import net.osmand.plus.search.SearchTrackDataResolver;
import net.osmand.plus.search.WikiItemViewHolder;
import net.osmand.plus.search.listitems.*;
import net.osmand.plus.track.data.GPXInfo;
import net.osmand.plus.track.helpers.GpxUiHelper;
import net.osmand.plus.utils.*;
import net.osmand.plus.utils.UpdateLocationUtils.UpdateLocationViewCache;
import net.osmand.search.SearchUICore;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.SearchResult;
import net.osmand.search.core.SearchWord;
import net.osmand.shared.gpx.GpxHelper;
import net.osmand.shared.settings.enums.MetricsConstants;
import net.osmand.util.Algorithms;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

public class QuickSearchListAdapter extends ArrayAdapter<QuickSearchListItem> {

	private static final int SPATIAL_SEARCH_RADIUS_STEP = 50;

	private final OsmandApplication app;
	private final FragmentActivity activity;
	private AccessibilityAssistant accessibilityAssistant;
	private final LayoutInflater inflater;
	private final boolean nightMode;
	@Nullable
	private PoiUIFilter poiUIFilter;
	@NonNull
	private final Calendar calendar = Calendar.getInstance();
	private boolean useMapCenter;

	private final int dividerMargin;
	private final int bigDividerMargin;
	private final int dp1;

	private boolean hasSearchMoreItem;

	private OnSelectionListener selectionListener;
	private boolean selectionMode;
	private boolean selectAll;
	private boolean exploreHistoryCard;
	private final List<QuickSearchListItem> selectedItems = new ArrayList<>();
	private final List<QuickSearchListItem> itemsToRemove = new ArrayList<>();
	private final UpdateLocationViewCache updateLocationViewCache;
	private final SearchTrackDataResolver trackDataResolver;

	public interface OnSelectionListener {

		void onUpdateSelectionMode(List<QuickSearchListItem> selectedItems);

		void reloadData();
	}

	public QuickSearchListAdapter(@NonNull OsmandApplication app,
	                              @NonNull FragmentActivity activity, boolean nightMode) {
		super(activity, R.layout.search_list_item);
		this.app = app;
		this.activity = activity;
		this.nightMode = nightMode;
		this.inflater = UiUtilities.getInflater(activity, nightMode);

		dividerMargin = AndroidUtils.dpToPx(app, 16);
		bigDividerMargin = AndroidUtils.dpToPx(app, 72);
		dp1 = AndroidUtils.dpToPx(app, 1f);
		updateLocationViewCache = UpdateLocationUtils.getUpdateLocationViewCache(activity);
		trackDataResolver = new SearchTrackDataResolver(app, this::notifyDataSetChanged);
	}

	/**
	 * Stops track metadata updates. Should be called when the owning screen is destroyed
	 */
	public void release() {
		trackDataResolver.release();
	}

	public void setAccessibilityAssistant(AccessibilityAssistant accessibilityAssistant) {
		this.accessibilityAssistant = accessibilityAssistant;
	}

	public OnSelectionListener getSelectionListener() {
		return selectionListener;
	}

	public void setSelectionListener(OnSelectionListener selectionListener) {
		this.selectionListener = selectionListener;
	}

	public boolean isUseMapCenter() {
		return useMapCenter;
	}

	public void setUseMapCenter(boolean useMapCenter) {
		if (this.useMapCenter != useMapCenter) {
			this.useMapCenter = useMapCenter;
			notifyDataSetChanged();
		}
	}

	public void setExploreHistoryCard(boolean exploreHistoryCard) {
		this.exploreHistoryCard = exploreHistoryCard;
	}

	public boolean isSelectionMode() {
		return selectionMode;
	}

	public void setSelectionMode(boolean selectionMode, int position) {
		this.selectionMode = selectionMode;
		selectAll = false;
		selectedItems.clear();
		if (position != -1) {
			QuickSearchListItem item = getItem(position);
			selectedItems.add(item);
		}
		if (selectionMode) {
			QuickSearchSelectAllListItem selectAllListItem = new QuickSearchSelectAllListItem(app, null, null);
			insertListItem(selectAllListItem, 0);
			if (selectionListener != null) {
				selectionListener.onUpdateSelectionMode(selectedItems);
			}
		} else {
			if (selectionListener != null) {
				selectionListener.reloadData();
			}
		}
		//notifyDataSetInvalidated();
	}

	public List<QuickSearchListItem> getSelectedItems() {
		return selectedItems;
	}

	public void setListItems(List<QuickSearchListItem> items) {
		setNotifyOnChange(false);
		clear();
		hasSearchMoreItem = false;
		for (QuickSearchListItem item : items) {
			add(item);
			if (!hasSearchMoreItem && item.getType() == SEARCH_MORE) {
				hasSearchMoreItem = true;
			}
		}
		setNotifyOnChange(true);
		notifyDataSetChanged();
	}

	public void addListItem(@NonNull QuickSearchListItem item) {
		if (hasSearchMoreItem && item.getType() == SEARCH_MORE) {
			return;
		}
		setNotifyOnChange(false);
		add(item);
		if (item.getType() == SEARCH_MORE) {
			hasSearchMoreItem = true;
		}
		setNotifyOnChange(true);
		notifyDataSetChanged();
	}

	public void insertListItem(@NonNull QuickSearchListItem item, int index) {
		if (hasSearchMoreItem && item.getType() == SEARCH_MORE) {
			return;
		}
		setNotifyOnChange(false);
		insert(item, index);
		if (item.getType() == SEARCH_MORE) {
			hasSearchMoreItem = true;
		}
		setNotifyOnChange(true);
		notifyDataSetChanged();
	}

	@Override
	public boolean isEnabled(int position) {
		if (position < 0 || position >= getCount()) {
			return false;
		}
		QuickSearchListItem item = getItem(position);
		QuickSearchListItemType type = item != null ? item.getType() : null;
		return type != null && type != HEADER && type != TOP_SHADOW && type != BOTTOM_SHADOW
				&& type != SEARCH_MORE;
	}

	@Override
	public int getItemViewType(int position) {
		return getItem(position).getType().ordinal();
	}

	@Override
	public int getViewTypeCount() {
		return QuickSearchListItemType.values().length;
	}

	@NonNull
	@Override
	public View getView(int position, View convertView, @NonNull ViewGroup parent) {
		QuickSearchListItem listItem = getItem(position);
		QuickSearchListItemType type = listItem.getType();
		SearchResult searchResult = listItem.getSearchResult();

		View view;
		boolean useBigDividerMargin = false;
		if (type == QuickSearchListItemType.BANNER) {
			view = bindBannerItem(convertView, listItem);
		} else if (type == QuickSearchListItemType.FREE_VERSION_BANNER) {
			view = bindFreeVersionBannerItem(convertView);
		} else if (type == SEARCH_MORE) {
			view = bindSearchMoreItem(convertView, listItem);
		} else if (type == QuickSearchListItemType.BUTTON) {
			if (listItem instanceof QuickSearchSimpleButtonListItem) {
				view = bindSimpleButtonItem(convertView, listItem);
			} else {
				view = bindButtonItem(convertView, listItem);
			}
		} else if (type == QuickSearchListItemType.SELECT_ALL) {
			view = bindSelectAllItem(position, convertView);
		} else if (type == HEADER) {
			view = bindHeaderItem(convertView, listItem);
		} else if (type == TOP_SHADOW) {
			return bindTopShadowItem(convertView);
		} else if (type == BOTTOM_SHADOW) {
			return bindBottomShadowItem(convertView);
		} else if (type == CARD_DIVIDER) {
			return bindCardDividerItem(convertView);
		} else if (searchResult != null && (ObjectType.isAddress(searchResult.objectType) ||
				searchResult.object instanceof Amenity amenity && amenity.getType().isAdministrative())
		) {
			view = bindAdministrativeItem(convertView, listItem);
		} else if (type == QuickSearchListItemType.SEARCH_RESULT &&
				(poiUIFilter != null && poiUIFilter.isWikiFilter())) {
			return bindWikiItem(convertView, listItem);
		} else if (type == QuickSearchListItemType.DISABLED_HISTORY) {
			view = bindDisabledHistoryItem(listItem, convertView);
		} else {
			view = bindSearchResultItem(position, convertView, listItem);
			useBigDividerMargin = !isLayoutIdChanged(view, R.layout.search_list_item);
		}

		setupBackground(position, view, listItem);
		setupDivider(position, view, listItem, useBigDividerMargin);
		ViewCompat.setAccessibilityDelegate(view, accessibilityAssistant);
		return view;
	}

	private View bindBannerItem(@Nullable View convertView,
	                            @NonNull QuickSearchListItem listItem) {
		QuickSearchBannerListItem banner = (QuickSearchBannerListItem) listItem;
		View view = getConvertView(convertView, R.layout.search_banner_list_item);
		((TextView) view.findViewById(R.id.empty_search_description)).setText(R.string.nothing_found_descr);

		SearchUICore searchUICore = app.getSearchUICore().getCore();
		SearchPhrase searchPhrase = searchUICore.getPhrase();

		String textTitle;
		int minimalSearchRadius = searchUICore.getMinimalSearchRadius(searchPhrase);
		if (searchUICore.isSearchMoreAvailable(searchPhrase) && minimalSearchRadius != Integer.MAX_VALUE) {
			textTitle = app.getString(R.string.nothing_found_in_radius) + " "
					+ getFormattedSearchRadius(app, searchPhrase, minimalSearchRadius);
		} else {
			textTitle = app.getString(R.string.search_nothing_found);
		}
		((TextView) view.findViewById(R.id.empty_search_title)).setText(textTitle);

		ViewGroup buttonContainer = view.findViewById(R.id.buttons_container);
		if (buttonContainer != null) {
			buttonContainer.removeAllViews();
			for (ButtonItem button : banner.getButtonItems()) {
				View v = inflater.inflate(R.layout.search_banner_button_list_item, null);
				TextView title = v.findViewById(R.id.title);
				title.setText(button.getTitle());
				ImageView icon = v.findViewById(R.id.icon);
				if (button.getIconId() != INVALID_ID) {
					icon.setImageResource(button.getIconId());
					icon.setVisibility(View.VISIBLE);
				} else {
					icon.setVisibility(View.GONE);
				}
				v.setOnClickListener(button.getListener());
				buttonContainer.addView(v);
			}
		}
		return view;
	}

	private View bindFreeVersionBannerItem(@Nullable View convertView) {
		View view = getConvertView(convertView, R.layout.read_wikipedia_ofline_banner);
		View btnGet = view.findViewById(R.id.btn_get);
		if (btnGet != null) {
			btnGet.setOnClickListener(
					v -> ChoosePlanFragment.showInstance(activity, OsmAndFeature.WIKIPEDIA));
		}
		return view;
	}

	private View bindDisabledHistoryItem(@NonNull QuickSearchListItem listItem, @Nullable View convertView) {
		QuickSearchDisabledHistoryItem disabledHistoryItem = (QuickSearchDisabledHistoryItem) listItem;

		View view = getConvertView(convertView, R.layout.quick_search_disabled_history_card);
		View settingsButton = view.findViewById(R.id.settings_button_container);
		View settingsButtonDescr = view.findViewById(R.id.settings_button);
		settingsButton.setOnClickListener(disabledHistoryItem.getOnClickListener());
		settingsButtonDescr.setOnClickListener(disabledHistoryItem.getOnClickListener());

		return view;
	}

	private View bindSearchMoreItem(@Nullable View convertView,
	                                @NonNull QuickSearchListItem listItem) {
		View view = getConvertView(convertView, R.layout.search_more_list_item);

		((TextView) view.findViewById(R.id.title)).setText(listItem.getSpannableName());

		QuickSearchMoreListItem searchMoreItem = (QuickSearchMoreListItem) listItem;
		int emptyDescId = searchMoreItem.isSearchMoreAvailable() ? R.string.nothing_found_descr : R.string.modify_the_search_query;
		((TextView) view.findViewById(R.id.empty_search_description)).setText(emptyDescId);

		boolean emptySearchVisible = searchMoreItem.isEmptySearch() && !searchMoreItem.isInterruptedSearch();
		boolean moreDividerVisible = emptySearchVisible && searchMoreItem.isSearchMoreAvailable();
		view.findViewById(R.id.empty_search).setVisibility(emptySearchVisible ? View.VISIBLE : View.GONE);
		view.findViewById(R.id.more_divider).setVisibility(moreDividerVisible ? View.VISIBLE : View.GONE);
		SearchUICore searchUICore = app.getSearchUICore().getCore();
		SearchPhrase searchPhrase = searchUICore.getPhrase();

		String textTitle;
		int minimalSearchRadius = searchUICore.getMinimalSearchRadius(searchPhrase);
		if (searchUICore.isSearchMoreAvailable(searchPhrase) && minimalSearchRadius != Integer.MAX_VALUE) {
			textTitle = app.getString(R.string.nothing_found_in_radius) + " "
					+ getFormattedSearchRadius(app, searchPhrase, minimalSearchRadius);
		} else {
			textTitle = app.getString(R.string.search_nothing_found);
		}
		((TextView) view.findViewById(R.id.empty_search_title)).setText(textTitle);
		View primaryButton = view.findViewById(R.id.primary_button);

		((TextView) view.findViewById(R.id.title)).setText(searchMoreItem.hasCustomName()
				? searchMoreItem.getName()
				: getIncreaseSearchButtonTitle(app, searchPhrase));

		primaryButton.setVisibility(searchMoreItem.isSearchMoreAvailable() ? View.VISIBLE : View.GONE);
		primaryButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				((QuickSearchMoreListItem) listItem).onPrimaryButtonClick();
			}
		});

		View secondaryButton = view.findViewById(R.id.secondary_button);
		secondaryButton.setVisibility(searchMoreItem.isSecondaryButtonVisible() ?
				View.VISIBLE : View.GONE);
		secondaryButton.setOnClickListener(new View.OnClickListener() {
			@Override
			public void onClick(View view) {
				searchMoreItem.onSecondaryButtonClick();
			}
		});
		return view;
	}

	private View bindButtonItem(@Nullable View convertView,
	                            @NonNull QuickSearchListItem listItem) {
		View view = getConvertView(convertView, R.layout.search_custom_list_item);
		((ImageView) view.findViewById(R.id.imageView)).setImageDrawable(listItem.getIcon());
		((TextView) view.findViewById(R.id.title)).setText(listItem.getSpannableName());
		return view;
	}

	private View bindSimpleButtonItem(@Nullable View convertView,
	                                  @NonNull QuickSearchListItem listItem) {
		View view = getConvertView(convertView, R.layout.card_action_button);
		((TextView) view.findViewById(R.id.action_title)).setText(listItem.getName());
		return view;
	}

	private View bindSelectAllItem(int position,
	                               @Nullable View convertView) {
		View view = getConvertView(convertView, R.layout.select_all_list_item);
		CheckBox ch = view.findViewById(R.id.toggle_item);
		ch.setVisibility(View.VISIBLE);
		ch.setChecked(selectAll);
		ch.setOnClickListener(new View.OnClickListener() {

			@Override
			public void onClick(View v) {
				toggleCheckbox(position, ch);
			}
		});
		return view;
	}

	private View bindHeaderItem(@Nullable View convertView,
	                            @NonNull QuickSearchListItem listItem) {
		View view = getConvertView(convertView, R.layout.search_header_list_item);
		view.findViewById(R.id.top_divider)
				.setVisibility(((QuickSearchHeaderListItem) listItem).isShowTopDivider() ? View.VISIBLE : View.GONE);
		((TextView) view.findViewById(R.id.title)).setText(listItem.getSpannableName());
		return view;
	}

	private View bindTopShadowItem(@Nullable View convertView) {
		return getConvertView(convertView, R.layout.list_shadow_header);
	}

	private View bindBottomShadowItem(@Nullable View convertView) {
		return getConvertView(convertView, R.layout.list_shadow_footer);
	}

	private View bindCardDividerItem(@Nullable View convertView) {
		return getConvertView(convertView, R.layout.list_item_divider);
	}

	private View bindAdministrativeItem(@Nullable View convertView, @NonNull QuickSearchListItem item) {
		View view = getConvertView(convertView, R.layout.search_list_item_administrative);
		MapObjectViewHolder viewHolder = (MapObjectViewHolder) view.getTag(R.id.view_holder_as_tag);
		if (viewHolder == null) {
			viewHolder = new MapObjectViewHolder(view, updateLocationViewCache);
			view.setTag(R.id.view_holder_as_tag, viewHolder);
		}
		viewHolder.setNightMode(nightMode);
		viewHolder.bindItem(item, useMapCenter);
		View searchAddressButton = view.findViewById(R.id.search_address_button);
		QuickSearchCityListItem cityItem = item instanceof QuickSearchCityListItem city ? city : null;
		AndroidUiHelper.updateVisibility(searchAddressButton, cityItem != null);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.image_container), cityItem == null);
		searchAddressButton.setOnClickListener(cityItem != null ? cityItem.getSearchAddressListener() : null);
		return view;
	}

	@NonNull
	private View bindWikiItem(@Nullable View convertView, @NonNull QuickSearchListItem item) {
		QuickSearchWikiItem wikiItem = new QuickSearchWikiItem(app, item.getSearchResult());
		View view = getConvertView(convertView, R.layout.search_nearby_item_vertical);
		WikiItemViewHolder holder = new WikiItemViewHolder(view, updateLocationViewCache, nightMode);
		holder.bindItem(wikiItem, useMapCenter);
		return view;
	}

	private View bindSearchResultItem(int position, @Nullable View convertView,
	                                  @NonNull QuickSearchListItem listItem) {
		View view;
		SearchResult searchResult = listItem.getSearchResult();
		if (searchResult != null && searchResult.objectType == ObjectType.INDEX_ITEM) {
			view = getConvertView(convertView, R.layout.search_download_map_list_item);
			IndexItem indexItem = (IndexItem) searchResult.relatedObject;
			bindIndexItem(view, indexItem, activity, nightMode);
			if (indexItem.isDownloaded()) {
				// remove item after downloading
				removeItemDelayed(listItem);
			}
		} else if (searchResult != null && searchResult.objectType == ObjectType.GPX_TRACK) {
			view = getConvertView(convertView, R.layout.search_list_item_full);
			SearchTrackData trackData = trackDataResolver.resolve((GPXInfo) searchResult.relatedObject);
			SearchResultViewHolder.bindTrackSearchResult(view, listItem, trackData, nightMode);
			setupCheckBox(position, view, listItem);
			updateCompass(view, listItem, updateLocationViewCache, useMapCenter, trackData.getStartLocation());
		} else if (searchResult != null && searchResult.objectType == ObjectType.POI) {
			view = getConvertView(convertView, R.layout.search_list_item_full);
			SearchResultViewHolder.bindPOISearchResult(view, listItem, nightMode, calendar);
			setupCheckBox(position, view, listItem);
			updateCompass(view, listItem, updateLocationViewCache, useMapCenter);
		} else if (listItem.isSpatialCategorySearchResult()) {
			view = bindSpatialCategorySearchResultItem(position, convertView, listItem);
		} else if (listItem.isDestinationHistoryItem()) {
			view = getConvertView(convertView, R.layout.search_list_item_full);
			SearchResultViewHolder.bindFullSearchResult(view, listItem);
			updateCompass(view, listItem, updateLocationViewCache, useMapCenter);
			setupCheckBox(position, view, listItem);
		} else if (SearchResultViewHolder.isCoordinatesItem(searchResult)) {
			view = getConvertView(convertView, R.layout.search_legacy_history_list_item);
			SearchResultViewHolder.bindSearchResult(view, listItem, calendar);
			SearchResultViewHolder.bindCoordinatesSearchResult(view, listItem);
			updateCompass(view, listItem, updateLocationViewCache, useMapCenter);
			setupCheckBox(position, view, listItem);
		} else if (searchResult != null && searchResult.objectType == ObjectType.POI_TYPE && listItem.isHistoryItem()) {
			view = getConvertView(convertView, R.layout.search_category_list_item);
			SearchResultViewHolder.bindSearchResult(view, listItem, calendar);
			updateCompass(view, listItem, updateLocationViewCache, useMapCenter);
			setupCheckBox(position, view, listItem);
		} else if (listItem.isHistoryItem()) {
			view = getConvertView(convertView, R.layout.search_legacy_history_list_item);
			SearchResultViewHolder.bindSearchResult(view, listItem, calendar);
			updateCompass(view, listItem, updateLocationViewCache, useMapCenter);
			setupCheckBox(position, view, listItem);
		} else {
			view = getConvertView(convertView, R.layout.search_list_item);
			SearchResultViewHolder.bindSearchResult(view, listItem, calendar);
			updateCompass(view, listItem, updateLocationViewCache, useMapCenter);
			setupCheckBox(position, view, listItem);
		}
		return view;
	}

	/**
	 * Schedules the item removal for the next UI message instead of removing it right away.
	 * {@link #getView(int, View, ViewGroup)} is called from a layout pass, and modifying the
	 * adapter content there leaves the list view with a stale item count for the rest of that
	 * pass, which ends up in an {@link IndexOutOfBoundsException} on the following positions.
	 */
	private void removeItemDelayed(@NonNull QuickSearchListItem item) {
		if (itemsToRemove.contains(item)) {
			return;
		}
		itemsToRemove.add(item);
		if (itemsToRemove.size() == 1) {
			app.runInUIThread(() -> {
				setNotifyOnChange(false);
				for (QuickSearchListItem itemToRemove : itemsToRemove) {
					remove(itemToRemove);
				}
				itemsToRemove.clear();
				setNotifyOnChange(true);
				notifyDataSetChanged();
			});
		}
	}

	private View bindSpatialCategorySearchResultItem(int position, @Nullable View convertView,
	                                                 @NonNull QuickSearchListItem listItem) {
		View view = getConvertView(convertView, R.layout.search_list_item);
		SearchResultViewHolder.bindSpatialCategorySearchResult(view, listItem);
		updateCompass(view, listItem, updateLocationViewCache, useMapCenter);
		setupCheckBox(position, view, listItem);
		return view;
	}

	public static void bindIndexItem(@NonNull View view,
	                                 @NonNull IndexItem indexItem,
	                                 FragmentActivity activity,
	                                 boolean nightMode) {
		OsmandApplication app = (OsmandApplication) view.getContext().getApplicationContext();
		UiUtilities iconsCache = app.getUIUtilities();
		DownloadIndexesThread thread = app.getDownloadThread();

		DateFormat dateFormat = android.text.format.DateFormat.getMediumDateFormat(app);
		TextView tvName = view.findViewById(R.id.title);
		TextView tvDesc = view.findViewById(R.id.description);
		ImageView ivButton = view.findViewById(R.id.secondaryIcon);
		ProgressBar pbProgress = view.findViewById(R.id.progressBar);

		int activeColorId = ColorUtilities.getActiveColorId(nightMode);
		int defaultIconColorId = ColorUtilities.getDefaultIconColorId(nightMode);

		String name = indexItem.getVisibleName(app, app.getRegions(), false);
		tvName.setText(name);

		Drawable buttonDrawable = null;
		boolean isDownloading = indexItem.isDownloading(thread);
		if (!isDownloading) {
			pbProgress.setVisibility(View.GONE);
			tvDesc.setVisibility(View.VISIBLE);

			String pattern = app.getString(R.string.ltr_or_rtl_combine_via_bold_point);
			String size = indexItem.getSizeDescription(app);
			String type = indexItem.getType().getString(app);
			String date = indexItem.getDate(dateFormat, true);
			String description = String.format(pattern, type, date);
			description = String.format(pattern, size, description);
			tvDesc.setText(description);
			buttonDrawable = iconsCache.getIcon(R.drawable.ic_action_gsave_dark, activeColorId);
		} else {
			pbProgress.setVisibility(View.VISIBLE);
			tvDesc.setVisibility(View.GONE);

			int progress = -1;
			if (thread.getCurrentDownloadingItem() == indexItem) {
				progress = (int) thread.getCurrentDownloadProgress();
			}
			pbProgress.setIndeterminate(progress < 0);
			pbProgress.setProgress(progress);
			buttonDrawable = iconsCache.getIcon(R.drawable.ic_action_remove_dark, defaultIconColorId);
		}
		ivButton.setImageDrawable(buttonDrawable);
	}

	public static void bindGpxTrack(@NonNull View view, @NonNull QuickSearchListItem listItem, @Nullable GPXInfo gpxInfo) {
		SearchResult searchResult = listItem.getSearchResult();
		String gpxTitle = GpxHelper.INSTANCE.getGpxTitle(searchResult.localeName);
		OsmandApplication app = (OsmandApplication) view.getContext().getApplicationContext();
		GpxUiHelper.updateGpxInfoView(app, view, gpxTitle, listItem.getIcon(), gpxInfo);
	}


	@SuppressWarnings("unchecked")
	@NonNull
	private <T extends View> T getConvertView(@Nullable View convertView, int layoutId) {
		if (convertView == null || isLayoutIdChanged(convertView, layoutId)) {
			convertView = inflater.inflate(layoutId, null);
			convertView.setTag(layoutId);
		}
		return (T) convertView;
	}

	private boolean isLayoutIdChanged(@NonNull View view, int layoutId) {
		return !Algorithms.objectEquals(view.getTag(), layoutId);
	}

	private void setupCheckBox(int position,
	                           @NonNull View rootView,
	                           @NonNull QuickSearchListItem listItem) {
		CheckBox ch = rootView.findViewById(R.id.toggle_item);
		if (selectionMode) {
			ch.setVisibility(View.VISIBLE);
			ch.setChecked(selectedItems.contains(listItem));
			ch.setOnClickListener(v -> toggleCheckbox(position, ch));
		} else {
			ch.setVisibility(View.GONE);
		}
	}

	private void setupBackground(int position, @NonNull View view, @NonNull QuickSearchListItem listItem) {
		if (exploreHistoryCard) {
			if (listItem.getType() == QuickSearchListItemType.DISABLED_HISTORY) {
				view.setBackgroundColor(ColorUtilities.getActivityBgColor(app, nightMode));
			} else if (position == getCount() - 1) {
				view.setBackgroundResource(R.drawable.bg_list_card_bottom_round);
			} else {
				view.setBackgroundColor(ColorUtilities.getListBgColor(app, nightMode));
			}
			return;
		}
		if (position == 0 && getCount() == 1) {
			view.setBackgroundResource(R.drawable.bg_list_card_round);
		} else if (position == 0) {
			view.setBackgroundResource(R.drawable.bg_list_card_top_round);
		} else if (position == getCount() - 1) {
			view.setBackgroundResource(R.drawable.bg_list_card_bottom_round);
		} else {
			view.setBackgroundColor(ColorUtilities.getListBgColor(app, nightMode));
		}
	}

	private void setupDivider(int position,
	                          @NonNull View view,
	                          @NonNull QuickSearchListItem listItem,
	                          boolean useBigMargin) {
		View divider = view.findViewById(R.id.divider);
		if (divider != null) {
			QuickSearchListItem nextItem = position >= 0 && position + 1 < getCount() ? getItem(position + 1) : null;
			QuickSearchListItemType nextItemType = nextItem != null ? nextItem.getType() : null;
			if (nextItemType == null || nextItemType == HEADER
					|| nextItemType == BOTTOM_SHADOW || nextItemType == CARD_DIVIDER) {
				divider.setVisibility(View.GONE);
			} else {
				divider.setVisibility(View.VISIBLE);
				if (nextItemType == SEARCH_MORE
						|| listItem.getType() == QuickSearchListItemType.SELECT_ALL) {
					LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp1);
					p.setMargins(0, 0, 0, 0);
					divider.setLayoutParams(p);
				} else {
					int leftMargin = useBigMargin ? bigDividerMargin : dividerMargin;
					LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp1);
					AndroidUtils.setMargins(p, leftMargin, 0, 0, 0);
					divider.setLayoutParams(p);
				}
			}
		}
	}

	public static String getIncreaseSearchButtonTitle(OsmandApplication app, SearchPhrase searchPhrase) {
		SearchWord word = searchPhrase.getLastSelectedWord();
		SearchUICore searchUICore = app.getSearchUICore().getCore();
		if (word != null && word.getType() != null && word.getType().equals(POI_TYPE)) {
			return app.getString(R.string.increase_search_radius_to,
					getFormattedSearchRadius(app, searchPhrase, searchUICore.getNextSearchRadius(searchPhrase)));
		} else {
			return app.getString(R.string.increase_search_radius);
		}
	}

	@NonNull
	public static String getFormattedSearchRadius(@NonNull OsmandApplication app,
	                                              @NonNull SearchPhrase searchPhrase, int radius) {
		if (app.getSearchUICore().getCore().isSpatialSearchRadius(searchPhrase)) {
			OsmAndFormatterParams params = new OsmAndFormatterParams();
			params.setForcePreciseValue(true);
			params.setExtraDecimalPrecision(0);
			return OsmAndFormatter.getFormattedDistance(roundSpatialSearchRadius(app, radius), app, params);
		}
		float rd = (float) OsmAndFormatter.calculateRoundedDist(radius, app);
		return OsmAndFormatter.getFormattedDistance(rd, app, OsmAndFormatterParams.NO_TRAILING_ZEROS);
	}

	// the spatial search radii are whole km (300, 400, 500, 700): km are shown as is, mi and nm rounded to 50
	private static float roundSpatialSearchRadius(@NonNull OsmandApplication app, int radius) {
		MetricsConstants mc = app.getSettings().METRIC_SYSTEM.get();
		if (mc == MetricsConstants.KILOMETERS_AND_METERS) {
			return radius;
		}
		boolean nauticalMiles = mc == MetricsConstants.NAUTICAL_MILES_AND_METERS
				|| mc == MetricsConstants.NAUTICAL_MILES_AND_FEET;
		float mainUnitInMeters = nauticalMiles ? OsmAndFormatter.METERS_IN_ONE_NAUTICALMILE : OsmAndFormatter.METERS_IN_ONE_MILE;
		long mainUnits = Math.round(radius / mainUnitInMeters / SPATIAL_SEARCH_RADIUS_STEP) * SPATIAL_SEARCH_RADIUS_STEP;
		return Math.max(SPATIAL_SEARCH_RADIUS_STEP, mainUnits) * mainUnitInMeters;
	}

	public void toggleCheckbox(int position, CheckBox ch) {
		QuickSearchListItemType type = getItem(position).getType();
		if (type == QuickSearchListItemType.SELECT_ALL) {
			selectAll = ch.isChecked();
			if (ch.isChecked()) {
				selectedItems.clear();
				for (int i = 0; i < getCount(); i++) {
					QuickSearchListItemType t = getItem(i).getType();
					if (t == QuickSearchListItemType.SEARCH_RESULT) {
						selectedItems.add(getItem(i));
					}
				}
			} else {
				selectedItems.clear();
			}
			notifyDataSetChanged();
		} else {
			QuickSearchListItem listItem = getItem(position);
			if (ch.isChecked()) {
				selectedItems.add(listItem);
			} else {
				selectedItems.remove(listItem);
			}
		}
		if (selectionListener != null) {
			selectionListener.onUpdateSelectionMode(selectedItems);
		}
	}

	public static void updateCompass(@NonNull View view, @NonNull QuickSearchListItem item,
	                                 @NonNull UpdateLocationViewCache updateLocationViewCache, boolean useMapCenter) {
		SearchResult searchResult = item.getSearchResult();
		updateCompass(view, item, updateLocationViewCache, useMapCenter,
				searchResult != null ? searchResult.location : null);
	}

	public static void updateCompass(@NonNull View view, @NonNull QuickSearchListItem item,
	                                 @NonNull UpdateLocationViewCache updateLocationViewCache,
	                                 boolean useMapCenter, @Nullable LatLon location) {
		boolean hideCompassForSpatialCategoryItem = item.isSpatialCategorySearchResult();
		boolean showCompass = location != null && !hideCompassForSpatialCategoryItem;
		if (showCompass) {
			updateLocationView(view, item, updateLocationViewCache, useMapCenter, location);
		}
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.compass_layout), showCompass);
	}

	public static void updateLocationView(@NonNull View view, @NonNull QuickSearchListItem item,
	                                      @NonNull UpdateLocationViewCache updateLocationViewCache, boolean useMapCenter) {
		SearchResult searchResult = item.getSearchResult();
		updateLocationView(view, item, updateLocationViewCache, useMapCenter,
				searchResult != null ? searchResult.location : null);
	}

	public static void updateLocationView(@NonNull View view, @NonNull QuickSearchListItem item,
	                                      @NonNull UpdateLocationViewCache updateLocationViewCache,
	                                      boolean useMapCenter, @Nullable LatLon location) {
		OsmandApplication app = AndroidUtils.getApp(view.getContext());
		TextView distanceText = view.findViewById(R.id.distance);
		ImageView direction = view.findViewById(R.id.direction);
		SearchPhrase phrase = item.getSearchResult().requiredSearchPhrase;
		updateLocationViewCache.specialFrom = null;
		if (phrase != null && useMapCenter) {
			updateLocationViewCache.specialFrom = phrase.getSettings().getOriginalLocation();
		}
		UpdateLocationUtils.updateLocationView(app, updateLocationViewCache, direction, distanceText, location);
	}

	public void setPoiUIFilter(@Nullable PoiUIFilter poiUIFilter) {
		this.poiUIFilter = poiUIFilter;
	}

	@Nullable
	public PoiUIFilter getPoiUIFilter() {
		return poiUIFilter;
	}

	@Override
	public void clear() {
		super.clear();
		setPoiUIFilter(null);
	}
}
