package net.osmand.plus.auto;

import static android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE;
import static net.osmand.search.core.ObjectType.INDEX_ITEM;

import android.graphics.drawable.Drawable;
import android.text.SpannableString;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.model.*;
import androidx.core.graphics.drawable.IconCompat;

import net.osmand.Location;
import net.osmand.data.Amenity;
import net.osmand.data.LatLon;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.auto.screens.ListPages;
import net.osmand.plus.search.dialogs.QuickSearchListAdapter;
import net.osmand.plus.search.listitems.QuickSearchListItem;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.search.SearchUICore;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.SearchResult;
import net.osmand.search.core.SearchSettings;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;
import net.osmand.util.OpeningHoursParser;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SearchHelper {

	public static final double DISTANCE_THRESHOLD = 70000; // 70km

	private final OsmandApplication app;
	private final SearchUICore searchUICore;
	private final boolean showDescription;
	private int contentLimit;

	@Nullable
	private String searchQuery;
	private List<SearchResult> searchResults;
	private SearchPhrase searchPhrase;
	private boolean searchMoreAvailable;
	private int searchRequest;
	private boolean listScrolled;
	private final ListPages pages = new ListPages();
	private final Set<String> shownResultKeys = new HashSet<>();

	private int searchRadiusLevel;
	private final int minSearchRadiusLevel;
	private final int maxSearchRadiusLevel;
	private final boolean silentRadiusSearchIncrement;
	private boolean searching;
	private boolean useMapCenter;
	private LatLon searchLocation;
	private String searchHint;

	private SearchHelperListener listener;

	public interface SearchHelperListener {
		void onClickSearchResult(@NonNull SearchResult sr);

		void onClickSearchMore();

		void onSearchDone(@NonNull SearchPhrase phrase, @Nullable List<SearchResult> searchResults,
		                  @Nullable ItemList itemList, int resultsCount);
	}

	public SearchHelper(@NonNull OsmandApplication app, boolean showDescription, int contentLimit,
	                    int minSearchRadiusLevel, int maxSearchRadiusLevel, boolean silentRadiusSearchIncrement) {
		this.app = app;
		this.searchUICore = app.getSearchUICore().getCore();
		this.showDescription = showDescription;
		this.contentLimit = contentLimit;
		this.minSearchRadiusLevel = minSearchRadiusLevel;
		this.maxSearchRadiusLevel = maxSearchRadiusLevel;
		this.silentRadiusSearchIncrement = silentRadiusSearchIncrement;
		this.searchRadiusLevel = minSearchRadiusLevel;
		setupSearchSettings(true);
	}

	public int getContentLimit() {
		return contentLimit;
	}

	public void setContentLimit(int contentLimit) {
		this.contentLimit = contentLimit;
	}

	public void resetSearchRadius() {
		searchRadiusLevel = minSearchRadiusLevel;
		shownResultKeys.clear();
	}

	public boolean isSearching() {
		return searching;
	}

	@Nullable
	public String getSearchQuery() {
		return searchQuery;
	}

	public LatLon getSearchLocation() {
		return searchLocation;
	}

	@Nullable
	public String getSearchHint() {
		return searchHint;
	}

	@Nullable
	public List<SearchResult> getSearchResults() {
		return searchResults;
	}

	public SearchHelperListener getListener() {
		return listener;
	}

	public void setListener(SearchHelperListener listener) {
		this.listener = listener;
	}

	@NonNull
	public SearchSettings setupSearchSettings(boolean resetPhrase) {
		Location location = app.getLocationProvider().getLastKnownLocation();
		SearchUICore core = app.getSearchUICore().getCore();
		if (resetPhrase) {
			core.resetPhrase();
		}
		int radiusLevel = this.searchRadiusLevel;
		if (radiusLevel < 1) {
			radiusLevel = 1;
		} else if (radiusLevel > maxSearchRadiusLevel) {
			radiusLevel = maxSearchRadiusLevel;
		}
		LatLon searchLatLon;
		LatLon clt = app.getOsmandMap().getMapView().getCurrentRotatedTileBox().getCenterLatLon();
		searchLatLon = clt;
		if (location != null) {
			double d = MapUtils.getDistance(clt, location.getLatitude(), location.getLongitude());
			if (d < DISTANCE_THRESHOLD) {
				searchLatLon = new LatLon(location.getLatitude(), location.getLongitude());
				useMapCenter = false;
			} else {
				useMapCenter = true;
			}
		} else {
			useMapCenter = true;
		}
		searchLocation = searchLatLon;
		String locale = app.getSettings().MAP_PREFERRED_LOCALE.get();
		boolean transliterate = app.getSettings().MAP_TRANSLITERATE_NAMES.get();
		SearchSettings searchSettings = new SearchSettings(core.getSearchSettings())
				.resetSearchTypes()
				.setRadiusLevel(radiusLevel)
				.setEmptyQueryAllowed(false)
				.setSortByName(false)
				.setLang(locale, transliterate)
				.setOriginalLocation(searchLatLon);

		updateSearchHint(searchSettings);
		return searchSettings;
	}

	private void updateSearchHint(@NonNull SearchSettings searchSettings) {
		Location location = app.getLocationProvider().getLastKnownLocation();
		LatLon searchLocation = searchSettings.getOriginalLocation();
		if (useMapCenter && location != null && searchLocation != null) {
			double d = MapUtils.getDistance(searchLocation, location.getLatitude(), location.getLongitude());
			String dist = OsmAndFormatter.getFormattedDistance((float) d, app);
			searchHint = app.getString(R.string.dist_away_from_my_location, dist);
		} else {
			searchHint = app.getString(R.string.search_poi_category_hint);
		}
	}

	public void runSearch(@NonNull String query) {
		searching = true;
		searchRequest++;
		searchQuery = query;
		SearchSettings searchSettings = setupSearchSettings(false);
		searchUICore.setOnResultsComplete(() -> {
			List<SearchResult> results = new ArrayList<>();
			for (SearchResult r : searchUICore.getCurrentSearchResult().getCurrentSearchResults()) {
				if (r.objectType != INDEX_ITEM && !Algorithms.isEmpty(QuickSearchListItem.getName(app, r))) {
					results.add(r);
				}
			}
			SearchPhrase phrase = searchUICore.getPhrase();
			boolean searchMoreAvailable = searchUICore.isSearchMoreAvailable(phrase)
					&& searchRadiusLevel < maxSearchRadiusLevel;
			app.runInUIThread(() -> onResultsReady(phrase, results, searchMoreAvailable));
		});
		searchUICore.search(searchQuery, true, null, searchSettings);
	}

	private void onResultsReady(@NonNull SearchPhrase phrase, @NonNull List<SearchResult> results,
	                            boolean searchMoreAvailable) {
		List<SearchResult> newResults = new ArrayList<>();
		List<SearchResult> shownResults = new ArrayList<>();
		for (SearchResult result : results) {
			(shownResultKeys.contains(getResultKey(result)) ? shownResults : newResults).add(result);
		}
		boolean nothingNew = newResults.isEmpty() && (silentRadiusSearchIncrement || !shownResults.isEmpty());
		if (nothingNew && searchMoreAvailable && !Algorithms.isEmpty(searchQuery)) {
			searchRadiusLevel++;
			runSearch(searchQuery);
			return;
		}
		this.searchPhrase = phrase;
		boolean showFromTop = false;
		if (!newResults.isEmpty() || shownResults.isEmpty()) {
			newResults.addAll(shownResults);
			this.searchResults = newResults;
			pages.reset();
			showFromTop = listScrolled;
			listScrolled = false;
		}
		this.searchMoreAvailable = searchMoreAvailable && !silentRadiusSearchIncrement;
		searching = false;
		if (showFromTop) {
			showPageFromTop();
		} else {
			showPage();
		}
	}

	private void showPage() {
		if (listener != null && searchPhrase != null && searchResults != null) {
			listener.onSearchDone(searchPhrase, searchResults, buildItemList(searchPhrase, searchResults), searchResults.size());
		}
	}

	@NonNull
	private ItemList buildItemList(@NonNull SearchPhrase phrase, @NonNull List<SearchResult> results) {
		ItemList.Builder itemList = new ItemList.Builder();
		itemList.setNoItemsMessage(app.getString(R.string.search_nothing_found));
		for (SearchResult result : pages.getPage(results, contentLimit, searchMoreAvailable ? 1 : 0)) {
			Row.Builder builder = buildSearchRow(searchLocation, result.location, QuickSearchListItem.getName(app, result),
					QuickSearchListItem.getIcon(app, result), composeDescription(result));
			builder.setOnClickListener(() -> {
				if (listener != null) {
					listener.onClickSearchResult(result);
				}
			});
			itemList.addItem(builder.build());
		}
		if (pages.getHasNext()) {
			itemList.addItem(pages.createNextRow(app, this::showNextPage));
		} else if (searchMoreAvailable) {
			Row.Builder builder = new Row.Builder();
			builder.setTitle(app.getString(R.string.increase_search_radius));
			int minimalSearchRadius = searchUICore.getMinimalSearchRadius(phrase);
			if (results.isEmpty() && minimalSearchRadius != Integer.MAX_VALUE) {
				builder.addText(app.getString(R.string.nothing_found_in_radius) + " "
						+ QuickSearchListAdapter.getFormattedSearchRadius(app, phrase, minimalSearchRadius));
			}
			builder.setOnClickListener(this::onClickSearchMore);
			builder.setBrowsable(true);
			itemList.addItem(builder.build());
		}
		return itemList.build();
	}

	private void showNextPage() {
		listScrolled = true;
		pages.showNext();
		showPageFromTop();
	}

	// SearchTemplate keeps its scroll position even after a loading state, only a one-row list resets it
	private void showPageFromTop() {
		int request = searchRequest;
		if (listener != null && searchPhrase != null && searchResults != null) {
			ItemList loadingList = new ItemList.Builder()
					.addItem(new Row.Builder().setTitle(app.getString(R.string.shared_string_loading)).build())
					.build();
			listener.onSearchDone(searchPhrase, searchResults, loadingList, searchResults.size());
		}
		app.runInUIThread(() -> {
			if (request == searchRequest) {
				showPage();
			}
		}, ListPages.LOADING_TIME_MS);
	}

	public void clearResults() {
		pages.reset();
		shownResultKeys.clear();
		searchRequest++;
		searching = false;
		searchPhrase = null;
		searchResults = null;
	}

	@NonNull
	private String getResultKey(@NonNull SearchResult result) {
		return QuickSearchListItem.getName(app, result) + "|" + result.location;
	}

	private String composeDescription(@NonNull SearchResult searchResult) {
		StringBuilder description = new StringBuilder();
		String typeName = "";
		if (showDescription) {
			typeName = QuickSearchListItem.getTypeName(app, searchResult);
			if (!Algorithms.isEmpty(typeName)) {
				int typenameComaPosition = typeName.indexOf(",");
				if (typenameComaPosition > 0) {
					typeName = typeName.substring(0, typenameComaPosition);
				}
			}
			if (!Algorithms.isEmpty(typeName)) {
				description.append(typeName);
			}
		}
		String openHour = null;
		if (searchResult.object instanceof Amenity amenity) {
			List<OpeningHoursParser.OpeningHours.Info> openHourInfo = OpeningHoursParser.getInfo(amenity.getOpeningHours());
			if (openHourInfo != null && !openHourInfo.isEmpty()) {
				openHour = openHourInfo.get(0).getShortInfo();
			}
			if (!Algorithms.isEmpty(openHour)) {
				if (!Algorithms.isEmpty(description)) {
					description.append(" • ");
					description.append(openHour);
				}
			}
		}
		return addAddress(description.toString(), searchResult);
	}

	public String addAddress(@NonNull String str, @NonNull SearchResult result) {
		if(!Algorithms.isEmpty(result.addressName)) {
			return String.format("%s • %s", str, result.addressName);
		} else {
			return str;
		}
	}

	public void completeQueryWithObject(@NonNull SearchResult result) {
		app.getSearchHistoryHelper().selectSearchResult(result);
		String searchQuery = searchUICore.getPhrase().getText(true);
		if (searchRadiusLevel != 1) {
			searchRadiusLevel = minSearchRadiusLevel;
		}
		shownResultKeys.clear();
		runSearch(searchQuery);
	}

	@NonNull
	public Row.Builder buildSearchRow(@Nullable LatLon searchLocation, @Nullable LatLon placeLocation,
	                                  @NonNull String name, @Nullable Drawable icon, @Nullable String description) {
		Row.Builder builder = new Row.Builder();
		if (icon != null) {
			builder.setImage(new CarIcon.Builder(IconCompat.createWithBitmap(AndroidUtils.drawableToBitmap(icon))).build());
		}
		builder.setTitle(name);
		if (name.equals(description)) {
			description = "";
		}
		if (placeLocation != null && searchLocation != null) {
			float dist = (float) MapUtils.getDistance(placeLocation, searchLocation);
			StringBuilder descriptionBuilder = new StringBuilder(" ");
			if (!Algorithms.isEmpty(description)) {
				descriptionBuilder.append(" • ");
				descriptionBuilder.append(description);
			}
			SpannableString descriptionSpannable = new SpannableString(descriptionBuilder.toString());
			DistanceSpan distanceSpan = DistanceSpan.create(TripUtils.getDistance(app, dist));
			descriptionSpannable.setSpan(distanceSpan, 0, 1, SPAN_INCLUSIVE_INCLUSIVE);
			builder.addText(descriptionSpannable);
			builder.setMetadata(new Metadata.Builder().setPlace(new Place.Builder(
					CarLocation.create(placeLocation.getLatitude(), placeLocation.getLongitude())).build()).build());
		} else {
			if (!Algorithms.isEmpty(description)) {
				builder.addText(description);
			}
			builder.setBrowsable(true);
		}
		return builder;
	}

	private void onClickSearchMore() {
		searchRadiusLevel++;
		listScrolled = true;
		if (searchResults != null) {
			for (SearchResult result : searchResults) {
				shownResultKeys.add(getResultKey(result));
			}
		}
		if (!Algorithms.isEmpty(searchQuery)) {
			runSearch(searchQuery);
		}
		if (listener != null) {
			listener.onClickSearchMore();
		}
	}
}
