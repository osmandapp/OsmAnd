package net.osmand.plus.search.listitems;

import static net.osmand.osm.MapPoiTypes.OSM_WIKI_CATEGORY;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.Pair;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.BinaryMapIndexReader.SearchPoiAdditionalFilter;
import net.osmand.data.*;
import net.osmand.data.City.CityType;
import net.osmand.osm.AbstractPoiType;
import net.osmand.osm.PoiType;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.helpers.AmenityExtensionsHelper;
import net.osmand.plus.helpers.MapMarkerDialogHelper;
import net.osmand.plus.search.QuickSearchHelper.SearchHistoryAPI.HistorySearchResult;
import net.osmand.plus.search.history.HistoryEntry;
import net.osmand.plus.mapcontextmenu.controllers.AmenityMenuController;
import net.osmand.plus.mapcontextmenu.controllers.NetworkRouteDrawable;
import net.osmand.plus.mapmarkers.MapMarker;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.poi.PoiFilterUtils;
import net.osmand.plus.poi.PoiUIFilter;
import net.osmand.plus.render.RenderingIcons;
import net.osmand.plus.settings.enums.HistorySource;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.track.clickable.ClickableWayHelper;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.PointImageUtils;
import net.osmand.search.core.CustomSearchPoiFilter;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchResult;
import net.osmand.search.core.SearchSettings;
import net.osmand.search.core.spatial.SpatialSearchResult;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;

import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.List;
import java.util.Objects;

public class QuickSearchListItem {

	private static final String STREET_INTERSECTION_DIVIDER = " + ";
	private static final int TYPES_NAME_LENGTH = 20;
	protected final OsmandApplication app;
	private final SearchResult searchResult;

	public QuickSearchListItem(OsmandApplication app, SearchResult searchResult) {
		this.app = app;
		this.searchResult = searchResult;
	}

	enum AlternativeNameTags {
		LOC_NAME_TAG("loc_name"),
		ALT_NAME_TAG("alt_name"),
		OLD_NAME_TAG("old_name");

		AlternativeNameTags(String tagName) {
			this.tagName = tagName;
		}

		final String tagName;
	}

	public QuickSearchListItemType getType() {
		return QuickSearchListItemType.SEARCH_RESULT;
	}

	public SearchResult getSearchResult() {
		return searchResult;
	}

	@Nullable
	public SpatialSearchResult getSpatialSearchResult() {
		SearchResult searchResult = getSearchResult();
		if(searchResult != null) {
			return searchResult.spatialResult;
		}
		return null;
	}

	public boolean isSpatialCategorySearchResult() {
		SpatialSearchResult spatialSearchResult = getSpatialSearchResult();
		return spatialSearchResult != null && spatialSearchResult.isPoiCategory()
				&& spatialSearchResult.getReferenceObject() != null;
	}

	public boolean isDestinationHistoryItem() {
		return isDestinationHistory(searchResult);
	}

	public boolean isHistoryItem() {
		return getHistoryEntry() != null;
	}

	@Nullable
	public HistoryEntry getHistoryEntry() {
		if (searchResult != null) {
			if (searchResult instanceof HistorySearchResult historySearchResult) {
				return historySearchResult.getHistoryEntry();
			}
			if (searchResult.object instanceof HistoryEntry historyEntry) {
				return historyEntry;
			}
			if (searchResult.relatedObject instanceof HistoryEntry historyEntry) {
				return historyEntry;
			}
		}
		return null;
	}

	public static String getCityTypeStr(Context ctx, CityType type) {
		switch (type) {
			case CITY:
				return ctx.getString(R.string.city_type_city);
			case TOWN:
				return ctx.getString(R.string.city_type_town);
			case VILLAGE:
				return ctx.getString(R.string.city_type_village);
			case HAMLET:
				return ctx.getString(R.string.city_type_hamlet);
			case SUBURB:
				return ctx.getString(R.string.city_type_suburb);
			case DISTRICT:
				return ctx.getString(R.string.city_type_district);
			case NEIGHBOURHOOD:
				return ctx.getString(R.string.city_type_neighbourhood);
			case BOROUGH:
				return ctx.getString(R.string.poi_borough);
			case BOUNDARY:
				return ctx.getString(R.string.city_type_boundary);
			default:
				return ctx.getString(R.string.city_type_city);
		}
	}

	@Nullable
	public String getAltName() {
		return searchResult.alternateName;
	}

	@Nullable
	public String getAddress() {
		return searchResult.addressName;
	}

	public String getName() {
		return getName(app, searchResult);
	}

	public CharSequence getSpannableName() {
		if (searchResult != null && searchResult.objectType != null) {
			if (Objects.requireNonNull(searchResult.objectType) == ObjectType.STREET_INTERSECTION) {
				String name = getName(app, searchResult);
				boolean nightMode = app.getDaynightHelper().isNightMode(app.getSettings().getApplicationMode(), ThemeUsageContext.APP);
				int colorId = nightMode ? R.color.text_color_secondary_dark : R.color.text_color_secondary_light;
				return UiUtilities.createColorSpannable(name, app.getColor(colorId), false, STREET_INTERSECTION_DIVIDER);
			}
			return getName(app, searchResult);
		} else {
			return getName();
		}
	}

	public static String getName(OsmandApplication app, SearchResult searchResult) {
		switch (searchResult.objectType) {
			case STREET:
				if (searchResult.localeName.endsWith(")")) {
					int i = searchResult.localeName.indexOf('(');
					if (i > 0) {
						return searchResult.localeName.substring(0, i).trim();
					}
				}
				break;
			case STREET_INTERSECTION:
				if (!Algorithms.isEmpty(searchResult.localeRelatedObjectName)) {
					return searchResult.localeName + STREET_INTERSECTION_DIVIDER + searchResult.localeRelatedObjectName;
				}
				break;
			case RECENT_OBJ:
				HistoryEntry historyEntry = (HistoryEntry) searchResult.object;
				if (!Algorithms.isEmpty(historyEntry.getDisplayName())) {
					return historyEntry.getDisplayName();
				}
				PointDescription pd = historyEntry.getName();
				return pd.getSimpleName(app, false);
			case LOCATION:
				LatLon latLon = searchResult.location;
				return PointDescription.getLocationNamePlain(app, latLon.getLatitude(), latLon.getLongitude());
			case POI:
				SearchSettings settings = searchResult.requiredSearchPhrase.getSettings();
				Amenity amenity = (Amenity) searchResult.object;
				if (amenity.isRouteTrack()) {
					return AmenityMenuController.getNameStr(amenity, settings.getLang(), settings.isTransliterate());
				}
				String name = amenity.getName(settings.getLang(), settings.isTransliterate());
				if (Algorithms.isEmpty(name)) {
					return amenity.getSubTypeStr();
				} else {
					return name;
				}
		}
		return searchResult.localeName;
	}

	public String getTypeName() {
		return getExtendedTypeName(app, searchResult);
	}

	public static String getExtendedTypeName(@NonNull OsmandApplication app,
	                                         @NonNull SearchResult searchResult) {
		String typeName = getTypeName(app, searchResult);
		String alternateName = searchResult.alternateName;
		if (searchResult.object instanceof Amenity amenity) {
			ClickableWayHelper clickableWayHelper = app.getClickableWayHelper();
			alternateName = amenity.getTranslation(app.getPoiTypes(), searchResult.alternateName);
			if (amenity.isRouteTrack() || clickableWayHelper.isClickableWayAmenity(amenity)) {
				String metrics = AmenityExtensionsHelper.getAmenityMetricsFormatted(amenity, app);
				if (metrics != null) {
					if (alternateName == null) {
						alternateName = metrics;
					} else {
						alternateName = app.
								getString(R.string.ltr_or_rtl_combine_via_bold_point, metrics, alternateName);
					}
				}
			}
		}
		if (searchResult.object instanceof PoiUIFilter filter && filter.isTopWikiFilter()) {
			return app.getString(R.string.shared_string_wikipedia);
		}
		if (alternateName == null) {
			return typeName;
		} else {
			return app.getString(R.string.ltr_or_rtl_combine_via_bold_point, typeName, alternateName);
		}
	}

	@NonNull
	protected String getPoiTypeTranslation(@NonNull OsmandApplication app, @NonNull Amenity amenity) {
		String itemType = getPoiTypeKey(amenity);
		PoiType subType = app.getPoiTypes().getPoiTypeByKey(itemType);
		return subType != null ? subType.getTranslation() : "";
	}

	@NonNull
	protected String getPoiTypeKey(@NonNull Amenity amenity) {
		String itemType = amenity.getOsmandPoiKey();
		if (itemType == null) {
			itemType = amenity.getSubType();
		}
		return itemType;
	}

	@Nullable
	public static String getDistanceToCity(@NonNull OsmandApplication app, @Nullable SearchResult searchResult) {
		if (searchResult != null && searchResult.objectType == ObjectType.VILLAGE) {
			if (!Algorithms.isEmpty(searchResult.localeRelatedObjectName)) {
				if (searchResult.distRelatedObjectName > 0) {
					return OsmAndFormatter.getFormattedDistance((float) searchResult.distRelatedObjectName, app)
							+ " " + app.getString(R.string.shared_string_from) + " "
							+ searchResult.localeRelatedObjectName;
				}
			}
		}
		return null;
	}

	public static String getTypeName(OsmandApplication app, SearchResult searchResult) {
		switch (searchResult.objectType) {
			case CITY:
			case BOUNDARY:
				City city = (City) searchResult.object;
				return getCityTypeStr(app, city.getType());
			case POSTCODE:
				return app.getString(R.string.postcode);
			case VILLAGE:
				city = (City) searchResult.object;
				if (!Algorithms.isEmpty(searchResult.localeRelatedObjectName)) {
					if (searchResult.distRelatedObjectName > 0) {
						return getCityTypeStr(app, city.getType())
								+ " • "
								+ OsmAndFormatter.getFormattedDistance((float) searchResult.distRelatedObjectName, app)
								+ " " + app.getString(R.string.shared_string_from) + " "
								+ searchResult.localeRelatedObjectName;
					} else {
						return getCityTypeStr(app, city.getType())
								+ ", "
								+ searchResult.localeRelatedObjectName;
					}
				} else {
					return getCityTypeStr(app, city.getType());
				}
			case STREET:
				StringBuilder streetBuilder = new StringBuilder();
				String cityPart = getStreetCityPart(searchResult);
				if (cityPart != null) {
					streetBuilder.append(cityPart);
				}
				if (!Algorithms.isEmpty(searchResult.localeRelatedObjectName)) {
					if (streetBuilder.length() > 0) {
						streetBuilder.append(", ");
					}
					streetBuilder.append(searchResult.localeRelatedObjectName);
				}
				return streetBuilder.toString();
			case HOUSE:
				if (searchResult.relatedObject != null) {
					Street relatedStreet = (Street) searchResult.relatedObject;
					if (relatedStreet.getCity() != null) {
						String relObj = searchResult.localeRelatedObjectName;
						String cityName = relatedStreet.getCity().getName(searchResult.requiredSearchPhrase.getSettings().getLang(), true);
						String res = relObj.contains(cityName) ? relObj : relObj + ", " + cityName;
						return res.replace("<", "").replace(">", "");
					} else {
						return searchResult.localeRelatedObjectName;
					}
				}
				return "";
			case STREET_INTERSECTION:
				Street street = (Street) searchResult.object;
				if (street.getCity() != null) {
					return street.getCity().getName(searchResult.requiredSearchPhrase.getSettings().getLang(), true);
				}
				return "";
			case POI_TYPE:
				String res = "";
				if (searchResult.object instanceof AbstractPoiType abstractPoiType) {
					res = abstractPoiType.isAdditional() ? PoiFilterUtils.getTypesName(
							PoiFilterUtils.getTypesWithAdditional(app.getPoiTypes(), abstractPoiType), TYPES_NAME_LENGTH) : "";
					if (Algorithms.isEmpty(res)) {
						res = abstractPoiType.getParentTypeName();
					}
				} else if (searchResult.object instanceof CustomSearchPoiFilter customSearchPoiFilter) {
					res = customSearchPoiFilter.getName();
				} else if (searchResult.object instanceof SearchPoiAdditionalFilter searchPoiAdditionalFilter) {
					res = searchPoiAdditionalFilter.getName();
				}
				if (Algorithms.isEmpty(res) && searchResult.object instanceof PoiUIFilter poiUIFilter) {
					res = poiUIFilter.getTypesName();
				}
				return res;
			case POI:
				Amenity amenity = (Amenity) searchResult.object;
				if (amenity.isRouteTrack()) {
					return amenity.getRouteActivityType();
				}
				return amenity.getSubTypeStr();
			case LOCATION:
				LatLon latLon = searchResult.location;
				if (latLon != null && searchResult.localeRelatedObjectName == null) {
					String locationCountry = app.getRegions().getCountryName(latLon);
					searchResult.localeRelatedObjectName = locationCountry == null ? "" : locationCountry;
				}
				if (searchResult.hasImpreciseCoordinates()) {
					String imprecise = app.getString(R.string.imprecise_coordinates);
					return app.getString(R.string.ltr_or_rtl_combine_via_bold_point,
							searchResult.localeRelatedObjectName, imprecise);
				} else {
					return searchResult.localeRelatedObjectName;
				}
			case FAVORITE:
				FavouritePoint fav = (FavouritePoint) searchResult.object;
				return fav.getCategory().length() == 0 ?
						app.getString(R.string.shared_string_favorites) : fav.getCategoryDisplayName(app);
			case FAVORITE_GROUP:
				return app.getString(R.string.shared_string_my_favorites);
			case REGION:
				BinaryMapIndexReader binaryMapIndexReader = (BinaryMapIndexReader) searchResult.object;
				System.out.println(binaryMapIndexReader.getFile().getAbsolutePath() + " " + binaryMapIndexReader.getCountryName());
				break;
			case RECENT_OBJ:
				HistoryEntry entry = (HistoryEntry) searchResult.object;
				if (isNavigationHistoryEntry(entry)) {
					return app.getString(R.string.route_descr_destination);
				}
				if (!Algorithms.isEmpty(entry.getTypeName())) {
					return entry.getTypeName();
				}
				boolean hasTypeInDescription = !Algorithms.isEmpty(entry.getName().getTypeName());
				if (hasTypeInDescription) {
					return entry.getName().getTypeName();
				} else {
					return "";
				}
			case WPT:
				StringBuilder sb = new StringBuilder();
				GpxFile gpx = (GpxFile) searchResult.relatedObject;
				if (!Algorithms.isEmpty(searchResult.localeRelatedObjectName)) {
					sb.append(searchResult.localeRelatedObjectName);
				}
				if (gpx != null && !Algorithms.isEmpty(gpx.getPath())) {
					if (sb.length() > 0) {
						sb.append(", ");
					}
					sb.append(new File(gpx.getPath()).getName());
				}
				return sb.toString();
			case MAP_MARKER:
				MapMarker marker = (MapMarker) searchResult.object;
				String desc = OsmAndFormatter.getFormattedDate(app, marker.creationDate);
				String markerGroupName = marker.groupName;
				if (markerGroupName != null) {
					if (markerGroupName.isEmpty()) {
						markerGroupName = app.getString(R.string.shared_string_favorites);
					}
					desc += " • " + markerGroupName;
				}
				return desc;
			case ROUTE:
				return "";
			case UNKNOWN_NAME_FILTER:
				break;
			case SUGGESTION:
				return "";
		}
		return searchResult.objectType.name();
	}

	public Drawable getTypeIcon() {
		return getTypeIcon(app, searchResult);
	}

	public static Drawable getTypeIcon(OsmandApplication app, SearchResult searchResult) {
		switch (searchResult.objectType) {
			case FAVORITE:
			case FAVORITE_GROUP:
				return app.getUIUtilities().getThemedIcon(R.drawable.ic_action_group_name_16);
			case RECENT_OBJ:
				HistoryEntry historyEntry = (HistoryEntry) searchResult.object;
				if (isNavigationHistoryEntry(historyEntry)) {
					return null;
				}
				String typeName = !Algorithms.isEmpty(historyEntry.getTypeName())
						? historyEntry.getTypeName()
						: historyEntry.getName().getTypeName();
				if (typeName != null && !typeName.isEmpty()) {
					return app.getUIUtilities().getThemedIcon(R.drawable.ic_action_group_name_16);
				} else {
					return null;
				}
		}
		return null;
	}

	public Drawable getIcon() {
		return getIcon(app, searchResult);
	}

	@Nullable
	public static String getStreetCityPart(SearchResult searchResult) {
		//todo replace with street.getNameWithoutCityPart(lang, transliterate))
		if (searchResult.localeName.endsWith(")")) {
			int i = searchResult.localeName.indexOf('(');
			if (i > 0) {
				return searchResult.localeName.substring(i + 1, searchResult.localeName.length() - 1);
			}
		}
		return null;
	}

	public static String getAmenityIconName(@NonNull Context ctx, @NonNull Amenity amenity) {
		return RenderingIcons.getIconNameForAmenity(ctx, amenity);
	}

	@Nullable
	public static String getAddressIconName(@NonNull SearchResult searchResult) {
		return switch (searchResult.objectType) {
			case CITY, BOUNDARY -> {
				CityType cityType = searchResult.object instanceof City city ? city.getType() : null;
				if (cityType == CityType.CITY) {
					yield "mx_place_city";
				}
				yield cityType == CityType.TOWN ? "mx_place_town" : "ic_action_building2";
			}
			case VILLAGE -> "mx_village";
			case POSTCODE -> "ic_action_postcode";
			case STREET -> "ic_action_street_name";
			case HOUSE -> "ic_action_building";
			case STREET_INTERSECTION -> "ic_action_intersection";
			default -> null;
		};
	}

	@Nullable
	public static Drawable getIcon(OsmandApplication app, SearchResult searchResult) {
		if (searchResult == null || searchResult.objectType == null) {
			return null;
		}

		int iconId = -1;
		boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.APP);
		int defIconColor = nightMode ? R.color.icon_color_default_dark : R.color.icon_color_default_light;
		switch (searchResult.objectType) {
			case SUGGESTION:
				return getIcon(app, R.drawable.ic_action_search_dark,
						nightMode ? R.color.osmand_orange_dark : R.color.osmand_orange);
			case CITY:
			case BOUNDARY:
				// the same mapping as the map marker of an address result uses
				int cityIconId = RenderingIcons.getResIdOrDefault(app,
						getAddressIconName(searchResult), R.drawable.ic_action_building2);
				return getIcon(app, cityIconId, defIconColor);
			case VILLAGE:
				return getIcon(app, R.drawable.mx_village, defIconColor);
			case POSTCODE:
				return getIcon(app, R.drawable.ic_action_postcode, defIconColor);
			case STREET:
				return getIcon(app, R.drawable.ic_action_street_name, defIconColor);
			case HOUSE:
				return getIcon(app, R.drawable.ic_action_building, defIconColor);
			case STREET_INTERSECTION:
				return getIcon(app, R.drawable.ic_action_intersection, defIconColor);
			case POI_TYPE:
				if (searchResult.object instanceof AbstractPoiType) {
					String iconName = PoiFilterUtils.getPoiTypeIconName((AbstractPoiType) searchResult.object);
					if (Algorithms.isEmpty(iconName) && searchResult.object instanceof PoiType) {
						iconName = RenderingIcons.getIconNameForPoiType((PoiType) searchResult.object);
					}
					if (!Algorithms.isEmpty(iconName)) {
						iconId = RenderingIcons.getBigIconResourceId(iconName);
					}
				} else if (searchResult.object instanceof CustomSearchPoiFilter searchPoiFilter) {
					PoiUIFilter filter = app.getPoiFilters().getFilterById(searchPoiFilter.getFilterId());
					if (filter != null) {
						iconId = getCustomFilterIconRes(filter);
					}
				} else if (searchResult.object instanceof SearchPoiAdditionalFilter filter) {
					iconId = RenderingIcons.getBigIconResourceId(filter.getIconResource());
				}
				if (iconId > 0) {
					return getIcon(app, iconId);
				} else {
					return getIcon(app, R.drawable.ic_action_search_dark);
				}
			case POI:
				Amenity amenity = (Amenity) searchResult.object;
				return getAmenityTypeIcon(app, amenity, defIconColor);
			case GPX_TRACK:
				return getIcon(app, R.drawable.ic_action_polygom_dark);
			case LOCATION:
				return getIcon(app, R.drawable.ic_action_world_globe);
			case FAVORITE:
				FavouritePoint fav = (FavouritePoint) searchResult.object;
				int color = app.getFavoritesHelper().getColorWithCategory(fav, ContextCompat.getColor(app, R.color.color_favorite));
				return PointImageUtils.getFromPoint(app, color, false, fav);
			case FAVORITE_GROUP:
				FavoriteGroup group = (FavoriteGroup) searchResult.object;
				color = group.getColor() == 0 ? ContextCompat.getColor(app, R.color.color_favorite) : group.getColor();
				// a folder, as in My Places, not a favorite point
				int folderIconId = group.isPinned() ? R.drawable.ic_action_folder_pin : R.drawable.ic_action_folder;
				return app.getUIUtilities().getPaintedIcon(folderIconId, color | 0xff000000);
			case REGION:
				return getIcon(app, R.drawable.ic_world_globe_dark);
			case RECENT_OBJ:
				HistoryEntry entry = (HistoryEntry) searchResult.object;
				if (isNavigationHistoryEntry(entry)) {
					return app.getUIUtilities().getThemedIcon(R.drawable.ic_action_point_destination);
				}
				iconId = getHistoryIconId(app, entry);
				try {
					return getIcon(app, iconId);
				} catch (Exception e) {
					return getIcon(app, entry.getName().getItemIcon());
				}
			case WPT:
				WptPt wpt = (WptPt) searchResult.object;
				return PointImageUtils.getFromPoint(app, wpt.getColor(), false, wpt);
			case MAP_MARKER:
				MapMarker marker = (MapMarker) searchResult.object;
				if (!marker.history) {
					return MapMarkerDialogHelper.getMapMarkerIcon(app, marker.colorIndex);
				} else {
					return getIcon(app, R.drawable.ic_action_flag);
				}
			case ROUTE:
				return getIcon(app, R.drawable.ic_action_previous_route);
			case UNKNOWN_NAME_FILTER:
				break;
		}
		return null;
	}

	public static Drawable getAmenityTypeIcon(OsmandApplication app, Amenity amenity, int iconColor) {
		return getAmenityTypeIcon(app, amenity, iconColor, false);
	}

	public static Drawable getAmenityTypeIcon(OsmandApplication app, Amenity amenity, int iconColor, boolean useCustomColor) {
		int iconId;
		Drawable shieldIcon = getRouteShieldDrawable(app, amenity);
		if (shieldIcon != null) {
			return shieldIcon;
		}
		String id = getAmenityIconName(app, amenity);
		Drawable icon = null;
		if (id != null) {
			iconId = RenderingIcons.getBigIconResourceId(id);
			if (iconId > 0) {
				if (amenity.getType().isAdministrative() || useCustomColor) {
					icon = getIcon(app, iconId, iconColor);
				} else {
					icon = getIcon(app, iconId);
				}
			}
		}
		if (icon == null) {
			return getIcon(app, R.drawable.ic_action_search_dark);
		} else {
			return icon;
		}
	}

	@Nullable
	public static Drawable getRouteShieldDrawable(OsmandApplication app, Amenity amenity) {
		boolean isClickableWay = app.getClickableWayHelper().isClickableWayAmenity(amenity);
		if (isClickableWay || amenity.isRouteTrack()) {
			boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.APP);
			Drawable shieldIcon = NetworkRouteDrawable
					.getIconByAmenityShieldTags(amenity, app, nightMode, isClickableWay);
			if (shieldIcon instanceof NetworkRouteDrawable networkRouteDrawable) {
				networkRouteDrawable.setTextSize(16, nightMode);
			}
			if (shieldIcon != null) {
				return shieldIcon;
			}
		}
		return null;
	}

	public static int getHistoryIconId(@NonNull OsmandApplication app,
	                                   @NonNull HistoryEntry entry) {
		if (isNavigationHistoryEntry(entry)) {
			return R.drawable.ic_action_point_destination;
		}
		int iconId = -1;
		PointDescription name = entry.getName();
		if (name != null) {
			iconId = getIconIdByName(app, name.getIconName());
		}
		if (iconId <= 0 && name != null) {
			iconId = name.getItemIcon();
		}
		return iconId;
	}

	public static int getIconIdByName(@NonNull OsmandApplication app, @Nullable String iconName) {
		if (Algorithms.isEmpty(iconName)) {
			return 0;
		}
		if (RenderingIcons.containsBigIcon(iconName)) {
			return RenderingIcons.getBigIconResourceId(iconName);
		}
		return app.getResources().getIdentifier(iconName, "drawable", app.getPackageName());
	}

	private static boolean isNavigationHistoryEntry(@NonNull HistoryEntry entry) {
		return entry.getSource() == HistorySource.NAVIGATION;
	}

	private static boolean isDestinationHistory(@Nullable SearchResult searchResult) {
		return searchResult != null
				&& searchResult.objectType == ObjectType.RECENT_OBJ
				&& searchResult.object instanceof HistoryEntry entry
				&& isNavigationHistoryEntry(entry);
	}

	@NonNull
	public static Pair<PointDescription, Object> getPointDescriptionObject(
			@NonNull OsmandApplication app, @NonNull SearchResult searchResult) {
		SearchSettings settings = searchResult.requiredSearchPhrase.getSettings();
		String lang;
		boolean transliterate;
		if (settings != null) {
			lang = settings.getLang();
			transliterate = settings.isTransliterate();
		} else {
			lang = app.getSettings().MAP_PREFERRED_LOCALE.get();
			transliterate = app.getSettings().MAP_TRANSLITERATE_NAMES.get();
		}
		PointDescription pointDescription = null;
		Object object = searchResult.object;
		switch (searchResult.objectType) {
			case POI:
				Amenity detailedAmenity = (Amenity) object;
				String poiSimpleFormat;
				if (detailedAmenity.getType().isWiki()) {
					poiSimpleFormat = detailedAmenity.getName(lang, transliterate);
				} else {
					poiSimpleFormat = Amenity.getPoiStringWithoutType(detailedAmenity, lang, transliterate);
				}
				pointDescription = new PointDescription(PointDescription.POINT_TYPE_POI, poiSimpleFormat);
				pointDescription.setIconName(getAmenityIconName(app, detailedAmenity));
				break;
			case RECENT_OBJ:
				HistoryEntry entry = (HistoryEntry) object;
				pointDescription = entry.getName();
				if (pointDescription.isPoi() || pointDescription.isAddressTypeCity()) {
					Amenity amenity = app.getSearchUICore().findAmenity(entry.getName().getName(),
							entry.getLat(), entry.getLon());
					if (amenity != null) {
						object = amenity;
						pointDescription = new PointDescription(PointDescription.POINT_TYPE_POI,
								Amenity.getPoiStringWithoutType(amenity, lang, transliterate));
						pointDescription.setIconName(getAmenityIconName(app, amenity));
					}
				} else if (pointDescription.isFavorite()) {
					LatLon entryLatLon = new LatLon(entry.getLat(), entry.getLon());
					List<FavouritePoint> favs = app.getFavoritesHelper().getFavouritePoints();
					for (FavouritePoint f : favs) {
						if (entryLatLon.equals(new LatLon(f.getLatitude(), f.getLongitude()))
								&& (pointDescription.getName().equals(f.getName()) ||
								pointDescription.getName().equals(f.getDisplayName(app)))) {
							object = f;
							pointDescription = f.getPointDescription(app);
							break;
						}
					}
				}
				break;
			case FAVORITE:
				FavouritePoint fav = (FavouritePoint) object;
				pointDescription = fav.getPointDescription(app);
				break;
			case VILLAGE:
			case BOUNDARY:
			case CITY:
				String cityName = searchResult.localeName;
				String typeNameCity = getTypeName(app, searchResult);
				pointDescription = new PointDescription(PointDescription.POINT_TYPE_ADDRESS, typeNameCity, cityName);
				pointDescription.setIconName("ic_action_building_number");
				break;
			case POSTCODE:
				pointDescription = new PointDescription(PointDescription.POINT_TYPE_ADDRESS,
						app.getString(R.string.postcode), searchResult.localeName);
				pointDescription.setIconName("ic_action_postcode");
				break;
			case STREET:
				String streetName = searchResult.localeName;
				String typeNameStreet = getTypeName(app, searchResult);
				pointDescription = new PointDescription(PointDescription.POINT_TYPE_ADDRESS, typeNameStreet, streetName);
				pointDescription.setIconName("ic_action_street_name");
				break;
			case HOUSE:
				String typeNameHouse = null;
				String name = searchResult.localeName;
				if (searchResult.relatedObject instanceof City) {
					name = ((City) searchResult.relatedObject).getName(lang, true) + " " + name;
				} else if (searchResult.relatedObject instanceof Street) {
					String s = ((Street) searchResult.relatedObject).getName(lang, true);
					typeNameHouse = ((Street) searchResult.relatedObject).getCity().getName(lang, true);
					name = s + " " + name;
				} else if (searchResult.localeRelatedObjectName != null) {
					name = searchResult.localeRelatedObjectName + " " + name;
				}
				pointDescription = new PointDescription(PointDescription.POINT_TYPE_ADDRESS, typeNameHouse, name);
				pointDescription.setIconName("ic_action_building");
				break;
			case LOCATION:
				pointDescription = new PointDescription(
						searchResult.location.getLatitude(), searchResult.location.getLongitude());
				pointDescription.setIconName("ic_action_world_globe");
				break;
			case STREET_INTERSECTION:
				String typeNameIntersection = getTypeName(app, searchResult);
				if (Algorithms.isEmpty(typeNameIntersection)) {
					typeNameIntersection = null;
				}
				pointDescription = new PointDescription(PointDescription.POINT_TYPE_ADDRESS,
						typeNameIntersection, getName(app, searchResult));
				pointDescription.setIconName("ic_action_intersection");
				break;
			case WPT:
				WptPt wpt = (WptPt) object;
				pointDescription = new WptLocationPoint(wpt).getPointDescription(app);
				break;
		}
		return new Pair<>(pointDescription, object);
	}

	private static Drawable getIcon(@NonNull OsmandApplication app, @DrawableRes int iconId) {
		boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.APP);
		return getIcon(app, iconId, !nightMode ? R.color.osmand_orange : R.color.osmand_orange_dark);
	}

	private static Drawable getIcon(@NonNull OsmandApplication app, @DrawableRes int iconId, int colorId) {
		return app.getUIUtilities().getIcon(iconId, colorId);
	}

	@DrawableRes
	public static int getCustomFilterIconRes(@Nullable PoiUIFilter filter) {
		int iconId = 0;
		String iconName = PoiFilterUtils.getCustomFilterIconName(filter);

		if (iconName != null) {
			if (OSM_WIKI_CATEGORY.equals(iconName)) {
				iconId = R.drawable.ic_action_popular_places;
			} else if (RenderingIcons.containsBigIcon(iconName)) {
				iconId = RenderingIcons.getBigIconResourceId(iconName);
			}
		}
		return iconId > 0 ? iconId : R.drawable.mx_special_custom_category;
	}

	@NonNull
	@Override
	public String toString() {
		return getName();
	}

	@NonNull
	public CharSequence getMapObjectTitleWithAltName(@NonNull OsmandApplication app, boolean nightMode) {
		SearchResult searchResult = getSearchResult();
		String mapLang = app.getSettings().MAP_PREFERRED_LOCALE.get();
		if (Algorithms.isEmpty(mapLang) && searchResult != null) {
			CharSequence spannableName = getSpannableName();
			return completeWithAltNames(app, spannableName != null ? getSpannableName().toString() : "", searchResult, nightMode);
		} else if (searchResult != null && searchResult.object instanceof MapObject mapObject) {
			String title = mapObject.getName(mapLang);
			String altName = Algorithms.isEmpty(searchResult.alternateName) ? mapObject.getName() : searchResult.alternateName;
			if (mapObject instanceof Building building && building.isInterpolation()
					&& Algorithms.isNotEmpty(searchResult.localeName)) {
				return searchResult.localeName; // interpolated house number
			} else if (Algorithms.isEmpty(title) && Algorithms.isEmpty(altName)) {
				return getSpannableName();
			} else if (Algorithms.isEmpty(title)) {
				return altName;
			} else {
				return addPartInParentheses(app, title, altName, nightMode);
			}
		} else {
			return getSpannableName();
		}
	}

	public static CharSequence completeWithAltNames(@NonNull Context ctx, @NotNull String mainPart, @NotNull SearchResult searchResult, boolean nightMode) {
		if (!Algorithms.isEmpty(searchResult.alternateName)) {
			return addPartInParentheses(ctx, mainPart, searchResult.alternateName, nightMode);
		}
		if (searchResult.object instanceof MapObject mapObject) {
			for (int i = 0; i < AlternativeNameTags.values().length; i++) {
				AlternativeNameTags tag = AlternativeNameTags.values()[i];
				if (mapObject.getNamesMap(false).containsKey(tag.tagName)) {
					return addPartInParentheses(ctx, mainPart, mapObject.getName(tag.tagName), nightMode);
				}
			}
		}
		return mainPart;
	}

	@NonNull
	private static CharSequence addPartInParentheses(Context ctx, @NonNull CharSequence mainPart, String partToAdd, boolean nightMode) {
		if (Algorithms.isEmpty(partToAdd) || Algorithms.stringsEqual(mainPart.toString(), partToAdd)) {
			return mainPart;
		} else {
			int textColor = nightMode ? R.color.text_color_secondary_dark : R.color.text_color_secondary_light;
			String altName = String.format("(%s)", partToAdd);
			mainPart = String.format("%s %s", mainPart, altName);
			return UiUtilities.createColorSpannable(mainPart.toString(), ctx.getColor(textColor), false, altName);
		}
	}

}
