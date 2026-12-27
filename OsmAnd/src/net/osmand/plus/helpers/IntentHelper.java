package net.osmand.plus.helpers;

import static net.osmand.data.PointDescription.POINT_TYPE_POI;
import static net.osmand.plus.backup.BackupListeners.OnRegisterDeviceListener;
import static net.osmand.plus.configmap.tracks.TracksTabsFragment.CALLING_FRAGMENT_TAG;
import static net.osmand.plus.configmap.tracks.TracksTabsFragment.PRESELECTED_TAB_PARAMS_KEY;
import static net.osmand.plus.helpers.MapFragmentsHelper.CLOSE_ALL_FRAGMENTS;
import static net.osmand.plus.importfiles.ImportHelper.getGpxDestinationDir;
import static net.osmand.plus.importfiles.OnSuccessfulGpxImport.OPEN_GPX_CONTEXT_MENU;
import static net.osmand.plus.mapcontextmenu.other.ShareMenu.KEY_SAVE_FILE_NAME;
import static net.osmand.plus.search.listitems.QuickSearchListItem.getAmenityIconName;
import static net.osmand.plus.settings.fragments.ExportSettingsFragment.SELECTED_TYPES;
import static net.osmand.plus.track.fragments.TrackMenuFragment.CURRENT_RECORDING;
import static net.osmand.plus.track.fragments.TrackMenuFragment.OPEN_TAB_NAME;
import static net.osmand.plus.track.fragments.TrackMenuFragment.RETURN_SCREEN_NAME;
import static net.osmand.plus.track.fragments.TrackMenuFragment.TEMPORARY_SELECTED;
import static net.osmand.plus.track.fragments.TrackMenuFragment.TRACK_FILE_NAME;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import net.osmand.IndexConstants;
import net.osmand.PlatformUtil;
import net.osmand.data.Amenity;
import net.osmand.data.BaseDetailsObject;
import net.osmand.data.FavouritePoint;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.map.TileSourceManager;
import net.osmand.map.TileSourceManager.TileSourceTemplate;
import net.osmand.osm.MapPoiTypes;
import net.osmand.osm.PoiCategory;
import net.osmand.plus.AppInitializeListener;
import net.osmand.plus.AppInitializer;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.backup.BackupHelper;
import net.osmand.plus.backup.BackupUtils;
import net.osmand.plus.backup.ui.AuthorizeFragment;
import net.osmand.plus.backup.ui.BackupAuthorizationFragment;
import net.osmand.plus.backup.ui.BackupCloudFragment;
import net.osmand.plus.backup.ui.LoginDialogType;
import net.osmand.plus.chooseplan.ChoosePlanFragment;
import net.osmand.plus.chooseplan.OsmAndFeature;
import net.osmand.plus.configmap.tracks.PreselectedTabParams;
import net.osmand.plus.configmap.tracks.TracksTabsFragment;
import net.osmand.plus.dashboard.DashboardType;
import net.osmand.plus.inapp.InAppPurchaseUtils;
import net.osmand.plus.mapmarkers.MapMarkersDialogFragment;
import net.osmand.plus.mapmarkers.MapMarkersGroup;
import net.osmand.plus.mapsource.EditMapSourceDialogFragment;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.notifications.GpxNotification;
import net.osmand.plus.plugins.PluginsFragment;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.monitoring.OsmandMonitoringPlugin;
import net.osmand.plus.plugins.osmedit.oauth.OsmOAuthHelper.OsmAuthorizationListener;
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenu;
import net.osmand.plus.routepreparationmenu.RequiredMapsFragment;
import net.osmand.plus.routing.RoutingHelperUtils;
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment;
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment.QuickSearchTab;
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment.QuickSearchType;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.backup.exporttype.ExportType;
import net.osmand.plus.settings.fragments.BaseSettingsFragment;
import net.osmand.plus.settings.fragments.ExportSettingsFragment;
import net.osmand.plus.settings.fragments.SettingsScreenType;
import net.osmand.plus.track.fragments.TrackMenuFragment;
import net.osmand.plus.utils.AndroidNetworkUtils;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.mapwidgets.configure.dialogs.ConfigureScreenFragment;
import net.osmand.router.GeneralRouter;
import net.osmand.search.AmenitySearcher;
import net.osmand.search.AmenitySearcher.Request;
import net.osmand.search.AmenitySearcher.Settings;
import net.osmand.util.Algorithms;
import net.osmand.util.GeoParsedPoint;
import net.osmand.util.GeoPointParserUtil;

import org.apache.commons.logging.Log;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class IntentHelper {

	private static final Log LOG = PlatformUtil.getLog(IntentHelper.class);

	private static final String URL_SCHEME = "https";
	private static final String URL_AUTHORITY = "osmand.net";
	private static final String URL_PATH = "map";
	private static final String URL_PATH_COMPONENT_NAVIGATE = "navigate";
	private static final String URL_PARAMETER_START = "start";
	private static final String URL_PARAMETER_END = "end";
	private static final String URL_PARAMETER_TOKEN = "token";
	private static final String URL_PARAMETER_MODE = "profile";
	private static final String URL_PARAMETER_ROUTING_PARAMS = "params";
	private static final String URL_PARAMETER_INTERMEDIATE_POINTS = "via";
	public static final int REQUEST_CODE_CREATE_FILE = 1101;

	private final OsmandApplication app;
	private final OsmandSettings settings;
	private final MapActivity mapActivity;

	private OnRegisterDeviceListener registerDeviceListener;

	public IntentHelper(@NonNull MapActivity mapActivity) {
		this.mapActivity = mapActivity;
		this.app = mapActivity.getApp();
		this.settings = app.getSettings();

		registerDeviceListener = getRegisterDeviceListener();
	}

	private OnRegisterDeviceListener getRegisterDeviceListener() {
		if (registerDeviceListener == null) {
			registerDeviceListener = (status, message, error) -> {
				if (AndroidUtils.isActivityNotDestroyed(mapActivity)) {
					if (status == BackupHelper.STATUS_SUCCESS) {
						BackupCloudFragment.showInstance(mapActivity.getSupportFragmentManager());
					} else if (Algorithms.isEmpty(message)) {
						LOG.error(message);
					}
				}
				app.runInUIThread(() -> app.getBackupHelper().getBackupListeners().removeRegisterDeviceListener(registerDeviceListener));
			};
		}
		return registerDeviceListener;
	}

	public boolean parseLaunchIntents() {
		return parseGeoActionIntent()
				|| parseNavigationIntent()
				|| parseBackupAuthorizationIntent()
				|| parseSetPinOnMapIntent()
				|| parseMoveMapToLocationIntent()
				|| parseOpenLocationMenuIntent()
				|| parseRedirectIntent()
				|| parseTileSourceIntent()
				|| parseOpenGpxIntent()
				|| parseSendIntent()
				|| parseOAuthIntent()
				|| parseLiveTrackIntent();
	}

	// Web live track share link: https://osmand.net/map/live/?tid=...#<64-hex key>
	// Opening it on the device sets the encryption key and points Live monitoring at the
	// translation, so the phone broadcasts its (encrypted) location into that live track.
	private boolean parseLiveTrackIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			if (isOsmAndSite(data) && isPathPrefix(data, "/map/live")) {
				String key = data.getFragment();
				String tid = data.getQueryParameter("tid");
				if (key != null && key.matches("[0-9a-f]{64}") && tid != null && tid.matches("[0-9a-f]{16}")) {
					if (!app.getBackupHelper().isRegistered()) {
						app.showShortToastMessage(R.string.live_track_login_required);
						BackupAuthorizationFragment.showInstance(mapActivity.getSupportFragmentManager());
						clearIntent(intent);
						return true;
					}
					String translation = tid + ":" + key;
					if (!settings.LIVE_MONITORING_TRANSLATIONS.containsValue(translation)) {
						settings.LIVE_MONITORING_TRANSLATIONS.addValue(translation);
					}
					settings.LIVE_MONITORING_URL.set(data.getHost());
					settings.LIVE_MONITORING.set(true);
					requestShareAccess(data.getHost(), tid);
					app.showShortToastMessage(R.string.live_track_sharing_enabled);
					clearIntent(intent);
					return true;
				}
			}
		}
		return false;
	}

	// Ask the live track owner for permission to broadcast into this translation.
	// The owner approves from the web; until then the server rejects this device's points.
	private void requestShareAccess(@NonNull String host, @NonNull String tid) {
		Map<String, String> params = new HashMap<>();
		params.put("deviceid", settings.BACKUP_DEVICE_ID.get());
		params.put("accessToken", settings.BACKUP_ACCESS_TOKEN.get());
		params.put("tid", tid);
		String url = "https://" + host + "/userdata/translation/requestShare";
		AndroidNetworkUtils.sendRequestAsync(app, url, params, null, false, false, null);
	}

	private boolean parseGeoActionIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && intent.getData() != null) {
			Uri uri = intent.getData();
			if (GeoActionHelper.isGeoActionUri(uri)) {
				String action = GeoPointParserUtil.parseGeoAction(uri.toString());
				if (!Algorithms.isEmpty(action)) {
					GeoActionHelper.executeAction(app, action, mapActivity);
				}
				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	private boolean parseNavigationIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			boolean hasNavigationDestination = data.getQueryParameterNames().contains(URL_PARAMETER_END);
			if (isOsmAndMapUrl(data) && hasNavigationDestination) {
				String startLatLonParam = data.getQueryParameter(URL_PARAMETER_START);
				String endLatLonParam = data.getQueryParameter(URL_PARAMETER_END);
				String appModeKeyParam = data.getQueryParameter(URL_PARAMETER_MODE);
				String intermediatePointsParam = data.getQueryParameter(URL_PARAMETER_INTERMEDIATE_POINTS);
				final String routingParams = data.getQueryParameter(URL_PARAMETER_ROUTING_PARAMS);

				if (Algorithms.isEmpty(endLatLonParam)) {
					LOG.error("Malformed OsmAnd navigation URL: destination location is missing");
					return true;
				}

				LatLon startLatLon = startLatLonParam == null ? null : Algorithms.parseLatLon(startLatLonParam);
				if (startLatLonParam != null && startLatLon == null) {
					LOG.error("Malformed OsmAnd navigation URL: start location is broken");
				}

				LatLon endLatLon = Algorithms.parseLatLon(endLatLonParam);
				if (endLatLon == null) {
					LOG.error("Malformed OsmAnd navigation URL: destination location is broken");
					return true;
				}

				ApplicationMode appMode = ApplicationMode.valueOfStringKey(appModeKeyParam, null);
				if (!Algorithms.isEmpty(appModeKeyParam) && appMode == null) {
					LOG.debug("App mode with specified key not available, using default navigation app mode");
				}

				List<LatLon> points = parseIntermediatePoints(intermediatePointsParam);

				if (app.isApplicationInitializing()) {
					app.getAppInitializer().addListener(new AppInitializeListener() {

						@Override
						public void onFinish(@NonNull AppInitializer init) {
							init.removeListener(this);
							buildRoute(startLatLon, endLatLon, appMode, points, routingParams);
						}
					});
				} else {
					buildRoute(startLatLon, endLatLon, appMode, points, routingParams);
				}
				clearIntent(intent);
				return true;
			} else {
				List<GeoParsedPoint> points = GeoPointParserUtil.parsePoints(data.toString());
				if (points != null && points.size() > 1) {
					GeoParsedPoint startPoint = points.get(0);
					GeoParsedPoint endPoint = points.get(points.size() - 1);

					LatLon startLatLon = startPoint != null ? new LatLon(startPoint.getLatitude(), startPoint.getLongitude()) : null;
					LatLon endLatLon = endPoint != null ? new LatLon(endPoint.getLatitude(), endPoint.getLongitude()) : null;
					if (endLatLon == null) {
						LOG.error("Malformed navigation URL: destination location is empty");
						return true;
					}
					if (app.isApplicationInitializing()) {
						app.getAppInitializer().addListener(new AppInitializeListener() {

							@Override
							public void onFinish(@NonNull AppInitializer init) {
								init.removeListener(this);
								buildRoute(startLatLon, endLatLon, null, null);
							}
						});
					} else {
						buildRoute(startLatLon, endLatLon, null, null);
					}
					clearIntent(intent);
					return true;
				}
			}
		}
		return false;
	}

	private boolean parseBackupAuthorizationIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			if (isOsmAndSite(data) && isPathPrefix(data, "/premium")) {
				String token = data.getQueryParameter(URL_PARAMETER_TOKEN);
				if (!Algorithms.isEmpty(token)) {
					registerDevice(token);
				} else {
					LOG.error("Malformed OsmAnd backup authorization URL: token is empty");
				}
				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	private void registerDevice(@NonNull String token) {
		AuthorizeFragment fragment = mapActivity.getFragmentsHelper().getFragment(AuthorizeFragment.TAG);
		if (fragment != null && fragment.getDialogType() == LoginDialogType.VERIFY_EMAIL) {
			fragment.setToken(token);
		} else if (!app.getBackupHelper().isRegistered() && !Algorithms.isEmpty(settings.BACKUP_USER_EMAIL.get())) {
			if (BackupUtils.isTokenValid(token)) {
				BackupHelper backupHelper = app.getBackupHelper();
				backupHelper.getBackupListeners().addRegisterDeviceListener(registerDeviceListener);
				backupHelper.registerDevice(token);
			} else {
				LOG.error("Malformed OsmAnd backup authorization URL: token is not valid");
			}
		}
	}

	private void buildRoute(@Nullable LatLon start, @NonNull LatLon end,
	                        @Nullable ApplicationMode appMode, @Nullable List<LatLon> points,
							@Nullable String routingSettingsQueryParams) {
		if (appMode != null) {
			app.getRoutingHelper().setAppMode(appMode);
		}
		app.getTargetPointsHelper().navigateToPoint(end, true, -1);

		boolean hasIntermediatePoints = !Algorithms.isEmpty(points);
		if (hasIntermediatePoints) {
			settings.clearIntermediatePoints();
			for (LatLon point : points) {
				settings.insertIntermediatePoint(point.getLatitude(), point.getLongitude(),
						null, settings.getIntermediatePoints().size());
			}
		}
		if (!Algorithms.isEmpty(routingSettingsQueryParams)) {
			applyRoutingParams(appMode, routingSettingsQueryParams);
		}

		mapActivity.getMapActions().enterRoutePlanningModeGivenGpx(null, appMode, start,
				null, hasIntermediatePoints, true, MapRouteInfoMenu.DEFAULT_MENU_STATE);
	}

	private void buildRoute(@Nullable LatLon start, @NonNull LatLon end,
	                        @Nullable ApplicationMode appMode, @Nullable List<LatLon> points) {
		buildRoute(start, end, appMode, points, null);
	}

	private void applyRoutingParams(@Nullable ApplicationMode appMode, @NonNull String routingSettingsQueryParams) {
		if (appMode == null) {
			return;
		}

		GeneralRouter router = app.getRouter(appMode);
		if (router == null) {
			return;
		}

		List<Pair<String, String>> parsedParams = parseRoutingParams(routingSettingsQueryParams);
		if (Algorithms.isEmpty(parsedParams)) {
            return;
        }

		Map<String, GeneralRouter.RoutingParameter> appRoutingParams
				= RoutingHelperUtils.getParametersForDerivedProfile(appMode, router);
		if (Algorithms.isEmpty(appRoutingParams)) {
			return;
		}

		for (Map.Entry<String, GeneralRouter.RoutingParameter> entry : appRoutingParams.entrySet()) {
			String key = entry.getKey();
			GeneralRouter.RoutingParameter routingParam = entry.getValue();
			if (GeneralRouter.USE_SHORTEST_WAY.equals(key)) {
				boolean isFastMode = !routingParam.getDefaultBoolean();
				settings.FAST_ROUTE_MODE.set(isFastMode);
				continue;
			}
			if (GeneralRouter.RoutingParameterType.BOOLEAN.equals(routingParam.getType())) {
				settings.getCustomRoutingBooleanProperty(key, routingParam.getDefaultBoolean())
						.setModeValue(appMode, routingParam.getDefaultBoolean());
			} else {
				settings.getCustomRoutingProperty(key, routingParam.getDefaultString())
						.setModeValue(appMode, routingParam.getDefaultString());
			}
		}

		for (Pair<String, String> p: parsedParams) {
			String paramKey = p.first;
			if (Algorithms.isEmpty(paramKey)) {
				continue;
			}
			if (appMode.getStringKey().equals(paramKey) || appMode.getRoutingProfile().equals(paramKey)) {
				continue;
			}
			String paramValue = p.second;

			if (GeneralRouter.USE_SHORTEST_WAY.equals(paramKey)) {
				boolean booleanValue = (!"false".equals(paramValue));
				settings.FAST_ROUTE_MODE.setModeValue(appMode, !booleanValue);
				continue;
			}

			GeneralRouter.RoutingParameter ap = appRoutingParams.get(paramKey);
			if (ap == null) {
				continue;
			}
			if (ap.getType() == GeneralRouter.RoutingParameterType.BOOLEAN) {
				boolean booleanValue = (!"false".equals(paramValue));
				settings.getCustomRoutingBooleanProperty(paramKey, ap.getDefaultBoolean()).setModeValue(appMode, booleanValue);
			} else {
				settings.getCustomRoutingProperty(paramKey, ap.getDefaultString()).setModeValue(appMode, paramValue);
			}
		}
	}

	private boolean parseSetPinOnMapIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();

			if (parseMapPoi(data, intent)) {
				return true;
			} else if (isOsmAndMapUrl(data) && data.getQueryParameterNames().contains("pin")) {
				String latLonParam = data.getQueryParameter("pin");
				LatLon latLon = Algorithms.isEmpty(latLonParam) ? null : Algorithms.parseLatLon(latLonParam);
				if (latLon != null) {
					double lat = latLon.getLatitude();
					double lon = latLon.getLongitude();
					int zoom = settings.getLastKnownMapZoom();
					settings.setMapLocationToShow(lat, lon, zoom, new PointDescription(lat, lon));
				}

				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	private boolean parseAmenity(Uri data, Intent intent) {
		String name = data.getQueryParameter("name");
		String type = data.getQueryParameter("type");
		String wikiDataId = data.getQueryParameter("wikidataId");
		String osmId = data.getQueryParameter("osmId");
		String latLonParam = data.getQueryParameter("pin");
		LatLon latLon = Algorithms.isEmpty(latLonParam) ? null : Algorithms.parseLatLon(latLonParam);

		if (latLon != null) {
			double pinLat = latLon.getLatitude();
			double pinLon = latLon.getLongitude();

			if (app.isApplicationInitializing()) {
				app.getAppInitializer().addListener(new AppInitializeListener() {

					@Override
					public void onFinish(@NonNull AppInitializer init) {
						init.removeListener(this);
						if (!showAmenity(pinLat, pinLon, name, type, wikiDataId, osmId)) {
							int zoom = settings.getLastKnownMapZoom();
							settings.setMapLocationToShow(pinLat, pinLon, zoom, new PointDescription(pinLat, pinLon));
						}
						if (AndroidUtils.isActivityNotDestroyed(mapActivity) && settings.MAP_ACTIVITY_ENABLED) {
							mapActivity.readLocationToShow();
						}
					}
				});
				clearIntent(intent);
				return true;
			}
			boolean shown = showAmenity(pinLat, pinLon, name, type, wikiDataId, osmId);
			if (shown) {
				clearIntent(intent);
			}
			return shown;
		}

		clearIntent(intent);
		return false;
	}

	private boolean parseFavourite(Uri data, Intent intent) {
		FavouritesHelper favouritesHelper = app.getFavoritesHelper();
		String name = data.getQueryParameter("name");
		String latLonParam = data.getQueryParameter("pin");
		LatLon latLon = Algorithms.isEmpty(latLonParam) ? null : Algorithms.parseLatLon(latLonParam);
		int zoom = settings.getLastKnownMapZoom();

		if (latLon != null && !Algorithms.isEmpty(name)) {
			FavouritePoint point = favouritesHelper.getVisibleFavByLatLon(latLon);
			PointDescription pointDescription;
			if (point != null && name.equals(point.getName())) {
				pointDescription = point.getPointDescription(app);
				settings.setMapLocationToShow(latLon.getLatitude(), latLon.getLongitude(), zoom, pointDescription, true, point);
            } else {
				pointDescription = new PointDescription(latLon.getLatitude(), latLon.getLongitude());
				pointDescription.setName(name);
				settings.setMapLocationToShow(latLon.getLatitude(), latLon.getLongitude(), zoom, pointDescription);
            }
			clearIntent(intent);
            return true;
        }
		clearIntent(intent);
		return false;
	}

	private boolean parseMapPoi(Uri data, Intent intent) {
		if (data == null) {
			return false;
		}

		if (isOsmAndSite(data) && isPathPrefix(data, "/map/poi")) {
			boolean hasType = !Algorithms.isEmpty(data.getQueryParameter("type"));
			boolean hasName = !Algorithms.isEmpty(data.getQueryParameter("name"));

			if (hasType) {
				return parseAmenity(data, intent);
			} else if (hasName) {
				return parseFavourite(data, intent);
			}
		}

		return false;
	}

	private boolean showAmenity(double pinLat, double pinLon, @Nullable String name, @Nullable String type,
	                            @Nullable String wikiDataId, @Nullable String osmId) {
		int zoom = settings.getLastKnownMapZoom();

		BaseDetailsObject amenity = searchBaseDetailsObject(pinLat, pinLon, name, type, wikiDataId, osmId);
		if (amenity == null) {
			return false;
		}

		String lang = app.getSettings().MAP_PREFERRED_LOCALE.get();
		boolean transliterate = app.getSettings().MAP_TRANSLITERATE_NAMES.get();
		String poiSimpleFormat = null;
		PoiCategory category = amenity.getSyntheticAmenity().getType();
		if (!MapPoiTypes.getDefault().isOtherCategory(category)) {
			if (category != null && category.isWiki()) {
				poiSimpleFormat = amenity.getSyntheticAmenity().getName(lang, transliterate);
			} else {
				poiSimpleFormat = Amenity.getPoiStringWithoutType(amenity.getSyntheticAmenity(), lang, transliterate);
			}
		}

		PointDescription pointDescription = new PointDescription(POINT_TYPE_POI, poiSimpleFormat);
		pointDescription.setIconName(getAmenityIconName(app, amenity.getSyntheticAmenity()));
		settings.setMapLocationToShow(pinLat, pinLon, zoom, pointDescription, true, amenity);
		return true;
	}

	@Nullable
	private BaseDetailsObject searchBaseDetailsObject(Double pinLat, Double pinLon,
													  String name, String poiType,
													  String wikiDataId, String osmId) {
		AmenitySearcher amenitySearcher = app.getResourceManager().getAmenitySearcher();
		Settings searchSettings = app.getResourceManager().getDefaultAmenitySearchSettings();

		List<String> names = Algorithms.isEmpty(name) ? Collections.emptyList() : Collections.singletonList(name);
		long id = -1L;
		if (osmId != null) {
			try {
				id = Long.parseLong(osmId);
			} catch (NumberFormatException e) {
				LOG.error("Incorrect OsmId");
			}
		}
		String subType = null;
		PoiCategory category = Algorithms.isEmpty(poiType) ? null : app.getPoiTypes().getPoiCategoryByName(poiType);
		if (category == null || MapPoiTypes.getDefault().isOtherCategory(category)) {
			subType = poiType;
		}

		if (wikiDataId != null) {
			if (!wikiDataId.startsWith("Q")) {
				wikiDataId = "Q" + wikiDataId;
			}
		}

		Request request = new Request(names, new LatLon(pinLat, pinLon), wikiDataId, id, subType);

		return amenitySearcher.searchDetailedObject(request, searchSettings);
	}

	@Nullable
	private List<Pair<String, String>> parseRoutingParams(@Nullable String parameter) {
		if (Algorithms.isEmpty(parameter)) {
            return null;
        }
		return parseRoutingParamsQueryValue(parameter);
	}

	@Nullable
	private List<LatLon> parseIntermediatePoints(@Nullable String parameter) {
		if (!Algorithms.isEmpty(parameter)) {
			String[] params = parameter.split("[,;]");
			List<LatLon> points = new ArrayList<>();

			if (params.length >= 2 && params.length % 2 == 0) {
				for (int i = 0; i <= params.length - 2; i += 2) {
					try {
						points.add(new LatLon(Double.parseDouble(params[i]), Double.parseDouble(params[i + 1])));
					} catch (NumberFormatException e) {
						LOG.error("Malformed OsmAnd navigation URL: corrupted intermediate point");
					}
				}
			} else {
				LOG.error("Malformed OsmAnd navigation URL: corrupted intermediate points");
			}
			return points;
		}
		return null;
	}

	private boolean parseMoveMapToLocationIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			String uri = data.toString();
			String pathPrefix = "/map#";
			int pathStartIndex = uri.indexOf(pathPrefix);
			if (isOsmAndMapUrl(data) && pathStartIndex != -1) {
				String[] params = uri.substring(pathStartIndex + pathPrefix.length()).split("/");
				if (params.length == 3) {
					try {
						int zoom = Integer.parseInt(params[0]);
						double lat = Double.parseDouble(params[1]);
						double lon = Double.parseDouble(params[2]);
						settings.setMapLocationToShow(lat, lon, zoom);
					} catch (NumberFormatException e) {
						LOG.error("Invalid map URL params", e);
					}
				}
				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	private boolean isOsmAndMapUrl(@NonNull Uri uri) {
		return isOsmAndSite(uri) && isPathPrefix(uri, "/map");
	}

	private boolean isOsmAndMapNavigationUrl(@NonNull Uri data) {
		if (!isOsmAndSite(data)) {
			return false;
		}
		if (!isPathPrefix(data, URL_PATH)) {
			return false;
		}
		return data.getQueryParameterNames().contains(URL_PARAMETER_END);
	}


	private boolean parseOpenLocationMenuIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			if (isOsmAndGoUrl(data)) {
				String lat = data.getQueryParameter("lat");
				String lon = data.getQueryParameter("lon");
				if (lat != null && lon != null) {
					try {
						double lt = Double.parseDouble(lat);
						double ln = Double.parseDouble(lon);
						String zoom = data.getQueryParameter("z");
						int z = settings.getLastKnownMapZoom();
						if (zoom != null) {
							z = (int) Double.parseDouble(zoom);
						}
						settings.setMapLocationToShow(lt, ln, z, new PointDescription(lt, ln));
					} catch (NumberFormatException e) {
						LOG.error("error", e);
					}
				}
				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	private boolean parseRedirectIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			if (isOsmAndGoUrl(data)) {
				String url = data.getQueryParameter("url");
				if (url != null) {
					url = DiscountHelper.parseUrl(app, url);
					if (DiscountHelper.validateUrl(app, url)) {
						DiscountHelper.openUrl(mapActivity, url);
					}
				}
				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	private boolean isOsmAndGoUrl(@NonNull Uri uri) {
		return isOsmAndSite(uri) && isPathPrefix(uri, "/go");
	}

	private boolean parseTileSourceIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			if (isOsmAndSite(data) && isPathPrefix(data, "/add-tile-source")) {
				Map<String, String> attrs = new HashMap<>();
				for (String name : data.getQueryParameterNames()) {
					String value = data.getQueryParameter(name);
					if (value != null) {
						attrs.put(name, value);
					}
				}
				if (!attrs.isEmpty()) {
					try {
						TileSourceTemplate r = TileSourceManager.createTileSourceTemplate(attrs);
						if (r != null) {
							EditMapSourceDialogFragment.showInstance(mapActivity.getSupportFragmentManager(), r);
						}
					} catch (Exception e) {
						LOG.error("parseAddTileSourceIntent error", e);
					}
				}
				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	private boolean parseOpenGpxIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && isUriHierarchical(intent)) {
			Uri data = intent.getData();
			if (isOsmAndSite(data) && isPathPrefix(data, "/open-gpx")) {
				String url = data.getQueryParameter("url");
				if (Algorithms.isEmpty(url)) {
					return false;
				}
				String name = data.getQueryParameter("name");
				name = Algorithms.getFileWithoutDirs(Algorithms.isEmpty(name) ? url : name);
				if (!name.endsWith(IndexConstants.GPX_FILE_EXT)) {
					name += IndexConstants.GPX_FILE_EXT;
				}
				String fileName = name;
				AndroidNetworkUtils.downloadFileAsync(url, app.getAppPath(IndexConstants.GPX_IMPORT_DIR + fileName),
						error -> {
							if (error == null) {
								String downloaded = app.getString(R.string.shared_string_download_successful);
								app.showShortToastMessage(R.string.ltr_or_rtl_combine_via_colon, downloaded, fileName);
							} else {
								app.showShortToastMessage(R.string.error_occurred_loading_gpx);
							}
							return true;
						});

				clearIntent(intent);
				return true;
			}
		}
		return false;
	}

	/**
	 * Started for result by another app, MapActivity opens as a second instance inside that app's task.
	 * Such an intent (a file, a link, a shortcut) is passed on to the map in OsmAnd's own task instead,
	 * except an osmand.api request, which returns its result to the caller.
	 * Only for a new activity: a recreated API map still has its caller, but its intent is the API result by then.
	 */
	public static boolean openInOwnTask(@NonNull MapActivity mapActivity) {
		Intent intent = mapActivity.getIntent();
		Uri data = intent.getData();
		boolean apiRequest = data != null && "osmand.api".equals(data.getScheme());
		if (mapActivity.getCallingActivity() == null || apiRequest) {
			return false;
		}
		// The system chooser forwards the caller's result, which would keep the map in the caller's task
		Intent mapIntent = new Intent(intent).setFlags(intent.getFlags() & ~Intent.FLAG_ACTIVITY_FORWARD_RESULT);
		// finish first: otherwise the system can give the intent back to this map instead of creating a new one
		mapActivity.finish();
		mapActivity.startActivity(mapIntent);
		return true;
	}

	public void parseContentIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null) {
			String action = intent.getAction();
			if (Intent.ACTION_VIEW.equals(action) || Intent.ACTION_MAIN.equals(action)) {
				Uri data = intent.getData();
				if (data != null) {
					mapActivity.getFragmentsHelper().closeAllFragments();
					String scheme = data.getScheme();
					if ("file".equals(scheme)) {
						String path = data.getPath();
						if (path != null) {
							mapActivity.getImportHelper().handleFileImport(data, new File(path).getName(), intent.getExtras(), true);
						}
						clearIntent(intent);
					} else if ("content".equals(scheme)) {
						mapActivity.getImportHelper().handleContentImport(data, intent.getExtras(), true);
						clearIntent(intent);
					} else if ("google.navigation".equals(scheme) || "osmand.navigation".equals(scheme)) {
						parseNavigationIntent(intent);
					} else if ("osmand.api".equals(scheme)) {
						ExternalApiHelper apiHelper = new ExternalApiHelper(mapActivity);
						Intent result = apiHelper.processApiRequest(intent);
						mapActivity.setResult(apiHelper.getResultCode(), result);
						result.setAction(null);
						mapActivity.setIntent(result);
						if (apiHelper.needFinish()) {
							mapActivity.finish();
						}
					} else if (LauncherShortcutsHelper.INTENT_SCHEME.equals(scheme)) {
						app.getLauncherShortcutsHelper().parseIntent(mapActivity, intent);
						clearIntent(intent);
					}
				}
			} else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
				List<Uri> uris = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
				if (!Algorithms.isEmpty(uris) && "application/gpx+xml".equals(intent.getType())) {
					mapActivity.getFragmentsHelper().closeAllFragments();
					boolean singleTrack = uris.size() <= 1;
					mapActivity.getImportHelper().handleGpxFilesImport(uris, getGpxDestinationDir(app, true), OPEN_GPX_CONTEXT_MENU, !singleTrack, singleTrack);
					clearIntent(intent);
				}
			} else if (Intent.ACTION_SEND.equals(action)) {
				Uri uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
				if (uri != null) {
					mapActivity.getFragmentsHelper().closeAllFragments();
					mapActivity.getImportHelper().handleContentImport(uri, intent.getExtras(), true);
					clearIntent(intent);
				}
			}
			if (intent.getBooleanExtra(CLOSE_ALL_FRAGMENTS, false)) {
				mapActivity.getFragmentsHelper().closeAllFragments();
			}
			if (intent.hasExtra(MapMarkersDialogFragment.OPEN_MAP_MARKERS_GROUPS)) {
				Bundle openMapMarkersGroupsExtra = intent.getBundleExtra(MapMarkersDialogFragment.OPEN_MAP_MARKERS_GROUPS);
				if (openMapMarkersGroupsExtra != null) {
					MapMarkersDialogFragment.showInstance(mapActivity, openMapMarkersGroupsExtra.getString(MapMarkersGroup.MARKERS_SYNC_GROUP_ID));
				}
				clearIntent(intent);
			}
			if  (intent.hasExtra(RequiredMapsFragment.OPEN_FRAGMENT_KEY)) {
				FragmentManager fragmentManager = mapActivity.getSupportFragmentManager();
				RequiredMapsFragment.showInstance(fragmentManager);
				clearIntent(intent);
			}
			if (intent.hasExtra(BaseSettingsFragment.OPEN_SETTINGS)) {
				String appMode = intent.getStringExtra(BaseSettingsFragment.APP_MODE_KEY);
				String settingsTypeName = intent.getStringExtra(BaseSettingsFragment.OPEN_SETTINGS);
				if (!Algorithms.isEmpty(settingsTypeName)) {
					try {
						SettingsScreenType screenType = SettingsScreenType.valueOf(settingsTypeName);
						BaseSettingsFragment.showInstance(mapActivity, screenType, ApplicationMode.valueOfStringKey(appMode, null));
					} catch (IllegalArgumentException e) {
						LOG.error("error", e);
					}
				}
				clearIntent(intent);
			}
			if (intent.hasExtra(PluginsFragment.OPEN_PLUGINS)) {
				boolean openPlugins = intent.getBooleanExtra(PluginsFragment.OPEN_PLUGINS, false);
				if (openPlugins) {
					PluginsFragment.showInstance(mapActivity.getSupportFragmentManager());
				}
				clearIntent(intent);
			}
			if (intent.hasExtra(KEY_SAVE_FILE_NAME)) {
				String filePath = intent.getStringExtra("file_path");
				if (Algorithms.isEmpty(filePath)) {
					return;
				}
				File fileToSave = new File(filePath);

				Intent createFileIntent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
				createFileIntent.setType("*/*");
				createFileIntent.putExtra(Intent.EXTRA_TITLE, fileToSave.getName());

				AndroidUtils.startActivityForResultIfSafe(mapActivity, createFileIntent, REQUEST_CODE_CREATE_FILE);
			}
			if (intent.hasExtra(BaseSettingsFragment.OPEN_CONFIG_ON_MAP)) {
				switch (intent.getStringExtra(BaseSettingsFragment.OPEN_CONFIG_ON_MAP)) {
					case BaseSettingsFragment.MAP_CONFIG:
						mapActivity.getDashboard().setDashboardVisibility(true, DashboardType.CONFIGURE_MAP, null);
						break;

					case BaseSettingsFragment.SCREEN_CONFIG:
						ConfigureScreenFragment.showInstance(mapActivity);
						break;
				}
				clearIntent(intent);
			}
			if (intent.hasExtra(TrackMenuFragment.OPEN_TRACK_MENU)) {
				String path = intent.getStringExtra(TRACK_FILE_NAME);
				String name = intent.getStringExtra(RETURN_SCREEN_NAME);
				String tabName = intent.getStringExtra(OPEN_TAB_NAME);
				boolean currentRecording = intent.getBooleanExtra(CURRENT_RECORDING, false);
				boolean temporarySelected = intent.getBooleanExtra(TEMPORARY_SELECTED, false);
				TrackMenuFragment.showInstance(mapActivity, path, currentRecording, temporarySelected, name, null, tabName);
				clearIntent(intent);
			}
			Bundle extras = intent.getExtras();
			if (extras != null && intent.hasExtra(PRESELECTED_TAB_PARAMS_KEY)) {
				String callingFragmentTag = extras.getString(CALLING_FRAGMENT_TAG, null);
				PreselectedTabParams params = extras.getParcelable(PRESELECTED_TAB_PARAMS_KEY);

				TracksTabsFragment.showInstance(mapActivity, params, callingFragmentTag);
				clearIntent(intent);
			}
			if (intent.hasExtra(SELECTED_TYPES)) {
				ApplicationMode mode = settings.getApplicationMode();
				FragmentManager manager = mapActivity.getSupportFragmentManager();
				HashMap<ExportType, List<?>> selectedTypes = (HashMap<ExportType, List<?>>) intent.getSerializableExtra(SELECTED_TYPES);
				ExportSettingsFragment.showInstance(manager, mode, selectedTypes, true);

				clearIntent(intent);
			}
			if (intent.hasExtra(BackupAuthorizationFragment.OPEN_BACKUP_AUTH)) {
				BackupAuthorizationFragment.showInstance(mapActivity.getSupportFragmentManager());
				clearIntent(intent);
			}
			if (intent.hasExtra(GpxNotification.OSMAND_START_GPX_SERVICE_ACTION)) {
				OsmandMonitoringPlugin plugin = PluginsHelper.getActivePlugin(OsmandMonitoringPlugin.class);
				if (plugin != null) {
					plugin.startGPXMonitoring(null);
					plugin.updateWidgets();
				}
				clearIntent(intent);
			}
			if (intent.getExtras() != null) {
				if (extras != null && extras.containsKey(ChoosePlanFragment.OPEN_CHOOSE_PLAN)) {
					String featureValue = extras.getString(ChoosePlanFragment.CHOOSE_PLAN_FEATURE);
					if (!Algorithms.isEmpty(featureValue)) {
						try {
							OsmAndFeature feature = OsmAndFeature.valueOf(featureValue);
							if (feature == OsmAndFeature.ANDROID_AUTO) {
								if (!InAppPurchaseUtils.isAndroidAutoAvailable(app)) {
									ChoosePlanFragment.showInstance(mapActivity, feature);
								}
							} else {
								ChoosePlanFragment.showInstance(mapActivity, feature);
							}
						} catch (Exception e) {
							LOG.error(e.getMessage(), e);
						}
					}
				}
				clearIntent(intent);
			}
		}
	}

	private void parseNavigationIntent(Intent intent) {
		Uri data = intent.getData();
		if (data != null) {
			String schemeSpecificPart = data.getSchemeSpecificPart();

			Matcher matcher = Pattern.compile("(?:q|ll)=([\\-0-9.]+),([\\-0-9.]+)(?:.*)").matcher(schemeSpecificPart);
			if (matcher.matches()) {
				try {
					double lat = Double.parseDouble(matcher.group(1));
					double lon = Double.parseDouble(matcher.group(2));

					app.getTargetPointsHelper().navigateToPoint(new LatLon(lat, lon), false, -1);
					mapActivity.getMapActions().enterRoutePlanningModeGivenGpx(null, null, null, false, true);
				} catch (NumberFormatException e) {
					app.showToastMessage(R.string.navigation_intent_invalid, schemeSpecificPart);
				}
			} else {
				app.showToastMessage(R.string.navigation_intent_invalid, schemeSpecificPart);
			}
			clearIntent(intent);
		}
	}

	private void clearIntent(@NonNull Intent intent) {
		intent.replaceExtras(new Bundle());
		intent.setAction(null);
		intent.setData(null);
		intent.setFlags(0);
	}

	private boolean parseSendIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null) {
			String action = intent.getAction();
			String type = intent.getType();
			if (Intent.ACTION_SEND.equals(action) && type != null) {
				if ("text/plain".equals(type)) {
					return handleSendText(intent);
				}
			}
		}
		return false;
	}

	private boolean parseOAuthIntent() {
		Intent intent = mapActivity.getIntent();
		if (intent != null && intent.getData() != null) {
			Uri uri = intent.getData();
			if (uri.toString().startsWith("osmand-oauth")) {
				String code = uri.getQueryParameter("code");
				if (code != null) {
					app.getOsmOAuthHelper().addListener(getOnAuthorizeListener());
					app.getOsmOAuthHelper().authorize(code);
					clearIntent(intent);
					return true;
				}
			}
		}
		return false;
	}

	private OsmAuthorizationListener getOnAuthorizeListener() {
		return () -> {
			for (Fragment fragment : mapActivity.getSupportFragmentManager().getFragments()) {
				if (fragment instanceof OsmAuthorizationListener) {
					((OsmAuthorizationListener) fragment).authorizationCompleted();
				}
			}
		};
	}

	private boolean handleSendText(Intent intent) {
		String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
		if (!Algorithms.isEmpty(sharedText)) {
			return QuickSearchDialogFragment.showInstance(
					mapActivity,
					sharedText,
					null,
					QuickSearchType.REGULAR,
					QuickSearchTab.CATEGORIES,
					null
			);
		}
		return false;
	}

	private boolean isUriHierarchical(@NonNull Intent intent) {
		return intent.getData() != null && intent.getData().isHierarchical();
	}

	private boolean isOsmAndSite(@NonNull Uri uri) {
		return isHttpOrHttpsScheme(uri) && isOsmAndHost(uri.getHost());
	}

	private boolean isHttpOrHttpsScheme(@NonNull Uri uri) {
		String scheme = uri.getScheme();
		return "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
	}

	public static boolean isOsmAndHost(@Nullable String host) {
		if (host == null) {
			return false;
		}
		host = host.toLowerCase(Locale.US);
		return host.equals(URL_AUTHORITY) || host.endsWith("." + URL_AUTHORITY);
	}

	private boolean isPathPrefix(@NonNull Uri uri, @NonNull String pathPrefix) {
		String path = uri.getPath();
		return path != null && path.startsWith(pathPrefix);
	}

	public static String generateRouteUrl(@NonNull OsmandApplication app) {
		Uri.Builder builder = new Uri.Builder()
				.scheme(URL_SCHEME)
				.authority(URL_AUTHORITY)
				.path(URL_PATH)
				.appendPath(URL_PATH_COMPONENT_NAVIGATE);

		OsmandSettings settings = app.getSettings();

		LatLon startPoint = settings.getPointToStart();
		if (startPoint != null) {
			String startValue = Algorithms.formatLatlon(startPoint);
			builder.appendQueryParameter(URL_PARAMETER_START, startValue);
		}

		List<LatLon> intermediatePoints = settings.getIntermediatePoints();
		if (!Algorithms.isEmpty(intermediatePoints)) {
			String intermediatesValue = intermediatePoints
					.stream()
					.map(Algorithms::formatLatlon)
					.collect(Collectors.joining(";"));
			builder.appendQueryParameter(URL_PARAMETER_INTERMEDIATE_POINTS, intermediatesValue);
		}

		LatLon endPoint = settings.getPointToNavigate();
		if (endPoint != null) {
			String endValue = Algorithms.formatLatlon(endPoint);
			builder.appendQueryParameter(URL_PARAMETER_END, endValue);
		}

		ApplicationMode appMode = app.getRoutingHelper().getAppMode();
		builder.appendQueryParameter(URL_PARAMETER_MODE, appMode.getStringKey());

		String paramsValue = getRoutingParamsQueryValue(app, appMode);
		if (paramsValue != null) {
			builder.appendQueryParameter(URL_PARAMETER_ROUTING_PARAMS, paramsValue);
		}

		OsmandMapTileView mapTileView = app.getOsmandMap().getMapView();
		int zoom = mapTileView.getZoom();
		double lat = mapTileView.getLatitude();
		double lon = mapTileView.getLongitude();
		String fragment = zoom + "/" + getFormattedCoordinate(lat) + "/" + getFormattedCoordinate(lon);
		builder.encodedFragment(fragment);

		return builder.build().toString();
	}

	@Nullable
	private static String getRoutingParamsQueryValue(OsmandApplication app, ApplicationMode mode) {
		GeneralRouter router = app.getRouter(mode);
		if (router == null) {
			return null;
		}
		OsmandSettings settings = app.getSettings();
		List<String> parts = new ArrayList<>();
		parts.add(mode.getStringKey());
		boolean hasChanges = false;

		Map<String, GeneralRouter.RoutingParameter> routingParams
				= RoutingHelperUtils.getParametersForDerivedProfile(mode, router);
		for (Map.Entry<String, GeneralRouter.RoutingParameter> entry : routingParams.entrySet()) {
			String key = entry.getKey();
			GeneralRouter.RoutingParameter routingParam = entry.getValue();
			if (GeneralRouter.USE_SHORTEST_WAY.equals(key)) {
				boolean isFastMode = settings.FAST_ROUTE_MODE.getModeValue(mode);
				if (!isFastMode) {
					parts.add(GeneralRouter.USE_SHORTEST_WAY);
					hasChanges = true;
					continue;
				}
			}
			if (GeneralRouter.RoutingParameterType.BOOLEAN.equals(routingParam.getType())) {
				boolean settingsValue = settings
						.getCustomRoutingBooleanProperty(key, routingParam.getDefaultBoolean())
						.getModeValue(mode);
				if (settingsValue == routingParam.getDefaultBoolean()) {
					continue;
				}
				String value = settingsValue ? key : key + ":false";
				parts.add(value);
				hasChanges = true;
			} else {
				String settingsValue = settings
						.getCustomRoutingProperty(key, routingParam.getDefaultString())
						.getModeValue(mode);
				if (routingParam.getDefaultString().equals(settingsValue)) {
					continue;
				}
				String value = key + ":" + settingsValue;
				parts.add(value);
				hasChanges = true;
			}
		}
		if (!hasChanges) {
			return null;
		}
		return String.join(",", parts);
	}

	private List<Pair<String, String>> parseRoutingParamsQueryValue(String queryParamValue) {
		List<Pair<String, String>> parsed = new ArrayList<>();
		String[] parts = queryParamValue.split(",");
        for (String part : parts) {
            String[] splits = part.split("[:=]", 2);
            if (Algorithms.isEmpty(splits)) {
                continue;
            }
            Pair<String, String> keyValue;
            if (splits.length == 2) {
                keyValue = new Pair<>(splits[0], splits[1]);
            } else {
                keyValue = new Pair<>(splits[0], "true");
            }
            parsed.add(keyValue);
        }
		return parsed;
	}

	private static String getFormattedCoordinate(double coordinate) {
		return String.format(Locale.US, "%.6f", coordinate);
	}

	@NonNull
	public static List<Uri> getIntentUris(@NonNull Intent intent) {
		LinkedHashSet<Uri> uris = new LinkedHashSet<>();
		Uri data = intent.getData();
		if (data != null) {
			uris.add(data);
		}
		ClipData clipData = intent.getClipData();
		if (clipData != null) {
			for (int i = 0; i < clipData.getItemCount(); i++) {
				Uri uri = clipData.getItemAt(i).getUri();
				if (uri != null) {
					uris.add(uri);
				}
			}
		}
		return new ArrayList<>(uris);
	}
}