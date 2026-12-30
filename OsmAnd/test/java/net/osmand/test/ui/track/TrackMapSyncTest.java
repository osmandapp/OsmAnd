package net.osmand.test.ui.track;

import static net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.test.ext.junit.rules.ActivityScenarioRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import net.osmand.data.QuadRect;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.MapViewTrackingUtilities;
import net.osmand.plus.helpers.MapDisplayPositionManager;
import net.osmand.plus.track.TrackMapSync;
import net.osmand.plus.track.TrackMapSyncClient;
import net.osmand.plus.track.TrackMapSyncStart;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.AnimateDraggingMapThread;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.mapwidgets.TopToolbarController.TopToolbarControllerType;
import net.osmand.shared.data.KQuadRect;
import net.osmand.test.common.AndroidTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import kotlin.Unit;
import kotlin.jvm.functions.Function1;

@LargeTest
@RunWith(AndroidJUnit4.class)
public class TrackMapSyncTest extends AndroidTest {

	private static final long TIMEOUT_MS = 3_000;
	private static final long POLL_INTERVAL_MS = 10;
	private static final double SHIFT_PART = 0.5;
	private static final double SIZE_PART = 0.25;

	private static class FakeClient implements TrackMapSyncClient {

		@Nullable
		private KQuadRect target;
		@Nullable
		private List<Rect> coveredRects;

		FakeClient(@Nullable KQuadRect target) {
			this.target = target;
		}

		@Override
		public boolean isAreaKnown() {
			return coveredRects != null;
		}

		@Override
		public KQuadRect getMapSyncTarget() {
			return target;
		}

		@Override
		public void onSyncRequested() {
		}

		@Override
		public List<Rect> getCoveredScreenRects() {
			return coveredRects != null ? coveredRects : Collections.emptyList();
		}
	}

	private static class RecordingClient extends FakeClient {

		private final String name;
		private final List<String> events;

		RecordingClient(@Nullable KQuadRect target, @NonNull String name, @NonNull List<String> events) {
			super(target);
			this.name = name;
			this.events = events;
		}

		@Override
		public KQuadRect getMapSyncTarget() {
			events.add(name + " target read");
			return super.getMapSyncTarget();
		}

		@Override
		public void onSyncRequested() {
			events.add(name + " sync requested");
		}
	}

	@Rule
	public ActivityScenarioRule<MapActivity> scenarioRule = new ActivityScenarioRule<>(MapActivity.class);

	private OsmandMapTileView mapView;
	private MapViewTrackingUtilities tracking;
	private TrackMapSync mapSync;
	private boolean reportedInSync;
	private final Function1<Boolean, Unit> stateListener = inSync -> {
		reportedInSync = inSync;
		return Unit.INSTANCE;
	};
	private FakeClient client;
	private FakeClient far;
	private FakeClient above;
	private final List<FakeClient> openedClients = new ArrayList<>();
	private boolean mapLinkedBefore;
	private boolean noAnimationsBefore;
	private boolean suggestMapBefore;
	private double latitudeBefore;
	private double longitudeBefore;
	private int zoomBefore;
	private double latitudeSpan;
	private double longitudeSpan;

	@Before
	@Override
	public void setup() {
		super.setup();
		skipAppStartDialogs(app);
		mapView = app.getOsmandMap().getMapView();
		tracking = app.getMapViewTrackingUtilities();
		mapLinkedBefore = tracking.isMapLinkedToLocation();
		mapSync = tracking.getTrackMapSync();
		noAnimationsBefore = settings.DO_NOT_USE_ANIMATIONS.get();
		suggestMapBefore = settings.SHOW_SUGGEST_MAP_DIALOG.get();
		settings.SHOW_SUGGEST_MAP_DIALOG.set(false);
		scenarioRule.getScenario().onActivity(activity -> activity.hideTopToolbar(TopToolbarControllerType.SUGGEST_MAP));
		latitudeBefore = mapView.getLatitude();
		longitudeBefore = mapView.getLongitude();
		zoomBefore = mapView.getZoom();
		QuadRect bounds = mapView.getRotatedTileBox().getLatLonBounds();
		latitudeSpan = bounds.top - bounds.bottom;
		longitudeSpan = bounds.right - bounds.left;
		far = createClient(-SHIFT_PART);
		above = createClient(SHIFT_PART);
		settle(() -> {
			tracking.setMapLinkedToLocation(false);
			client = createClient(SHIFT_PART);
			mapSync.addStateListener(stateListener);
		});
	}

	@After
	public void restoreMap() {
		settle(() -> {
			mapSync.removeStateListener(stateListener);
			for (int i = openedClients.size() - 1; i >= 0; i--) {
				mapSync.close(openedClients.get(i));
			}
			openedClients.clear();
			mapView.getAnimatedDraggingThread().stopAnimatingSync();
			mapView.setLatLon(latitudeBefore, longitudeBefore);
			mapView.setIntZoom(zoomBefore);
			tracking.setMapLinkedToLocation(mapLinkedBefore);
			mapSync.onExplicitMapMove();
		});
		settings.DO_NOT_USE_ANIMATIONS.set(noAnimationsBefore);
		settings.SHOW_SUGGEST_MAP_DIALOG.set(suggestMapBefore);
	}

	@Test
	public void syncStartFitsTargetOnce() {
		openInSync(far);
		runOnMain(() -> mapView.setLatLon(latitudeBefore, longitudeBefore));
		settle(() -> mapSync.onVisibleAreaChanged(far));
		assertAtStart();
	}

	@Test
	public void targetOnPrimeMeridianIsFitted() {
		double halfHeight = latitudeSpan * SIZE_PART / 2;
		openInSync(new FakeClient(new KQuadRect(0, latitudeBefore + halfHeight, 0, latitudeBefore - halfHeight)));
	}

	@Test
	public void pendingPositionFitsOnceAreaIsKnown() {
		settle(() -> openPending(far));
		assertAtStart();
		settle(() -> reportVisibleArea(far));
		assertFalse(mapSync.isInSync());
		assertCenterInside(far);
	}

	@Test
	public void targetChangeWithoutSyncKeepsMap() {
		settle(() -> {
			openClient(far, TrackMapSyncStart.OFF);
			mapSync.onTargetChanged(far);
		});
		assertFalse(mapSync.isInSync());
		assertAtStart();
	}

	@Test
	public void pendingPositionOfHiddenTopScreenFitsOnce() {
		settle(() -> {
			openPending(far);
			mapSync.setShown(far, false);
			mapSync.setShown(client, false);
			reportVisibleArea(far);
		});
		assertFalse(mapSync.isInSync());
		assertCenterInside(far);
		settle(() -> {
			mapView.setLatLon(latitudeBefore, longitudeBefore);
			reportVisibleArea(far);
		});
		assertAtStart();
	}

	@Test
	public void manualOrExplicitMoveCancelsPendingPosition() {
		for (Runnable move : new Runnable[] {mapView::notifyManualMapMove, mapSync::onExplicitMapMove}) {
			settle(() -> {
				openPending(far);
				move.run();
				reportVisibleArea(far);
			});
			assertAtStart();
		}
	}

	@Test
	public void manualMoveInvalidatesSavedSyncWithoutUnderlyingClient() {
		settle(this::openStacked);
		assertFalse(mapSync.isInSync());
		settle(() -> {
			mapView.notifyManualMapMove();
			closeAbove();
		});
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void explicitMoveTurnsSyncOffAndKeepsSavedSync() {
		settle(this::openStacked);
		assertFalse(mapSync.isInSync());
		settle(() -> mapSync.turnOn(above));
		assertTrue(mapSync.isInSync());
		runOnMain(() -> mapSync.onExplicitMapMove());
		assertFalse(mapSync.isInSync());
		settle(this::closeAbove);
		assertTrue(mapSync.isInSync());
	}

	@Test
	public void syncStartOverOpenScreenStartsSync() {
		settle(() -> {
			openClient(client, TrackMapSyncStart.OFF);
			openClient(far, TrackMapSyncStart.SYNC);
		});
		assertTrue(mapSync.isInSync());
		assertCenterInside(far);
		settle(() -> mapSync.close(far));
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void missingTargetTurnsSyncOffAndKeepsMapWhenTargetReturns() {
		FakeClient emptied = createClient(-SHIFT_PART);
		KQuadRect target = emptied.target;
		openInSync(emptied);
		assertTrue(reportedInSync);
		assertTrue(hasTarget(emptied));
		settle(() -> {
			emptied.target = null;
			mapSync.onTargetChanged(emptied);
		});
		assertFalse(mapSync.isInSync());
		assertFalse(reportedInSync);
		assertFalse(hasTarget(emptied));
		settle(() -> {
			mapView.setLatLon(latitudeBefore, longitudeBefore);
			mapView.setIntZoom(zoomBefore);
		});
		settle(() -> mapSync.turnOn(emptied));
		assertFalse(mapSync.isInSync());
		assertAtStart();
		assertEquals(zoomBefore, mapView.getZoom());
		settle(() -> {
			emptied.target = target;
			mapSync.onTargetChanged(emptied);
		});
		assertTrue(hasTarget(emptied));
		assertFalse(mapSync.isInSync());
		assertAtStart();
		assertEquals(zoomBefore, mapView.getZoom());
	}

	@Test
	public void syncStartWhileLinkedToLocationStartsOff() {
		settle(() -> {
			tracking.setMapLinkedToLocation(true);
			openClient(far, TrackMapSyncStart.SYNC);
		});
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void hidingFittedScreenRefitsWhenShownAgain() {
		settle(() -> {
			mapSync.setShown(client, false);
			openClient(far, TrackMapSyncStart.SYNC);
		});
		assertTrue(mapSync.isInSync());
		assertCenterInside(far);
		settle(() -> {
			mapSync.setShown(far, false);
			mapView.setLatLon(latitudeBefore, longitudeBefore);
		});
		settle(() -> mapSync.setShown(far, true));
		assertTrue(mapSync.isInSync());
		assertCenterInside(far);
	}

	@Test
	public void chartFollowOnlyForActiveScreenInSync() {
		FakeClient withoutTarget = new FakeClient(null);
		settle(() -> openClient(far, TrackMapSyncStart.SYNC));
		assertTrue(mapSync.isInSync());
		assertTrue(canFollowChart(far));
		assertFalse(canFollowChart(client));
		runOnMain(() -> mapSync.onExplicitMapMove());
		assertFalse(canFollowChart(far));
		settle(() -> {
			mapSync.turnOn(far);
			openClient(withoutTarget, TrackMapSyncStart.SYNC);
		});
		assertTrue(mapSync.isInSync());
		assertFalse(canFollowChart(withoutTarget));
		assertFalse(canFollowChart(far));
	}

	@Test
	public void fitAfterAreaChangeStartsFromShownMap() {
		openInSync(client);
		withMapAnimations(thread -> {
			try {
				runOnMain(() -> {
					RotatedTileBox before = mapView.getRotatedTileBox();
					coverLowerHalf();
					reportVisibleArea(client);

					RotatedTileBox after = mapView.getRotatedTileBox();
					assertNotEquals("The map center has to move with the visible area",
							before.getCenterPixelY(), after.getCenterPixelY());
					double latitude = client.target.centerY();
					double longitude = client.target.centerX();
					float startY = before.getPixYFromLatLon(latitude, longitude);
					float shownY = after.getPixYFromLatLon(latitude, longitude);
					float halfWay = Math.abs(after.getCenterPixelY() - before.getCenterPixelY()) / 2f;
					assertEquals("The shown map jumped before the fit animation", startY, shownY, halfWay);
				});
				assertFalse("The fit animation did not finish", waitWhile(thread::isAnimating));
				assertCenterInside(client);
			} finally {
				runOnMain(this::uncoverMap);
			}
		});
	}

	@Test
	public void targetChangeInSyncRefitsAfterMapMovedAway() {
		openInSync(far);
		settle(() -> mapView.setLatLon(latitudeBefore, longitudeBefore));
		assertAtStart();
		settle(() -> mapSync.onTargetChanged(far));
		assertTrue(mapSync.isInSync());
		assertCenterInside(far);
	}

	@Test
	public void manualMoveZoomOrLinkingToMyLocationTurnsSyncOff() {
		Runnable[] actions = {mapView::notifyManualMapMove, () -> mapView.changeZoomManually(1), () -> tracking.setMapLinkedToLocation(true)};
		for (Runnable action : actions) {
			turnSyncOn();
			runOnMain(action);
			assertFalse(mapSync.isInSync());
		}
	}

	@Test
	public void touchRightAfterMapMoveStartTurnsSyncOff() {
		turnSyncOn();
		withMapAnimations(thread -> {
			runOnMain(() -> {
				startMovingMap(thread);
				dispatchTouch(MotionEvent.ACTION_DOWN);
			});
			assertFalse(mapSync.isInSync());
		});
	}

	@Test
	public void touchAfterAnimationKeepsSync() {
		turnSyncOn();
		withMapAnimations(thread -> {
			runOnMain(() -> startMovingMap(thread));
			assertTrue("The map move animation did not start", thread.isAnimating());
			assertFalse("The map move animation did not finish", waitWhile(thread::isAnimating));
			runOnMain(() -> dispatchTouch(MotionEvent.ACTION_DOWN));
			assertTrue(mapSync.isInSync());
		});
	}

	@Test
	public void syncRequestTurnsSyncOnUnlinksFromMyLocationAndFits() {
		settle(() -> openClient(client, TrackMapSyncStart.OFF));
		runOnMain(() -> tracking.setMapLinkedToLocation(true));
		assertFalse(mapSync.isInSync());
		assertFalse(reportedInSync);
		settle(() -> mapSync.turnOn(client));
		assertTrue(mapSync.isInSync());
		assertTrue(reportedInSync);
		assertFalse(tracking.isMapLinkedToLocation());
		assertCenterInside(client);
	}

	@Test
	public void syncRequestNotifiesAllOpenClientsAndReadsOnlyShownTarget() {
		List<String> events = new ArrayList<>();
		FakeClient bottom = new RecordingClient(far.target, "bottom", events);
		FakeClient top = new RecordingClient(above.target, "top", events);
		settle(() -> {
			openClient(bottom, TrackMapSyncStart.OFF);
			openClient(top, TrackMapSyncStart.OFF);
			mapSync.setShown(bottom, false);
		});
		settle(() -> {
			events.clear();
			mapSync.turnOn(top);
			mapSync.onTargetChanged(bottom);
		});
		assertEquals(Arrays.asList("bottom sync requested", "top sync requested", "top target read"), events);
		settle(() -> {
			events.clear();
			mapSync.close(top);
			mapSync.setShown(bottom, true);
		});
		assertEquals(Collections.singletonList("bottom target read"), events);
	}

	@Test
	public void areaChangeFitsTrackGrownWithoutReport() {
		openInSync(client);
		try {
			settle(() -> {
				client.target = far.target;
				coverLowerHalf();
				reportVisibleArea(client);
			});
			assertCenterInside(client);
			settle(() -> {
				client.coveredRects = Collections.singletonList(AndroidUtils.getViewBoundOnScreen(mapView.getView()));
				reportVisibleArea(client);
				client.target = above.target;
				coverLowerHalf();
				reportVisibleArea(client);
			});
			assertCenterInside(client);
		} finally {
			runOnMain(this::uncoverMap);
		}
	}

	private void coverLowerHalf() {
		Rect covered = AndroidUtils.getViewBoundOnScreen(mapView.getView());
		covered.top = covered.centerY();
		client.coveredRects = Collections.singletonList(covered);
		MapDisplayPositionManager positionManager = tracking.getMapDisplayPositionManager();
		positionManager.registerCoveredScreenRectProvider(client);
		positionManager.updateMapDisplayPosition(true);
	}

	private void uncoverMap() {
		client.coveredRects = Collections.emptyList();
		MapDisplayPositionManager positionManager = tracking.getMapDisplayPositionManager();
		positionManager.unregisterCoveredScreenRectProvider(client);
		positionManager.updateMapDisplayPosition(true);
	}

	private void startMovingMap(@NonNull AnimateDraggingMapThread thread) {
		QuadRect bounds = mapView.getRotatedTileBox().getLatLonBounds();
		thread.startMoving(latitudeBefore + (bounds.top - bounds.bottom) * 0.25, longitudeBefore + (bounds.right - bounds.left) * 0.25, zoomBefore);
	}

	private void withMapAnimations(@NonNull Consumer<AnimateDraggingMapThread> test) {
		settings.DO_NOT_USE_ANIMATIONS.set(false);
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		boolean mapActivityEnabled = settings.MAP_ACTIVITY_ENABLED;
		settings.MAP_ACTIVITY_ENABLED = true;
		runOnMain(thread::toggleAnimations);
		try {
			test.accept(thread);
		} finally {
			settings.MAP_ACTIVITY_ENABLED = mapActivityEnabled;
			runOnMain(thread::toggleAnimations);
		}
	}

	private void assertAtStart() {
		assertEquals(latitudeBefore, mapView.getLatitude(), 1e-6);
		assertEquals(longitudeBefore, mapView.getLongitude(), 1e-6);
	}

	private boolean hasTarget(@NonNull FakeClient fakeClient) {
		boolean[] result = new boolean[1];
		runOnMain(() -> result[0] = mapSync.hasTarget(fakeClient));
		return result[0];
	}

	private boolean canFollowChart(@NonNull FakeClient fakeClient) {
		boolean[] result = new boolean[1];
		runOnMain(() -> result[0] = mapSync.canFollowChart(fakeClient));
		return result[0];
	}

	private void turnSyncOn() {
		settle(() -> {
			openClient(client, TrackMapSyncStart.OFF);
			mapSync.turnOn(client);
		});
		assertTrue(mapSync.isInSync());
	}

	private void openInSync(@NonNull FakeClient fakeClient) {
		settle(() -> openClient(fakeClient, TrackMapSyncStart.SYNC));
		assertTrue(mapSync.isInSync());
		assertCenterInside(fakeClient);
	}

	private void openClient(@NonNull FakeClient fakeClient, @NonNull TrackMapSyncStart start) {
		openedClients.add(fakeClient);
		mapSync.open(fakeClient, start);
		mapSync.setShown(fakeClient, true);
		reportVisibleArea(fakeClient);
	}

	private void reportVisibleArea(@NonNull FakeClient fakeClient) {
		if (fakeClient.coveredRects == null) {
			fakeClient.coveredRects = Collections.emptyList();
		}
		mapSync.onVisibleAreaChanged(fakeClient);
	}

	private void openPending(@NonNull FakeClient fakeClient) {
		openedClients.add(fakeClient);
		mapSync.open(fakeClient, TrackMapSyncStart.OFF);
		mapSync.setShown(fakeClient, true);
		mapSync.onTrackOpened(fakeClient);
	}

	private void openStacked() {
		openClient(far, TrackMapSyncStart.SYNC);
		openClient(above, TrackMapSyncStart.OFF);
		mapSync.setShown(far, false);
	}

	private void closeAbove() {
		mapSync.close(above);
		mapSync.setShown(far, true);
	}

	private FakeClient createClient(double shiftPart) {
		double latitude = latitudeBefore + latitudeSpan * shiftPart;
		double longitude = longitudeBefore + longitudeSpan * shiftPart;
		double halfHeight = latitudeSpan * SIZE_PART / 2;
		double halfWidth = longitudeSpan * SIZE_PART / 2;
		return new FakeClient(new KQuadRect(longitude - halfWidth, latitude + halfHeight, longitude + halfWidth, latitude - halfHeight));
	}

	private void assertCenterInside(@NonNull FakeClient fakeClient) {
		Rect area = tracking.getMapDisplayPositionManager().calculateVisibleMapRect();
		assertNotNull("The visible map rect is not known", area);
		scenarioRule.getScenario().onActivity(activity -> {
			View topBar = activity.findViewById(R.id.widget_top_bar);
			if (topBar != null && topBar.getVisibility() == View.VISIBLE) {
				int mapTop = AndroidUtils.getLocationOnScreen(mapView.getView())[1];
				area.top = Math.max(area.top, AndroidUtils.getViewBoundOnScreen(topBar).bottom - mapTop);
			}
		});
		RotatedTileBox tileBox = mapView.getRotatedTileBox();
		float x = tileBox.getPixXFromLatLon(fakeClient.target.centerY(), fakeClient.target.centerX());
		float y = tileBox.getPixYFromLatLon(fakeClient.target.centerY(), fakeClient.target.centerX());
		String message = "The target center is at " + x + ", " + y + " px, the visible map part is " + area;
		assertEquals(message, area.exactCenterX(), x, 20f);
		assertEquals(message, area.exactCenterY(), y, 20f);
	}

	private boolean waitWhile(@NonNull BooleanSupplier condition) {
		long deadline = SystemClock.uptimeMillis() + TIMEOUT_MS;
		while (condition.getAsBoolean() && SystemClock.uptimeMillis() < deadline) {
			SystemClock.sleep(POLL_INTERVAL_MS);
		}
		return condition.getAsBoolean();
	}

	private void settle(@NonNull Runnable runnable) {
		runOnMain(runnable);
		InstrumentationRegistry.getInstrumentation().waitForIdleSync();
		assertFalse("The map animation did not finish", waitWhile(mapView.getAnimatedDraggingThread()::isAnimating));
	}

	private void dispatchTouch(int action) {
		long time = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(time, time, action, 100f, 100f, 0);
		mapView.getAnimatedDraggingThread().onTouchEvent(event);
		event.recycle();
	}

	private void runOnMain(@NonNull Runnable runnable) {
		InstrumentationRegistry.getInstrumentation().runOnMainSync(runnable);
	}
}
