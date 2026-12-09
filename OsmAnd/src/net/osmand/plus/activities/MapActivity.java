package net.osmand.plus.activities;

import static net.osmand.aidlapi.OsmAndCustomizationConstants.FRAGMENT_DRAWER_ID;
import static net.osmand.aidlapi.OsmAndCustomizationConstants.MAP_STYLE_ID;
import static net.osmand.plus.chooseplan.OsmAndFeature.UNLIMITED_MAP_DOWNLOADS;
import static net.osmand.plus.firstusage.FirstUsageWizardFragment.FIRST_USAGE;
import static net.osmand.plus.measurementtool.MeasurementToolFragment.PLAN_ROUTE_MODE;
import static net.osmand.plus.search.ShowQuickSearchMode.CURRENT;
import static net.osmand.plus.settings.enums.ThemeUsageContext.MAP;
import static net.osmand.plus.views.AnimateDraggingMapThread.TARGET_NO_ROTATION;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ProgressBar;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.GravityCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceFragmentCompat.OnPreferenceStartFragmentCallback;

import net.osmand.Location;
import net.osmand.PlatformUtil;
import net.osmand.SecondSplashScreenFragment;
import net.osmand.StateChangedListener;
import net.osmand.aidl.AidlMapPointWrapper;
import net.osmand.aidl.OsmandAidlApi.AMapPointUpdateListener;
import net.osmand.core.android.MapRendererView;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.data.QuadRect;
import net.osmand.data.RotatedTileBox;
import net.osmand.data.ValueHolder;
import net.osmand.plus.AppInitializeListener;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.Version;
import net.osmand.plus.auto.NavigationSession;
import net.osmand.plus.base.ContextMenuFragment;
import net.osmand.plus.base.MapViewTrackingUtilities;
import net.osmand.plus.chooseplan.ChoosePlanFragment;
import net.osmand.plus.chooseplan.HMDPromoFragment;
import net.osmand.plus.chooseplan.HugerockPromoFragment;
import net.osmand.plus.chooseplan.TripltekPromoFragment;
import net.osmand.plus.configmap.ConfigureMapFragment;
import net.osmand.plus.dashboard.DashboardOnMap;
import net.osmand.plus.dialogs.WhatsNewDialogFragment;
import net.osmand.plus.download.DownloadIndexesThread.DownloadEvents;
import net.osmand.plus.download.DownloadValidationManager;
import net.osmand.plus.exploreplaces.ExplorePlacesFragment;
import net.osmand.plus.feedback.CrashBottomSheetDialogFragment;
import net.osmand.plus.feedback.RateUsHelper;
import net.osmand.plus.feedback.RenderInitErrorBottomSheet;
import net.osmand.plus.feedback.SendAnalyticsBottomSheetDialogFragment;
import net.osmand.plus.firstusage.FirstUsageWizardFragment;
import net.osmand.plus.helpers.*;
import net.osmand.plus.helpers.LockHelper.LockUIAdapter;
import net.osmand.plus.importfiles.ImportHelper;
import net.osmand.plus.importfiles.ui.ImportGpxBottomSheetDialogFragment;
import net.osmand.plus.keyevent.KeyEventHelper;
import net.osmand.plus.keyevent.TrackballController;
import net.osmand.plus.mapcontextmenu.AdditionalActionsBottomSheetDialogFragment;
import net.osmand.plus.mapcontextmenu.MapContextMenu;
import net.osmand.plus.mapcontextmenu.MenuController;
import net.osmand.plus.mapcontextmenu.other.DestinationReachedFragment;
import net.osmand.plus.mapcontextmenu.other.TrackDetailsMenu;
import net.osmand.plus.mapmarkers.MapMarker;
import net.osmand.plus.mapmarkers.MapMarkersHelper.MapMarkerChangedListener;
import net.osmand.plus.mapmarkers.PlanRouteFragment;
import net.osmand.plus.measurementtool.GpxData;
import net.osmand.plus.measurementtool.MeasurementEditingContext;
import net.osmand.plus.measurementtool.MeasurementToolFragment;
import net.osmand.plus.onlinerouting.engine.OnlineRoutingEngine;
import net.osmand.plus.plugins.OsmandPlugin;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.accessibility.MapAccessibilityActions;
import net.osmand.plus.plugins.audionotes.AudioVideoNoteRecordingMenu;
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenu;
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenuFragment;
import net.osmand.plus.routing.IRouteInformationListener;
import net.osmand.plus.routing.RouteCalculationProgressListener;
import net.osmand.plus.routing.RouteService;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.routing.TransportRoutingHelper.TransportRouteCalculationProgressCallback;
import net.osmand.plus.search.ShowQuickSearchMode;
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmAndAppCustomization.OsmAndAppCustomizationListener;
import net.osmand.plus.settings.datastorage.SharedStorageWarningFragment;
import net.osmand.plus.settings.datastorage.StorageMigrationFragment;
import net.osmand.plus.settings.datastorage.StorageUnavailableBottomSheet;
import net.osmand.plus.settings.enums.PanelBackgroundMode;
import net.osmand.plus.settings.enums.ScreenLayoutMode;
import net.osmand.plus.settings.fragments.BaseSettingsFragment;
import net.osmand.plus.settings.fragments.SettingsScreenType;
import net.osmand.plus.simulation.LoadSimulatedLocationsTask.LoadSimulatedLocationsListener;
import net.osmand.plus.simulation.OsmAndLocationSimulation;
import net.osmand.plus.simulation.SimulatedLocation;
import net.osmand.plus.track.GpxSelectionParams;
import net.osmand.plus.track.TrackMapSyncStart;
import net.osmand.plus.track.fragments.TrackAppearanceFragment;
import net.osmand.plus.track.fragments.TrackMenuFragment;
import net.osmand.plus.track.helpers.GpxDisplayItem;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.InsetTarget;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.plus.utils.InsetsUtils;
import net.osmand.plus.utils.InsetsUtils.InsetSide;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.AddGpxPointBottomSheetHelper;
import net.osmand.plus.views.AddGpxPointBottomSheetHelper.NewGpxPoint;
import net.osmand.plus.views.AnimateDraggingMapThread;
import net.osmand.plus.views.MapLayers;
import net.osmand.plus.views.MapViewWithLayers;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.OsmandMapTileView.OnDrawMapListener;
import net.osmand.plus.views.controls.VerticalWidgetPanel;
import net.osmand.plus.views.layers.MapControlsLayer;
import net.osmand.plus.views.layers.MapInfoLayer;
import net.osmand.plus.views.mapwidgets.TopToolbarController;
import net.osmand.plus.views.mapwidgets.TopToolbarController.TopToolbarControllerType;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.WidgetsVisibilityHelper;
import net.osmand.plus.views.mapwidgets.appearance.ResolvedPanelBackground;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Timer;
import java.util.TimerTask;

public class MapActivity extends OsmandActionBarActivity implements DownloadEvents,
		IRouteInformationListener, AMapPointUpdateListener, MapMarkerChangedListener,
		OnDrawMapListener, OsmAndAppCustomizationListener, LockUIAdapter,
		OnPreferenceStartFragmentCallback {

	public static final String INTENT_KEY_PARENT_MAP_ACTIVITY = "intent_parent_map_activity_key";
	public static final String INTENT_PARAMS = "intent_prarams";

	private static final int ZOOM_LABEL_DISPLAY = 16;
	private static final int MAX_ZOOM_OUT_STEPS = 2;
	private static final int SECOND_SPLASH_TIME_OUT = 8000;

	private static final Log LOG = PlatformUtil.getLog(MapActivity.class);

	private static final MapContextMenu mapContextMenu = new MapContextMenu();
	private static final MapRouteInfoMenu mapRouteInfoMenu = new MapRouteInfoMenu();
	private static final TrackDetailsMenu trackDetailsMenu = new TrackDetailsMenu();
	@Nullable
	private static Intent prevActivityIntent = null;

	private BroadcastReceiver screenOffReceiver;
	private WidgetsVisibilityHelper mapWidgetsVisibilityHelper;
	private ExtendedMapActivity extendedMapActivity;

	private LockHelper lockHelper;
	@Nullable
	private Boolean showWhenLocked;
	private ImportHelper importHelper;
	private IntentHelper intentHelper;
	private MapScrollHelper mapScrollHelper;
	private RestoreNavigationHelper restoreNavigationHelper;

	private StateChangedListener<ApplicationMode> applicationModeListener;

	private final DashboardOnMap dashboardOnMap = new DashboardOnMap(this);
	private final MapFragmentsHelper fragmentsHelper = new MapFragmentsHelper(this);
	private final TrackballController trackballController = new TrackballController(this);
	private final MapPermissionsResultCallback permissionsResultCallback = new MapPermissionsResultCallback(this);

	private AppInitializeListener initListener;
	private MapViewWithLayers mapViewWithLayers;
	private DrawerLayout drawerLayout;
	private boolean drawerDisabled;

	private final OnBackPressedCallback mapBackPressedCallback = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			handleMapBackPressed();
		}
	};
	private final FragmentManager.FragmentLifecycleCallbacks fragmentLifecycleCallbacks =
			new FragmentManager.FragmentLifecycleCallbacks() {
				@Override
				public void onFragmentStarted(@NonNull FragmentManager fm, @NonNull Fragment f) {
					registerMapBackPressedCallback();
				}

				@Override
				public void onFragmentResumed(@NonNull FragmentManager fm, @NonNull Fragment f) {
					registerMapBackPressedCallback();
				}
			};

	private boolean mIsDestroyed;
	private boolean pendingPause;
	private Timer splashScreenTimer;
	private boolean activityRestartNeeded;
	private boolean stopped = true;


	private final StateChangedListener<Integer> mapScreenOrientationSettingListener = new StateChangedListener<Integer>() {
		@Override
		public void stateChanged(Integer change) {
			app.runInUIThread(() -> applyScreenOrientation());
		}
	};

	private final StateChangedListener<Boolean> lockScreenSettingListener = new StateChangedListener<Boolean>() {
		@Override
		public void stateChanged(Boolean change) {
			app.runInUIThread(() -> changeKeyguardFlags());
		}
	};

	private final StateChangedListener<Integer> turnScreenOnTimeListener = new StateChangedListener<Integer>() {
		@Override
		public void stateChanged(Integer change) {
			app.runInUIThread(() -> changeKeyguardFlags());
		}
	};

	private final StateChangedListener<Boolean> pinchZoomMagnificationListener = new StateChangedListener<Boolean>() {
		@Override
		public void stateChanged(Boolean enabled) {
			app.runInUIThread(() -> updatePinchZoomMagnification());
		}
	};
	private KeyEventHelper keyEventHelper;
	private RouteCalculationProgressListener routeCalculationProgressCallback;
	private TransportRouteCalculationProgressCallback transportRouteCalculationProgressCallback;
	private LoadSimulatedLocationsListener simulatedLocationsListener;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		long time = System.currentTimeMillis();
		app.applyTheme(this);
		supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
		setRequestedOrientation(AndroidUiHelper.getScreenOrientation(this));
		super.onCreate(savedInstanceState);
		if (savedInstanceState == null && IntentHelper.openInOwnTask(this)) {
			return;
		}
		registerMapBackPressedCallback();
		getSupportFragmentManager().registerFragmentLifecycleCallbacks(fragmentLifecycleCallbacks, true);
		getSupportFragmentManager().addOnBackStackChangedListener(this::updateBackPressedCallbackState);

		lockHelper = app.getLockHelper();
		mapScrollHelper = new MapScrollHelper(app);
		keyEventHelper = app.getKeyEventHelper();
		restoreNavigationHelper = new RestoreNavigationHelper(app, this);

		getMapActions().setMapActivity(this);
		mapContextMenu.setMapActivity(this);
		mapRouteInfoMenu.setMapActivity(this);
		trackDetailsMenu.setMapActivity(this);

		setContentView(R.layout.main);
		enterToFullScreen();
		// Navigation Drawer
		AndroidUtils.addStatusBarPadding21v(this, findViewById(R.id.menuItems));

		View mapHudLayout = findViewById(R.id.map_hud_container);
		if (InsetsUtils.isEdgeToEdgeSupported()) {
			mapHudLayout.setFitsSystemWindows(false);
		}

		InsetsUtils.processInsets(this, findViewById(R.id.drawer_layout), null, false);

		if (app.getUnavailableStorageDirectoryAtStartup() == null && WhatsNewDialogFragment.shouldShowDialog(app)) {
			boolean showed = WhatsNewDialogFragment.showInstance(getSupportFragmentManager(), app);
			if (showed) {
				SecondSplashScreenFragment.SHOW = false;
			}
		}
		mapWidgetsVisibilityHelper = new WidgetsVisibilityHelper(this);
		dashboardOnMap.createDashboardView();
		extendedMapActivity = new ExtendedMapActivity();

		getMapActions().setMapActivity(this);
		getMapView().setMapActivity(this);
		getMapLayers().setMapActivity(this);

		intentHelper = new IntentHelper(this);
		intentHelper.parseLaunchIntents();

		OsmandMapTileView mapView = getMapView();

		mapView.setTrackBallDelegate(e -> {
			mapView.showAndHideMapPosition();
			return onTrackballEvent(e);
		});
		mapView.setAccessibilityActions(new MapAccessibilityActions(this));
		getMapViewTrackingUtilities().setMapView(mapView);
		getMapLayers().createAdditionalLayers(this);

		createProgressBarForRouting();
		updateStatusBarColor();

		if ((app.getRoutingHelper().isRouteCalculated() || app.getRoutingHelper().isRouteBeingCalculated())
				&& !app.getRoutingHelper().isRoutePlanningMode()
				&& !settings.FOLLOW_THE_ROUTE.get()
				&& app.getTargetPointsHelper().getAllPoints().size() > 0) {
			app.getRoutingHelper().clearCurrentRoute(null, new ArrayList<>());
			app.getTargetPointsHelper().removeAllWayPoints(false, false);
		}

		if (!settings.isLastKnownMapLocation()) {
			// show first time when application ran
			net.osmand.Location location = app.getLocationProvider().getFirstTimeRunDefaultLocation(loc -> {
				if (app.getLocationProvider().getLastKnownLocation() == null) {
					setMapInitialLatLon(getMapView(), loc);
				}
			});
			getMapViewTrackingUtilities().setMapLinkedToLocation(true);
			if (location != null) {
				setMapInitialLatLon(mapView, location);
			}
		}
		PluginsHelper.onMapActivityCreate(this);
		importHelper = app.getImportHelper();
		importHelper.setUiActivity(this);
		if (System.currentTimeMillis() - time > 50) {
			LOG.error("OnCreate for MapActivity took " + (System.currentTimeMillis() - time) + " ms");
		}
		mapView.refreshMap(true);

		drawerLayout = findViewById(R.id.drawer_layout);
		drawerLayout.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
			@Override
			public void onDrawerOpened(@NonNull View drawerView) {
				updateBackPressedCallbackState();
			}

			@Override
			public void onDrawerClosed(@NonNull View drawerView) {
				updateBackPressedCallbackState();
			}
		});
		mapViewWithLayers = findViewById(R.id.map_view_with_layers);

		checkAppInitialization();

		getMapActions().updateDrawerMenu();

		IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
		screenOffReceiver = new ScreenOffReceiver();
		registerReceiver(screenOffReceiver, filter);

		app.getAidlApi().onCreateMapActivity(this);

		lockHelper.setLockUIAdapter(this);
		keyEventHelper.setMapActivity(this);
		mIsDestroyed = false;
		if (mapViewWithLayers != null) {
			mapViewWithLayers.onCreate(savedInstanceState);
		}
		extendedMapActivity.onCreate(this, savedInstanceState);
	}

	public void setMapViewPaddings(int left, int top, int right, int bottom) {
		mapViewWithLayers.setPadding(left, top, right, bottom);
	}

	public void resetMapViewPaddings() {
		mapViewWithLayers.setPadding(0, 0, 0, 0);
	}

	protected int getRootViewId() {
		return R.id.drawer_layout;
	}

	@Override
	public InsetTargetsCollection getInsetTargets() {
		InsetTargetsCollection collection = new InsetTargetsCollection();
		collection.add(InsetTarget.createCustomBuilder(R.id.menuItems)
				.portraitSides(InsetSide.TOP, InsetSide.BOTTOM).landscapeSides(InsetSide.TOP)
				.applyPadding(true).build());
		collection.add(InsetTarget.createLeftSideContainer(true, true, R.id.menuItems));

		View dashboardView = findViewById(R.id.dashboard);
		collection.add(InsetTarget.createLeftSideContainer(false, true, dashboardView));
		collection.add(InsetTarget.createLeftSideContainer(true, false, R.id.dashboard_content_container));

		return collection;
	}

	@Override
	public void onApplyInsets(@NonNull WindowInsetsCompat insets) {
		super.onApplyInsets(insets);
		getMapLayers().setWindowInsets(insets);
	}

	private void setMapInitialLatLon(@NonNull OsmandMapTileView mapView, @Nullable Location location) {
		if (location != null) {
			mapView.setLatLon(location.getLatitude(), location.getLongitude());
			mapView.setIntZoom(14);
		}
	}

	public void exitFromFullScreen(View view) {
		if (!PluginsHelper.isDevelopment() || settings.TRANSPARENT_STATUS_BAR.get()) {
			AndroidUtils.exitFromFullScreen(this, view);
		}
	}

	public void enterToFullScreen() {
		if (!PluginsHelper.isDevelopment() || settings.TRANSPARENT_STATUS_BAR.get()) {
			AndroidUtils.enterToFullScreen(this, getLayout());
		}
	}

	@Override
	protected void onSaveInstanceState(@NonNull Bundle outState) {
		if (fragmentsHelper.removeFragment(PlanRouteFragment.TAG)) {
			app.getMapMarkersHelper().getPlanRouteContext().setFragmentVisible(true);
		}
		fragmentsHelper.removeFragment(ImportGpxBottomSheetDialogFragment.TAG);
		fragmentsHelper.removeFragment(AdditionalActionsBottomSheetDialogFragment.TAG);
		extendedMapActivity.onSaveInstanceState(this, outState);
		super.onSaveInstanceState(outState);
	}

	private void checkAppInitialization() {
		if (app.isApplicationInitializing()) {
			findViewById(R.id.init_progress).setVisibility(View.VISIBLE);

			initListener = new MapAppInitializeListener(this);
			app.checkApplicationIsBeingInitialized(initListener);
		} else {
			app.getOsmandMap().setupRenderingView();
			restoreNavigationHelper.checkRestoreRoutingMode();
		}
	}

	private void createProgressBarForRouting() {
		routeCalculationProgressCallback = new MapRouteCalculationProgressListener(this);

		app.getRoutingHelper().addCalculationProgressListener(routeCalculationProgressCallback);

		transportRouteCalculationProgressCallback = new TransportRouteCalculationProgressCallback() {
			@Override
			public void start() {
				if (routeCalculationProgressCallback != null) {
					routeCalculationProgressCallback.onCalculationStart();
				}
			}

			@Override
			public void updateProgress(int progress) {
				if (routeCalculationProgressCallback != null) {
					routeCalculationProgressCallback.onUpdateCalculationProgress(progress);
				}
			}

			@Override
			public void finish() {
				if (routeCalculationProgressCallback != null) {
					routeCalculationProgressCallback.onCalculationFinish();
				}
			}
		};
		app.getTransportRoutingHelper().setProgressBar(transportRouteCalculationProgressCallback);

		simulatedLocationsListener = new LoadSimulatedLocationsListener() {
			@Override
			public void onLocationsStartedLoading() {
				updateProgress(true);
			}

			@Override
			public void onLocationsLoadingProgress(int progress) {
				if (!isRouteBeingCalculated()) {
					updateProgress(progress);
				}
			}

			@Override
			public void onLocationsLoaded(@Nullable List<SimulatedLocation> locations) {
				updateProgress(false);
			}
		};
		app.getLocationProvider().getLocationSimulation().addListener(simulatedLocationsListener);
	}

	private void destroyProgressBarForRouting() {
		app.getLocationProvider().getLocationSimulation().removeListener(simulatedLocationsListener);
		simulatedLocationsListener = null;
		app.getTransportRoutingHelper().setProgressBar(null);
		transportRouteCalculationProgressCallback = null;
		app.getRoutingHelper().removeCalculationProgressListener(routeCalculationProgressCallback);
		routeCalculationProgressCallback = null;
	}

	public void updateProgress(boolean visible) {
		app.runInUIThread(() -> {
			if (!isRouteBeingCalculated()) {
				AndroidUiHelper.updateVisibility(findViewById(R.id.map_horizontal_progress), visible);
			}
		});
	}

	public void updateProgress(int progress) {
		ProgressBar progressBar = findViewById(R.id.map_horizontal_progress);
		if (findViewById(R.id.map_hud_layout).getVisibility() == View.VISIBLE) {
			if (mapRouteInfoMenu.isVisible() || dashboardOnMap.isVisible() || isOnlineRoutingWithApproximation()) {
				AndroidUiHelper.updateVisibility(progressBar, false);
				return;
			}
			if (progressBar.getVisibility() == View.GONE) {
				AndroidUiHelper.updateVisibility(progressBar, true);
			}
			progressBar.setProgress(progress);
			progressBar.invalidate();
			progressBar.requestLayout();
		}
	}

	public boolean isOnlineRoutingWithApproximation() {
		ApplicationMode mode = getRoutingHelper().getAppMode();
		if (mode != null && mode.getRouteService() == RouteService.ONLINE) {
			OnlineRoutingEngine engine = app.getOnlineRoutingHelper().getEngineByKey(mode.getRoutingProfile());
			return engine != null
					? engine.isOnlineEngineWithApproximation()
					: app.getOnlineRoutingHelper().wasOnlineEngineWithApproximationUsed();
		}
		return false;
	}

	private boolean isRouteBeingCalculated() {
		return app.getRoutingHelper().isRouteBeingCalculated() || app.getTransportRoutingHelper().isRouteBeingCalculated();
	}

	public ImportHelper getImportHelper() {
		return importHelper;
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		setIntent(intent);

		fragmentsHelper.onNewIntent(intent);
		importHelper.setUiActivity(this);
		if (!intentHelper.parseLaunchIntents()) {
			intentHelper.parseContentIntent();
		}
	}

	@Override
	public void startActivity(Intent intent) {
		clearPrevActivityIntent();
		super.startActivity(intent);
	}

	private void handleMapBackPressed() {
		try {
			if (dashboardOnMap.onBackPressed()) {
				return;
			}
			if (drawerLayout != null && drawerLayout.isDrawerOpen(GravityCompat.START)) {
				closeDrawer();
				return;
			}
			if (getMapLayers().getContextMenuLayer().isInAddGpxPointMode()) {
				quitAddGpxPointMode();
			}
			int backStackEntryCount = getSupportFragmentManager().getBackStackEntryCount();
			if (backStackEntryCount == 0 && launchPrevActivityIntent()) {
				return;
			}
			ExplorePlacesFragment explorePlacesFragment = fragmentsHelper.getExplorePlacesFragment();
			if (explorePlacesFragment != null) {
				if (!explorePlacesFragment.onBackPress()) {
					fragmentsHelper.closeExplore();
					fragmentsHelper.showQuickSearch(CURRENT, false);
				}
				return;
			}
			QuickSearchDialogFragment quickSearchFragment = fragmentsHelper.getQuickSearchDialogFragment();
			if ((backStackEntryCount == 0 || mapContextMenu.isVisible()) && quickSearchFragment != null
					&& quickSearchFragment.isSearchHidden()) {
				fragmentsHelper.showQuickSearch(ShowQuickSearchMode.CURRENT, false);
				return;
			}
			if (mapContextMenu.isVisible()) {
				MenuController menuController = mapContextMenu.getMenuController();
				if (menuController != null && menuController.hasBackAction()) {
					mapContextMenu.backToolbarAction(menuController);
					return;
				}
			}
			performDefaultBackNavigation();
		} finally {
			updateBackPressedCallbackState();
		}
	}

	/**
	 * Equivalent of super.onBackPressed() in the former override: passes Back on to the fragments,
	 * the back stack or the system while this callback is disabled, so it cannot handle it twice.
	 */
	private void performDefaultBackNavigation() {
		mapBackPressedCallback.setEnabled(false);
		getOnBackPressedDispatcher().onBackPressed();
	}

	/**
	 * Keeps the map callback above callbacks registered by fragments, so Back is handled in the same
	 * order as by the former onBackPressed() override: map overlays first, then fragments and the back stack.
	 */
	private void registerMapBackPressedCallback() {
		mapBackPressedCallback.remove();
		getOnBackPressedDispatcher().addCallback(this, mapBackPressedCallback);
	}

	/**
	 * The callback must be enabled before the Back gesture starts, otherwise the system handles it
	 * with the predictive animation; it is enabled only while handleMapBackPressed() has something to do.
	 */
	public void updateBackPressedCallbackState() {
		mapBackPressedCallback.setEnabled(shouldInterceptMapBack());
	}

	private boolean shouldInterceptMapBack() {
		if (dashboardOnMap.isVisible()) {
			return true;
		}
		if (drawerLayout != null && drawerLayout.isDrawerOpen(GravityCompat.START)) {
			return true;
		}
		if (getMapLayers().getContextMenuLayer().isInAddGpxPointMode()) {
			return true;
		}
		int backStackEntryCount = getSupportFragmentManager().getBackStackEntryCount();
		if (backStackEntryCount == 0 && prevActivityIntent != null) {
			return true;
		}
		if (fragmentsHelper.getExplorePlacesFragment() != null) {
			return true;
		}
		QuickSearchDialogFragment quickSearchFragment = fragmentsHelper.getQuickSearchDialogFragment();
		if ((backStackEntryCount == 0 || mapContextMenu.isVisible()) && quickSearchFragment != null
				&& quickSearchFragment.isSearchHidden()) {
			return true;
		}
		if (mapContextMenu.isVisible()) {
			MenuController menuController = mapContextMenu.getMenuController();
			return menuController != null && menuController.hasBackAction();
		}
		return false;
	}

	public boolean launchPrevActivityIntent() {
		if (prevActivityIntent != null) {
			prevActivityIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
			AndroidUtils.startActivityIfSafe(this, prevActivityIntent);
			prevActivityIntent = null;
			updateBackPressedCallbackState();
			return true;
		}
		return false;
	}

	private void quitAddGpxPointMode() {
		getMapLayers().getContextMenuLayer().getAddGpxPointBottomSheetHelper().hide();
		getMapLayers().getContextMenuLayer().quitAddGpxPoint();
	}

	@Override
	protected void onRestart() {
		super.onRestart();
		intentHelper.parseLaunchIntents();
	}

	@Override
	protected void onResume() {
		super.onResume();
		MapActivity mapViewMapActivity = getMapView().getMapActivity();
		if (activityRestartNeeded || !getMapLayers().hasMapActivity()
				|| (mapViewMapActivity != null && mapViewMapActivity != this)) {
			activityRestartNeeded = false;
			recreate();
			return;
		}
		RestartActivity.showRestartDialogIfNeeded(this);
		// Covers state restored before the first gesture, e.g. a drawer reopened by onRestoreInstanceState.
		updateBackPressedCallbackState();

		importHelper.setUiActivity(this);
		app.getLocationProvider().ensureLatestLocation();

		long time = System.currentTimeMillis();
		FragmentManager fragmentManager = getSupportFragmentManager();

		if (app.getMapMarkersHelper().getPlanRouteContext().isFragmentVisible()) {
			PlanRouteFragment.showInstance(this, null);
		}

		if (app.isApplicationInitializing() || DashboardOnMap.staticVisible) {
			if (!dashboardOnMap.isVisible() && settings.SHOW_DASHBOARD_ON_START.get()) {
				dashboardOnMap.setDashboardVisibility(true, DashboardOnMap.staticVisibleType);
			}
		}
		dashboardOnMap.updateLocation(true, true, false);

		boolean storageUnavailable = app.getUnavailableStorageDirectoryAtStartup() != null;
		boolean migrationVisible = StorageMigrationFragment.isSharedStorageMigrationShowing(fragmentsHelper);
		boolean migrationRequired = !migrationVisible && SharedStorageWarningFragment.dialogShowRequired(app);
		if (storageUnavailable) {
			SecondSplashScreenFragment.SHOW = false;
			if (!migrationRequired && !migrationVisible
					&& fragmentManager.findFragmentByTag(SettingsScreenType.DATA_STORAGE.fragmentName) == null
					&& (MapPermissionsResultCallback.permissionDone || !permissionsResultCallback.permissionAsked)
					&& !permissionsResultCallback.requestStoragePermissionIfNeeded()) {
				StorageUnavailableBottomSheet.showIfNeeded(fragmentManager);
			}
		} else if (!dashboardOnMap.isVisible()) {
			if (RenderInitErrorBottomSheet.shouldShow(app)) {
				SecondSplashScreenFragment.SHOW = false;
				RenderInitErrorBottomSheet.showInstance(fragmentManager);
			} else if (CrashBottomSheetDialogFragment.shouldShow(settings, this)) {
				SecondSplashScreenFragment.SHOW = false;
				CrashBottomSheetDialogFragment.showInstance(app, fragmentManager);
			} else if (RateUsHelper.shouldShowRateDialog(app)) {
				SecondSplashScreenFragment.SHOW = false;
				RateUsHelper.showRateDialog(this);
			} else if (TripltekPromoFragment.shouldShow(app)) {
				SecondSplashScreenFragment.SHOW = false;
				TripltekPromoFragment.showInstance(fragmentManager);
			} else if (HugerockPromoFragment.shouldShow(app)) {
				SecondSplashScreenFragment.SHOW = false;
				HugerockPromoFragment.showInstance(fragmentManager);
			} else if (HMDPromoFragment.shouldShow(app)) {
				SecondSplashScreenFragment.SHOW = false;
				HMDPromoFragment.showInstance(fragmentManager);
			}
		}

		boolean showStorageMigrationScreen = migrationVisible;
		if (fragmentsHelper.getFragment(WhatsNewDialogFragment.TAG) == null || WhatsNewDialogFragment.wasNotShown()) {
			if (migrationRequired) {
				showStorageMigrationScreen = true;
				SecondSplashScreenFragment.SHOW = false;
				SharedStorageWarningFragment.showInstance(getSupportFragmentManager(), true);
			}
		}

		app.getNotificationHelper().refreshNotifications();
		// fixing bug with action bar appearing on android 2.3.3
		if (getSupportActionBar() != null) {
			getSupportActionBar().hide();
		}

		// for voice navigation. Lags behind routingAppMode changes, hence repeated under onCalculationFinish()
		ApplicationMode routingAppMode = getRoutingHelper().getAppMode();
		if (routingAppMode != null && settings.AUDIO_MANAGER_STREAM.getModeValue(routingAppMode) != null) {
			setVolumeControlStream(settings.AUDIO_MANAGER_STREAM.getModeValue(routingAppMode));
		}

		applicationModeListener = prevAppMode -> app.runInUIThread(() -> {
			if (settings.APPLICATION_MODE.get() != prevAppMode) {
				settings.executePreservingPrefTimestamp(prevAppMode, () -> {
					settings.setLastKnownMapRotation(prevAppMode, getMapRotateTarget());
					if (!app.getOsmandMap().getMapView().getAnimatedDraggingThread().isAnimating()) {
						app.getOsmandMap().saveLastKnownMapElevation(prevAppMode);
					}
				});
				updateApplicationModeSettings();
			}
		});
		settings.APPLICATION_MODE.addListener(applicationModeListener);
		updateApplicationModeSettings(!app.getPoiFilters().isShowingAnyPoi());

		// if destination point was changed try to recalculate route
		TargetPointsHelper targets = app.getTargetPointsHelper();
		RoutingHelper routingHelper = app.getRoutingHelper();
		if (routingHelper.isFollowingMode()) {
			TargetPoint point = targets.getPointToNavigate();
			LatLon targetLatLon = point != null ? point.getLatLon() : null;
			if (!Algorithms.objectEquals(targetLatLon, routingHelper.getFinalLocation())
					|| !Algorithms.objectEquals(targets.getIntermediatePointsLatLonNavigation(), routingHelper.getIntermediatePoints())) {
				targets.updateRouteAndRefresh(true);
			}
		}
		app.getLocationProvider().resumeAllUpdates();

		OsmandMapTileView mapView = getMapView();
		if (settings.isLastKnownMapLocation()) {
			LatLon l = settings.getLastKnownMapLocation();
			mapView.setLatLon(l.getLatitude(), l.getLongitude());
			mapView.setHeight(settings.getLastKnownMapHeight());
			mapView.setZoomWithFloatPart(settings.getLastKnownMapZoom(), settings.getLastKnownMapZoomFloatPart());
			mapView.initMapRotationByCompassMode();
		}

		settings.MAP_ACTIVITY_ENABLED = true;
		LOG.info(">>>> MAP_ACTIVITY_ENABLED = true");

		mapView.showAndHideMapPosition();

		readLocationToShow();

		PluginsHelper.checkInstalledMarketPlugins(app, this);
		PluginsHelper.onMapActivityResume(this);

		intentHelper.parseContentIntent();
		mapView.refreshMap(true);

		if (mapViewWithLayers != null) {
			mapViewWithLayers.onResume();
		}
		app.getLauncherShortcutsHelper().updateLauncherShortcuts();
		app.getDownloadThread().setUiActivity(this);

		boolean routeWasFinished = routingHelper.isRouteWasFinished();
		if (routeWasFinished && !DestinationReachedFragment.wasShown()) {
			DestinationReachedFragment.show(this);
		}

		routingHelper.addListener(this);
		app.getMapMarkersHelper().addListener(this);
		app.getAutoBackupHelper().requestAutoBackupOnResume();

		if (System.currentTimeMillis() - time > 50) {
			LOG.error("onResume for MapActivity took " + (System.currentTimeMillis() - time) + " ms");
		}

		boolean showOsmAndWelcomeScreen = true;
		Intent intent = getIntent();
		if (intent != null && intent.hasExtra(FirstUsageWizardFragment.SHOW_OSMAND_WELCOME_SCREEN)) {
			showOsmAndWelcomeScreen = intent.getBooleanExtra(FirstUsageWizardFragment.SHOW_OSMAND_WELCOME_SCREEN, true);
		}
		boolean showWelcomeScreen = !storageUnavailable && ((app.getAppInitializer().isFirstTime() && Version.isDeveloperVersion(app)) || !app.getResourceManager().isAnyMapInstalled())
				&& settings.SHOW_OSMAND_WELCOME_SCREEN.get()
				&& showOsmAndWelcomeScreen && !showStorageMigrationScreen;

		if (!showWelcomeScreen && !app.getAppInitializer().isFirstTime()
				&& !MapPermissionsResultCallback.permissionDone && permissionsResultCallback.permissionAsked) {
			if (permissionsResultCallback.permissionGranted) {
				if (storageUnavailable) {
					StorageUnavailableBottomSheet.acknowledgeForSession();
				}
				RestartActivity.doRestart(this, getString(R.string.storage_permission_restart_is_required));
			} else if (fragmentManager.findFragmentByTag(SettingsScreenType.DATA_STORAGE.fragmentName) == null) {
				Bundle args = new Bundle();
				args.putBoolean(FIRST_USAGE, true);
				BaseSettingsFragment.showInstance(this, SettingsScreenType.DATA_STORAGE, null, args, null);
			}
			permissionsResultCallback.permissionAsked = false;
			permissionsResultCallback.permissionGranted = false;
			MapPermissionsResultCallback.permissionDone = true;
		}
		if (isDrawerAvailable()) {
			enableDrawer();
		} else {
			disableDrawer();
		}

		if (showWelcomeScreen && FirstUsageWizardFragment.showInstance(this)) {
			SecondSplashScreenFragment.SHOW = false;
		} else if (!storageUnavailable && SendAnalyticsBottomSheetDialogFragment.shouldShowDialog(app)) {
			SendAnalyticsBottomSheetDialogFragment.showInstance(app, fragmentManager, null);
		}
		if (fragmentsHelper.isFirstScreenShowing() && (!settings.SHOW_OSMAND_WELCOME_SCREEN.get() || !showOsmAndWelcomeScreen)) {
			fragmentsHelper.disableFirstUsageFragment();
		}
		if (SecondSplashScreenFragment.SHOW && SecondSplashScreenFragment.showInstance(fragmentManager)) {
			SecondSplashScreenFragment.SHOW = false;
			SecondSplashScreenFragment.VISIBLE = true;
			mapView.setOnDrawMapListener(this);
			splashScreenTimer = new Timer();
			splashScreenTimer.schedule(new TimerTask() {
				@Override
				public void run() {
					app.runInUIThread(fragmentsHelper::dismissSecondSplashScreen);
				}
			}, SECOND_SPLASH_TIME_OUT);
		} else {
			if (SecondSplashScreenFragment.VISIBLE) {
				fragmentsHelper.dismissSecondSplashScreen();
			}
			applyScreenOrientation();
		}

		settings.MAP_SCREEN_ORIENTATION.addListener(mapScreenOrientationSettingListener);
		settings.USE_SYSTEM_SCREEN_TIMEOUT.addListener(lockScreenSettingListener);
		settings.TURN_SCREEN_ON_POWER_BUTTON.addListener(lockScreenSettingListener);
		settings.TURN_SCREEN_ON_TIME_INT.addListener(turnScreenOnTimeListener);
		settings.ACCESSIBILITY_PINCH_ZOOM_MAGNIFICATION.addListener(pinchZoomMagnificationListener);

		extendedMapActivity.onResume(this);

		getMapView().getAnimatedDraggingThread().toggleAnimations();
	}

	@Override
	public void onTopResumedActivityChanged(boolean isTopResumedActivity) {
		if (isTopResumedActivity) {
			PluginsHelper.onMapActivityResumeOnTop(this);
		}
	}

	public void applyScreenOrientation() {
		if (settings.MAP_SCREEN_ORIENTATION.get() != getRequestedOrientation()) {
			setRequestedOrientation(settings.MAP_SCREEN_ORIENTATION.get());
		}
	}

	@Override
	public void setKeepScreenOn(boolean keepScreenOn) {
		if (mapViewWithLayers != null) {
			mapViewWithLayers.setKeepScreenOn(keepScreenOn);
		}
	}

	@Override
	public void updateStatusBarColor() {
		UiUtilities.updateSystemBarColors(this);
	}

	@Nullable
	@Override
	public Integer getNavigationBarColor() {
		if (InsetsUtils.isEdgeToEdgeSupported()) {
			if (isBottomWidgetsPanelVisible()) {
				ScreenLayoutMode layoutMode = ScreenLayoutMode.getDefault(this);
				ResolvedPanelBackground background = app.getPanelAppearanceSettingsManager()
						.resolveCommittedBackground(WidgetsPanel.BOTTOM, layoutMode, isMapUiNightMode());
				if (background.getMode() != PanelBackgroundMode.TRANSPARENT) {
					return background.getColor();
				}
			}
			if (AddGpxPointBottomSheetHelper.isVisible(this)
					|| AudioVideoNoteRecordingMenu.isVisible(this)) {
				return getColor(ColorUtilities.getListBgColorId(isNightMode()));
			}
		}
		return super.getNavigationBarColor();
	}

	private boolean isMapUiNightMode() {
		return app.getDaynightHelper().isNightMode(MAP);
	}

	private boolean isBottomWidgetsPanelVisible() {
		VerticalWidgetPanel panel = findViewById(R.id.map_bottom_widgets_panel);
		return panel != null && panel.isShown() && panel.isAnyRowVisible();
	}

	@Override
	public boolean isNavigationBarContentLight() {
		return !isMapUiNightMode();
	}

	public boolean isInAppPurchaseAllowed() {
		return true;
	}

	@Override
	public void onDrawOverMap() {
		getMapView().setOnDrawMapListener(null);
		cancelSplashScreenTimer();
		fragmentsHelper.dismissSecondSplashScreen();
	}

	private void cancelSplashScreenTimer() {
		if (splashScreenTimer != null) {
			splashScreenTimer.cancel();
			splashScreenTimer = null;
		}
	}

	public boolean isActivityDestroyed() {
		return mIsDestroyed;
	}

	public boolean isMapVisible() {
		if (fragmentsHelper.isFragmentVisible()) {
			return false;
		}
		return AndroidUtils.isActivityNotDestroyed(this) && settings.MAP_ACTIVITY_ENABLED
				&& !dashboardOnMap.isVisible();
	}

	public void readLocationToShow() {
		showMapControls();
		OsmandMapTileView mapView = getMapView();
		LatLon currentLatLon = new LatLon(mapView.getLatitude(), mapView.getLongitude());
		LatLon latLonToShow = settings.getAndClearMapLocationToShow();
		PointDescription mapLabelToShow = settings.getAndClearMapLabelToShow(latLonToShow);
		Object toShow = settings.getAndClearObjectToShow();
		boolean editToShow = settings.getAndClearEditObjectToShow();
		int status = settings.isRouteToPointNavigateAndClear();
		String searchRequestToShow = settings.getAndClearSearchRequestToShow();
		if (status != 0 || searchRequestToShow != null || latLonToShow != null) {
			fragmentsHelper.dismissSettingsScreens();
		}
		if (status != 0) {
			// always enable and follow and let calculate it (i.e.GPS is not accessible in a garage)
			Location loc = new Location("map");
			loc.setLatitude(mapView.getLatitude());
			loc.setLongitude(mapView.getLongitude());
			getMapActions().enterRoutePlanningModeGivenGpx(null, null, null, true, true);
			if (dashboardOnMap.isVisible()) {
				dashboardOnMap.hideDashboard();
			}
		}
		if (trackDetailsMenu.isVisible()) {
			trackDetailsMenu.show();
		}
		if (searchRequestToShow != null) {
			fragmentsHelper.showQuickSearch(searchRequestToShow);
		}
		if (latLonToShow != null) {
			if (dashboardOnMap.isVisible()) {
				dashboardOnMap.hideDashboard();
			}
			// remember if map should come back to isMapLinkedToLocation=true
			getMapViewTrackingUtilities().setMapLinkedToLocation(false);
			if (mapLabelToShow != null && !mapLabelToShow.contextMenuDisabled()) {
				mapContextMenu.setMapCenter(latLonToShow);
				mapContextMenu.setCenterMarker(true);

				RotatedTileBox tb = mapView.getRotatedTileBox();
				LatLon prevCenter = tb.getCenterLatLon();

				double border = 0.8;
				int tbw = (int) (tb.getPixWidth() * border);
				int tbh = (int) (tb.getPixHeight() * border);
				tb.setPixelDimensions(tbw, tbh);

				tb.setLatLonCenter(latLonToShow.getLatitude(), latLonToShow.getLongitude());

				int zoom = settings.hasMapZoomToShow() ? settings.getMapZoomToShow() : ZOOM_LABEL_DISPLAY;
				tb.setZoom(zoom);
				while (!tb.containsLatLon(prevCenter.getLatitude(), prevCenter.getLongitude()) && tb.getZoom() > zoom - MAX_ZOOM_OUT_STEPS) {
					tb.setZoom(tb.getZoom() - 1);
				}
				boolean containsPrevious = tb.containsLatLon(prevCenter.getLatitude(), prevCenter.getLongitude());
				mapContextMenu.setMapZoom(containsPrevious ? tb.getZoom() : zoom);

				if (toShow instanceof GpxDisplayItem displayItem) {
					PointDescription menuPoint = mapContextMenu.getPointDescription();
					boolean gpxPointMenu = mapContextMenu.isActive() && menuPoint != null && menuPoint.isGpxPoint();
					trackDetailsMenu.setSyncStart(gpxPointMenu ? TrackMapSyncStart.OFF : TrackMapSyncStart.SYNC);
					trackDetailsMenu.setGpxItem(displayItem);
					trackDetailsMenu.show();
				} else if (mapRouteInfoMenu.isVisible()) {
					mapContextMenu.showMinimized(latLonToShow, mapLabelToShow, toShow);
					mapRouteInfoMenu.updateMenu();
					MapRouteInfoMenu.showLocationOnMap(this, latLonToShow.getLatitude(), latLonToShow.getLongitude());
				} else if (toShow instanceof GpxFile gpxFile) {
					hideContextAndRouteInfoMenues();
					SelectedGpxFile selectedGpxFile;
					if (gpxFile.isShowCurrentTrack()) {
						selectedGpxFile = app.getSavingTrackHelper().getCurrentTrack();
					} else {
						GpxSelectionParams params = GpxSelectionParams.newInstance()
								.showOnMap().selectedAutomatically().saveSelection();
						selectedGpxFile = app.getSelectedGpxHelper().selectGpxFile(gpxFile, params);
					}

					TrackAppearanceFragment.showInstance(this, selectedGpxFile, null);
				} else if (toShow instanceof QuadRect qr) {
					mapView.fitRectToMap(qr.left, qr.right, qr.top, qr.bottom, (int) qr.width(), (int) qr.height(), 0);
				} else if (toShow instanceof NewGpxPoint newGpxPoint) {
					QuadRect qr = newGpxPoint.getRect();
					mapView.fitRectToMap(qr.left, qr.right, qr.top, qr.bottom, (int) qr.width(), (int) qr.height(), 0);
					getMapLayers().getContextMenuLayer().enterAddGpxPointMode(newGpxPoint);
				} else if (toShow instanceof GpxData gpxData) {
					hideContextAndRouteInfoMenues();

					QuadRect qr = gpxData.getRect();
					mapView.fitRectToMap(qr.left, qr.right, qr.top, qr.bottom, (int) qr.width(), (int) qr.height(), 0);
					MeasurementEditingContext editingContext = new MeasurementEditingContext(app);
					editingContext.setGpxData(gpxData);
					MeasurementToolFragment.showInstance(getSupportFragmentManager(), editingContext, PLAN_ROUTE_MODE, true);
				} else {
					if (mapContextMenu.isVisible()) {
						mapContextMenu.update(latLonToShow, mapLabelToShow, toShow);
					} else {
						mapContextMenu.show(latLonToShow, mapLabelToShow, toShow);
					}
				}
				if (editToShow) {
					mapContextMenu.openEditor();
				}
			} else if (!latLonToShow.equals(currentLatLon)) {
				mapView.getAnimatedDraggingThread().startMoving(latLonToShow.getLatitude(),
						latLonToShow.getLongitude(), settings.getMapZoomToShow());
			}
		}
	}

	@Override
	public boolean onTrackballEvent(MotionEvent event) {
		if (trackballController.onTrackballEvent(event)) {
			return true;
		}
		return super.onTrackballEvent(event);
	}

	@Override
	protected void onStart() {
		super.onStart();
		stopped = false;
		lockHelper.onStart();
		app.getNotificationHelper().showNotifications();
		extendedMapActivity.onStart(this);
	}

	@Override
	protected void onStop() {
		app.getNotificationHelper().removeNotifications(true);
		if (pendingPause) {
			onPauseActivity();
		}
		stopped = true;
		lockHelper.onStop(this);
		extendedMapActivity.onStop(this);

		super.onStop();
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		if (intentHelper == null) {
			return; // finished in onCreate, see IntentHelper.openInOwnTask()
		}
		destroyProgressBarForRouting();
		getMapActions().setMapActivity(null);
		getMapLayers().setMapActivity(null);
		getMapView().setMapActivity(null);
		mapContextMenu.setMapActivity(null);
		mapRouteInfoMenu.setMapActivity(null);
		trackDetailsMenu.setMapActivity(null);
		unregisterReceiver(screenOffReceiver);
		app.getAidlApi().onDestroyMapActivity(this);
		app.getImportHelper().resetUIActivity(this);
		PluginsHelper.onMapActivityDestroy(this);
		app.unsubscribeInitListener(initListener);
		NavigationSession carNavigationSession = app.getCarNavigationSession();
		if (carNavigationSession == null || !carNavigationSession.hasStarted()) {
			getMapViewTrackingUtilities().setMapView(null);
		}
		if (mapViewWithLayers != null) {
			mapViewWithLayers.onDestroy();
		}
		lockHelper.setLockUIAdapter(null);
		keyEventHelper.setMapActivity(null);
		extendedMapActivity.onDestroy(this);

		mIsDestroyed = true;

		removeActivityResultListener(importHelper.getSaveFileResultListener());
	}

	public LatLon getMapLocation() {
		return getMapViewTrackingUtilities().getMapLocation();
	}

	public float getMapRotate() {
		return getMapView().getRotate();
	}

	public float getMapRotateTarget() {
		OsmandMapTileView mapView = getMapView();
		if (mapView.isAnimatingMapRotation()) {
			float targetRotate = mapView.getAnimatedDraggingThread().getTargetRotate();
			if (targetRotate != TARGET_NO_ROTATION) {
				return targetRotate;
			}
		}
		return mapView.getRotate();
	}

	public float getMapElevationAngle() {
		return getMapView().getElevationAngle();
	}

	// Duplicate methods to OsmAndApplication
	@Nullable
	public TargetPoint getPointToNavigate() {
		return app.getTargetPointsHelper().getPointToNavigate();
	}

	public RoutingHelper getRoutingHelper() {
		return app.getRoutingHelper();
	}

	@Override
	protected void onPause() {
		super.onPause();
		settings.LAST_MAP_ACTIVITY_PAUSED_TIME.set(System.currentTimeMillis());
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
			pendingPause = true;
		} else {
			onPauseActivity();
		}
		extendedMapActivity.onPause(this);
	}

	private void onPauseActivity() {
		settings.MAP_SCREEN_ORIENTATION.removeListener(mapScreenOrientationSettingListener);
		settings.USE_SYSTEM_SCREEN_TIMEOUT.removeListener(lockScreenSettingListener);
		settings.TURN_SCREEN_ON_POWER_BUTTON.removeListener(lockScreenSettingListener);
		settings.TURN_SCREEN_ON_TIME_INT.removeListener(turnScreenOnTimeListener);
		settings.ACCESSIBILITY_PINCH_ZOOM_MAGNIFICATION.removeListener(pinchZoomMagnificationListener);
		if (!app.getRoutingHelper().isRouteWasFinished()) {
			DestinationReachedFragment.resetShownState();
		}
		if (trackDetailsMenu.isVisible()) {
			trackDetailsMenu.setSyncStart(getMapViewTrackingUtilities().getTrackMapSync().isInSync()
					? TrackMapSyncStart.SYNC : TrackMapSyncStart.OFF);
			trackDetailsMenu.dismiss(false);
		}
		pendingPause = false;
		OsmandMapTileView mapView = getMapView();
		mapView.setOnDrawMapListener(null);
		cancelSplashScreenTimer();
		app.getMapMarkersHelper().removeListener(this);
		app.getRoutingHelper().removeListener(this);
		app.getDownloadThread().resetUiActivity(this);

		if (mapViewWithLayers != null) {
			mapViewWithLayers.onPause();
		}
		app.getLocationProvider().pauseAllUpdates();
		app.getDaynightHelper().stopSensorIfNeeded();
		settings.APPLICATION_MODE.removeListener(applicationModeListener);

		LatLon mapLocation = new LatLon(mapView.getLatitude(), mapView.getLongitude());
		settings.setLastKnownMapLocation(mapLocation);
		AnimateDraggingMapThread animatedThread = mapView.getAnimatedDraggingThread();
		if (animatedThread.isAnimating() && animatedThread.getTargetIntZoom() != 0 && !getMapViewTrackingUtilities().isMapLinkedToLocation()) {
			settings.setMapLocationToShow(animatedThread.getTargetLatitude(), animatedThread.getTargetLongitude(),
					animatedThread.getTargetIntZoom());
		}
		mapView.syncRotate();

		MapRendererView mapRenderer = mapView.getMapRenderer();
		if (mapRenderer != null)
			settings.setLastKnownMapHeight(mapRenderer.getMapTargetHeightInMeters());
		settings.setLastKnownMapZoom(mapView.getZoom());
		settings.setLastKnownMapZoomFloatPart(mapView.getZoomFloatPart());
		settings.setLastKnownMapRotation(mapView.getRotate());
		app.getOsmandMap().saveLastKnownMapElevation(settings.getApplicationMode());
		settings.MAP_ACTIVITY_ENABLED = false;
		LOG.info(">>>> MAP_ACTIVITY_ENABLED = false");

		getMapView().getAnimatedDraggingThread().toggleAnimations();
		app.getResourceManager().interruptRendering();
		PluginsHelper.onMapActivityPause(this);
	}

	public void updateApplicationModeSettings() {
		updateApplicationModeSettings(true);
	}

	public void updateApplicationModeSettings(boolean forceUpdatePoiFilters) {
		changeKeyguardFlags();
		updateMapSettings(false);
		if (forceUpdatePoiFilters) {
			app.getPoiFilters().loadSelectedPoiFilters();
		}
		app.getSearchUICore().refreshCustomPoiFilters();
		app.getMapButtonsHelper().updateActiveActions();
		app.getSmartFolderHelper().onUnitsSettingsChanged();
		getMapViewTrackingUtilities().appModeChanged();
		keyEventHelper.updateGlobalCommands();

		OsmandMapTileView mapView = getMapView();
		
		updatePinchZoomMagnification();
		
		MapLayers mapLayers = getMapLayers();
		if (mapLayers.getMapInfoLayer() != null) {
			mapLayers.getMapInfoLayer().recreateAllControls(this);
		}
		if (mapLayers.getMapQuickActionLayer() != null) {
			mapLayers.getMapQuickActionLayer().refreshLayer();
		}
		MapControlsLayer mapControlsLayer = mapLayers.getMapControlsLayer();
		if (mapControlsLayer != null) {
			mapControlsLayer.refreshButtons();
			if (!mapControlsLayer.isMapControlsVisible() && !settings.MAP_EMPTY_STATE_ALLOWED.get()) {
				showMapControls();
			}
		}

		mapLayers.updateLayers(this);

		getMapActions().updateDrawerMenu();
		updateNavigationBarColor();
		//mapView.setComplexZoom(mapView.getZoom(), mapView.getSettingsMapDensity());
		mapView.setMapDensity(mapView.getSettingsMapDensity());
		app.getDaynightHelper().startSensorIfNeeded(change -> app.runInUIThread(() -> getMapView().refreshMap(true)));
		getMapView().refreshMap(true);
		applyScreenOrientation();
		app.getAppCustomization().updateMapMargins(this);
		dashboardOnMap.onAppModeChanged();
	}

	private void updatePinchZoomMagnification() {
		getMapView().setPinchZoomMagnificationEnabled(settings.ACCESSIBILITY_PINCH_ZOOM_MAGNIFICATION.get());
	}

	public void updateMapSettings(boolean updateMapRenderer) {
		getMapView().updateMapSettings(updateMapRenderer, changed -> {
			if (changed) {
				ConfigureMapFragment fragment = ConfigureMapFragment.getVisibleInstance(this);
				if (fragment != null) {
					fragment.onRefreshItem(MAP_STYLE_ID);
				}
			}
			return true;
		});
	}

	public MapScrollHelper getMapScrollHelper() {
		return mapScrollHelper;
	}

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (keyEventHelper != null && keyEventHelper.onKeyDown(keyCode, event)) {
			return true;
		}
		return super.onKeyDown(keyCode, event);
	}

	@Override
	public boolean onKeyUp(int keyCode, KeyEvent event) {
		if (keyEventHelper != null && keyEventHelper.onKeyUp(keyCode, event)) {
			return true;
		}
		return super.onKeyUp(keyCode, event);
	}

	@Override
	public boolean onKeyLongPress(int keyCode, KeyEvent event) {
		if (keyEventHelper != null && keyEventHelper.onKeyLongPress(keyCode, event)) {
			return true;
		}
		return super.onKeyLongPress(keyCode, event);
	}

	@Override
	public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
		if (keyEventHelper != null && keyEventHelper.onKeyMultiple(keyCode, repeatCount, event)) {
			return true;
		}
		return super.onKeyMultiple(keyCode, repeatCount, event);
	}

	public void showMapControls() {
		MapLayers mapLayers = getMapLayers();
		if (!getDashboard().isVisible() && mapLayers.getMapControlsLayer() != null) {
			mapLayers.getMapControlsLayer().showMapControlsIfHidden();
		}
	}

	public boolean shouldHideTopControls() {
		boolean hideTopControls = !mapContextMenu.shouldShowTopControls();

		TrackMenuFragment fragment = fragmentsHelper.getTrackMenuFragment();
		if (fragment != null) {
			hideTopControls = hideTopControls || !fragment.shouldShowTopControls();
		}

		return hideTopControls;
	}

	@NonNull
	public OsmandMapTileView getMapView() {
		return app.getOsmandMap().getMapView();
	}

	@NonNull
	public MapViewTrackingUtilities getMapViewTrackingUtilities() {
		return app.getMapViewTrackingUtilities();
	}

	@NonNull
	public MapDisplayPositionManager getMapPositionManager() {
		return app.getMapViewTrackingUtilities().getMapDisplayPositionManager();
	}

	@NonNull
	public MapActivityActions getMapActions() {
		return app.getOsmandMap().getMapActions();
	}

	@NonNull
	public MapLayers getMapLayers() {
		return app.getOsmandMap().getMapLayers();
	}

	@NonNull
	public WidgetsVisibilityHelper getWidgetsVisibilityHelper() {
		return mapWidgetsVisibilityHelper;
	}

	public static void launchMapActivityMoveToTop(@NonNull Context activity) {
		launchMapActivityMoveToTop(activity, null, null, null);
	}

	public static void launchMapActivityMoveToTop(@NonNull Context activity,
	                                              @Nullable Bundle prevIntentParams,
	                                              @Nullable Uri intentData,
	                                              @Nullable Bundle intentParams) {
		if (activity instanceof MapActivity) {
			if (((MapActivity) activity).getDashboard().isVisible()) {
				((MapActivity) activity).getDashboard().hideDashboard();
			}
			((MapActivity) activity).readLocationToShow();
		} else {
			int additionalFlags = 0;
			if (activity instanceof Activity) {
				Intent intent = ((Activity) activity).getIntent();
				if (intent != null) {
					prevActivityIntent = new Intent(intent);
					if (prevIntentParams != null) {
						prevActivityIntent.putExtra(INTENT_PARAMS, prevIntentParams);
						prevActivityIntent.putExtras(prevIntentParams);
					}
					prevActivityIntent.putExtra(INTENT_KEY_PARENT_MAP_ACTIVITY, true);
				} else {
					prevActivityIntent = null;
				}
			} else {
				prevActivityIntent = null;
				additionalFlags = Intent.FLAG_ACTIVITY_NEW_TASK;
			}

			Intent newIntent = new Intent(activity, ((OsmandApplication) activity.getApplicationContext())
					.getAppCustomization().getMapActivity());
			newIntent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_CLEAR_TOP | additionalFlags);
			if (intentData != null) {
				newIntent.setAction(Intent.ACTION_VIEW);
				newIntent.setData(intentData);
			}
			if (intentParams != null) {
				newIntent.putExtra(INTENT_PARAMS, intentParams);
				newIntent.putExtras(intentParams);
			}
			AndroidUtils.startActivityIfSafe(activity, newIntent);
		}
	}

	public static void clearPrevActivityIntent() {
		prevActivityIntent = null;
		MapActivity mapActivity = mapContextMenu.getMapActivity();
		if (mapActivity != null) {
			mapActivity.updateBackPressedCallbackState();
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, Intent data) {
		PluginsHelper.onMapActivityResult(requestCode, resultCode, data);
		extendedMapActivity.onActivityResult(this, requestCode, resultCode, data);
		super.onActivityResult(requestCode, resultCode, data);
	}

	public void refreshMap() {
		getMapView().refreshMap();
	}

	public void updateLayers() {
		getMapLayers().updateLayers(this);
	}

	public void refreshMapComplete() {
		getMapView().refreshMapComplete();
	}

	public View getLayout() {
		return getWindow().getDecorView().findViewById(android.R.id.content);
	}

	public void setMargins(int leftMargin, int topMargin, int rightMargin, int bottomMargin) {
		View layout = getLayout();
		if (layout != null) {
			ViewGroup.LayoutParams params = layout.getLayoutParams();
			if (params instanceof ViewGroup.MarginLayoutParams) {
				((ViewGroup.MarginLayoutParams) params).setMargins(leftMargin, topMargin, rightMargin, bottomMargin);
			}
		}
	}

	@NonNull
	public DashboardOnMap getDashboard() {
		return dashboardOnMap;
	}

	@NonNull
	public MapContextMenu getContextMenu() {
		return mapContextMenu;
	}

	@NonNull
	public MapRouteInfoMenu getMapRouteInfoMenu() {
		return mapRouteInfoMenu;
	}

	@NonNull
	public TrackDetailsMenu getTrackDetailsMenu() {
		return trackDetailsMenu;
	}

	@NonNull
	public MapFragmentsHelper getFragmentsHelper() {
		return fragmentsHelper;
	}

	@NonNull
	public RestoreNavigationHelper getRestoreNavigationHelper() {
		return restoreNavigationHelper;
	}

	public void hideContextAndRouteInfoMenues() {
		mapContextMenu.hideMenus();
		mapRouteInfoMenu.hide();
	}

	public void openDrawer() {
		if (isDrawerAvailable()) {
			getMapActions().updateDrawerMenu();
			boolean animate = !settings.DO_NOT_USE_ANIMATIONS.get();
			drawerLayout.openDrawer(GravityCompat.START, animate);
		}
	}

	public void disableDrawer() {
		drawerDisabled = true;
		if (settings.DO_NOT_USE_ANIMATIONS.get()) {
			closeDrawer();
		}
		drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
	}

	public void enableDrawer() {
		if (isDrawerAvailable()) {
			drawerDisabled = false;
			drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED);
		}
	}

	public boolean isDrawerDisabled() {
		return drawerDisabled;
	}

	public boolean isDrawerAvailable() {
		return app.getAppCustomization().isFeatureEnabled(FRAGMENT_DRAWER_ID);
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		if (lockHelper.isScreenLocked()) {
			return lockHelper.getLockGestureDetector(this).onTouchEvent(event);
		}

		if (event.getAction() == MotionEvent.ACTION_DOWN || event.getAction() == MotionEvent.ACTION_MOVE) {
			lockHelper.onUserInteraction();
		}

		if (settings.DO_NOT_USE_ANIMATIONS.get()) {
			if (event.getAction() == MotionEvent.ACTION_DOWN) {
				if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
					int drawerWidth = AndroidUtils.dpToPx(this, 280);
					int screenWidth = AndroidUtils.getScreenWidth(this);
					boolean isLayoutRtl = AndroidUtils.isLayoutRtl(app);
					if ((!isLayoutRtl && event.getRawX() > drawerWidth)
							|| (isLayoutRtl && event.getRawX() <= screenWidth - drawerWidth)) {
						closeDrawer();
					}
				}
			}
		}

		if (!isDrawerDisabled()) {
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_POINTER_DOWN:
					// 2+ fingers on screen: disable drawer swipe
					if (event.getPointerCount() >= 2) {
						drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
						break;
					}
				case MotionEvent.ACTION_POINTER_UP:
				case MotionEvent.ACTION_UP:
				case MotionEvent.ACTION_CANCEL:
					// Fall through to possibly unlock again if < 2 fingers (or gesture ended)
					if (event.getPointerCount() < 2) {
						drawerLayout.setDrawerLockMode(DrawerLayout.LOCK_MODE_UNLOCKED);
					}
					break;
			}
		}

		return super.dispatchTouchEvent(event);
	}

	public void closeDrawer() {
		boolean animate = !settings.DO_NOT_USE_ANIMATIONS.get();
		drawerLayout.closeDrawer(GravityCompat.START, animate);
	}

	public void toggleDrawer() {
		if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
			closeDrawer();
		} else {
			openDrawer();
		}
	}

	// DownloadEvents
	@Override
	public void onUpdatedIndexesList() {
		for (Fragment fragment : getSupportFragmentManager().getFragments()) {
			if (fragment instanceof DownloadEvents && fragment.isAdded()) {
				((DownloadEvents) fragment).onUpdatedIndexesList();
			}
		}
		if (dashboardOnMap.isVisible()) {
			dashboardOnMap.onNewDownloadIndexes();
		}
		refreshMap();
	}

	@Override
	public void downloadInProgress() {
		for (Fragment fragment : getSupportFragmentManager().getFragments()) {
			if (fragment instanceof DownloadEvents && fragment.isAdded()) {
				((DownloadEvents) fragment).downloadInProgress();
			}
		}
		if (dashboardOnMap.isVisible()) {
			dashboardOnMap.onDownloadInProgress();
		}
	}

	@Override
	public void downloadingError(@NonNull String error) {
		if (Algorithms.stringsEqual(error, DownloadValidationManager.getFreeVersionMessage(app))) {
			ChoosePlanFragment.showInstance(this, UNLIMITED_MAP_DOWNLOADS);
		}
	}

	@Override
	public void downloadHasFinished() {
		for (Fragment fragment : getSupportFragmentManager().getFragments()) {
			if (fragment instanceof DownloadEvents && fragment.isAdded()) {
				((DownloadEvents) fragment).downloadHasFinished();
			}
		}
		if (dashboardOnMap.isVisible()) {
			dashboardOnMap.onDownloadHasFinished();
		}
		refreshMapComplete();
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
		permissionsResultCallback.onRequestPermissionsResult(requestCode, permissions, grantResults);
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
	}

	@Override
	public void onMapMarkerChanged(MapMarker mapMarker) {
		refreshMap();
	}

	@Override
	public void onMapMarkersChanged() {
		refreshMap();
	}

	@Override
	public void onAMapPointUpdated(AidlMapPointWrapper point, String layerId) {
		if (canUpdateAMapPointMenu(point, layerId)) {
			app.runInUIThread(() -> {
				LatLon latLon = point.getLocation();
				PointDescription pointDescription = new PointDescription(PointDescription.POINT_TYPE_MARKER, point.getFullName());
				mapContextMenu.update(latLon, pointDescription, point);
				mapContextMenu.centerMarkerLocation();
			});
		}
	}

	private boolean canUpdateAMapPointMenu(AidlMapPointWrapper point, String layerId) {
		Object object = mapContextMenu.getObject();
		if (!mapContextMenu.isVisible() || !(object instanceof AidlMapPointWrapper)) {
			return false;
		}
		AidlMapPointWrapper oldPoint = (AidlMapPointWrapper) object;
		return oldPoint.getLayerId().equals(layerId) && oldPoint.getId().equals(point.getId());
	}

	public void changeKeyguardFlags() {
		// Never show the map above the lock screen unconditionally here: onStop() turns it off, and as it
		// decides whether the activity is visible while locked, that makes resume and stop chase each other.
		boolean keepScreenOn = !settings.USE_SYSTEM_SCREEN_TIMEOUT.get();
		changeKeyguardFlags(lockHelper.shouldShowWhenLocked(), keepScreenOn);
	}

	private void changeKeyguardFlags(boolean enable, boolean forceKeepScreenOn) {
		// The system keeps setShowWhenLocked() across a relaunch, so a new activity instance always applies it
		if (showWhenLocked == null || showWhenLocked != enable) {
			showWhenLocked = enable;
			updateShowWhenLocked(enable);
		}
		lockHelper.setKeepScreenOn(forceKeepScreenOn);
	}

	private void updateShowWhenLocked(boolean enable) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
			// FLAG_DISMISS_KEYGUARD needs no replacement: next to show-when-locked it never dismisses the keyguard
			setShowWhenLocked(enable);
		} else {
			int flags = WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;
			getWindow().setFlags(enable ? flags : 0, flags);
		}
	}

	@Override
	public void lock() {
		changeKeyguardFlags(false, false);
	}

	@Override
	public void unlock() {
		changeKeyguardFlags(true, true);
	}

	@Override
	public boolean onPreferenceStartFragment(PreferenceFragmentCompat caller, Preference pref) {
		return fragmentsHelper.onPreferenceStartFragment(caller, pref);
	}

	private class ScreenOffReceiver extends BroadcastReceiver {

		@Override
		public void onReceive(Context context, Intent intent) {
			PluginsHelper.onMapActivityScreenOff(MapActivity.this);
		}
	}

	@Override
	public void newRouteIsCalculated(boolean newRoute, ValueHolder<Boolean> showToast) {
		if (mapRouteInfoMenu.isSelectFromMap()) {
			return;
		}
		refreshMap();
		RoutingHelper rh = app.getRoutingHelper();
		if (newRoute && rh.isRoutePlanningMode() && !getMapView().isCarView()) {
			app.runInUIThread(this::fitCurrentRouteToMap, 300);
		}
		if (app.getSettings().simulateNavigation) {
			OsmAndLocationSimulation sim = app.getLocationProvider().getLocationSimulation();
			if (newRoute && rh.isFollowingMode() && !sim.isRouteAnimating()) {
				sim.startStopRouteAnimation(this);
			}
		}
		for (OsmandPlugin plugin : PluginsHelper.getEnabledPlugins()) {
			plugin.newRouteIsCalculated(newRoute);
		}
	}

	private void fitCurrentRouteToMap() {
		boolean portrait = true;
		int leftBottomPaddingPx = 0;
		WeakReference<MapRouteInfoMenuFragment> menuFragmentRef = mapRouteInfoMenu.findMenuFragment();
		MapRouteInfoMenuFragment menuFragment = menuFragmentRef != null ? menuFragmentRef.get() : null;
		// The menu fits the route itself when it moves: fit it the same way, or the two fits
		// that run after a route calculation leave the route where the later one puts it
		if (menuFragment != null && menuFragment.fitRouteToMap()) {
			return;
		}
		WeakReference<?> fragmentRef = menuFragmentRef;
		if (fragmentRef == null) {
			fragmentRef = mapRouteInfoMenu.findFollowTrackFragment();
		}
		View mapBottomView = findViewById(R.id.map_bottom_widgets_panel);
		int mapBottomViewHeight = mapBottomView.getHeight();
		if (fragmentRef != null) {
			ContextMenuFragment f = (ContextMenuFragment) fragmentRef.get();
			portrait = f.isPortrait();
			if (!portrait) {
				leftBottomPaddingPx = f.getWidth();
			} else {
				leftBottomPaddingPx = Math.max(0, f.getHeight() - mapBottomViewHeight);
			}
		}
		app.getOsmandMap().fitCurrentRouteToMap(portrait, leftBottomPaddingPx);
	}

	@Override
	public void routeWasCancelled() {
		changeKeyguardFlags();
	}

	@Override
	public void routeWasFinished() {
		if (!mIsDestroyed) {
			DestinationReachedFragment.show(this);
			changeKeyguardFlags();
		}
	}

	public boolean isTopToolbarActive() {
		MapInfoLayer mapInfoLayer = getMapLayers().getMapInfoLayer();
		return mapInfoLayer.hasTopToolbar();
	}

	public TopToolbarController getTopToolbarController(@NonNull TopToolbarControllerType type) {
		MapInfoLayer mapInfoLayer = getMapLayers().getMapInfoLayer();
		return mapInfoLayer.getTopToolbarController(type);
	}

	public void showTopToolbar(@NonNull TopToolbarController controller) {
		MapInfoLayer mapInfoLayer = getMapLayers().getMapInfoLayer();
		mapInfoLayer.addTopToolbarController(controller);
		updateStatusBarColor();
	}

	public void hideTopToolbar(@NonNull TopToolbarController controller) {
		MapInfoLayer mapInfoLayer = getMapLayers().getMapInfoLayer();
		mapInfoLayer.removeTopToolbarController(controller);
		updateStatusBarColor();
	}

	public void hideTopToolbar(@NonNull TopToolbarControllerType type) {
		TopToolbarController controller = getTopToolbarController(type);
		if (controller != null) {
			hideTopToolbar(controller);
		}
	}

	@Nullable
	protected List<View> getHidingViews() {
		List<View> views = new ArrayList<>();
		View mainContainer = findViewById(R.id.map_hud_layout);
		if (mainContainer != null) {
			views.add(mainContainer);
		}
		return views;
	}

	@Override
	public List<Fragment> getActiveTalkbackFragments() {
		return fragmentsHelper.getActiveTalkbackFragments();
	}

	@Override
	public void onOsmAndSettingsCustomized() {
		restart();
	}

	public void restart() {
		if (stopped) {
			activityRestartNeeded = true;
		} else {
			recreate();
		}
	}

	@Override
	public void onConfigurationChanged(@NonNull Configuration newConfig) {
		super.onConfigurationChanged(newConfig);

		app.getLocaleHelper().setLanguage(this);
		app.runInUIThread(fragmentsHelper::updateFragments);
		app.getNotificationHelper().refreshNotifications();
	}

	@Override
	public void onInAppPurchaseGetItems() {
		DiscountHelper.checkAndDisplay(this);
	}

	@Override
	public void onInAppPurchaseItemPurchased(String sku) {
		getMapLayers().getRouteLayer().resetColorAvailabilityCache();
	}
}
