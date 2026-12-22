package net.osmand.plus.auto.screens;

import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Row;
import androidx.car.app.model.SearchTemplate;
import androidx.car.app.model.SearchTemplate.SearchCallback;
import androidx.car.app.model.Template;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import net.osmand.PlatformUtil;
import net.osmand.data.LatLon;
import net.osmand.osm.AbstractPoiType;
import net.osmand.plus.AppInitializer;
import net.osmand.plus.AppInitializeListener;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.auto.CarSuggestionsHelper;
import net.osmand.plus.auto.SearchHelper;
import net.osmand.plus.auto.SearchHelper.SearchHelperListener;
import net.osmand.plus.search.history.SearchHistoryHelper;
import net.osmand.plus.mapmarkers.MapMarker;
import net.osmand.plus.poi.PoiUIFilter;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.search.listitems.QuickSearchListItem;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.enums.HistorySource;
import net.osmand.search.SearchUICore;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.SearchResult;
import net.osmand.search.core.SearchWord;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;

import java.util.ArrayList;
import java.util.List;

public final class SearchScreen extends BaseSearchScreen implements DefaultLifecycleObserver,
		AppInitializeListener, SearchHelperListener {

	private static final Log LOG = PlatformUtil.getLog(SearchScreen.class);
	private static final long TYPING_PAUSE_MS = 1000;
	private static final int MAP_MARKERS_LIMIT = 3;

	@NonNull
	private final Action settingsAction;

	private ItemList itemList = withNoResults(new ItemList.Builder()).build();

	private String searchText;
	private boolean loading;
	private boolean destroyed;
	private List<SearchResult> recentResults;
	private boolean showResult;
	// the loading state closes the car keyboard, so it is not shown while typing
	private boolean typing;
	private int textChangeId;

	public SearchScreen(@NonNull CarContext carContext, @NonNull Action settingsAction) {
		super(carContext);
		this.settingsAction = settingsAction;

		getLifecycle().addObserver(this);
	}

	@NonNull
	public SearchUICore getSearchUICore() {
		return getApp().getSearchUICore().getCore();
	}

	@Override
	public void onDestroy(@NonNull LifecycleOwner owner) {
		super.onDestroy(owner);
		getApp().getAppInitializer().removeListener(this);
		getLifecycle().removeObserver(this);
		destroyed = true;
	}

	@Override
	protected void onFirstGetTemplate() {
		super.onFirstGetTemplate();
		getApp().getAppInitializer().addListener(this);
		reloadHistory();
	}

	@NonNull
	@Override
	public Template getTemplate() {
		String searchQuery = getSearchHelper().getSearchQuery();
		String searchHint = getSearchHelper().getSearchHint();
		SearchTemplate.Builder builder = new SearchTemplate.Builder(new SearchCallback() {
			@Override
			public void onSearchTextChanged(@NonNull String searchText) {
				if (searchText.equals(SearchScreen.this.searchText)) {
					return;
				}
				SearchScreen.this.searchText = searchText;
				int changeId = ++textChangeId;
				if (searchText.isEmpty()) {
					startSearch(searchText, true);
				} else {
					getApp().runInUIThread(() -> {
						if (changeId == textChangeId && !destroyed) {
							startSearch(searchText, true);
						}
					}, TYPING_PAUSE_MS);
				}
			}

			@Override
			public void onSearchSubmitted(@NonNull String searchTerm) {
				textChangeId++;
				SearchScreen.this.searchText = searchTerm;
				SearchHelper helper = getSearchHelper();
				if (searchTerm.equals(helper.getSearchQuery()) && (helper.isSearching() || helper.getSearchResults() != null)) {
					typing = false;
					invalidate();
				} else {
					startSearch(searchTerm, false);
				}
			}
		});

		builder.setHeaderAction(Action.BACK)
				.setShowKeyboardByDefault(false)
				.setInitialSearchText(searchQuery == null ? "" : searchQuery);
		if (!Algorithms.isEmpty(searchHint)) {
			builder.setSearchHint(searchHint);
		}
		if (loading || (getSearchHelper().isSearching() && !typing)) {
			builder.setLoading(true);
		} else {
			builder.setLoading(false);
			if (itemList != null) {
				builder.setItemList(itemList);
			}
		}

		return builder.build();
	}

	private void startSearch(@NonNull String searchText, boolean typing) {
		this.typing = typing;
		getSearchHelper().resetSearchRadius();
		doSearch(searchText);
	}

	private void doSearch(String searchText) {
		if (!getApp().isApplicationInitializing()) {
			if (searchText.isEmpty()) {
				getSearchHelper().clearResults();
				showRecents();
			} else {
				getSearchHelper().runSearch(searchText);
			}
		}
		invalidate();
	}

	public void onClickSearchResult(@NonNull SearchResult sr) {
		if (sr.objectType == ObjectType.POI
				|| sr.objectType == ObjectType.LOCATION
				|| sr.objectType == ObjectType.HOUSE
				|| sr.objectType == ObjectType.FAVORITE
				|| sr.objectType == ObjectType.MAP_MARKER
				|| sr.objectType == ObjectType.ROUTE
				|| sr.objectType == ObjectType.RECENT_OBJ
				|| sr.objectType == ObjectType.WPT
				|| sr.objectType == ObjectType.STREET_INTERSECTION
				|| sr.objectType == ObjectType.GPX_TRACK) {

			showResult(sr);
		} else {
			if (sr.objectType == ObjectType.CITY || sr.objectType == ObjectType.VILLAGE || sr.objectType == ObjectType.STREET) {
				showResult = true;
			}
			typing = false;
			textChangeId++;
			getSearchHelper().completeQueryWithObject(sr);
			if (sr.object instanceof AbstractPoiType || sr.object instanceof PoiUIFilter) {
				reloadHistory();
			}
			invalidate();
		}
	}

	private void showResult(SearchResult sr) {
		showResult = false;
		openRoutePreview(settingsAction, sr);
	}

	@Override
	public void onClickSearchMore() {
		typing = false;
		invalidate();
	}

	@Override
	public void onSearchDone(@NonNull SearchPhrase phrase, @Nullable List<SearchResult> searchResults,
	                         @Nullable ItemList itemList, int resultsCount) {
		SearchWord lastSelectedWord = phrase.getLastSelectedWord();
		if (showResult && resultsCount == 0 && lastSelectedWord != null) {
			showResult(lastSelectedWord.getResult());
		} else {
			if (resultsCount > 0) {
				showResult = false;
			}
			this.itemList = itemList;
			invalidate();
		}
	}

	@NonNull
	private ItemList.Builder withNoResults(@NonNull ItemList.Builder builder) {
		return builder.setNoItemsMessage(getCarContext().getString(R.string.search_nothing_found));
	}

	public void reloadHistory() {
		if (getApp().isApplicationInitializing()) {
			loading = true;
		} else {
			reloadHistoryInternal();
		}
	}

	private void reloadHistoryInternal() {
		if (!destroyed) {
			OsmandApplication app = getApp();
			try {
				List<SearchResult> recentResults = new ArrayList<>();

				// Home / work
				/* Disable since points exists at favorites screen
				FavouritesDbHelper favorites = app.getFavorites();
				FavouritePoint homePoint = favorites.getSpecialPoint(FavouritePoint.SpecialPointType.HOME);
				FavouritePoint workPoint = favorites.getSpecialPoint(FavouritePoint.SpecialPointType.WORK);
				if (homePoint != null) {
					SearchResult result = new SearchResult();
					result.location = new LatLon(homePoint.getLatitude(), homePoint.getLongitude());
					result.objectType = ObjectType.FAVORITE;
					result.object = homePoint;
					result.localeName = homePoint.getAddress();
					recentResults.add(result);
				}
				if (workPoint != null) {
					SearchResult result = new SearchResult();
					result.location = new LatLon(workPoint.getLatitude(), workPoint.getLongitude());
					result.objectType = ObjectType.FAVORITE;
					result.object = workPoint;
					result.localeName = workPoint.getAddress();
					recentResults.add(result);
				}
				*/
				// Previous route card
				SearchResult previousRoute = CarSuggestionsHelper.createPreviousRouteResult(app);
				if (previousRoute != null) {
					recentResults.add(previousRoute);
				}

				// Map markers
				List<MapMarker> mapMarkers = app.getMapMarkersHelper().getMapMarkers();
				int mapMarkersCount = 0;
				for (MapMarker marker : mapMarkers) {
					SearchResult result = new SearchResult();
					result.location = new LatLon(marker.getLatitude(), marker.getLongitude());
					result.objectType = ObjectType.MAP_MARKER;
					result.object = marker;
					result.localeName = marker.getName(app);
					recentResults.add(result);
					mapMarkersCount++;
					if (mapMarkersCount >= MAP_MARKERS_LIMIT) {
						break;
					}
				}

				// History
				SearchHistoryHelper historyHelper = app.getSearchHistoryHelper();
				List<SearchResult> results = historyHelper.getHistoryResults(HistorySource.SEARCH, true, false);
				if (!Algorithms.isEmpty(results)) {
					recentResults.addAll(results);
				}
				this.recentResults = recentResults;
				if (!getSearchHelper().isSearching() && Algorithms.isEmpty(getSearchHelper().getSearchQuery())) {
					showRecents();
					invalidate();
				}
			} catch (Exception e) {
				LOG.error(e.getMessage(), e);
				app.showToastMessage(e.getMessage());
			}
		}
	}

	private void showRecents() {
		OsmandApplication app = getApp();
		ItemList.Builder itemList = withNoResults(new ItemList.Builder());

		if (Algorithms.isEmpty(recentResults)) {
			this.itemList = itemList.build();
			return;
		}
		int count = 0;
		for (SearchResult result : recentResults) {
			String name = QuickSearchListItem.getName(app, result);
			if (Algorithms.isEmpty(name)) {
				continue;
			}
			SearchHelper helper = getSearchHelper();
			Drawable icon = QuickSearchListItem.getIcon(app, result);
			if (helper != null) {
				String description = helper.addAddress(QuickSearchListItem.getTypeName(app, result), result);
				Row.Builder builder = helper.buildSearchRow(helper.getSearchLocation(), result.location, name, icon, description);
				if (builder != null) {
					builder.setOnClickListener(() -> onClickSearchResult(result));
					itemList.addItem(builder.build());
					count++;
					if (count >= helper.getContentLimit()) {
						break;
					}
				}
			}
		}
		this.itemList = itemList.build();
	}

	@Override
	public void onFinish(@NonNull AppInitializer init) {
		loading = false;
		if (!destroyed) {
			reloadHistoryInternal();
			if (!Algorithms.isEmpty(searchText)) {
				getSearchHelper().runSearch(searchText);
			}
			invalidate();
		}
	}

	private void updateApplicationMode(@NonNull ApplicationMode mode, @NonNull ApplicationMode next) {
		OsmandApplication app = getApp();
		RoutingHelper routingHelper = app.getRoutingHelper();
		OsmandPreference<ApplicationMode> appMode = app.getSettings().APPLICATION_MODE;
		if (routingHelper.isFollowingMode() && appMode.get() == mode) {
			appMode.set(next);
		}
		routingHelper.setAppMode(next);
		app.initVoiceCommandPlayer(app, next, null, true, false, false, true);
		routingHelper.onSettingsChanged(true);
	}

	@Override
	protected void onSearchResultSelected(@NonNull SearchResult sr) {
		if (sr.objectType == ObjectType.ROUTE) {
			ApplicationMode lastAppMode = getApp().getSettings().LAST_ROUTE_APPLICATION_MODE.get();
			ApplicationMode currentAppMode = getApp().getRoutingHelper().getAppMode();
			if (lastAppMode == ApplicationMode.DEFAULT) {
				lastAppMode = currentAppMode;
			}
			updateApplicationMode(currentAppMode, lastAppMode);
			getApp().getTargetPointsHelper().restoreTargetPoints(true);
		}
	}
}
