package net.osmand.test.ui.track;

import static net.osmand.plus.simulation.SimulationProvider.SIMULATED_PROVIDER;
import static net.osmand.test.common.OsmAndDialogInteractions.clickViewWithId;
import static net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs;
import static net.osmand.test.common.OsmAndDialogInteractions.skipSpeedCamerasBottomSheet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.app.UiAutomation;
import android.graphics.PointF;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import androidx.annotation.IdRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.Lifecycle;
import androidx.test.espresso.Espresso;
import androidx.test.espresso.action.ViewActions;
import androidx.test.espresso.matcher.ViewMatchers;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import com.github.mikephil.charting.charts.Chart;
import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.highlight.Highlight;
import com.github.mikephil.charting.utils.ViewPortHandler;

import net.osmand.IndexConstants;
import net.osmand.Location;
import net.osmand.data.LatLon;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.ContextMenuFragment;
import net.osmand.plus.base.ContextMenuFragment.MenuState;
import net.osmand.plus.charts.GPXDataSetAxisType;
import net.osmand.plus.charts.GraphModeListener;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.helpers.MapDisplayPositionManager;
import net.osmand.plus.importfiles.ImportHelper;
import net.osmand.plus.importfiles.SaveImportedGpxListener;
import net.osmand.plus.mapcontextmenu.controllers.SelectedGpxMenuController.SelectedGpxPoint;
import net.osmand.plus.mapcontextmenu.other.TrackDetailsMenu;
import net.osmand.plus.mapcontextmenu.other.TrackDetailsMenuFragment;
import net.osmand.plus.measurementtool.ExitBottomSheetDialogFragment;
import net.osmand.plus.measurementtool.MeasurementToolFragment;
import net.osmand.plus.measurementtool.SaveAsNewTrackBottomSheetDialogFragment;
import net.osmand.plus.measurementtool.SnapTrackWarningFragment;
import net.osmand.plus.routepreparationmenu.MapRouteInfoMenu;
import net.osmand.plus.search.ShowQuickSearchMode;
import net.osmand.plus.search.dialogs.QuickSearchDialogFragment;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.enums.ScreenLayoutMode;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.track.GpxSelectionParams;
import net.osmand.plus.track.TrackMapSync;
import net.osmand.plus.track.cards.OptionsCard;
import net.osmand.plus.track.fragments.GpsFilterFragment;
import net.osmand.plus.track.fragments.TrackAppearanceFragment;
import net.osmand.plus.track.fragments.TrackMenuFragment;
import net.osmand.plus.track.helpers.GpxDisplayItem;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.FileUtils;
import net.osmand.plus.utils.WidgetUtils;
import net.osmand.plus.views.MapActions;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.controls.maphudbuttons.MapButton;
import net.osmand.plus.views.controls.maphudbuttons.ZoomInButton;
import net.osmand.plus.views.controls.maphudbuttons.ZoomOutButton;
import net.osmand.plus.views.mapwidgets.MapWidgetInfo;
import net.osmand.plus.views.mapwidgets.MapWidgetRegistry;
import net.osmand.plus.views.mapwidgets.MapWidgetsFactory;
import net.osmand.plus.views.mapwidgets.TopToolbarController.TopToolbarControllerType;
import net.osmand.plus.views.mapwidgets.WidgetInfoCreator;
import net.osmand.plus.views.mapwidgets.WidgetType;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.shared.data.KQuadRect;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.shared.gpx.primitives.Track;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.test.common.AndroidTest;
import net.osmand.test.common.BaseIdlingResource;
import net.osmand.test.common.ResourcesImporter;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.jetbrains.annotations.NotNull;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The map center has to be moved into the visible part of the map as soon as the track menu
 * covers it, without waiting for the app to be restored from the background
 * (https://github.com/osmandapp/OsmAnd/issues/25590).
 */
@LargeTest
@RunWith(AndroidJUnit4.class)
public class TrackMenuMapCenterTest extends AndroidTest {

	private static final String SELECTED_GPX_NAME = "gpx_recalc_test.gpx";
	private static final String TALL_GPX_NAME = "track_menu_chart_point_test.gpx";
	// the start of gpx_recalc_test.gpx, as in RouteRecalculationFromBeginningTest
	private static final LatLon TRACK_START = new LatLon(50.17356, 18.51406);
	private static final long ROUTE_TIMEOUT_MS = 30_000;
	private static final String BOTTOM_WIDGET_ID = WidgetType.CURRENT_TIME.id + MapWidgetInfo.DELIMITER + "bottom_panel_test";
	private static final float RATIO_TOLERANCE = 0.05f;
	private static final float TRACK_CENTER_TOLERANCE = 0.03f;
	private static final float ANALYZE_FOLLOW_TOLERANCE_PX = 10f;
	private static final int ZOOM_INTO_TRACK = 18;
	private static final int PICKED_TWICE_COUNT = 80;
	private static final int SMALL_DRAG_PX = 40;
	private static final double ADDED_POINT_SHIFT_DEGREES = 0.002;

	@Rule
	public ActivityScenarioRule<MapActivity> scenarioRule = new ActivityScenarioRule<>(MapActivity.class);

	private SelectedGpxFile selectedGpxFile;
	private boolean mapLinkedBefore;
	private boolean suggestMapBefore;
	private final List<Runnable> restorations = new ArrayList<>();

	@Before
	@Override
	public void setup() {
		super.setup();
		importAndSelectGpx();
		mapLinkedBefore = app.getMapViewTrackingUtilities().isMapLinkedToLocation();
		onActivity(activity -> app.getMapViewTrackingUtilities().setMapLinkedToLocation(false));
		suggestMapBefore = setSuggestMapEnabled(false);
		skipAppStartDialogs(app);
	}

	@After
	public void closeScreens() {
		runRestorations();
		onActivity(activity -> {
			MeasurementToolFragment measurement = activity.getFragmentsHelper().getMeasurementToolFragment();
			if (measurement != null) {
				measurement.quit(false);
			}
			activity.getTrackDetailsMenu().hide(false);
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(mapLinkedBefore);
			app.getSettings().SHOW_SUGGEST_MAP_DIALOG.set(suggestMapBefore);
			List<Fragment> fragments = activity.getSupportFragmentManager().getFragments();
			for (Fragment fragment : fragments) {
				assertFalse("Left on screen: " + fragments, fragment instanceof TrackDetailsMenuFragment);
			}
		});
	}

	private void restoreLater(@NonNull Runnable restore) {
		restorations.add(restore);
	}

	private void runRestorations() {
		AssertionError failure = new AssertionError("A restoration failed");
		for (int i = restorations.size() - 1; i >= 0; i--) {
			try {
				restorations.get(i).run();
			} catch (Throwable t) {
				failure.addSuppressed(t);
			}
		}
		restorations.clear();
		if (failure.getSuppressed().length > 0) {
			throw failure;
		}
	}

	private void openTrackMenu() {
		openTrackMenu(selectedGpxFile);
	}

	private void openTrackTab() {
		openTrackMenu();
		clickTrackMenuTab(R.id.action_track);
	}

	private void openTrackMenu(@NonNull SelectedGpxFile track) {
		assertNotNull(track);
		onActivitySettled(activity -> TrackMenuFragment.showInstance(activity, track, null, null, null, new Bundle()));
	}

	private void openTrackMenuFromMap() {
		assertNotNull(selectedGpxFile);
		onActivitySettled(activity -> TrackMenuFragment.showInstance(activity, selectedGpxFile, null));
	}

	private void onActivity(@NonNull Consumer<MapActivity> action) {
		scenarioRule.getScenario().onActivity(action::accept);
	}

	private void onActivitySettled(@NonNull Consumer<MapActivity> action) {
		onActivity(action);
		awaitTrackMenuSettled();
	}

	private void onMenuSettled(@NonNull Consumer<TrackMenuFragment> action) {
		onTrackMenu(action);
		awaitTrackMenuSettled();
	}

	private <T> T fromActivity(@NonNull Function<MapActivity, T> read) {
		List<T> holder = new ArrayList<>(1);
		onActivity(activity -> holder.add(read.apply(activity)));
		return holder.get(0);
	}

	private <T> T fromTrackMenu(@NonNull Function<TrackMenuFragment, T> read) {
		return fromActivity(activity -> {
			Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag(TrackMenuFragment.TAG);
			assertTrue("Track menu is not shown", fragment instanceof TrackMenuFragment);
			return read.apply((TrackMenuFragment) fragment);
		});
	}

	private Fragment findFragment(@NonNull String tag) {
		return fromActivity(activity -> activity.getSupportFragmentManager().findFragmentByTag(tag));
	}

	private boolean waitUntil(@NonNull BooleanSupplier condition, long timeoutMs) {
		long end = SystemClock.uptimeMillis() + timeoutMs;
		while (!condition.getAsBoolean() && SystemClock.uptimeMillis() < end) {
			SystemClock.sleep(20);
		}
		return condition.getAsBoolean();
	}

	private void tapSyncButton() {
		onActivitySettled(activity -> getTopSyncButton(activity).performClick());
	}

	private void pressBackAndSettle() {
		Espresso.pressBackUnconditionally();
		awaitTrackMenuSettled();
	}

	private OsmandMapTileView getMapView() {
		return app.getOsmandMap().getMapView();
	}

	@Test
	public void testMapCenterMovedAboveTrackMenu() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		openTrackMenu();
		float headerOnlyMenuTop = getMenuTopRatio();
		assertMapCenteredAboveMenu(headerOnlyMenuTop);
		assertZoomButtonsKeepMapCenter();

		clickTrackMenuTab(R.id.action_track);
		float expandedMenuTop = getMenuTopRatio();
		assertTrue("Opening the Track tab is expected to expand the menu, but it went from "
				+ headerOnlyMenuTop + " to " + expandedMenuTop, expandedMenuTop < headerOnlyMenuTop);
		assertMapCenteredAboveMenu(expandedMenuTop);
		assertZoomButtonsKeepMapCenter();
	}

	@Test
	public void testOnlyTrackMenuZoomButtonsShownInPortrait() throws Throwable {
		assumeTrue("The track menu has its own zoom buttons in portrait only", isPortrait());
		openTrackMenuFromMap();
		onTrackMenu(fragment -> assertEquals("Menu state", MenuState.HEADER_ONLY, fragment.getCurrentMenuState()));

		assertEquals("Shown zoom in buttons", 1, countShownMapButtons(ZoomInButton.class));
		assertEquals("Shown zoom out buttons", 1, countShownMapButtons(ZoomOutButton.class));
		assertEquals("Shown zoom in buttons of the main map", 0, countShownMainMapButtons(ZoomInButton.class));
		assertEquals("Shown zoom out buttons of the main map", 0, countShownMainMapButtons(ZoomOutButton.class));
	}

	/**
	 * The tabs of the menu change its height, and the map center has to follow it.
	 */
	@Test
	public void testMapCenterAboveMenuOnEveryTab() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		openTrackMenu();
		for (int tabId : new int[] {R.id.action_track, R.id.action_points, R.id.action_options, R.id.action_overview}) {
			clickTrackMenuTab(tabId);
			int state = fromTrackMenu(TrackMenuFragment::getCurrentMenuState);
			// a full screen menu leaves no map to center
			if (state != MenuState.FULL_SCREEN) {
				assertMapCenteredAboveMenu(getMenuTopRatio());
			}
		}
	}

	/**
	 * Opened with a fit, as from the list of tracks, the menu has to fit the track into the map part above it.
	 */
	@Test
	public void testTrackFittedAboveMenuWhenOpened() {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());

		zoomIntoTrack();
		openTrackMenu();
		int state = fromTrackMenu(TrackMenuFragment::getCurrentMenuState);
		assertTrackFittedAboveMenu(state);
	}

	/**
	 * The menu dragged a little and let go returns to its state, and the map center has to stay where it was.
	 */
	@Test
	public void testMapCenterKeptAfterSmallMenuDrag() throws Throwable {
		assumeTrue("Only the menu at the bottom of the screen is dragged", isPortrait());
		openTrackTab();
		float menuTop = getMenuTopRatio();
		float ratio = getMapRatio().y;
		LatLon target = getMapTarget();

		View menuView = getTrackMenuView();
		assertNotNull("Track menu is not shown", menuView);
		Rect menuRect = AndroidUtils.getViewBoundOnScreen(menuView);
		dragOnScreen(menuRect.exactCenterX(), menuRect.top + SMALL_DRAG_PX, menuRect.top - SMALL_DRAG_PX);
		awaitTrackMenuSettled();
		assertEquals("Menu after a small drag", menuTop, getMenuTopRatio(), 0.005f);
		assertEquals("Map center after a small drag of the menu", ratio, getMapRatio().y, 0.005f);
		double moved = MapUtils.getDistance(target, getMapTarget());
		assertTrue("A small drag of the menu moved the map by " + moved + " m", moved < 1);
	}

	/**
	 * The map center is already in the visible part of the map, so going to the background and back must not move
	 * it. Before the fix of the issue it got there only when the app came back.
	 */
	@Test
	public void testMapCenterKeptAfterReturnFromBackground() throws Throwable {
		openTrackTab();
		PointF ratio = new PointF(getMapRatio().x, getMapRatio().y);
		LatLon target = getMapTarget();

		scenarioRule.getScenario().moveToState(Lifecycle.State.CREATED);
		scenarioRule.getScenario().moveToState(Lifecycle.State.RESUMED);
		awaitTrackMenuSettled();
		assertEquals("Map center after the return from the background", ratio.x, getMapRatio().x, 0.005f);
		assertEquals("Map center after the return from the background", ratio.y, getMapRatio().y, 0.005f);
		double moved = MapUtils.getDistance(target, getMapTarget());
		assertTrue("The return from the background moved the map by " + moved + " m", moved < 1);
	}

	/**
	 * The +/- buttons on the screen zoom around the map center, so the map center has to stay where it is.
	 */
	private void assertZoomButtonsKeepMapCenter() {
		for (int buttonId : new int[] {R.id.map_zoom_in_button, R.id.map_zoom_out_button}) {
			String button = app.getResources().getResourceEntryName(buttonId);
			LatLon target = getMapTarget();
			float zoom = getZoom();
			// the button's click handler, not an Espresso tap: on the tablet such a tap changed the zoom by 0.2
			onActivitySettled(activity -> {
				View view = findShownView(activity.getWindow().getDecorView(), buttonId);
				assertNotNull(button + " is not shown", view);
				view.performClick();
			});
			assertEquals(button + " changes the zoom by one", 1f, Math.abs(getZoom() - zoom), 0.1f);
			assertMapAt(target, 1, button + " moved the map center");
		}
	}

	/**
	 * Opens a tab of the track menu through its click handler rather than an Espresso tap:
	 * on a loaded emulator a slow tap on {@code BottomNavigationView} triggers the item's
	 * tooltip long-press instead of {@code onClick}, and {@code ViewActions.click()} returns
	 * silently on {@code Tapper.Status.WARNING}.
	 */
	private void clickTrackMenuTab(@IdRes int tabId) {
		String tab = app.getResources().getResourceEntryName(tabId);
		onMenuSettled(fragment -> {
			View view = findShownView(fragment.requireView(), tabId);
			assertNotNull(tab + " is not shown", view);
			assertTrue(tab + " click was not handled", view.performClick());
		});
	}

	private static View findView(@NonNull View view, @NonNull Predicate<View> match) {
		if (match.test(view)) {
			return view;
		}
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); i++) {
				View found = findView(group.getChildAt(i), match);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	@Nullable
	private static View findShownView(@NonNull View view, int id) {
		return findView(view, candidate -> candidate.getId() == id && candidate.isShown());
	}

	private void dragMap(float fromRatio, float toRatio) {
		float height = getMapView().getRotatedTileBox().getPixHeight();
		dragOnScreen(getMapView().getRotatedTileBox().getPixWidth() / 2f, height * fromRatio, height * toRatio);
		awaitTrackMenuSettled();
	}

	private void dragVisibleMapUntilMoved(float distance) {
		Rect visibleRect = fromActivity(activity -> getDisplayPositionManager().getVisibleMapRect());
		assertNotNull("The visible map rect is not known", visibleRect);
		int[] mapOnScreen = fromActivity(activity -> AndroidUtils.getLocationOnScreen(getMapView().getView()));
		float x = mapOnScreen[0] + visibleRect.exactCenterX();
		float y = mapOnScreen[1] + visibleRect.exactCenterY();
		LatLon before = getMapTarget();
		for (int attempt = 0; attempt < 3 && before.equals(getMapTarget()); attempt++) {
			dragOnScreen(x, y, y + distance);
			awaitTrackMenuSettled();
		}
		assertNotEquals("The drag did not move the map", before, getMapTarget());
	}

	/**
	 * Drags a finger on the screen from fromY to toY and lifts it, as a user would.
	 */
	private static void dragOnScreen(float x, float fromY, float toY) {
		UiAutomation uiAutomation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
		long downTime = SystemClock.uptimeMillis();
		int steps = 10;
		for (int i = 0; i <= steps + 1; i++) {
			int action = i == 0 ? MotionEvent.ACTION_DOWN : i <= steps ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_UP;
			float y = fromY + (toY - fromY) * Math.min(i, steps) / steps;
			long eventTime = i == 0 ? downTime : SystemClock.uptimeMillis();
			MotionEvent event = MotionEvent.obtain(downTime, eventTime, action, x, y, 0);
			event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
			uiAutomation.injectInputEvent(event, true);
			event.recycle();
			if (i <= steps) {
				SystemClock.sleep(16);
			}
		}
	}

	/**
	 * The expanded menu hides the top widgets panel, so once the menu is closed the map center has to return
	 * below the panel, where it was before the menu.
	 */
	@Test
	public void testMapCenterRestoredBelowTopPanelAfterMenuClosed() throws Throwable {
		boolean widgetEnabled = setTopPanelWidget(true);
		restoreLater(() -> setTopPanelWidget(widgetEnabled));
		awaitTrackMenuSettled();
		assumeTrue("A top toolbar hides the top panel", isPanelShown(R.id.top_widgets_panel));
		float ratioBeforeMenu = getMapRatio().y;
		openTrackTab();
		for (int i = 0; i < 3 && getTrackMenuView() != null; i++) {
			Espresso.pressBack();
			awaitTrackMenuSettled();
		}
		assertNull("Track menu is not closed", getTrackMenuView());
		assertEquals("Map center after the menu is closed", ratioBeforeMenu, getMapRatio().y, 0.005f);
	}

	/**
	 * The return from the background (Home or the lock screen) recreates the map widgets, so both panels are hidden
	 * and shown again, the top one first. The map center must stay where it was, above the bottom panel (#27180).
	 */
	@Test
	public void testMapCenterKeptAboveBottomPanelAfterReturnFromBackground() throws Throwable {
		boolean widgetEnabled = setTopPanelWidget(true);
		setBottomPanelWidget(true);
		restoreLater(() -> {
			setBottomPanelWidget(false);
			setTopPanelWidget(widgetEnabled);
		});
		assertMapCenterKeptBetweenPanelsAfterReturnFromBackground();
	}

	/**
	 * The same in navigation, where the map center is the location marker: it went under the bottom panel (#27180).
	 */
	@Test
	public void testLocationMarkerKeptAboveBottomPanelAfterReturnFromBackgroundInNavigation() throws Throwable {
		assertNotNull(selectedGpxFile);
		ApplicationMode appMode = app.getSettings().getApplicationMode();
		boolean mapLinkedToLocation = app.getMapViewTrackingUtilities().isMapLinkedToLocation();
		restoreLater(() -> stopNavigationAlongTrack(appMode, mapLinkedToLocation));
		startNavigationAlongTrack();
		boolean widgetEnabled = setTopPanelWidget(true);
		setBottomPanelWidget(true);
		restoreLater(() -> {
			setBottomPanelWidget(false);
			setTopPanelWidget(widgetEnabled);
		});
		assertMapCenterKeptBetweenPanelsAfterReturnFromBackground();
		assertTrackStartInVisibleMapRect();
	}

	private void assertMapCenterKeptBetweenPanelsAfterReturnFromBackground() {
		awaitTrackMenuSettled();
		assumeTrue("A top toolbar hides the top panel", isPanelShown(R.id.top_widgets_panel));
		assertTrue("Bottom panel is not shown", isPanelShown(R.id.map_bottom_widgets_panel));
		assertVisibleMapRectFreeOfPanels("Before the return from the background");
		float ratioBefore = getMapRatio().y;

		scenarioRule.getScenario().moveToState(Lifecycle.State.CREATED);
		scenarioRule.getScenario().moveToState(Lifecycle.State.RESUMED);
		awaitTrackMenuSettled();
		assertTrue("Top panel is not shown after the return from the background", isPanelShown(R.id.top_widgets_panel));
		assertTrue("Bottom panel is not shown after the return from the background", isPanelShown(R.id.map_bottom_widgets_panel));
		assertVisibleMapRectFreeOfPanels("After the return from the background");
		assertEquals("Map center after the return from the background", ratioBefore, getMapRatio().y, 0.005f);
	}

	/**
	 * The map center is placed in the visible part of the map, so that part must not reach under a shown panel.
	 */
	private void assertVisibleMapRectFreeOfPanels(@NonNull String when) {
		onActivity(activity -> {
			Rect visibleRect = getDisplayPositionManager().getVisibleMapRect();
			assertNotNull("No visible map part", visibleRect);
			int[] mapOnScreen = AndroidUtils.getLocationOnScreen(getMapView().getView());
			for (int panelId : new int[] {R.id.top_widgets_panel, R.id.map_bottom_widgets_panel}) {
				View panel = activity.findViewById(panelId);
				if (panel.isShown()) {
					Rect panelRect = AndroidUtils.getViewBoundOnScreen(panel);
					panelRect.offset(-mapOnScreen[0], -mapOnScreen[1]);
					assertFalse(when + ": the visible map part " + visibleRect + " reaches under "
							+ activity.getResources().getResourceEntryName(panelId) + " " + panelRect,
							Rect.intersects(visibleRect, panelRect));
				}
			}
		});
	}

	private void assertTrackStartInVisibleMapRect() {
		onActivity(activity -> {
			RotatedTileBox tileBox = getMapView().getRotatedTileBox();
			int x = (int) tileBox.getPixXFromLatLon(TRACK_START.getLatitude(), TRACK_START.getLongitude());
			int y = (int) tileBox.getPixYFromLatLon(TRACK_START.getLatitude(), TRACK_START.getLongitude());
			Rect visibleRect = getDisplayPositionManager().getVisibleMapRect();
			assertTrue("The location marker at " + x + "," + y + " is out of the visible map part " + visibleRect,
					visibleRect != null && visibleRect.contains(x, y));
		});
	}

	/**
	 * Starts navigation along the selected track from its start. It does not go through the route screen, whose
	 * button may be hidden on the map.
	 */
	private void startNavigationAlongTrack() {
		onActivity(activity -> {
			// without it the device's own position is used, and the route is calculated from there
			app.getLocationProvider().setCustomLocation(new Location(SIMULATED_PROVIDER,
					TRACK_START.getLatitude(), TRACK_START.getLongitude()), TimeUnit.MINUTES.toMillis(5));
			MapActions mapActions = app.getOsmandMap().getMapActions();
			// the profile in use may be public transport, which calculates no route along a track
			mapActions.enterRoutePlanningModeGivenGpx(selectedGpxFile.getGpxFile(), ApplicationMode.CAR, TRACK_START, null,
					false, false, MapRouteInfoMenu.DEFAULT_MENU_STATE, null);
			mapActions.startNavigation();
		});
		skipSpeedCamerasBottomSheet();
		waitUntil(() -> app.getRoutingHelper().isRouteCalculated(), ROUTE_TIMEOUT_MS);
		assertTrue("The route along the track is not calculated", app.getRoutingHelper().isRouteCalculated());
		assertTrue("Navigation is not started", app.getRoutingHelper().isFollowingMode());
	}

	/**
	 * Stops navigation and puts back what it changed, so that the tests that follow do not start with them.
	 */
	private void stopNavigationAlongTrack(@NonNull ApplicationMode appMode, boolean mapLinkedToLocation) {
		onActivity(activity -> {
			app.stopNavigation();
			app.getSettings().setApplicationMode(appMode);
			// navigation makes the map follow the location: left on, the map moves to the device's own position
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(mapLinkedToLocation);
			app.getLocationProvider().setCustomLocation(null, 0);
		});
	}

	/**
	 * Adds the widget to the bottom panel or removes it, as the Configure screen does.
	 */
	private void setBottomPanelWidget(boolean enabled) {
		onActivity(activity -> {
			ApplicationMode appMode = app.getSettings().getApplicationMode();
			ScreenLayoutMode layoutMode = ScreenLayoutMode.getDefault(activity);
			MapWidgetRegistry registry = app.getOsmandMap().getMapLayers().getMapWidgetRegistry();
			if (enabled) {
				WidgetInfoCreator creator = new WidgetInfoCreator(app, appMode, layoutMode);
				MapWidgetInfo widgetInfo = creator.createWidgetInfo(new MapWidgetsFactory(activity), BOTTOM_WIDGET_ID, WidgetType.CURRENT_TIME);
				assertNotNull(widgetInfo);
				WidgetUtils.createNewWidget(activity, widgetInfo, WidgetsPanel.BOTTOM, appMode, layoutMode, true);
			} else {
				MapWidgetInfo widgetInfo = registry.getWidgetInfoById(BOTTOM_WIDGET_ID);
				if (widgetInfo != null) {
					registry.removeWidget(activity, appMode, widgetInfo, layoutMode);
				}
			}
		});
	}

	/**
	 * In landscape the menu beside the map hides the top widgets panel, so the map center must not stay below
	 * the hidden panel.
	 */
	@Test
	public void testMapCenterNotBelowTopPanelHiddenInLandscape() throws Throwable {
		boolean widgetEnabled = setTopPanelWidget(true);
		restoreLater(() -> setTopPanelWidget(widgetEnabled));
		turnToLandscape();
		awaitTrackMenuSettled();
		assumeTrue("A top toolbar hides the top panel", isPanelShown(R.id.top_widgets_panel));
		openTrackMenu();
		assertFalse("The track menu is expected to hide the top panel", isPanelShown(R.id.top_widgets_panel));
		assertEquals("Map center with the top panel hidden", 0.5f, getMapRatio().y, 0.005f);
	}

	/**
	 * In landscape the menu is a panel beside the map. Opened with a fit, it has to fit the track into the map part
	 * beside it; on the Track tab the map center has to be in the middle of that part, and the +/- buttons must not
	 * move it.
	 */
	@Test
	public void testTrackAndMapCenterBesideMenuInLandscape() throws Throwable {
		turnToLandscape();
		zoomIntoTrack();
		openTrackMenu();
		assertTrackInsideMapPart(getMapPartBesideMenu(), "the menu", 0);
		assertSyncButtonAboveSystemBars();
		clickTrackMenuTab(R.id.action_track);
		assertMapCenteredBesideMenu();
		assertZoomButtonsKeepMapCenter();
	}

	@Test
	public void testGpsFilterMapControlsAboveSystemBarsInLandscape() throws Throwable {
		assertMapControlsAboveSystemBarsInLandscape(GpsFilterFragment.TAG, this::openGpsFilter);
	}

	@Test
	public void testAppearanceMapControlsAboveSystemBarsInLandscape() throws Throwable {
		assertMapControlsAboveSystemBarsInLandscape(TrackAppearanceFragment.TAG, this::openAppearance);
	}

	private void assertMapControlsAboveSystemBarsInLandscape(@NonNull String tag, @NonNull Consumer<MapActivity> open) {
		turnToLandscape();
		openTrackMenu();
		onActivitySettled(open);
		onActivity(activity -> {
			Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag(tag);
			assertNotNull(tag + " is not shown", fragment);
			View controls = fragment.requireView().findViewById(R.id.map_controls_container);
			assertNotNull("No map controls on " + tag, controls);
			WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(controls);
			int bottomInset = insets != null ? insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom : 0;
			int freeBottom = activity.getWindow().getDecorView().getHeight() - bottomInset;
			int contentBottom = AndroidUtils.getViewBoundOnScreen(controls).bottom - controls.getPaddingBottom();
			assertTrue("The map controls of " + tag + " end at " + contentBottom + " px, below " + freeBottom, contentBottom <= freeBottom);
		});
	}

	private int getRotation() {
		return fromActivity(activity -> activity.getWindowManager().getDefaultDisplay().getRotation());
	}

	private void turnToLandscape() {
		int rotation = getRotation();
		restoreLater(() -> setRotation(rotation));
		// ROTATION_FREEZE_0..270 are the Surface rotations: a quarter turn of a portrait screen is landscape,
		// whatever the natural orientation of the device
		setRotation(isPortrait() ? (rotation + 1) % 4 : UiAutomation.ROTATION_FREEZE_CURRENT);
		waitUntil(() -> !isPortrait(), 5000);
		assertFalse("The screen did not turn to landscape", isPortrait());
	}

	private void rotateQuarterTurn() {
		int rotation = getRotation();
		restoreLater(() -> setRotation(rotation));
		MapActivity activityBefore = fromActivity(activity -> activity);
		boolean portrait = isPortrait();
		setRotation((rotation + 1) % 4);
		waitUntil(() -> isPortrait() != portrait, 5000);
		assertNotEquals("The screen did not turn", portrait, isPortrait());
		onActivity(activity -> assertNotSame("The rotation did not recreate the activity", activityBefore, activity));
	}

	private static void setRotation(int rotation) {
		InstrumentationRegistry.getInstrumentation().getUiAutomation().setRotation(rotation);
	}

	/**
	 * Returns the part of the map that the menu beside it, in landscape, leaves visible, in map pixels.
	 */
	@NonNull
	private Rect getMapPartBesideMenu() {
		View menuView = getTrackMenuView();
		assertNotNull("Track menu is not shown", menuView);
		return getMapPartBeside(null, menuView, null);
	}

	private Rect getMapPartBeside(@Nullable View bottomPanel, @Nullable View sidePanel, @Nullable View topView) {
		OsmandMapTileView mapView = getMapView();
		RotatedTileBox tileBox = mapView.getRotatedTileBox();
		int[] mapLocation = AndroidUtils.getLocationOnScreen(mapView.getView());
		Rect free = new Rect(0, 0, tileBox.getPixWidth(), tileBox.getPixHeight());
		if (bottomPanel != null) {
			free.bottom = Math.min(free.bottom, AndroidUtils.getViewBoundOnScreen(bottomPanel).top - mapLocation[1]);
		}
		if (sidePanel != null) {
			Rect panel = AndroidUtils.getViewBoundOnScreen(sidePanel);
			panel.offset(-mapLocation[0], -mapLocation[1]);
			if (panel.centerX() < free.centerX()) {
				free.left = Math.max(free.left, panel.right);
			} else {
				free.right = Math.min(free.right, panel.left);
			}
		}
		if (topView != null && topView.isShown()) {
			free.top = Math.max(free.top, AndroidUtils.getViewBoundOnScreen(topView).bottom - mapLocation[1]);
		}
		return free;
	}

	private void assertMapCenteredBesideMenu() {
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		Rect part = getMapPartBesideMenu();
		PointF ratio = getMapRatio();
		String message = "The map center is at " + ratio.x * tileBox.getPixWidth() + ", "
				+ ratio.y * tileBox.getPixHeight() + " px, the map beside the menu " + part.toShortString();
		assertEquals(message, part.exactCenterX() / tileBox.getPixWidth(), ratio.x, RATIO_TOLERANCE);
		assertEquals(message, part.exactCenterY() / tileBox.getPixHeight(), ratio.y, RATIO_TOLERANCE);
	}

	private void assertTrackInsideMapPart(@NonNull Rect part, @NonNull String panels, int slack) {
		RectF track = getRectPx(selectedGpxFile.getGpxFile().getRect());
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		String message = "The track at " + track + " px is not inside or centered in the map beside " + panels + " " + part.toShortString();
		assertTrue(message, track.left >= part.left - slack && track.right <= part.right + slack && track.top >= part.top - slack && track.bottom <= part.bottom + slack);
		assertEquals(message, part.exactCenterX(), track.centerX(), TRACK_CENTER_TOLERANCE * tileBox.getPixWidth());
		assertEquals(message, part.exactCenterY(), track.centerY(), TRACK_CENTER_TOLERANCE * tileBox.getPixHeight());
	}

	private RectF getRectPx(@NonNull KQuadRect rect) {
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		return new RectF(tileBox.getPixXFromLatLon(rect.centerY(), rect.getLeft()), tileBox.getPixYFromLatLon(rect.getTop(), rect.centerX()),
				tileBox.getPixXFromLatLon(rect.centerY(), rect.getRight()), tileBox.getPixYFromLatLon(rect.getBottom(), rect.centerX()));
	}

	private boolean isLayoutRtl() {
		return fromActivity(AndroidUtils::isLayoutRtl);
	}

	private boolean isPortrait() {
		return fromActivity(AndroidUiHelper::isOrientationPortrait);
	}

	private boolean isPanelShown(@IdRes int panelId) {
		return fromActivity(activity -> activity.findViewById(panelId).isShown());
	}

	/**
	 * Allows or forbids the top toolbar that suggests to download the map of the region on the screen.
	 *
	 * @return whether it was allowed before
	 */
	private boolean setSuggestMapEnabled(boolean enabled) {
		OsmandPreference<Boolean> preference = app.getSettings().SHOW_SUGGEST_MAP_DIALOG;
		boolean enabledBefore = preference.get();
		preference.set(enabled);
		if (!enabled) {
			onActivity(activity -> activity.hideTopToolbar(TopToolbarControllerType.SUGGEST_MAP));
		}
		return enabledBefore;
	}

	/**
	 * Shows or hides the map center coordinates widget in the top panel.
	 *
	 * @return whether it was shown before
	 */
	private boolean setTopPanelWidget(boolean enabled) {
		return fromActivity(activity -> {
			boolean enabledBefore = false;
			MapWidgetRegistry registry = app.getOsmandMap().getMapLayers().getMapWidgetRegistry();
			for (MapWidgetInfo widgetInfo : registry.getWidgetInfoForType(WidgetType.COORDINATES_MAP_CENTER)) {
				enabledBefore |= widgetInfo.isEnabledForAppMode(app.getSettings().getApplicationMode(),
						MapWidgetInfo.getWidgetsVisibility(app, app.getSettings().getApplicationMode(), null));
				registry.enableDisableWidgetForMode(app.getSettings().getApplicationMode(), widgetInfo, enabled, null, true);
			}
			return enabledBefore;
		});
	}

	/**
	 * A menu state change fits the track into the map part above the menu, but the map center moves there only
	 * after the menu has moved, so the fitted track must not be shifted by it.
	 */
	@Test
	public void testTrackFittedAboveMenuAfterMenuStateChange() {
		assumeTrue("The menu has its half screen and header states only in portrait", isPortrait());
		openTrackMenu();
		for (int state : new int[] {MenuState.HALF_SCREEN, MenuState.HEADER_ONLY, MenuState.HALF_SCREEN}) {
			// a track that is not fully on the screen is fitted again when the menu changes its state
			zoomIntoTrack();
			onMenuSettled(fragment -> fragment.openMenuScreen(state, true));
			onTrackMenu(fragment -> assertEquals("Menu state", state, fragment.getCurrentMenuState()));
			assertTrackFittedAboveMenu(state);
		}
	}

	@Test
	public void testMapStaysAfterManualMoveUntilSyncButtonTapped() throws Throwable {
		assumeTrue("The menu has its half screen and header states only in portrait", isPortrait());
		openTrackMenu();
		assertTrue("The sync button has to be on", isTopSyncButtonSelected());
		dragMap(0.2f, 0.3f);
		assertFalse("The sync button has to be off", isTopSyncButtonSelected());
		LatLon targetBefore = getMapTarget();
		float zoomBefore = getZoom();
		for (int state : new int[] {MenuState.HALF_SCREEN, MenuState.HEADER_ONLY, MenuState.HALF_SCREEN}) {
			onMenuSettled(fragment -> fragment.openMenuScreen(state, true));
			assertEquals("Zoom after the menu moved to state " + state, zoomBefore, getZoom(), 0.01f);
			assertMapAt(targetBefore, 1, "The map moved after the menu moved to state " + state);
		}
		clickViewWithId(R.id.map_center_on_track);
		awaitTrackMenuSettled();
		assertTrue("The sync button has to be on", isTopSyncButtonSelected());
		assertTrackFittedAboveMenu(MenuState.HALF_SCREEN);
	}

	@Test
	public void testAppearanceOpenedOutsideTrackMenuWithTrackStartsInSyncAndFitsTrack() throws Throwable {
		assertNotNull(selectedGpxFile);
		zoomIntoTrack();
		onActivitySettled(activity -> TrackAppearanceFragment.showInstance(activity, selectedGpxFile, null));
		assertTrue("Appearance opened with a track off My location has to start in sync", isTopSyncButtonSelected());
		assertTrackFitted("when Appearance opens", false);
	}

	@Test
	public void testGpsFilterSyncButton() throws Throwable {
		assertSyncButtonOnScreen(this::openGpsFilter, true, true);
	}

	@Test
	public void testAppearanceSyncButton() throws Throwable {
		assertSyncButtonOnScreen(this::openAppearance, true, true);
	}

	@Test
	public void testPlanRouteSyncButton() throws Throwable {
		assertSyncButtonOnScreen(this::openPlanRoute, false, false);
	}

	@Test
	public void testAnalyzeOnMapSyncButton() throws Throwable {
		assertSyncButtonOnScreen(this::openAnalyze, true, true);
	}

	@Test
	public void testTrackMenuOpenedFromMapStartsOutOfSync() throws Throwable {
		awaitTrackMenuSettled();
		LatLon target = getMapTarget();
		float zoom = getMapView().getZoom();
		openTrackMenuFromMap();
		assertFalse("A track opened by a tap on the map has to start with the sync off", isTrackMenuInSync());
		assertFalse("The sync button has to be off", isTopSyncButtonSelected());
		assertMapAt(target, 1, "Opening the menu from the map must not move the map");
		assertEquals("Opening the menu from the map must not zoom", zoom, getMapView().getZoom(), 0.01f);
		clickTrackMenuTab(R.id.action_track);
		assertMapAt(target, 1, "The track tab must not move the map while the sync is off");
		assertEquals("The track tab must not zoom while the sync is off", zoom, getMapView().getZoom(), 0.01f);
	}

	@Test
	public void testPlanRouteSyncFollowsPointsPanel() throws Throwable {
		assumeTrue("The points panel is below the map only in portrait", isPortrait());
		openTrackMenu();
		onActivitySettled(this::openPlanRoute);
		zoomIntoTrack();
		tapSyncButton();
		clickPlanRouteUpDownRow();
		assertTrue("The sync button has to stay on with the points panel open", isTopSyncButtonSelected());
		assertPlanRouteTrackInsideMapPart(true);
		clickPlanRouteUpDownRow();
		assertTrue("The sync button has to stay on with the points panel closed", isTopSyncButtonSelected());
		assertPlanRouteTrackInsideMapPart(false);
	}

	private void clickPlanRouteUpDownRow() {
		onActivitySettled(activity -> activity.getFragmentsHelper().getMeasurementToolFragment().requireView().findViewById(R.id.up_down_row).performClick());
	}

	private boolean isTrackMenuInSync() {
		return fromTrackMenu(fragment -> getTrackMapSync().isInSync());
	}

	@Test
	public void testBackFromPlanRouteKeepsTrackMenuSync() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		openTrackMenu();
		onMenuSettled(fragment -> getTrackMapSync().turnOn());
		openPlanRouteFromTrackMenu();
		assertFalse("Plan route has to start out of sync", getTrackMapSync().isInSync());
		pressBackUntilPlanRouteClosed("Back did not close Plan route");
		assertTrue("Back from Plan route without changes has to keep the track menu in sync", isTrackMenuInSync());
		assertTrue("The sync button has to be on", isTopSyncButtonSelected());
		openPlanRouteFromTrackMenu();
		dragMap(0.3f, 0.45f);
		pressBackUntilPlanRouteClosed("Back did not close Plan route");
		assertFalse("A map drag in Plan route has to turn the track menu sync off", isTrackMenuInSync());
		assertFalse("The sync button has to be off", isTopSyncButtonSelected());
	}

	@Test
	public void testPlanRouteTapToAddPointTurnsSyncOff() throws Throwable {
		openTrackMenu();
		openPlanRouteFromTrackMenu();
		tapSyncButton();
		assertTrue("The sync button has to be on before a point is added", isTopSyncButtonSelected());
		LatLon before = getMapTarget();
		LatLon point = new LatLon(before.getLatitude() + ADDED_POINT_SHIFT_DEGREES, before.getLongitude() + ADDED_POINT_SHIFT_DEGREES);
		onActivitySettled(activity -> activity.getFragmentsHelper().getMeasurementToolFragment().addPoint(point));
		assertFalse("A point added by a tap has to turn the sync off", getTrackMapSync().isInSync());
		assertFalse("The sync button has to be off after a point is added", isTopSyncButtonSelected());
		assertMapAt(point, 5, "The map has to move to the added point, it is at " + getMapTarget());
	}

	@Test
	public void testPlanRouteOptionsEditFitsTrackOnce() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		openTrackMenu();
		zoomIntoTrack();
		onActivity(this::openPlanRoute);
		assertTrue("Plan route did not load the track", waitUntil(() -> fromActivity(activity -> activity.getFragmentsHelper().getMeasurementToolFragment().getEditingCtx().getPointsCount() > 0), 10_000));
		awaitTrackMenuSettled();
		assertPlanRouteFittedOnce();
	}

	private void assertPlanRouteFittedOnce() {
		assertPlanRouteTrackInsideMapPart(false);
		assertFalse("Plan route has to start out of sync", getTrackMapSync().isInSync());
		LatLon fitted = getMapTarget();
		float fittedZoom = getZoom();
		onActivitySettled(activity -> activity.getFragmentsHelper().getMeasurementToolFragment().requireView().requestLayout());
		assertTrue("A layout of Plan route fitted the track again", MapUtils.getDistance(fitted, getMapTarget()) < 0.5 && Math.abs(fittedZoom - getZoom()) < 0.01f);
		assertFalse("Plan route has to stay out of sync", getTrackMapSync().isInSync());
	}

	private void openPlanRouteFromTrackMenu() {
		onMenuSettled(fragment -> fragment.openPlanRoute(0, MeasurementToolFragment.PLAN_ROUTE_MODE));
		onTrackMenu(fragment -> assertTrue("The track menu is not hidden under Plan route", fragment.isHidden()));
	}

	private void pressBackUntilPlanRouteClosed(@NonNull String failure) {
		pressBackUntilClosed(failure, activity -> activity.getFragmentsHelper().getMeasurementToolFragment() != null);
		onTrackMenu(fragment -> assertFalse("Plan route closed without showing the hidden track menu", fragment.isHidden()));
	}

	private void pressBackUntilClosed(@NonNull String failure, @NonNull Predicate<MapActivity> isOpen) {
		boolean open = true;
		for (int i = 0; i < 2 && open; i++) {
			pressBackAndSettle();
			open = fromActivity(isOpen::test);
		}
		assertFalse(failure, open);
	}

	private static Chart<?> findAnalyzeChart(@NonNull MapActivity activity) {
		Fragment fragment = activity.getSupportFragmentManager().findFragmentByTag(TrackDetailsMenuFragment.TAG);
		return fragment != null && fragment.getView() != null ? (Chart<?>) findView(fragment.getView(), candidate ->
				candidate instanceof Chart<?> chart && candidate.getId() == R.id.chart && !chart.isEmpty() && candidate.isShown()
						&& candidate.getGlobalVisibleRect(new Rect())) : null;
	}

	private LatLon getAnalyzeHighlightedLocation() {
		return fromActivity(activity -> {
			Chart<?> shownChart = findAnalyzeChart(activity);
			assertTrue("Analyze on map shows no line chart", shownChart instanceof LineChart);
			LineChart chart = (LineChart) shownChart;
			Highlight[] highlights = chart.getHighlighted();
			assertTrue("Analyze on map highlights no chart point", highlights != null && highlights.length > 0);
			GpxDisplayItem gpxItem = activity.getTrackDetailsMenu().getGpxItem();
			TrkSegment segment = TrackDetailsMenu.getTrackSegment(chart, gpxItem);
			LatLon location = TrackDetailsMenu.getLocationAtPos(chart, gpxItem, segment, highlights[0].getX(), false, false);
			assertNotNull("The highlighted chart point has no location", location);
			return location;
		});
	}

	private void awaitAnalyzeChartLaidOut() {
		assertTrue("The chart of Analyze on map has no distance range", waitUntil(() -> fromActivity(activity -> {
			Chart<?> chart = findAnalyzeChart(activity);
			return chart != null && chart.getXChartMax() > chart.getXChartMin() + 0.01f;
		}), 5000));
	}

	@Test
	public void testChartPointThenTabSwitchRefitsTrackInSync() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		GpxFile gpxFile = selectTallTrackAsCurrent();
		TrkSegment segment = gpxFile.getTracks().get(0).getSegments().get(0);
		WptPt end = segment.getPoints().get(segment.getPoints().size() - 1);
		openTrackTab();
		boolean chartShown = fromTrackMenu(fragment -> findChart(fragment.requireView()) != null);
		assumeTrue("The Track tab list creates the chart only when it fits into the half screen menu", chartShown);
		onMenuSettled(fragment -> getTrackMapSync().turnOn());
		zoomIntoTrack();
		assertTrue("The track menu has to be in sync", isTrackMenuInSync());
		LatLon target = getMapTarget();
		onMenuSettled(fragment -> fragment.onChartPointSelected(segment, end.getLat(), end.getLon()));
		assertTrue("A chart point picked in sync has to move the map", MapUtils.getDistance(target, getMapTarget()) > 1);
		assertTrue("A chart point has to keep the sync", isTrackMenuInSync());
		clickTrackMenuTab(R.id.action_points);
		clickTrackMenuTab(R.id.action_track);
		assertTrue("The Track tab has to keep the sync", isTrackMenuInSync());
		assertRectFittedAboveMenu("The track after a chart point and a tab switch", gpxFile.getRect());
	}

	@Test
	public void testChartPointInFullScreenMovesMapInSync() throws Throwable {
		assumeTrue("The menu has its full screen state only in portrait", isPortrait());
		GpxFile gpxFile = selectTallTrackAsCurrent();
		TrkSegment segment = gpxFile.getTracks().get(0).getSegments().get(0);
		WptPt end = segment.getPoints().get(segment.getPoints().size() - 1);
		openTrackTab();
		onMenuSettled(fragment -> getTrackMapSync().turnOn());
		zoomIntoTrack();
		onMenuSettled(fragment -> fragment.openMenuScreen(MenuState.FULL_SCREEN, true));
		onTrackMenu(fragment -> assertEquals("Menu state", MenuState.FULL_SCREEN, fragment.getCurrentMenuState()));
		assertTrue("The track menu has to be in sync", isTrackMenuInSync());
		assertTrue("The fit area has to be empty under the full screen menu", fromActivity(activity -> getMapView().calculateFitArea() == null));
		onTrackMenu(fragment -> fragment.onChartPointSelected(segment, end.getLat(), end.getLon()));
		awaitMapAnimationFinished();
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		float x = tileBox.getPixXFromLatLon(end.getLat(), end.getLon());
		float y = tileBox.getPixYFromLatLon(end.getLat(), end.getLon());
		String message = "The chart point is at " + x + ", " + y + " px, the map center at " + tileBox.getCenterPixelX() + ", " + tileBox.getCenterPixelY() + " px";
		assertEquals(message, tileBox.getCenterPixelX(), x, ANALYZE_FOLLOW_TOLERANCE_PX);
		assertEquals(message, tileBox.getCenterPixelY(), y, ANALYZE_FOLLOW_TOLERANCE_PX);
		assertTrue("A chart point has to keep the sync", isTrackMenuInSync());
		onMenuSettled(fragment -> fragment.openMenuScreen(MenuState.HALF_SCREEN, true));
		onTrackMenu(fragment -> assertEquals("Menu state", MenuState.HALF_SCREEN, fragment.getCurrentMenuState()));
		assertTrue("Lowering the menu has to keep the sync", isTrackMenuInSync());
		assertRectFittedAboveMenu("The track after the menu was lowered", gpxFile.getRect());
	}

	private void awaitMapAnimationFinished() {
		assertTrue("The map animation did not finish", waitUntil(() -> !getMapView().getAnimatedDraggingThread().isAnimating(), 3000));
		awaitTrackMenuSettled();
	}

	@Test
	public void testAnalyzeChartFollowStaysInVisibleMap() throws Throwable {
		selectTallTrackAsCurrent();
		OsmandPreference<GPXDataSetAxisType> xAxis = app.getSettings().TRACK_CHART_X_AXIS;
		GPXDataSetAxisType xAxisBefore = xAxis.get();
		xAxis.set(GPXDataSetAxisType.DISTANCE);
		restoreLater(() -> xAxis.set(xAxisBefore));
		openTrackTab();
		onActivitySettled(this::openAnalyze);
		awaitAnalyzeChartLaidOut();
		tapSyncButton();
		zoomIntoTrack();
		assertTrue("Analyze on map has to be in sync", isTopSyncButtonSelected());
		for (boolean chartEnd : new boolean[] {true, false}) {
			onActivity(activity -> tapChart(findAnalyzeChart(activity), chartEnd));
			SystemClock.sleep(ViewConfiguration.getDoubleTapTimeout());
			awaitTrackMenuSettled();
			awaitMapAnimationFinished();
			LatLon point = getAnalyzeHighlightedLocation();
			assertPointsInVisibleMapRect("The chart point of Analyze on map", Collections.singletonList(new WptPt(point.getLatitude(), point.getLongitude())));
			Rect fitArea = fromActivity(activity -> getMapView().calculateFitArea());
			assertNotNull("The fit area is not known", fitArea);
			RotatedTileBox tileBox = getMapView().getRotatedTileBox();
			float x = tileBox.getPixXFromLatLon(point.getLatitude(), point.getLongitude());
			float y = tileBox.getPixYFromLatLon(point.getLatitude(), point.getLongitude());
			String message = "The chart point is at " + x + ", " + y + " px, the visible map part is " + fitArea;
			assertEquals(message, fitArea.exactCenterX(), x, ANALYZE_FOLLOW_TOLERANCE_PX);
			assertEquals(message, fitArea.exactCenterY(), y, ANALYZE_FOLLOW_TOLERANCE_PX);
		}
	}

	@Test
	public void testAnalyzeAxisChangeKeepsMap() throws Throwable {
		selectTallTrackAsCurrent();
		openTrackTab();
		onActivitySettled(this::openAnalyze);
		awaitAnalyzeChartLaidOut();
		assertTrue("Analyze on map has to be in sync", isTopSyncButtonSelected());
		onActivitySettled(activity -> getMapView().setLatLon(getMapTarget().getLatitude() + 0.01, getMapTarget().getLongitude()));
		LatLon moved = getMapTarget();
		onActivitySettled(activity -> {
			try {
				TrackDetailsMenu menu = activity.getTrackDetailsMenu();
				GpxDisplayItem item = menu.getGpxItem();
				Method method = TrackDetailsMenu.class.getDeclaredMethod("getGraphModeListener", GpxTrackAnalysis.class, GpxDisplayItem.class);
				method.setAccessible(true);
				GraphModeListener listener = (GraphModeListener) method.invoke(menu, item.analysis, item);
				listener.onGraphModeChanged(item.chartAxisType, Arrays.asList(item.chartTypes));
			} catch (ReflectiveOperationException e) {
				throw new AssertionError(e);
			}
		});
		assertMapAt(moved, 1, "Changing the chart axis moved the map");
	}

	@Test
	public void testAttachToRoadsFitsTrackAtEntry() throws Throwable {
		openTrackMenu();
		zoomIntoTrack();
		onActivitySettled(activity -> {
			getMapView().setLatLon(getMapTarget().getLatitude() + 0.05, getMapTarget().getLongitude());
			getMapView().notifyManualMapMove();
		});
		assertFalse("A manual move has to turn the sync off", getTrackMapSync().isInSync());
		onTrackMenu(fragment -> fragment.attachToRoadsSelected(0));
		assertTrue("The snap warning is not shown", waitUntil(() -> findFragment(SnapTrackWarningFragment.TAG) != null, 5000));
		awaitTrackMenuSettled();
		assertTrackInsideMapPart(fromActivity(activity -> getMapPartBeside(null, null, activity.findViewById(R.id.widget_top_bar))), "the snap warning", 2);
		assertFalse("Attach to roads has to start out of sync", getTrackMapSync().isInSync());
	}

	@Test
	public void testTrackTabChartPointKeepsMapWhenSyncOff() throws Throwable {
		openTrackTab();
		zoomIntoTrack();
		onTrackMenu(fragment -> getTrackMapSync().turnOff());
		LatLon target = getMapTarget();
		TrkSegment segment = selectedGpxFile.getGpxFile().getTracks().get(0).getSegments().get(0);
		List<WptPt> points = segment.getPoints();
		for (WptPt point : new WptPt[] {points.get(0), points.get(points.size() - 1)}) {
			onMenuSettled(fragment -> fragment.onChartPointSelected(segment, point.getLat(), point.getLon()));
			assertMapAt(target, 1, "A chart point moved the map while the sync is off");
		}
	}

	@Test
	public void testCenterOnWaypointTurnsSyncOff() throws Throwable {
		GpxFile gpxFile = createTallTrack();
		WptPt waypoint = new WptPt(50.1855, 18.452);
		waypoint.setName("Waypoint");
		gpxFile.addPoint(waypoint);
		openTrackMenu(selectTallTrack(gpxFile));
		assertTrue("The sync button has to be on", isTopSyncButtonSelected());
		clickTrackMenuTab(R.id.action_points);
		onActivitySettled(activity -> {
			View menuView = activity.getSupportFragmentManager().findFragmentByTag(TrackMenuFragment.TAG).requireView();
			View icon = findShownView(menuView, R.id.go_to_point_location_icon);
			assertNotNull("The Points tab shows no waypoint", icon);
			icon.performClick();
		});
		assertFalse("The sync button has to be off", isTopSyncButtonSelected());
		assertMapAt(new LatLon(waypoint.getLat(), waypoint.getLon()), 5, "The map center is not at the waypoint");
	}

	@Test
	public void testTrackTabRefitsTrackAfterPointsGroupInSync() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		String groupName = "South group";
		GpxFile gpxFile = createTallTrack();
		List<WptPt> groupPoints = new ArrayList<>();
		groupPoints.add(new WptPt(50.1855, 18.437));
		groupPoints.add(new WptPt(50.1858, 18.443));
		for (WptPt point : groupPoints) {
			point.setCategory(groupName);
			gpxFile.addPoint(point);
		}
		openTrackMenu(selectTallTrack(gpxFile));
		onMenuSettled(fragment -> getTrackMapSync().turnOn());
		assertTrue("The track menu has to be in sync", isTrackMenuInSync());
		clickTrackMenuTab(R.id.action_points);
		onMenuSettled(fragment -> {
			ArrayList<View> candidates = new ArrayList<>();
			fragment.requireView().findViewsWithText(candidates, groupName, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
			View chip = candidates.stream().filter(view -> view.getId() == R.id.buttons_container && view.isShown()).findFirst().orElse(null);
			assertNotNull("The Points tab shows no group " + groupName, chip);
			assertTrue("The group chip click was not handled", chip.performClick());
		});
		assertTrue("Selecting a points group has to keep the sync", isTrackMenuInSync());
		assertPointsInVisibleMapRect("The selected points group", groupPoints);
		assertRectOutsideVisibleMapRect("The track while the points group is shown", gpxFile.getRect());
		clickTrackMenuTab(R.id.action_track);
		assertTrue("The Track tab has to keep the sync", isTrackMenuInSync());
		assertRectFittedAboveMenu("The track after the Track tab is opened over a points group", gpxFile.getRect());
	}

	private void assertPointsInVisibleMapRect(@NonNull String message, @NonNull List<WptPt> points) {
		Rect visibleRect = fromActivity(activity -> getDisplayPositionManager().calculateVisibleMapRect());
		assertNotNull("The visible map rect is not known", visibleRect);
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		for (WptPt point : points) {
			float x = tileBox.getPixXFromLatLon(point.getLat(), point.getLon());
			float y = tileBox.getPixYFromLatLon(point.getLat(), point.getLon());
			assertTrue(message + ": the point is at " + x + ", " + y + " px, the map part " + visibleRect,
					x >= visibleRect.left - 2 && x <= visibleRect.right + 2 && y >= visibleRect.top - 2 && y <= visibleRect.bottom + 2);
		}
	}

	private void assertRectOutsideVisibleMapRect(@NonNull String message, @NonNull KQuadRect rect) {
		Rect visibleRect = fromActivity(activity -> getDisplayPositionManager().calculateVisibleMapRect());
		assertNotNull("The visible map rect is not known", visibleRect);
		RectF px = getRectPx(rect);
		assertTrue(message + " is at " + px.top + ".." + px.bottom + " px, the map part " + visibleRect, px.top < visibleRect.top || px.bottom > visibleRect.bottom);
	}

	@Test
	public void testPlanRouteFromTrackMenuFitsOnceIntoVisibleMap() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		openTrackMenu();
		zoomIntoTrack();
		List<LatLon> centers = new ArrayList<>();
		List<Float> zooms = new ArrayList<>();
		onTrackMenu(fragment -> {
			centers.add(getMapTarget());
			zooms.add(getZoom());
			fragment.openPlanRoute(0, MeasurementToolFragment.PLAN_ROUTE_MODE);
			centers.add(getMapTarget());
			zooms.add(getZoom());
		});
		assertTrue("Opening Plan route moved the map synchronously", MapUtils.getDistance(centers.get(0), centers.get(1)) < 0.5 && zooms.get(0).equals(zooms.get(1)));
		awaitTrackMenuSettled();
		assertPlanRouteFittedOnce();
	}

	@Test
	public void testBackAfterRotationCollapsesTrackMenu() throws Throwable {
		assumeTrue("Back collapses the menu only in portrait", isPortrait());
		int rotation = getRotation();
		openTrackMenu();
		turnToLandscape();
		awaitTrackMenuSettled();
		setRotation(rotation);
		waitUntil(this::isPortrait, 5000);
		awaitTrackMenuSettled();
		onMenuSettled(fragment -> fragment.openMenuScreen(MenuState.HALF_SCREEN, true));
		Espresso.pressBack();
		awaitTrackMenuSettled();
		onTrackMenu(fragment -> assertEquals("Back after a rotation has to collapse the track menu", MenuState.HEADER_ONLY, fragment.getCurrentMenuState()));
	}

	@Test
	public void testBackAfterRotationReturnsFromGpsFilterToPlanRoute() throws Throwable {
		openTrackMenu();
		onActivitySettled(this::openPlanRoute);
		onActivitySettled(activity -> activity.getFragmentsHelper().getMeasurementToolFragment().gpsFilterOnClick());
		rotateQuarterTurn();
		awaitTrackMenuSettled();
		onActivity(activity -> assertNotNull("Plan route is gone after the rotation", activity.getFragmentsHelper().getMeasurementToolFragment()));
		assertEquals("GPS filter over Plan route shows one sync button after the rotation", 1, countShownSyncButtons());
		Espresso.pressBack();
		awaitTrackMenuSettled();
		onActivity(activity -> {
			FragmentManager manager = activity.getSupportFragmentManager();
			assertNull("Back after the rotation left GPS filter open", manager.findFragmentByTag(GpsFilterFragment.TAG));
			Fragment planRoute = activity.getFragmentsHelper().getMeasurementToolFragment();
			assertTrue("Back after the rotation has to return to Plan route, fragments " + manager.getFragments(), planRoute != null && planRoute.isVisible());
		});
		assertEquals("Plan route shows its sync button again", 1, countShownSyncButtons());
		onActivity(activity -> {
			View hud = activity.findViewById(R.id.measurement_buttons);
			assertNotNull("No Plan route buttons, fragments " + activity.getSupportFragmentManager().getFragments(), hud);
			MapButton syncButton = hud.findViewById(R.id.map_center_on_track);
			assertTrue("The sync button of Plan route is hidden", syncButton.isShown());
			assertTrue("The sync button of Plan route has no icon", syncButton.getImageView().isShown());
		});
	}

	@Test
	public void testBackFromAddWaypointHidesTemporarilySelectedTrack() throws Throwable {
		assertNotNull(selectedGpxFile);
		assertBackFromAddWaypointHidesTemporarilySelectedTrack();
	}

	@Test
	public void testBackFromAddWaypointHidesTrackWhileSearchIsHidden() throws Throwable {
		assertNotNull(selectedGpxFile);
		onActivitySettled(activity -> activity.getFragmentsHelper().showQuickSearch(ShowQuickSearchMode.NEW, false));
		onActivitySettled(activity -> {
			QuickSearchDialogFragment search = activity.getFragmentsHelper().getQuickSearchDialogFragment();
			assertNotNull("Search is not open", search);
			search.hide();
		});
		restoreLater(() -> onActivity(activity -> activity.getFragmentsHelper().closeQuickSearch()));
		assertBackFromAddWaypointHidesTemporarilySelectedTrack();
	}

	private void assertBackFromAddWaypointHidesTemporarilySelectedTrack() throws Throwable {
		openTrackMenuFromMap();
		onTrackMenu(fragment -> fragment.setTemporarySelected(true));
		restoreLater(() -> onActivity(activity -> {
			if (activity.getMapLayers().getContextMenuLayer().isInAddGpxPointMode()) {
				activity.getMapLayers().getContextMenuLayer().getAddGpxPointBottomSheetHelper().hide();
				activity.getMapLayers().getContextMenuLayer().quitAddGpxPoint();
			}
		}));
		clickTrackMenuTab(R.id.action_points);
		Espresso.onView(ViewMatchers.withId(R.id.add_waypoint_button)).perform(ViewActions.scrollTo(), ViewActions.click());
		awaitTrackMenuSettled();
		onActivity(activity -> assertTrue("Add Waypoint mode is not on", activity.getMapLayers().getContextMenuLayer().isInAddGpxPointMode()));
		onTrackMenu(fragment -> assertTrue("The track menu is not hidden in Add Waypoint mode", fragment.isHidden()));
		String path = selectedGpxFile.getGpxFile().getPath();
		pressBackAndSettle();
		onActivity(activity -> assertFalse("Back did not quit Add Waypoint mode", activity.getMapLayers().getContextMenuLayer().isInAddGpxPointMode()));
		assertBackClosesTrackMenuAndHidesTrack(path);
	}

	private void assertBackClosesTrackMenuAndHidesTrack(@NonNull String path) {
		if (findFragment(TrackMenuFragment.TAG) != null) {
			pressBackAndSettle();
		}
		onActivity(activity -> {
			FragmentManager manager = activity.getSupportFragmentManager();
			assertNull("Back did not close the track menu, fragments " + manager.getFragments(), manager.findFragmentByTag(TrackMenuFragment.TAG));
			assertNull("Back did not hide the track that was not shown on the map", app.getSelectedGpxHelper().getSelectedFileByPath(path));
		});
	}

	private void chooseSaveInExitSheetOfPlanRoute(@NonNull Runnable restore) {
		openTrackMenuFromMap();
		restoreLater(restore);
		restoreLater(() -> onActivity(activity -> {
			Fragment trackMenu = activity.getSupportFragmentManager().findFragmentByTag(TrackMenuFragment.TAG);
			if (trackMenu instanceof TrackMenuFragment) {
				((TrackMenuFragment) trackMenu).dismiss();
			}
		}));
		openPlanRouteFromTrackMenu();
		onActivitySettled(activity -> {
			MeasurementToolFragment planRoute = activity.getFragmentsHelper().getMeasurementToolFragment();
			assertNotNull("Plan route is not open", planRoute);
			planRoute.onActivityResult(ExitBottomSheetDialogFragment.REQUEST_CODE, ExitBottomSheetDialogFragment.SAVE_RESULT_CODE, null);
		});
	}

	@Test
	public void testCancelledSaveFromExitDialogKeepsTrackMenuHidden() throws Throwable {
		ApplicationMode appMode = app.getSettings().getApplicationMode();
		boolean mapLinkedToLocation = app.getMapViewTrackingUtilities().isMapLinkedToLocation();
		chooseSaveInExitSheetOfPlanRoute(() -> stopNavigationAlongTrack(appMode, mapLinkedToLocation));
		onActivitySettled(activity -> {
			Fragment saveSheet = activity.getSupportFragmentManager().findFragmentByTag(SaveAsNewTrackBottomSheetDialogFragment.TAG);
			if (saveSheet instanceof DialogFragment) {
				((DialogFragment) saveSheet).dismiss();
			}
		});
		onActivitySettled(activity -> activity.getFragmentsHelper().getMeasurementToolFragment().directionsOnClick());
		onActivity(activity -> assertNull("Navigation did not close Plan route", activity.getFragmentsHelper().getMeasurementToolFragment()));
		onTrackMenu(fragment -> assertTrue("The cancelled save showed the hidden track menu when Plan route closed", fragment.isHidden()));
	}

	@Test
	public void testSaveFromExitDialogShowsHiddenTrackMenu() throws Throwable {
		File savedFile = new File(app.getAppPath(IndexConstants.GPX_INDEX_DIR), "track_menu_exit_save_test" + IndexConstants.GPX_FILE_EXT);
		chooseSaveInExitSheetOfPlanRoute(() -> {
			if (savedFile.exists()) {
				FileUtils.removeGpxFile(app, savedFile);
			}
		});
		onActivity(activity -> {
			Fragment saveSheet = activity.getSupportFragmentManager().findFragmentByTag(SaveAsNewTrackBottomSheetDialogFragment.TAG);
			assertTrue("Save in the exit sheet did not open the save sheet", saveSheet instanceof DialogFragment);
			((DialogFragment) saveSheet).dismiss();
			activity.getFragmentsHelper().getMeasurementToolFragment().onSaveAsNewTrack("", "track_menu_exit_save_test", false, false);
		});
		assertTrue("The save did not close Plan route", waitUntil(() -> fromActivity(a -> a.getFragmentsHelper().getMeasurementToolFragment() == null), 10_000));
		awaitTrackMenuSettled();
		onTrackMenu(fragment -> assertFalse("The save chosen in the exit sheet did not show the hidden track menu", fragment.isHidden()));
	}

	@Test
	public void testBackAfterPlanRouteDoneHidesTemporarilySelectedTrack() throws Throwable {
		openTrackMenuFromMap();
		onTrackMenu(fragment -> fragment.setTemporarySelected(true));
		openPlanRouteFromTrackMenu();
		String path = selectedGpxFile.getGpxFile().getPath();
		boolean doneShown = fromActivity(activity -> activity.findViewById(R.id.widget_top_bar_save).isShown());
		assumeTrue("Plan route shows its Done button in the top toolbar", doneShown);
		clickViewWithId(R.id.widget_top_bar_save);
		awaitTrackMenuSettled();
		onActivity(activity -> assertNull("Done did not close Plan route", activity.getFragmentsHelper().getMeasurementToolFragment()));
		onTrackMenu(fragment -> assertTrue("Done showed the hidden track menu", fragment.isHidden()));
		pressBackAndSettle();
		assertBackClosesTrackMenuAndHidesTrack(path);
	}

	@Test
	public void testBackInPlanRouteAfterGpsFilterClosesPlanRoute() throws Throwable {
		openTrackMenuFromMap();
		openPlanRouteFromTrackMenu();
		onActivitySettled(activity -> activity.getFragmentsHelper().getMeasurementToolFragment().gpsFilterOnClick());
		pressBackAndSettle();
		onActivity(activity -> {
			assertNull("Back did not close GPS filter", activity.getSupportFragmentManager().findFragmentByTag(GpsFilterFragment.TAG));
			assertNotNull("Back from GPS filter closed Plan route", activity.getFragmentsHelper().getMeasurementToolFragment());
		});
		pressBackUntilPlanRouteClosed("Back in Plan route after GPS filter did not close Plan route");
	}

	private void assertPlanRouteTrackInsideMapPart(boolean panelOpen) {
		Rect part = fromActivity(activity -> {
			View fragmentView = activity.getFragmentsHelper().getMeasurementToolFragment().requireView();
			boolean portrait = AndroidUiHelper.isOrientationPortrait(activity);
			View panel = portrait ? fragmentView.findViewById(R.id.cards_container) : activity.findViewById(R.id.left_side_menu);
			if (panelOpen) {
				assertTrue("The points panel is not open", panel != null && panel.isShown());
			}
			return getMapPartBeside(fragmentView.findViewById(R.id.main_content), panelOpen && !portrait ? panel : null, activity.findViewById(R.id.widget_top_bar));
		});
		assertTrackInsideMapPart(part, "the Plan route panels", 2);
	}

	private void openGpsFilter(@NonNull MapActivity activity) {
		GpsFilterFragment.showInstance(activity.getSupportFragmentManager(), selectedGpxFile, activity.getFragmentsHelper().getTrackMenuFragment());
	}

	private void openAppearance(@NonNull MapActivity activity) {
		TrackAppearanceFragment.showInstance(activity, selectedGpxFile, activity.getFragmentsHelper().getTrackMenuFragment());
	}

	@Test
	public void testBackAfterAnalyzeOnMapClosedReturnsToSearch() throws Throwable {
		assertNotNull(selectedGpxFile);
		String path = selectedGpxFile.getGpxFile().getPath();
		onActivitySettled(activity -> TrackMenuFragment.showInstance(activity, path, false, false, null, QuickSearchDialogFragment.TAG, null));
		restoreLater(() -> onActivity(activity -> activity.getFragmentsHelper().closeQuickSearch()));
		openAnalyzeOnMapFromOptions();
		clickViewWithId(isPortrait() ? R.id.widget_top_bar_close_button : R.id.top_bar_close_button);
		awaitTrackMenuSettled();
		onTrackMenu(fragment -> assertTrue("Closing Analyze on map showed the hidden track menu", fragment.isHidden()));
		pressBackUntilClosed("Back did not close the track menu", activity -> activity.getSupportFragmentManager().findFragmentByTag(TrackMenuFragment.TAG) != null);
		onActivity(activity -> {
			QuickSearchDialogFragment search = activity.getFragmentsHelper().getQuickSearchDialogFragment();
			assertTrue("Back did not return to the search", search != null && !search.isSearchHidden());
		});
	}

	@Test
	public void testBackAfterRotationReturnsFromAnalyzeOnMapToTrackMenu() throws Throwable {
		openTrackMenuFromMap();
		openAnalyzeOnMapFromOptions();
		rotateQuarterTurn();
		awaitTrackMenuSettled();
		pressBackAndSettle();
		assertNull("Back did not close Analyze on map", findFragment(TrackDetailsMenuFragment.TAG));
		onTrackMenu(fragment -> assertFalse("Analyze on map closed without showing the track menu", fragment.isHidden()));
	}

	private void openAnalyzeOnMapFromOptions() throws Throwable {
		clickTrackMenuTab(R.id.action_options);
		Espresso.onView(ViewMatchers.withText(R.string.analyze_on_map)).perform(ViewActions.scrollTo(), ViewActions.click());
		awaitTrackMenuSettled();
		assertNotNull("Analyze on map is not open", findFragment(TrackDetailsMenuFragment.TAG));
		onTrackMenu(fragment -> assertTrue("The track menu is not hidden under Analyze on map", fragment.isHidden()));
	}

	private void openPlanRoute(@NonNull MapActivity activity) {
		activity.getFragmentsHelper().getTrackMenuFragment().dismiss();
		MeasurementToolFragment.showInstance(activity.getSupportFragmentManager(), selectedGpxFile.getGpxFile().getPath());
	}

	private void openAnalyze(@NonNull MapActivity activity) {
		TrackMenuFragment menu = activity.getFragmentsHelper().getTrackMenuFragment();
		OptionsCard optionsCard = new OptionsCard(activity, menu.getDisplayHelper(), selectedGpxFile);
		menu.onCardButtonPressed(optionsCard, OptionsCard.ANALYZE_ON_MAP_BUTTON_INDEX);
	}

	private void assertSyncButtonOnScreen(@NonNull Consumer<MapActivity> open, boolean syncOnOpen, boolean checkOpenFit) throws Throwable {
		openTrackMenu();
		onActivitySettled(open);
		assertEquals("The sync button state on the opened screen", syncOnOpen, isTopSyncButtonSelected());
		assertSyncButtonAboveSystemBars();
		if (checkOpenFit) {
			assertTrackFitted("when the screen opens", true);
		}
		float height = getMapView().getRotatedTileBox().getPixHeight();
		dragVisibleMapUntilMoved(height * 0.1f);
		assertFalse("A manual move has to turn the sync off", isTopSyncButtonSelected());
		zoomIntoTrack();
		tapSyncButton();
		assertTrue("The sync button has to be selected after a tap", isTopSyncButtonSelected());
		float zoomFitted = getMapView().getZoom();
		assertTrue("The tap has to fit the whole track, zoom " + zoomFitted, zoomFitted < ZOOM_INTO_TRACK);
		RectF fitted = assertTrackFitted("after the tap", checkOpenFit);
		dragVisibleMapUntilMoved(height * 0.1f);
		assertFalse("A manual move has to turn the sync off", isTopSyncButtonSelected());
		tapSyncButton();
		RectF fittedAgain = getRectPx(selectedGpxFile.getGpxFile().getRect());
		assertEquals("Zoom after the second tap", zoomFitted, getMapView().getZoom(), 0.5f);
		assertEquals("Track top after the second tap", fitted.top, fittedAgain.top, 40f);
		assertEquals("Track bottom after the second tap", fitted.bottom, fittedAgain.bottom, 40f);
	}

	private RectF assertTrackFitted(@NonNull String when, boolean besideInLandscape) {
		RectF track = getRectPx(selectedGpxFile.getGpxFile().getRect());
		if (isPortrait()) {
			assertTrue("The track " + track + " has to be above the panel " + when, track.top >= 0 && track.bottom <= getMapView().getRotatedTileBox().getPixHeight() * 0.62f);
		} else if (besideInLandscape) {
			int panelWidth = getTopPanelWidth();
			int mapWidth = getMapView().getRotatedTileBox().getPixWidth();
			float left = isLayoutRtl() ? 0 : panelWidth - 2;
			float right = isLayoutRtl() ? mapWidth - panelWidth + 2 : mapWidth;
			assertTrue("The track " + track + " has to be beside the panel of width " + panelWidth + " " + when, track.left >= left && track.right <= right);
		}
		return track;
	}

	private void assertSyncButtonAboveSystemBars() {
		onActivity(activity -> {
			View button = getTopSyncButton(activity);
			WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(button);
			int bottomInset = insets != null ? insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom : 0;
			int freeBottom = activity.getWindow().getDecorView().getHeight() - bottomInset;
			Rect bounds = AndroidUtils.getViewBoundOnScreen(button);
			assertTrue("The sync button " + bounds.toShortString() + " is under the system bars from " + freeBottom + " px", bounds.bottom <= freeBottom);
		});
	}

	private TrackMapSync getTrackMapSync() {
		return app.getMapViewTrackingUtilities().getTrackMapSync();
	}

	private boolean isTopSyncButtonSelected() {
		return fromActivity(activity -> getTopSyncButton(activity).isSelected());
	}

	private static View getTopSyncButton(@NonNull MapActivity activity) {
		List<Fragment> fragments = activity.getSupportFragmentManager().getFragments();
		for (int i = fragments.size() - 1; i >= 0; i--) {
			View root = fragments.get(i).getView();
			View button = root != null ? root.findViewById(R.id.map_center_on_track) : null;
			if (button != null && button.isShown()) {
				return button;
			}
		}
		for (int containerId : new int[] {R.id.track_map_sync_button, R.id.measurement_buttons}) {
			View container = activity.findViewById(containerId);
			View button = container != null ? container.findViewById(R.id.map_center_on_track) : null;
			if (button != null && button.isShown()) {
				return button;
			}
		}
		throw new AssertionError("No sync button on screen");
	}

	private int getTopPanelWidth() {
		return fromActivity(activity -> {
			List<Fragment> fragments = activity.getSupportFragmentManager().getFragments();
			for (int i = fragments.size() - 1; i >= 0; i--) {
				Fragment fragment = fragments.get(i);
				int width = !fragment.isVisible() ? 0 : fragment instanceof ContextMenuFragment menu ? menu.getWidth()
						: fragment instanceof TrackDetailsMenuFragment details ? details.getWidth() : 0;
				if (width != 0) {
					return width;
				}
			}
			return 0;
		});
	}

	private int countShownSyncButtons() {
		return fromActivity(activity -> countShownViews(activity.getWindow().getDecorView(), view -> view.getId() == R.id.map_center_on_track));
	}

	private void zoomIntoTrack() {
		KQuadRect rect = selectedGpxFile.getGpxFile().getRect();
		onActivity(activity -> {
			OsmandMapTileView mapView = activity.getMapView();
			mapView.setIntZoom(ZOOM_INTO_TRACK);
			mapView.setLatLon(rect.centerY(), rect.centerX());
			mapView.refreshMap();
		});
		awaitTrackMenuSettled();
	}

	private void assertTrackFittedAboveMenu(int state) {
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		KQuadRect rect = selectedGpxFile.getGpxFile().getRect();
		RectF track = getRectPx(rect);
		float height = tileBox.getPixHeight();
		assertEquals("After moving the menu to state " + state + " the track is at " + track, getMapRatio().y, track.centerY() / height, TRACK_CENTER_TOLERANCE);
		assertRectFittedAboveMenu("After moving the menu to state " + state, rect);
	}

	@Test
	public void testTallTrackFittedAboveOverviewMenuWhenOpenedAndOnSyncTap() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		GpxFile gpxFile = createTallTrack();
		openTrackMenu(selectTallTrack(gpxFile));
		assertRectFittedAboveMenu("Tall track when the menu opens", gpxFile.getRect());
		dragMap(0.2f, 0.3f);
		assertFalse("A manual move has to turn the sync off", isTopSyncButtonSelected());
		tapSyncButton();
		assertRectFittedAboveMenu("Tall track after the sync button tap", gpxFile.getRect());
	}

	private void assertRectFittedAboveMenu(@NonNull String message, @NonNull KQuadRect rect) {
		RectF track = getRectPx(rect);
		float menuTop = getMenuTopRatio() * getMapView().getRotatedTileBox().getPixHeight();
		assertTrue(message + ": the track is at " + track.top + ".." + track.bottom + " px, the menu at " + menuTop, track.top >= 0 && track.bottom <= menuTop);
	}

	/**
	 * A point picked on the Track tab chart has to be shown in the map part above the menu. The track is taller
	 * than that part, and neither tapping the track nor opening the tab fits it.
	 */
	@Test
	public void testChartPointShownAboveMenu() throws Throwable {
		assumeTrue("The menu covers the lower part of the map only in portrait", isPortrait());
		GpxFile gpxFile = createTallTrack();
		SelectedGpxFile tallTrack = selectTallTrack(gpxFile);
		List<WptPt> points = gpxFile.getTracks().get(0).getSegments().get(0).getPoints();
		KQuadRect rect = gpxFile.getRect();
		onActivitySettled(activity -> activity.getMapView().fitRectToMap(rect.getLeft(), rect.getRight(), rect.getTop(), rect.getBottom(), 0, 0, 0));
		onActivitySettled(activity -> TrackMenuFragment.showInstance(activity, tallTrack, new SelectedGpxPoint(tallTrack, points.get(0))));
		LatLon target = getMapTarget();

		clickTrackMenuTab(R.id.action_track);
		onTrackMenu(fragment -> assertEquals("Menu state", MenuState.HALF_SCREEN, fragment.getCurrentMenuState()));
		assertMapAt(target, 1, "Opening the Track tab has to keep the track centered");
		onMenuSettled(fragment -> getTrackMapSync().turnOn());
		onActivitySettled(activity -> activity.getMapView().setIntZoom(ZOOM_INTO_TRACK));
		boolean chartShown = fromTrackMenu(fragment -> findChart(fragment.requireView()) != null);
		assumeTrue("The Track tab list creates the chart only when it fits into the half screen menu", chartShown);
		WptPt start = points.get(0);
		WptPt end = points.get(points.size() - 1);
		assertChartPointShownAboveMenu("Chart end tapped", chart -> tapChart(chart, true), end);
		assertChartPointShownAboveMenu("Chart start tapped", chart -> tapChart(chart, false), start);
		assertChartPointShownAboveMenu("Chart dragged to its end", TrackMenuMapCenterTest::dragChartToEnd, end);
		assertPointPickedTwiceShownAboveMenu(gpxFile.getTracks().get(0).getSegments().get(0), points);
	}

	private void assertChartPointShownAboveMenu(@NonNull String gesture, @NonNull Consumer<Chart<?>> pick, @NonNull WptPt point) {
		float zoom = getZoom();
		onMenuSettled(fragment -> pick.accept(findChart(fragment.requireView())));
		assertPointShownAboveMenu(gesture, point);
		assertEquals("Picking a chart point must not change the zoom", zoom, getZoom(), 0.01f);
	}

	private void assertPointShownAboveMenu(@NonNull String message, @NonNull WptPt point) {
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		float x = tileBox.getPixXFromLatLon(point.getLat(), point.getLon());
		float y = tileBox.getPixYFromLatLon(point.getLat(), point.getLon());
		float menuTop = getMenuTopRatio() * tileBox.getPixHeight();
		assertTrue(message + ": the point is at " + x + ", " + y + " px, the menu at " + menuTop, x >= 0 && x <= tileBox.getPixWidth() && y >= 0 && y <= menuTop);
	}

	/**
	 * A tap on the chart reports the tapped point twice, a few milliseconds apart, the second time while the map is
	 * already moving to it. With Version 1 of the map rendering engine the running animation could overwrite or shift
	 * the second report, so the map stayed where it was or went past the point. Picks the ends of the track in turn,
	 * the reports 0 to 4 ms apart.
	 */
	private void assertPointPickedTwiceShownAboveMenu(@NonNull TrkSegment segment, @NonNull List<WptPt> points) {
		OsmandMapTileView mapView = getMapView();
		for (int i = 0; i < PICKED_TWICE_COUNT; i++) {
			WptPt point = points.get(i % 2 == 0 ? points.size() - 1 : 0);
			long gapNanos = i % 40 * 100_000L;
			onTrackMenu(fragment -> {
				fragment.onChartPointSelected(segment, point.getLat(), point.getLon());
				long start = System.nanoTime();
				while (System.nanoTime() - start < gapNanos) {
					// busy wait: the gap is shorter than the sleep granularity
				}
				fragment.onChartPointSelected(segment, point.getLat(), point.getLon());
			});
			waitUntil(() -> mapView.getAnimatedDraggingThread().isAnimating(), 100);
			waitUntil(() -> !mapView.getAnimatedDraggingThread().isAnimating(), 2500);
			assertPointShownAboveMenu("Picked twice " + gapNanos / 1000 + " us apart, pick " + i, point);
		}
	}

	private SelectedGpxFile selectTallTrack(@NonNull GpxFile gpxFile) {
		File file = new File(ImportHelper.getGpxDestinationDir(app, true), TALL_GPX_NAME);
		assertNull(SharedUtil.writeGpxFile(file, gpxFile));
		gpxFile.setPath(file.getAbsolutePath());
		SelectedGpxFile track = app.getSelectedGpxHelper().selectGpxFile(gpxFile, GpxSelectionParams.getDefaultSelectionParams());
		restoreLater(() -> {
			app.getSelectedGpxHelper().selectGpxFile(gpxFile, GpxSelectionParams.newInstance().hideFromMap());
			file.delete();
		});
		return track;
	}

	private GpxFile selectTallTrackAsCurrent() {
		GpxFile gpxFile = createTallTrack();
		SelectedGpxFile defaultTrack = selectedGpxFile;
		selectedGpxFile = selectTallTrack(gpxFile);
		restoreLater(() -> selectedGpxFile = defaultTrack);
		return gpxFile;
	}

	/**
	 * A north-south zigzag of about 1.0 x 0.4 km, taller than the map part above the half screen menu, with
	 * altitude: the Track tab shows its chart only for a track with altitude or speed.
	 */
	@NonNull
	private static GpxFile createTallTrack() {
		TrkSegment segment = new TrkSegment();
		for (int i = 0; i < 21; i++) {
			WptPt point = new WptPt(50.1855 + 0.00045 * i, i % 2 == 0 ? 18.437 : 18.443);
			point.setEle(200 + 20 * Math.sin(i));
			segment.getPoints().add(point);
		}
		Track track = new Track();
		track.getSegments().add(segment);
		GpxFile gpxFile = new GpxFile((String) null);
		gpxFile.getTracks().add(track);
		return gpxFile;
	}

	/**
	 * Sends a tap at the first or the last value of the chart to the chart view, as a finger would. The chart may
	 * be below the part of the menu that is on the screen, so the events go to the view directly.
	 */
	private static void tapChart(@Nullable Chart<?> chart, boolean chartEnd) {
		assertNotNull("The Track tab shows no chart", chart);
		ViewPortHandler handler = chart.getViewPortHandler();
		float x = chartEnd ? handler.contentRight() - 1 : handler.contentLeft() + 1;
		float y = handler.getContentCenter().y;
		long downTime = SystemClock.uptimeMillis();
		for (int action : new int[] {MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
			MotionEvent event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, x, y, 0);
			chart.dispatchTouchEvent(event);
			event.recycle();
		}
	}

	/**
	 * Drags a finger along the chart from its first value to its last, as the user moves the slider. Like the tap,
	 * the events go to the chart view directly.
	 */
	private static void dragChartToEnd(@Nullable Chart<?> chart) {
		assertNotNull("The Track tab shows no chart", chart);
		ViewPortHandler handler = chart.getViewPortHandler();
		float left = handler.contentLeft() + 1;
		float right = handler.contentRight() - 1;
		float y = handler.getContentCenter().y;
		long downTime = SystemClock.uptimeMillis();
		int steps = 20;
		for (int i = 0; i <= steps + 1; i++) {
			int action = i == 0 ? MotionEvent.ACTION_DOWN : i <= steps ? MotionEvent.ACTION_MOVE : MotionEvent.ACTION_UP;
			float x = left + (right - left) * Math.min(i, steps) / steps;
			MotionEvent event = MotionEvent.obtain(downTime, downTime + i * 16L, action, x, y, 0);
			chart.dispatchTouchEvent(event);
			event.recycle();
		}
	}

	@Nullable
	private static Chart<?> findChart(@NonNull View view) {
		return (Chart<?>) findView(view, candidate -> candidate instanceof Chart<?> chart && candidate.getId() == R.id.chart && !chart.isEmpty() && candidate.getWidth() > 0);
	}

	@NonNull
	private LatLon getMapTarget() {
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		return new LatLon(tileBox.getLatitude(), tileBox.getLongitude());
	}

	private void assertMapAt(@NonNull LatLon expected, double toleranceM, @NonNull String message) {
		assertTrue(message + ", it is at " + getMapTarget() + ", expected " + expected, MapUtils.getDistance(expected, getMapTarget()) < toleranceM);
	}

	private float getZoom() {
		RotatedTileBox tileBox = getMapView().getRotatedTileBox();
		return (float) (tileBox.getZoom() + tileBox.getZoomFloatPart());
	}

	private int countShownMapButtons(@NonNull Class<? extends MapButton> buttonClass) {
		return fromActivity(activity -> countShownViews(activity.getWindow().getDecorView(), buttonClass::isInstance));
	}

	private int countShownMainMapButtons(@NonNull Class<? extends MapButton> buttonClass) {
		return fromActivity(activity -> countShownViews(activity.findViewById(R.id.map_hud_layout), buttonClass::isInstance));
	}

	private static int countShownViews(@NonNull View view, @NonNull Predicate<View> match) {
		int count = match.test(view) && view.isShown() ? 1 : 0;
		if (view instanceof ViewGroup group) {
			for (int i = 0; i < group.getChildCount(); i++) {
				count += countShownViews(group.getChildAt(i), match);
			}
		}
		return count;
	}

	private void onTrackMenu(@NonNull Consumer<TrackMenuFragment> action) {
		fromTrackMenu(fragment -> {
			action.accept(fragment);
			return null;
		});
	}

	private void assertMapCenteredAboveMenu(float menuTopRatio) {
		assertEquals("Map center is not centered in the visible part of the map", menuTopRatio / 2, getMapRatio().y, RATIO_TOLERANCE);
	}

	@NonNull
	private PointF getMapRatio() {
		return getDisplayPositionManager().getMapRatio();
	}

	@NonNull
	private MapDisplayPositionManager getDisplayPositionManager() {
		return app.getMapViewTrackingUtilities().getMapDisplayPositionManager();
	}

	private float getMenuTopRatio() {
		OsmandMapTileView mapView = getMapView();
		RotatedTileBox tileBox = mapView.getRotatedTileBox();
		View mapViewContainer = mapView.getView();
		assertNotNull(mapViewContainer);

		View menuView = getTrackMenuView();
		assertNotNull("Track menu is not shown", menuView);

		Rect menuRect = AndroidUtils.getViewBoundOnScreen(menuView);
		int mapTop = AndroidUtils.getLocationOnScreen(mapViewContainer)[1];
		return (menuRect.top - mapTop) / (float) tileBox.getPixHeight();
	}

	@Nullable
	private View getTrackMenuView() {
		Fragment fragment = findFragment(TrackMenuFragment.TAG);
		View view = fragment != null ? fragment.getView() : null;
		return view != null ? view.findViewById(R.id.main_view) : null;
	}

	private void awaitTrackMenuSettled() {
		TrackMenuSettledIdlingResource idlingResource = new TrackMenuSettledIdlingResource(app);
		registerIdlingResources(idlingResource);
		try {
			Espresso.onIdle();
		} finally {
			// after a timeout it would go on checking the activity, which the end of the test destroys
			idlingResource.stop();
			unregisterIdlingResources(idlingResource);
		}
	}

	private boolean areScreensReady() {
		MapActivity activity = getMapView().getMapActivity();
		return activity != null && (activity.getSupportFragmentManager().isStateSaved()
				|| activity.getSupportFragmentManager().getFragments().stream().noneMatch(fragment -> {
			View view = fragment.getView();
			return fragment.isRemoving() || view != null && !fragment.isHidden() && (!view.isLaidOut() || view.isLayoutRequested());
		}));
	}

	private void importAndSelectGpx() {
		try {
			ResourcesImporter.importGpxAssets(app, Collections.singletonList(SELECTED_GPX_NAME), new SaveImportedGpxListener() {
				@Override
				public void onGpxSaved(@Nullable String error, @NotNull GpxFile gpxFile) {
					if (Algorithms.isEmpty(error)) {
						File file = new File(ImportHelper.getGpxDestinationDir(app, true), SELECTED_GPX_NAME);
						gpxFile.setPath(file.getAbsolutePath());
						selectedGpxFile = app.getSelectedGpxHelper()
								.selectGpxFile(gpxFile, GpxSelectionParams.getDefaultSelectionParams());
					}
				}
			});
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	/**
	 * Waits until the track menu and the map stop moving, so that the checked map ratio is the settled one.
	 */
	private class TrackMenuSettledIdlingResource extends BaseIdlingResource {

		private static final int CHECK_INTERVAL_MS = 100;
		private static final int STABLE_CHECKS_COUNT = 3;

		private int stableChecks;
		private int lastMenuTop = Integer.MIN_VALUE;
		private volatile boolean stopped;

		public TrackMenuSettledIdlingResource(@NonNull OsmandApplication app) {
			super(app);
			scheduleCheck();
		}

		@Override
		public boolean isIdleNow() {
			return stableChecks >= STABLE_CHECKS_COUNT;
		}

		private void stop() {
			stopped = true;
		}

		private void scheduleCheck() {
			new Handler(Looper.getMainLooper()).postDelayed(() -> {
				if (stopped) {
					return;
				}
				View menuView = getTrackMenuView();
				int menuTop = menuView != null ? AndroidUtils.getViewBoundOnScreen(menuView).top : Integer.MIN_VALUE;
				if (menuTop == lastMenuTop && !getMapView().getAnimatedDraggingThread().isAnimating()
						&& areScreensReady()) {
					stableChecks++;
				} else {
					stableChecks = 0;
					lastMenuTop = menuTop;
				}
				if (isIdleNow()) {
					notifyIdleTransition();
				} else {
					scheduleCheck();
				}
			}, CHECK_INTERVAL_MS);
		}
	}
}
