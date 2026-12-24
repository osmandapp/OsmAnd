package net.osmand.plus.auto;

import static androidx.car.app.CarContext.ACTION_NAVIGATE;
import static net.osmand.plus.AppInitEvents.ROUTING_CONFIG_INITIALIZED;
import static net.osmand.plus.NavigationService.DEEP_LINK_ACTION_OPEN_ROOT_SCREEN;
import static net.osmand.plus.OsmAndLocationProvider.NOT_SWITCH_TO_NETWORK_WHEN_GPS_LOST_MS;
import static net.osmand.plus.OsmAndLocationProvider.isRunningOnEmulator;

import android.Manifest;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.util.Log;
import android.view.Display;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.car.app.CarContext;
import androidx.car.app.HostException;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.Session;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.NavigationManagerCallback;
import androidx.car.app.navigation.model.Destination;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.navigation.model.Trip;
import androidx.core.app.ActivityCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.Lifecycle.State;
import androidx.lifecycle.LifecycleOwner;

import net.osmand.Location;
import net.osmand.PlatformUtil;
import net.osmand.StateChangedListener;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.data.ValueHolder;
import net.osmand.plus.AppInitEvents;
import net.osmand.plus.AppInitializeListener;
import net.osmand.plus.AppInitializer;
import net.osmand.plus.OsmAndConstants;
import net.osmand.plus.OsmAndLocationProvider;
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.auto.screens.*;
import net.osmand.plus.auto.screens.RequestPermissionScreen.LocationPermissionCheckCallback;
import net.osmand.plus.helpers.GeoActionHelper;
import net.osmand.plus.helpers.LocationCallback;
import net.osmand.plus.helpers.LocationServiceHelper;
import net.osmand.plus.helpers.RestoreNavigationHelper;
import net.osmand.plus.routing.RouteCalculationProgressListener;
import net.osmand.plus.search.QuickSearchHelper.SearchHistoryAPI;
import net.osmand.plus.search.history.HistoryEntry;
import net.osmand.plus.helpers.TargetPoint;
import net.osmand.plus.inapp.InAppPurchaseUtils;
import net.osmand.plus.routing.IRouteInformationListener;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.enums.HistorySource;
import net.osmand.plus.settings.enums.LocationSource;
import net.osmand.plus.simulation.OsmAndLocationSimulation;
import net.osmand.plus.track.helpers.GpxUiHelper;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.layers.GPXLayer;
import net.osmand.router.FastRoutingState;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchPhrase;
import net.osmand.search.core.SearchResult;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.util.Algorithms;
import net.osmand.util.GeoParsedPoint;
import net.osmand.util.GeoPointParserUtil;
import net.osmand.util.MapUtils;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Session class for the Navigation sample app.
 */
public class NavigationSession extends Session implements NavigationListener, OsmAndLocationListener,
		DefaultLifecycleObserver, IRouteInformationListener, RouteCalculationProgressListener {

	private static final org.apache.commons.logging.Log LOG = PlatformUtil.getLog(NavigationSession.class);

	@VisibleForTesting
	static final int SUGGESTIONS_UPDATE_MSG_ID = OsmAndConstants.UI_HANDLER_CAR_SUGGESTIONS + 1;
	private static final long SUGGESTIONS_UPDATE_DELAY_MS = 300;

	static final String TAG = "NavigationSession";
	static final String URI_SCHEME = "osmand";
	static final String URI_HOST = "car_navigation";

	/**
	 * Invalid zoom focal point value, used for the zoom buttons.
	 */
	public static final float INVALID_FOCAL_POINT_VAL = -1f;

	/**
	 * Zoom-in scale factor, used for the zoom-in button.
	 */
	public static final float ZOOM_IN_BUTTON_SCALE_FACTOR = 1.1f;

	/**
	 * Zoom-out scale factor, used for the zoom-out button.
	 */
	public static final float ZOOM_OUT_BUTTON_SCALE_FACTOR = 0.9f;

	private OsmandSettings settings;
	private RoutingHelper routingHelper;

	NavigationScreen navigationScreen;
	LandingScreen landingScreen;

	RequestPurchaseScreen requestPurchaseScreen;
	SurfaceRenderer navigationCarSurface;
	Action settingsAction;

	private OsmandMapTileView mapView;
	private ApplicationMode originalAppMode;

	private OsmAndLocationProvider locationProvider;
	private LocationServiceHelper locationServiceHelper;
	private StateChangedListener<LocationSource> locationSourceListener;
	private long lastTimeGPSLocationFixed;

	private CarContext carContext;
	private NavigationManager navigationManager;
	private boolean carNavigationShouldBeActive; // it could set true before init navigationManager
	private TripHelper tripHelper;
	private CarSuggestionsHelper suggestionsHelper;
	// a suggestion card tap or a navigation intent, kept until the purchase or the location permission
	@Nullable
	private Intent pendingSuggestionIntent;
	@Nullable
	private AppInitializeListener appInitializeListener;
	private boolean suggestionsNavigationActive;
	private final StateChangedListener<HistorySource> historyListener = source -> {
		if (source == HistorySource.NAVIGATION) {
			scheduleSuggestionsUpdate();
		}
	};
	private final StateChangedListener<Boolean> navigationHistoryListener = change -> scheduleSuggestionsUpdate();
	private final IRouteInformationListener suggestionsRouteListener = new IRouteInformationListener() {
		@Override
		public void newRouteIsCalculated(boolean newRoute, ValueHolder<Boolean> showToast) {
			if (isNavigationActive() != suggestionsNavigationActive) {
				scheduleSuggestionsUpdate();
			}
		}

		@Override
		public void routeWasCancelled() {
			scheduleSuggestionsUpdate();
		}

		@Override
		public void routeWasFinished() {
		}
	};

	private FastRoutingState.Status lastFastRoutingComplication = null;

	NavigationSession() {
		getLifecycle().addObserver(this);
	}

	@NonNull
	private ScreenManager getScreenManager() {
		return getCarContext().getCarService(ScreenManager.class);
	}

	@Nullable
	public NavigationScreen getNavigationScreen() {
		return navigationScreen;
	}

	public SurfaceRenderer getNavigationCarSurface() {
		return navigationCarSurface;
	}

	public Action getSettingsAction() {
		return settingsAction;
	}

	public OsmandMapTileView getMapView() {
		return mapView;
	}

	private final LocationPermissionCheckCallback locationPermissionGrantedCallback = () -> {
		requestLocationUpdates();
		updateSuggestions();
		processPendingSuggestionIntent();
	};

	public void setMapView(OsmandMapTileView mapView) {
		this.mapView = mapView;
		SurfaceRenderer navigationCarSurface = this.navigationCarSurface;
		if (navigationCarSurface != null) {
			navigationCarSurface.setMapView(hasStarted() ? mapView : null);
			if (mapView != null) {
				navigationCarSurface.handleRecenter();
			}
		}
	}

	private OsmandApplication getApp() {
		return (OsmandApplication) getCarContext().getApplicationContext();
	}

	// Diagnostics for #25754 (map stops rotating to movement direction after Android Auto restart).
	// Collect with: adb logcat -s AA25754
	public static void logDiag(@NonNull String msg) {
		Log.i("AA25754", msg);
	}

	@Override
	public void onCreate(@NonNull LifecycleOwner owner) {
		logDiag("onCreate session=" + System.identityHashCode(this));
		OsmandApplication app = getApp();
		settings = app.getSettings();
		routingHelper = app.getRoutingHelper();
		locationProvider = app.getLocationProvider();
		locationServiceHelper = app.createLocationServiceHelper();
		suggestionsHelper = new CarSuggestionsHelper(app);
		app.getSearchHistoryHelper().addListener(historyListener);
		settings.NAVIGATION_HISTORY.addListener(navigationHistoryListener);
		routingHelper.addListener(suggestionsRouteListener);

		app.setCarNavigationSession(this);
		app.getLocationProvider().addLocationListener(this);
		setCarContext(getCarContext());
		requestLocationUpdates();
		addLocationSourceListener();
	}

	@Override
	public void onStart(@NonNull LifecycleOwner owner) {
		logDiag("onStart session=" + System.identityHashCode(this));
		OsmandApplication app = getApp();
		routingHelper.addListener(this);

		ApplicationMode appMode = settings.getApplicationMode();
		if (!appMode.isAppModeDerivedFromCar()) {
			ApplicationMode carMode = ApplicationMode.getFirstCarMode(app);
			if (carMode != null) {
				originalAppMode = appMode;
				settings.setApplicationMode(carMode, false);
			}
		}
		if (navigationCarSurface != null) {
			navigationCarSurface.handleRecenter();
		}

		app.onCarNavigationSessionStart(this);
		// A location that arrived before the session started must not be lost:
		// OsmAndLocationProvider.setLocationFromService() stores one only while the session has started
		app.getLocationProvider().ensureLatestLocation();
		app.getOsmandMap().getMapView().setupRenderingView();

		if (!app.isAppInForegroundOnRootDevice()) {
			checkAppInitialization(new RestoreNavigationHelper(app, null));
		}
		app.getRoutingHelper().addCalculationProgressListener(this);
		GPXLayer gpxLayer = app.getOsmandMap().getMapLayers().getGpxLayer();
		gpxLayer.setInvalidated(true);
		if (app.isApplicationInitializing() && appInitializeListener == null) {
			appInitializeListener = new AppInitializeListener() {
				@Override
				public void onFinish(@NonNull AppInitializer init) {
					init.removeListener(this);
					appInitializeListener = null;
					updateSuggestions();
				}
			};
			app.getAppInitializer().addListener(appInitializeListener);
		}
		updateSuggestions();
	}

	@Override
	public void onResume(@NonNull LifecycleOwner owner) {
		if (routingHelper.isFollowingMode() && routingHelper.isRouteCalculated()) {
			startNavigationScreen();
//			updateCarNavigation(routingHelper.getLastFixedLocation());
		} else {
			showRoutePreview();
		}
	}

	@Override
	public void onStop(@NonNull LifecycleOwner owner) {
		logDiag("onStop session=" + System.identityHashCode(this));
		OsmandApplication app = getApp();
		routingHelper.removeListener(this);

		boolean routing = settings.FOLLOW_THE_ROUTE.get() || routingHelper.isRouteCalculated()
				|| routingHelper.isRouteBeingCalculated();
		if (originalAppMode != null && !routing) {
			settings.setApplicationMode(originalAppMode);
		}
		originalAppMode = null;

		app.getOsmandMap().getMapView().setupRenderingView();
		app.onCarNavigationSessionStop(this);
		app.getRoutingHelper().removeCalculationProgressListener(this);
	}

	@Override
	public void onDestroy(@NonNull LifecycleOwner owner) {
		logDiag("onDestroy session=" + System.identityHashCode(this));
		OsmandApplication app = getApp();
		removeLocationUpdates();
		removeLocationSourceListener();
		app.getSearchHistoryHelper().removeListener(historyListener);
		settings.NAVIGATION_HISTORY.removeListener(navigationHistoryListener);
		routingHelper.removeListener(suggestionsRouteListener);
		app.getUiHandler().removeMessages(SUGGESTIONS_UPDATE_MSG_ID);
		if (appInitializeListener != null) {
			app.getAppInitializer().removeListener(appInitializeListener);
			appInitializeListener = null;
		}
		pendingSuggestionIntent = null;

		getLifecycle().removeObserver(this);
		if (settings.simulateNavigationStartedFromAdb) {
			settings.simulateNavigation = false;
			OsmAndLocationSimulation locationSimulation = app.getLocationProvider().getLocationSimulation();
			if (locationSimulation.isRouteAnimating() || locationSimulation.isLoadingRouteLocations()) {
				locationSimulation.stop();
			}
		}
		settings.simulateNavigationStartedFromAdb = false;

		clearCarContext();
		app.getLocationProvider().removeLocationListener(this);
		app.setCarNavigationSession(null);
	}


	public boolean hasStarted() {
		return AndroidUtils.isStateAtLeast(this, State.STARTED);
	}

	public boolean hasSurface() {
		SurfaceRenderer navigationCarSurface = this.navigationCarSurface;
		return navigationCarSurface != null && navigationCarSurface.hasSurface();
	}

	@Override
	@NonNull
	public Screen onCreateScreen(@NonNull Intent intent) {
		Log.i(TAG, "In onCreateScreen(), accumulated CarAppService virtual displays: " + countCarAppVirtualDisplays());
		navigationCarSurface = new SurfaceRenderer(getCarContext(), getLifecycle());
		settingsAction = new Action.Builder()
				.setIcon(new CarIcon.Builder(
						IconCompat.createWithResource(getCarContext(), R.drawable.ic_action_settings_outlined))
						.build())
				.setOnClickListener(() -> getScreenManager()
						.push(new SettingsScreen(getCarContext())))
				.build();

		if (mapView != null) {
			navigationCarSurface.setMapView(mapView);
		}

		landingScreen = new LandingScreen(getCarContext(), settingsAction);
		Screen screenToReturn = landingScreen;
		OsmandApplication app = getApp();
		if (!InAppPurchaseUtils.isAndroidAutoAvailable(app)) {
			getScreenManager().push(landingScreen);
			requestPurchaseScreen = new RequestPurchaseScreen(getCarContext());
			screenToReturn = requestPurchaseScreen;
		} else if (!isLocationPermissionAvailable()) {
			getScreenManager().push(landingScreen);
			screenToReturn = new RequestPermissionScreen(getCarContext(), locationPermissionGrantedCallback);
		}

		Uri uri = intent.getData();
		if (intent.hasExtra(CarSuggestionsHelper.EXTRA_SUGGESTION_POINT)) {
			app.runInUIThread(() -> processSuggestionIntent(intent));
		} else if (GeoActionHelper.isGeoActionUri(uri)) {
			app.runInUIThread(() -> processGeoActionIntent(uri));
		} else {
			String action = intent.getAction();
			if (ACTION_NAVIGATE.equals(action)) {
				String text = "Navigation intent: " + intent.getDataString();
				getApp().getToastHelper().showCarToast(text, true);
			}
		}

		return screenToReturn;
	}

	// androidx.car.app before 1.8.0 never released the VirtualDisplay it creates in CarContext#attachBaseContext(),
	// so one accumulated per Android Auto (re)connect until creating it failed (see OsmAnd-Issues#3329).
	// Logged here to confirm from user-submitted logs that the count stays at one.
	private int countCarAppVirtualDisplays() {
		DisplayManager displayManager = getCarContext().getSystemService(DisplayManager.class);
		if (displayManager == null) {
			return -1;
		}
		int count = 0;
		for (Display display : displayManager.getDisplays()) {
			if ("CarAppService".equals(display.getName())) {
				count++;
			}
		}
		return count;
	}

	public void onPurchaseDone() {
		OsmandApplication app = getApp();
		if (requestPurchaseScreen != null && InAppPurchaseUtils.isAndroidAutoAvailable(app)) {
			requestPurchaseScreen.finish();
			requestPurchaseScreen = null;
			app.getOsmandMap().getMapView().setupRenderingView();

			app.runInUIThread(() -> {
				if (pendingSuggestionIntent != null) {
					processPendingSuggestionIntent();
				} else {
					requestLocationPermission();
				}
				updateSuggestions();
			});
		}
	}

	public boolean isLocationPermissionAvailable() {
		boolean accessFineLocation = ActivityCompat.checkSelfPermission(getCarContext(), Manifest.permission.ACCESS_FINE_LOCATION)
				== PackageManager.PERMISSION_GRANTED;
		boolean accessCoarseLocation = ActivityCompat.checkSelfPermission(getCarContext(), Manifest.permission.ACCESS_COARSE_LOCATION)
				== PackageManager.PERMISSION_GRANTED;
		return accessFineLocation || accessCoarseLocation;
	}

	private boolean requestLocationPermission() {
		if (!isLocationPermissionAvailable()) {
			getScreenManager().push(
					new RequestPermissionScreen(getCarContext(), locationPermissionGrantedCallback));
			return true;
		}
		return false;
	}

	@Override
	public void onNewIntent(@NonNull Intent intent) {
		Log.i(TAG, "In onNewIntent() " + intent);
		Uri uri = intent.getData();
		if (intent.hasExtra(CarSuggestionsHelper.EXTRA_SUGGESTION_POINT)) {
			processSuggestionIntent(intent);
		} else {
			pendingSuggestionIntent = null;
			if (uri != null) {
				if (GeoActionHelper.isGeoActionUri(uri)) {
					processGeoActionIntent(uri);
				} else if (ACTION_NAVIGATE.equals(intent.getAction())) {
					processNavigationIntent(intent);
				} else {
					processDeepLinkActions(uri);
				}
			}
		}
	}

	private void processGeoActionIntent(@NonNull Uri uri) {
		OsmandApplication app = getApp();
		if (!InAppPurchaseUtils.isAndroidAutoAvailable(app) || !isLocationPermissionAvailable()) {
			LOG.info("Ignoring geo action intent: purchase or permission check failed");
			return;
		}
		String action = GeoPointParserUtil.parseGeoAction(uri.toString());
		if (!Algorithms.isEmpty(action)) {
			GeoActionHelper.executeAction(app, action, null, this);
		}
	}

	private void processNavigationIntent(@NonNull Intent intent) {
		Uri uri = intent.getData();
		if (uri == null || retainIntentUntilAccess(intent)) {
			return;
		}
		GeoParsedPoint point = GeoPointParserUtil.parse(uri.toString());
		if (point != null) {
			CarContext context = getCarContext();
			ScreenManager screenManager = getScreenManager();
			screenManager.popToRoot();

			if (point.isGeoPoint()) {
				SearchResult result = new SearchResult();
				result.objectType = ObjectType.LOCATION;
				result.object = result.location = new LatLon(point.getLatitude(), point.getLongitude());

				String label = point.getLabel();
				if (Algorithms.isEmpty(label)) {
					PointDescription description = new PointDescription(point.getLatitude(), point.getLongitude());
					result.localeName = description.getSimpleName(getApp(), false);
				} else {
					result.localeName = label;
				}
				screenManager.pushForResult(new RoutePreviewScreen(context, settingsAction, result, true), this::onRoutePreviewResult);
			} else {
				String text = point.isGeoAddress() ? point.getQuery() : uri.toString();
				screenManager.pushForResult(new SearchResultsScreen(context, settingsAction, text), (obj) -> {
				});
			}
		}
	}

	private boolean retainIntentUntilAccess(@NonNull Intent intent) {
		OsmandApplication app = getApp();
		if (!InAppPurchaseUtils.isAndroidAutoAvailable(app)) {
			pendingSuggestionIntent = intent;
			LOG.info("Retaining intent until purchase is completed");
			if (requestPurchaseScreen != null) {
				requestPurchaseScreen.getLifecycle().addObserver(new DefaultLifecycleObserver() {
					@Override
					public void onDestroy(@NonNull LifecycleOwner owner) {
						if (!InAppPurchaseUtils.isAndroidAutoAvailable(getApp())) {
							pendingSuggestionIntent = null;
						}
					}
				});
			}
			return true;
		}
		if (!isLocationPermissionAvailable()) {
			pendingSuggestionIntent = intent;
			LOG.info("Retaining intent until permission is granted");
			ScreenManager screenManager = getScreenManager();
			Screen top = screenManager.getTop();
			if (!(top instanceof RequestPermissionScreen)) {
				top = new RequestPermissionScreen(getCarContext(), locationPermissionGrantedCallback);
				screenManager.push(top);
			}
			top.getLifecycle().addObserver(new DefaultLifecycleObserver() {
				@Override
				public void onDestroy(@NonNull LifecycleOwner owner) {
					pendingSuggestionIntent = null;
				}
			});
			return true;
		}
		pendingSuggestionIntent = null;
		return false;
	}

	private void processSuggestionIntent(@NonNull Intent intent) {
		if (!AndroidUtils.isStateAtLeast(this, State.CREATED) || retainIntentUntilAccess(intent)) {
			return;
		}
		OsmandApplication app = getApp();
		if (isNavigationActive()) {
			LOG.info("Ignoring suggestion intent: navigation is already active");
			return;
		}
		String serializedName = intent.getStringExtra(CarSuggestionsHelper.EXTRA_SUGGESTION_POINT);
		LatLon latLon = CarSuggestionsHelper.getSuggestionLatLon(intent);
		if (Algorithms.isEmpty(serializedName) || latLon == null) {
			LOG.error("Invalid suggestion intent: " + intent);
			return;
		}
		SearchResult result = null;
		if (intent.getBooleanExtra(CarSuggestionsHelper.EXTRA_PREVIOUS_ROUTE, false)) {
			SearchResult previousRoute = CarSuggestionsHelper.createPreviousRouteResult(app);
			if (previousRoute != null && MapUtils.areLatLonEqual(previousRoute.location, latLon)) {
				result = previousRoute;
			}
		}
		if (result == null) {
			result = createHistoryResult(serializedName, latLon);
		}

		showAppOnCarScreen();
		ScreenManager screenManager = getScreenManager();
		screenManager.popToRoot();
		screenManager.pushForResult(new RoutePreviewScreen(getCarContext(), settingsAction, result, true, getCardCountdownMs()), this::onRoutePreviewResult);
	}

	@NonNull
	private SearchResult createHistoryResult(@NonNull String serializedName, @NonNull LatLon latLon) {
		OsmandApplication app = getApp();
		PointDescription pointDescription = PointDescription.deserializeFromString(serializedName, latLon);
		HistoryEntry entry = app.getSearchHistoryHelper().getEntryByName(pointDescription, HistorySource.NAVIGATION);
		if (entry == null) {
			entry = new HistoryEntry(latLon.getLatitude(), latLon.getLongitude(), pointDescription, HistorySource.NAVIGATION);
		}
		SearchPhrase phrase = SearchPhrase.emptyPhrase(app.getSearchUICore().getCore().getSearchSettings());
		SearchResult result = SearchHistoryAPI.createSearchResult(app, entry, phrase);
		if (result.location == null) {
			result.location = latLon;
		}
		return result;
	}

	private void showAppOnCarScreen() {
		try {
			Intent intent = new Intent().setComponent(new ComponentName(getCarContext(), NavigationCarAppService.class));
			getCarContext().startCarApp(intent);
		} catch (HostException | SecurityException e) {
			LOG.error("Failed to show the app on the car screen", e);
		}
	}

	protected long getCardCountdownMs() {
		return RoutePreviewScreen.CARD_COUNTDOWN_MS;
	}

	private void processPendingSuggestionIntent() {
		if (pendingSuggestionIntent != null) {
			Intent intent = pendingSuggestionIntent;
			pendingSuggestionIntent = null;
			if (intent.hasExtra(CarSuggestionsHelper.EXTRA_SUGGESTION_POINT)) {
				processSuggestionIntent(intent);
			} else {
				processNavigationIntent(intent);
			}
		}
	}

	private void onRoutePreviewResult(@Nullable Object result) {
		if (result != null) {
			getApp().runInUIThread(() -> {
				if (hasStarted()) {
					startNavigationScreen();
				}
			});
		}
	}

	private void processDeepLinkActions(@NonNull Uri uri) {
		// Process the intent from DeepLinkNotificationReceiver. Bring the routing screen back to
		// the top if any other screens were pushed onto it.
		if (URI_SCHEME.equals(uri.getScheme()) && URI_HOST.equals(uri.getSchemeSpecificPart())
				&& DEEP_LINK_ACTION_OPEN_ROOT_SCREEN.equals(uri.getFragment())) {
			ScreenManager screenManager = getScreenManager();
			Screen top = screenManager.getTop();

			boolean followingMode = routingHelper.isFollowingMode();
			boolean routeCalculated = routingHelper.isRouteCalculated();
			boolean pauseNavigation = routingHelper.isPauseNavigation();

			boolean navigation = followingMode || routeCalculated && pauseNavigation;
			if (navigation && !(top instanceof NavigationScreen) || !navigation && !(top instanceof LandingScreen)) {
				screenManager.popToRoot();
			}
		}
	}

	@Override
	public void onCarConfigurationChanged(@NonNull Configuration newConfiguration) {
		if (navigationCarSurface != null) {
			navigationCarSurface.onCarConfigurationChanged();
		}
	}

	@Override
	public boolean requestLocationNavigation() {
		return requestLocationPermission();
	}

	public void startNavigationScreen() {
		if (navigationScreen != null) {
			ScreenManager screenManager = getScreenManager();
			Screen top = screenManager.getTop();
			if (top instanceof NavigationScreen || isPlaceMenuOverNavigation(top)) {
				return;
			}
		}
		if (navigationScreen == null || navigationScreen.getLifecycle().getCurrentState().isAtLeast(State.DESTROYED)) {
			navigationScreen = new NavigationScreen(getCarContext(), settingsAction, this);
			navigationCarSurface.setCallback(navigationScreen);
		}
		closeRoutePreviews();
		closePlaceMenus();
		getScreenManager().push(navigationScreen);
		// navigation already started
		if (routingHelper.isFollowingMode() && routingHelper.isRouteCalculated() && !carNavigationShouldBeActive) {
			startCarNavigation();
			updateCarNavigation(getApp().getLocationProvider().getLastKnownLocation());
		}
	}


	/**
	 * Navigation goes on top of the stack, so a preview under it would stay alive and fit the route to the map
	 * on every recalculation. Closing it also returns the map to the state from before the preview.
	 */
	private void closeRoutePreviews() {
		if (routingHelper.isFollowingMode()) {
			for (Screen screen : new ArrayList<>(getScreenManager().getScreenStack())) {
				if (screen instanceof RoutePreviewScreen) {
					screen.finish();
				}
			}
		}
	}

	/**
	 * A recalculation must not take an open place menu away from the driver: navigation is already under it.
	 */
	private boolean isPlaceMenuOverNavigation(@NonNull Screen top) {
		boolean placeMenu = top instanceof BaseMapObjectScreen || top instanceof ConfirmScreen;
		return placeMenu && getScreenManager().getScreenStack().contains(navigationScreen);
	}

	/**
	 * A place menu left under navigation would come back after Stop.
	 */
	private void closePlaceMenus() {
		for (Screen screen : new ArrayList<>(getScreenManager().getScreenStack())) {
			if (screen instanceof BaseMapObjectScreen) {
				screen.finish();
			}
		}
	}

	@Override
	public void stopNavigation() {
		OsmandApplication app = getApp();
		if (app != null) {
			app.stopNavigation();
			clearNavigationScreen();
		}
	}

	private void clearNavigationScreen() {
		if (navigationScreen != null) {
			navigationScreen.stopTrip();
			navigationScreen = null;
		}
	}

	@Override
	public void updateLocation(Location location) {
		SurfaceRenderer navigationCarSurface = this.navigationCarSurface;
		if (navigationCarSurface != null) {
			navigationCarSurface.updateLocation(location);
		}
	}

	@Override
	public void newRouteIsCalculated(boolean newRoute, ValueHolder<Boolean> showToast) {
		closeMissingMapsScreen();
		if (routingHelper.isFollowingMode() && routingHelper.isRouteCalculated()) {
			startNavigationScreen();
			updateCarNavigation(getApp().getLocationProvider().getLastKnownLocation());
		} else {
			showRoutePreview();
		}
	}

	@Override
	public void routeWasCancelled() {
		clearNavigationScreen();
	}

	@Override
	public void routeWasFinished() {
		ScreenManager screenManager = getScreenManager();
		screenManager.popToRoot();
		screenManager.push(new DestinationReachedScreen(carContext));
	}

	private void updateSuggestions() {
		if (suggestionsHelper != null && AndroidUtils.isStateAtLeast(this, State.CREATED)) {
			suggestionsNavigationActive = isNavigationActive();
			suggestionsHelper.update(getCarContext());
		}
	}

	private boolean isNavigationActive() {
		return routingHelper.isFollowingMode() || routingHelper.isPauseNavigation();
	}

	private void scheduleSuggestionsUpdate() {
		getApp().runInUIThreadAndCancelPrevious(SUGGESTIONS_UPDATE_MSG_ID, this::updateSuggestions, SUGGESTIONS_UPDATE_DELAY_MS);
	}

	private boolean isRoutePreviewPresent() {
		ScreenManager screenManager = getCarContext().getCarService(ScreenManager.class);
		Collection<Screen> displayedScreens = screenManager.getScreenStack();
		for (Screen screen : displayedScreens) {
			if (screen instanceof RoutePreviewScreen) {
				return AndroidUtils.isStateAtLeast(screen, State.INITIALIZED);
			}
		}
		return false;
	}

	private boolean isCardRoutePreviewPresent() {
		for (Screen screen : getScreenManager().getScreenStack()) {
			if (screen instanceof RoutePreviewScreen preview && preview.hasStartCountdown()) {
				return true;
			}
		}
		return false;
	}

	private boolean isPrivateAccessScreenShown() {
		ScreenManager screenManager = getCarContext().getCarService(ScreenManager.class);
		Collection<Screen> displayedScreens = screenManager.getScreenStack();
		for (Screen screen : displayedScreens) {
			if (screen instanceof PrivateAccessScreen) {
				return AndroidUtils.isStateAtLeast(screen, State.RESUMED);
			}
		}
		return false;
	}

	private boolean isPrivateAccessScreenPresent() {
		for (Screen screen : getScreenManager().getScreenStack()) {
			if (screen instanceof PrivateAccessScreen) {
				return true;
			}
		}
		return false;
	}

	private void showRoutePreview() {
		if (isPrivateAccessScreenShown()) {
			return;
		}
		OsmandApplication app = getApp();
		CarContext context = getCarContext();
		ScreenManager screenManager = context.getCarService(ScreenManager.class);
		Screen top = !screenManager.getScreenStack().isEmpty() ? screenManager.getTop() : null;

		TargetPoint pointToNavigate = app.getTargetPointsHelper().getPointToNavigate();
		if (app.getRoutingHelper().isRouteCalculated() && !app.getRoutingHelper().isFollowingMode()
				&& pointToNavigate != null && !(top instanceof RoutePreviewScreen) && !isCardRoutePreviewPresent()) {
			SearchResult result = new SearchResult();
			result.location = new LatLon(pointToNavigate.getLatitude(), pointToNavigate.getLongitude());
			GpxFile gpxFile = app.getRoutingHelper().getCurrentGPX();
			if (gpxFile != null) {
				String fileName = "";
				if (!Algorithms.isEmpty(gpxFile.getPath())) {
					fileName = new File(gpxFile.getPath()).getName();
				} else if (!Algorithms.isEmpty(gpxFile.getTracks())) {
					fileName = gpxFile.getTracks().get(0).getName();
				}
				if (Algorithms.isEmpty(fileName)) {
					fileName = app.getString(R.string.shared_string_gpx_track);
				}
				result.localeName = GpxUiHelper.getGpxTitle(fileName);
				result.object = gpxFile;
				result.objectType = ObjectType.GPX_TRACK;
			} else {
				result.localeName = pointToNavigate.getPointDescription(context).getSimpleName(app, false);
				result.object = new HistoryEntry(pointToNavigate.getLatitude(), pointToNavigate.getLongitude(),
						pointToNavigate.getPointDescription(context), HistorySource.NAVIGATION);
				result.objectType = ObjectType.RECENT_OBJ;
			}

			screenManager.popToRoot();
			screenManager.pushForResult(new RoutePreviewScreen(context, settingsAction, result, false), this::onRoutePreviewResult);
		}
	}

	private void addLocationSourceListener() {
		OsmandApplication app = getApp();
		locationSourceListener = change -> {
			removeLocationUpdates();
			locationServiceHelper = app.createLocationServiceHelper();
			requestLocationUpdates();
		};
		settings.LOCATION_SOURCE.addListener(locationSourceListener);
	}

	private void removeLocationSourceListener() {
		settings.LOCATION_SOURCE.removeListener(locationSourceListener);
	}

	private void requestLocationUpdates() {
		try {
			locationServiceHelper.requestLocationUpdates(new LocationCallback() {
				@Override
				public void onLocationResult(@NonNull List<Location> locations) {
					if (!locations.isEmpty()) {
						Location location = locations.get(locations.size() - 1);
						lastTimeGPSLocationFixed = System.currentTimeMillis();
						if (!settings.MAP_ACTIVITY_ENABLED) {
							locationProvider.setLocationFromService(location);
						}
					}
				}
			});
			// try to always ask for network provide : it is faster way to find location
			if (locationServiceHelper.isNetworkLocationUpdatesSupported()) {
				locationServiceHelper.requestNetworkLocationUpdates(new LocationCallback() {
					@Override
					public void onLocationResult(@NonNull List<net.osmand.Location> locations) {
						if (!settings.MAP_ACTIVITY_ENABLED && !locations.isEmpty() && !useOnlyGPS()) {
							locationProvider.setLocationFromService(locations.get(locations.size() - 1));
						}
					}
				});
			}
		} catch (SecurityException e) {
			getApp().showToastMessage(R.string.no_location_permission);
		} catch (IllegalArgumentException e) {
			getApp().showToastMessage(R.string.gps_not_available);
		}
	}

	private void removeLocationUpdates() {
		if (locationServiceHelper != null) {
			try {
				locationServiceHelper.removeLocationUpdates();
			} catch (SecurityException e) {
				// Location service permission not granted
			} finally {
				lastTimeGPSLocationFixed = 0;
			}
		}
	}

	private boolean useOnlyGPS() {
		if (routingHelper.isFollowingMode()) {
			return true;
		}
		if (lastTimeGPSLocationFixed > 0 && (System.currentTimeMillis() - lastTimeGPSLocationFixed) < NOT_SWITCH_TO_NETWORK_WHEN_GPS_LOST_MS) {
			return true;
		}
		return isRunningOnEmulator();
	}

	/**
	 * Sets the {@link CarContext} to use while the service is running.
	 */
	public void setCarContext(@Nullable CarContext carContext) {
		this.carContext = carContext;
		if (carContext != null) {
			this.tripHelper = new TripHelper(getApp());
			this.navigationManager = carContext.getCarService(NavigationManager.class);
			this.navigationManager.setNavigationManagerCallback(new NavigationManagerCallback() {
				@Override
				public void onStopNavigation() {
					if (routingHelper.isRouteCalculated() && routingHelper.isFollowingMode()) {
						getApp().stopNavigation();
					}
					carNavigationShouldBeActive = false;
				}

				@Override
				public void onAutoDriveEnabled() {
					getApp().getToastHelper().showCarToast("Auto drive enabled", true);
					if (!settings.simulateNavigation) {
						OsmAndLocationSimulation sim = getApp().getLocationProvider().getLocationSimulation();
						sim.startStopRouteAnimation(null);
						settings.simulateNavigation = true;
						settings.simulateNavigationStartedFromAdb = true;
					}
				}
			});
			if (carNavigationShouldBeActive) {
				navigationManager.navigationStarted();
			}
		} else {
			this.navigationManager = null;
		}
	}

	/**
	 * Clears the currently used {@link CarContext}.
	 */
	public void clearCarContext() {
		carContext = null;
		if (navigationManager != null) {
			navigationManager.clearNavigationManagerCallback();
		}
		navigationManager = null;
		tripHelper = null;
	}

	/**
	 * Starts navigation.
	 */
	public void startCarNavigation() {
		if (navigationManager != null) {
			navigationManager.navigationStarted();
		}
		carNavigationShouldBeActive = true;
		updateCarNavigation(getApp().getLocationProvider().getLastKnownLocation());
		getApp().runInUIThread(() -> {
			updateSuggestions();
			notifyScreens(BaseAndroidAutoScreen::onCarNavigationStarted);
		});
	}

	/**
	 * Stops navigation.
	 */
	public void stopCarNavigation() {
		getApp().runInUIThread(() -> {
					if (navigationManager != null) {
						NavigationSession carNavigationSession = getApp().getCarNavigationSession();
						if (carNavigationSession != null) {
							NavigationScreen navigationScreen = carNavigationSession.getNavigationScreen();
							if (navigationScreen != null) {
								navigationScreen.stopTrip();
							}
						}
						carNavigationShouldBeActive = false;
						navigationManager.navigationEnded();
					}
					updateSuggestions();
					notifyScreens(BaseAndroidAutoScreen::onCarNavigationStopped);
				}
		);
	}

	private void notifyScreens(@NonNull Consumer<BaseAndroidAutoScreen> action) {
		if (!AndroidUtils.isStateAtLeast(this, State.CREATED)) {
			return;
		}
		for (Screen screen : getScreenManager().getScreenStack()) {
			if (screen instanceof BaseAndroidAutoScreen autoScreen && AndroidUtils.isStateAtLeast(screen, State.CREATED)) {
				action.accept(autoScreen);
			}
		}
	}

	public void updateCarNavigation(Location currentLocation) {
		OsmandApplication app = getApp();
		TripHelper tripHelper = this.tripHelper;
		if (carNavigationShouldBeActive && navigationManager != null && tripHelper != null
				&& routingHelper.isRouteCalculated() && routingHelper.isFollowingMode()) {
			NavigationSession carNavigationSession = app.getCarNavigationSession();
			if (carNavigationSession != null) {
				NavigationScreen navigationScreen = carNavigationSession.getNavigationScreen();
				if (navigationScreen == null) {
					carNavigationSession.startNavigationScreen();
					navigationScreen = carNavigationSession.getNavigationScreen();
				}
				if (navigationScreen != null) {
					float density = carNavigationSession.getNavigationCarSurface().getDensity();
					if (density == 0) {
						density = 1;
					}
					Trip trip = tripHelper.buildTrip(currentLocation, density);
					if (carNavigationShouldBeActive) {
						try {
							navigationManager.updateTrip(trip);
						} catch (IllegalStateException e) {
							carNavigationShouldBeActive = false;
							LOG.warn("NavigationManager is no longer in started state, stop sending trip updates", e);
						}
					}

					List<Destination> destinations = null;
					Destination destination = tripHelper.getLastDestination();
					TravelEstimate destinationTravelEstimate = tripHelper.getLastDestinationTravelEstimate();
					if (destination != null) {
						destinations = Collections.singletonList(destination);
					}
					TravelEstimate lastStepTravelEstimate = tripHelper.getLastStepTravelEstimate();
					navigationScreen.updateTrip(true, routingHelper.isRouteBeingCalculated(),
							false/*routingHelper.isRouteWasFinished()*/,
							destinations, trip.getSteps(), destinationTravelEstimate,
							lastStepTravelEstimate != null ? lastStepTravelEstimate.getRemainingDistance() : null,
							true, true, null);
				}
			}
		}
	}

	private void checkAppInitialization(@NonNull RestoreNavigationHelper restoreNavigationHelper) {
		OsmandApplication app = getApp();
		if (app.isApplicationInitializing()) {
			app.getAppInitializer().addListener(new AppInitializeListener() {
				@Override
				public void onProgress(@NonNull AppInitializer init, @NonNull AppInitEvents event) {
					if (event == AppInitEvents.INDEX_REGION_BOUNDARIES) {
						if (app.getAppInitializer().isRoutingConfigInitialized()) {
							restoreNavigationHelper.checkRestoreRoutingMode();
						}
					}
					if (event == ROUTING_CONFIG_INITIALIZED) {
						try {
							if (PlatformUtil.getOsmandRegions() != null) {
								restoreNavigationHelper.checkRestoreRoutingMode();
							}
						} catch (IOException e) {
							LOG.warn("getOsmandRegions", e);
						}
					}
				}
			});
		} else {
			restoreNavigationHelper.checkRestoreRoutingMode();
		}
	}

	public void showMissingMapsScreen() {
		showMissingMapsScreen(lastFastRoutingComplication != null
				? getCurrentMissingMapsScreenType(lastFastRoutingComplication)
				: MissingMapsScreenType.MISSING_MAPS);
	}

	public void showMissingMapsScreen(@NonNull MissingMapsScreenType screenType) {
		CarContext carContext = getCarContext();
		if (carContext != null) {
			Screen topScreen = getScreenManager().getTop();
			if (topScreen instanceof MissingMapsScreen missingMapsScreen) {
				if (missingMapsScreen.getScreenType() == screenType) {
					return;
				}
				missingMapsScreen.updateScreenType(screenType);
				return;
			}
			carContext.getCarService(ScreenManager.class).push(new MissingMapsScreen(carContext, screenType));
		}
	}

	public void closeMissingMapsScreen() {
		Screen topScreen = getScreenManager().getTop();
		if (topScreen instanceof MissingMapsScreen) {
			topScreen.finish();
		}
	}

	@Override
	public void onCalculationStart() {
		lastFastRoutingComplication = null;
	}

	@Override
	public void onUpdateCalculationProgress(int progress) {
		catchCurrentMissingMaps();
	}

	private void catchCurrentMissingMaps() {
		OsmandApplication app = getApp();
		if (app != null && app.getRoutingHelper().hasCurrentMissingMaps()) {
			FastRoutingState.Status complication = app.getRoutingHelper().getCurrentFastRoutingComplication();
			if (complication != null && complication != lastFastRoutingComplication) {
				lastFastRoutingComplication = complication;
				if (FastRoutingState.isSuccessStatus(complication)
						|| FastRoutingState.isCancelledStatus(complication)) {
					closeMissingMapsScreen();
				} else {
					showMissingMapsScreen(getCurrentMissingMapsScreenType(complication));
				}
			}
		}
	}

	@NonNull
	private MissingMapsScreenType getCurrentMissingMapsScreenType(@NonNull FastRoutingState.Status status) {
		return switch (status) {
			case FAILED_WITH_MISSING_MAPS -> MissingMapsScreenType.POSSIBLE_MISSING_MAPS;
			case MISSING_MAPS_INTERMEDIATES, MISSING_MAPS_AT_START_OR_END -> MissingMapsScreenType.MISSING_MAPS;
			default -> MissingMapsScreenType.MISSING_MAPS;
		};
	}

	@Override
	public void onRequestPrivateAccessRouting() {
		if (routingHelper.isRouteCalculated() && !isPrivateAccessScreenPresent()) {
			OsmandSettings settings = getApp().getSettings();
			ApplicationMode appMode = routingHelper.getAppMode();
			if (!settings.FORCE_PRIVATE_ACCESS_ROUTING_ASKED.getModeValue(appMode)) {
				settings.setPrivateAccessRoutingAsked();
			}
			OsmandPreference<Boolean> allowPrivate = settings.getAllowPrivatePreference(appMode);
			if (!allowPrivate.getModeValue(appMode)) {
				getCarContext().getCarService(ScreenManager.class).pushForResult(new PrivateAccessScreen(getCarContext()), result -> {
					getApp().runInUIThread(() -> {
						if (result instanceof Boolean allowed) {
							if (allowed) {
								settings.setAllowPrivateAccessAllModes(true);
								routingHelper.onSettingsChanged(null, true);
							} else {
								getApp().stopNavigation();
							}
						} else if (isRoutePreviewPresent()) {
							getScreenManager().popTo(RoutePreviewScreen.class.getSimpleName());
						} else {
							showRoutePreview();
						}
					});
				});
			}
		}
	}

	@Override
	public void onCalculationFinish() {

	}

	public void onRequiredMapsDialogClosed() {
		Screen topScreen = getScreenManager().getTop();
		if (topScreen instanceof RoutePreviewScreen) {
			topScreen.finish();
		}
	}
}
