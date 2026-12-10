package net.osmand.test.ui.track;

import static net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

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
import net.osmand.plus.track.TrackMapSync;
import net.osmand.plus.track.TrackMapSyncClient;
import net.osmand.plus.track.TrackMapSyncStart;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.AnimateDraggingMapThread;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton;
import net.osmand.plus.views.mapwidgets.TopToolbarController.TopToolbarControllerType;
import net.osmand.shared.data.KQuadRect;
import net.osmand.test.common.AndroidTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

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

		FakeClient(@Nullable KQuadRect target) {
			this.target = target;
		}
		@Override
		public KQuadRect getMapSyncTarget() {
			return target;
		}
		@Override
		public List<Rect> getCoveredScreenRects() {
			return Collections.emptyList();
		}
	}

	@Rule
	public ActivityScenarioRule<MapActivity> scenarioRule = new ActivityScenarioRule<>(MapActivity.class);

	private OsmandMapTileView mapView;
	private MapViewTrackingUtilities tracking;
	private TrackMapSync mapSync;
	private TrackMapSyncButton button;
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
			button = new TrackMapSyncButton(app);
			button.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			client = createClient(SHIFT_PART);
			mapSync.bindButton(button, false);
		});
	}

	@After
	public void restoreMap() {
		settle(() -> {
			mapSync.unbindButton(button);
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
		settle(() -> mapSync.onVisibleAreaChanged(far));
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
			mapSync.onVisibleAreaChanged(far);
		});
		assertFalse(mapSync.isInSync());
		assertCenterInside(far);
		settle(() -> {
			mapView.setLatLon(latitudeBefore, longitudeBefore);
			mapSync.onVisibleAreaChanged(far);
		});
		assertAtStart();
	}

	@Test
	public void manualMoveCancelsPendingPosition() {
		assertMoveCancelsPendingPosition(mapView::notifyManualMapMove);
	}

	@Test
	public void explicitMoveCancelsPendingPosition() {
		assertMoveCancelsPendingPosition(mapSync::onExplicitMapMove);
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
		settle(() -> {
			openStacked();
			mapSync.turnOn();
		});
		assertTrue(mapSync.isInSync());
		runOnMain(() -> mapSync.onExplicitMapMove());
		assertFalse(mapSync.isInSync());
		settle(this::closeAbove);
		assertTrue(mapSync.isInSync());
	}

	@Test
	public void closingScreenRestoresSavedSyncOfScreenBelow() {
		settle(this::openStacked);
		assertFalse(mapSync.isInSync());
		settle(this::closeAbove);
		assertTrue(mapSync.isInSync());
	}

	@Test
	public void syncStartOverOpenScreenContinuesItsSync() {
		settle(() -> {
			openClient(client, TrackMapSyncStart.OFF);
			openClient(far, TrackMapSyncStart.SYNC);
		});
		assertFalse(mapSync.isInSync());
		assertAtStart();
	}

	@Test
	public void targetGoneTurnsSyncOff() {
		FakeClient emptied = createClient(-SHIFT_PART);
		openInSync(emptied);
		settle(() -> {
			emptied.target = null;
			mapSync.onTargetChanged(emptied);
		});
		assertFalse(mapSync.isInSync());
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
			mapSync.turnOn();
			openClient(withoutTarget, TrackMapSyncStart.SYNC);
		});
		assertTrue(mapSync.isInSync());
		assertFalse(canFollowChart(withoutTarget));
		assertFalse(canFollowChart(far));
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
	public void manualMapMoveTurnsSyncOff() {
		assertTurnsSyncOff(mapView::notifyManualMapMove);
	}

	@Test
	public void manualZoomTurnsSyncOff() {
		assertTurnsSyncOff(() -> mapView.changeZoomManually(1));
	}

	@Test
	public void linkingToMyLocationTurnsSyncOff() {
		assertTurnsSyncOff(() -> tracking.setMapLinkedToLocation(true));
	}

	@Test
	public void plainTouchKeepsSync() {
		turnSyncOn();
		runOnMain(() -> {
			for (int i = 0; i < 2; i++) {
				dispatchTouch(MotionEvent.ACTION_DOWN);
				dispatchTouch(MotionEvent.ACTION_UP);
			}
		});
		assertTrue(mapSync.isInSync());
	}

	@Test
	public void touchDuringMapAnimationTurnsSyncOff() {
		turnSyncOn();
		withMapAnimations(thread -> {
			runOnMain(() -> startMovingMap(thread));
			assertFalse("The map move animation did not start", waitWhile(() -> !thread.isAnimatingMapMove()));
			runOnMain(() -> dispatchTouch(MotionEvent.ACTION_DOWN));
			assertFalse(mapSync.isInSync());
		});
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
	public void buttonClickTurnsSyncOnUnlinksFromMyLocationAndFits() {
		settle(() -> openClient(client, TrackMapSyncStart.OFF));
		runOnMain(() -> tracking.setMapLinkedToLocation(true));
		assertFalse(mapSync.isInSync());
		settle(() -> button.performClick());
		assertTrue(mapSync.isInSync());
		assertFalse(tracking.isMapLinkedToLocation());
		assertCenterInside(client);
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

	private void assertMoveCancelsPendingPosition(@NonNull Runnable move) {
		settle(() -> {
			openPending(far);
			move.run();
			mapSync.onVisibleAreaChanged(far);
		});
		assertAtStart();
	}

	private void assertTurnsSyncOff(@NonNull Runnable action) {
		turnSyncOn();
		runOnMain(action);
		assertFalse(mapSync.isInSync());
	}

	private void assertAtStart() {
		assertEquals(latitudeBefore, mapView.getLatitude(), 1e-6);
		assertEquals(longitudeBefore, mapView.getLongitude(), 1e-6);
	}

	private boolean canFollowChart(@NonNull FakeClient fakeClient) {
		boolean[] result = new boolean[1];
		runOnMain(() -> result[0] = mapSync.canFollowChart(fakeClient));
		return result[0];
	}

	private void turnSyncOn() {
		settle(() -> {
			openClient(client, TrackMapSyncStart.OFF);
			mapSync.turnOn();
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
		mapSync.open(fakeClient, start, null);
		mapSync.setShown(fakeClient, true);
		mapSync.onVisibleAreaChanged(fakeClient);
	}

	private void openPending(@NonNull FakeClient fakeClient) {
		openedClients.add(fakeClient);
		mapSync.open(fakeClient, TrackMapSyncStart.OFF, null);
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
