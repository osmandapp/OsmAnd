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
import net.osmand.plus.track.TrackMapSync;
import net.osmand.plus.track.TrackMapSyncClient;
import net.osmand.plus.track.TrackMapSyncStart;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.AnimateDraggingMapThread;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton;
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

@LargeTest
@RunWith(AndroidJUnit4.class)
public class TrackMapSyncTest extends AndroidTest {

	private static final long ANIMATION_START_TIMEOUT_MS = 3_000;
	private static final long POLL_INTERVAL_MS = 10;
	private static final double MOVE_SCREEN_PART = 0.25;
	private static final double TARGET_SHIFT_SCREEN_PART = 0.5;
	private static final double TARGET_SIZE_SCREEN_PART = 0.25;
	private static final double CENTER_TOLERANCE_DEGREES = 1e-6;
	private static final float CENTER_TOLERANCE_PX = 20f;

	private static class FakeClient implements TrackMapSyncClient {

		private KQuadRect target;

		FakeClient(@Nullable KQuadRect target) {
			this.target = target;
		}

		@Nullable
		@Override
		public KQuadRect getMapSyncTarget() {
			return target;
		}

		@NonNull
		@Override
		public List<Rect> getCoveredScreenRects() {
			return Collections.emptyList();
		}
	}

	@Rule
	public ActivityScenarioRule<MapActivity> scenarioRule = new ActivityScenarioRule<>(MapActivity.class);

	private OsmandMapTileView mapView;
	private TrackMapSync mapSync;
	private TrackMapSyncButton button;
	private FakeClient client;
	private final List<FakeClient> openedClients = new ArrayList<>();
	private boolean mapLinkedBefore;
	private boolean noAnimationsBefore;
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
		mapLinkedBefore = app.getMapViewTrackingUtilities().isMapLinkedToLocation();
		mapSync = app.getMapViewTrackingUtilities().getTrackMapSync();
		noAnimationsBefore = settings.DO_NOT_USE_ANIMATIONS.get();
		latitudeBefore = mapView.getLatitude();
		longitudeBefore = mapView.getLongitude();
		zoomBefore = mapView.getZoom();
		QuadRect bounds = mapView.getRotatedTileBox().getLatLonBounds();
		latitudeSpan = bounds.top - bounds.bottom;
		longitudeSpan = bounds.right - bounds.left;
		runOnMain(() -> {
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(false);
			button = new TrackMapSyncButton(app);
			button.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			client = new FakeClient(createTarget(TARGET_SHIFT_SCREEN_PART));
			openClient(client, TrackMapSyncStart.OFF);
			mapSync.bindButton(button, false);
		});
		waitForIdle();
	}

	@After
	public void restoreMap() {
		runOnMain(() -> {
			mapSync.unbindButton(button);
			for (int i = openedClients.size() - 1; i >= 0; i--) {
				mapSync.close(openedClients.get(i));
			}
			openedClients.clear();
			mapView.getAnimatedDraggingThread().stopAnimatingSync();
			mapView.setLatLon(latitudeBefore, longitudeBefore);
			mapView.setIntZoom(zoomBefore);
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(mapLinkedBefore);
			mapSync.turnOff();
		});
		waitForIdle();
		settings.DO_NOT_USE_ANIMATIONS.set(noAnimationsBefore);
	}

	@Test
	public void syncStartFitsTargetOnce() {
		FakeClient syncClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> openClient(syncClient, TrackMapSyncStart.SYNC));
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertCenterInside(syncClient.target);

		runOnMain(() -> mapView.setLatLon(latitudeBefore, longitudeBefore));
		runOnMain(() -> mapSync.onVisibleAreaChanged(syncClient));
		waitForIdle();
		assertEquals(latitudeBefore, mapView.getLatitude(), CENTER_TOLERANCE_DEGREES);
		assertEquals(longitudeBefore, mapView.getLongitude(), CENTER_TOLERANCE_DEGREES);
	}

	@Test
	public void targetOnPrimeMeridianIsFitted() {
		double halfHeight = latitudeSpan * TARGET_SIZE_SCREEN_PART / 2;
		KQuadRect target = new KQuadRect(0, latitudeBefore + halfHeight,
				longitudeSpan * TARGET_SIZE_SCREEN_PART, latitudeBefore - halfHeight);
		FakeClient syncClient = new FakeClient(target);
		runOnMain(() -> openClient(syncClient, TrackMapSyncStart.SYNC));
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertCenterInside(syncClient.target);
	}

	@Test
	public void pendingPositionFitsOnceAreaIsKnown() {
		FakeClient planClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> openClientWithPendingPosition(planClient));
		waitForIdle();
		assertEquals(latitudeBefore, mapView.getLatitude(), CENTER_TOLERANCE_DEGREES);
		assertEquals(longitudeBefore, mapView.getLongitude(), CENTER_TOLERANCE_DEGREES);

		runOnMain(() -> mapSync.onVisibleAreaChanged(planClient));
		waitForIdle();
		assertFalse(mapSync.isInSync());
		assertCenterInside(planClient.target);
	}

	@Test
	public void pendingPositionOfHiddenTopScreenFitsOnce() {
		FakeClient planClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			openClientWithPendingPosition(planClient);
			mapSync.setShown(planClient, false);
			mapSync.setShown(client, false);
			mapSync.onVisibleAreaChanged(planClient);
		});
		waitForIdle();
		assertFalse(mapSync.isInSync());
		assertCenterInside(planClient.target);

		runOnMain(() -> {
			mapView.setLatLon(latitudeBefore, longitudeBefore);
			mapSync.onVisibleAreaChanged(planClient);
		});
		waitForIdle();
		assertEquals(latitudeBefore, mapView.getLatitude(), CENTER_TOLERANCE_DEGREES);
		assertEquals(longitudeBefore, mapView.getLongitude(), CENTER_TOLERANCE_DEGREES);
	}

	@Test
	public void manualMoveCancelsPendingPosition() {
		FakeClient planClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			openClientWithPendingPosition(planClient);
			mapView.notifyManualMapMove();
			mapSync.onVisibleAreaChanged(planClient);
		});
		waitForIdle();
		assertEquals(latitudeBefore, mapView.getLatitude(), CENTER_TOLERANCE_DEGREES);
		assertEquals(longitudeBefore, mapView.getLongitude(), CENTER_TOLERANCE_DEGREES);
	}

	@Test
	public void manualMoveInvalidatesSavedSyncWithoutUnderlyingClient() {
		FakeClient below = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		FakeClient above = new FakeClient(createTarget(TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			openClient(below, TrackMapSyncStart.SYNC);
			openClient(above, TrackMapSyncStart.OFF);
			mapSync.setShown(below, false);
		});
		waitForIdle();
		assertFalse(mapSync.isInSync());

		runOnMain(() -> {
			mapView.notifyManualMapMove();
			mapSync.close(above);
			mapSync.setShown(below, true);
		});
		waitForIdle();
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void explicitMoveTurnsSyncOffAndKeepsSavedSync() {
		FakeClient below = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		FakeClient above = new FakeClient(createTarget(TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			openClient(below, TrackMapSyncStart.SYNC);
			openClient(above, TrackMapSyncStart.OFF);
			mapSync.setShown(below, false);
			mapSync.turnOn();
		});
		waitForIdle();
		assertTrue(mapSync.isInSync());

		runOnMain(() -> mapSync.onExplicitMapMove());
		assertFalse(mapSync.isInSync());

		runOnMain(() -> {
			mapSync.close(above);
			mapSync.setShown(below, true);
		});
		waitForIdle();
		assertTrue(mapSync.isInSync());
	}

	@Test
	public void explicitMoveCancelsPendingPosition() {
		FakeClient planClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			openClientWithPendingPosition(planClient);
			mapSync.onExplicitMapMove();
			mapSync.onVisibleAreaChanged(planClient);
		});
		waitForIdle();
		assertEquals(latitudeBefore, mapView.getLatitude(), CENTER_TOLERANCE_DEGREES);
		assertEquals(longitudeBefore, mapView.getLongitude(), CENTER_TOLERANCE_DEGREES);
	}

	@Test
	public void syncStartWhileLinkedToLocationStartsOff() {
		FakeClient syncClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(true);
			openClient(syncClient, TrackMapSyncStart.SYNC);
		});
		waitForIdle();
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void hidingFittedScreenRefitsWhenShownAgain() {
		FakeClient syncClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			mapSync.setShown(client, false);
			openClient(syncClient, TrackMapSyncStart.SYNC);
		});
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertCenterInside(syncClient.target);

		runOnMain(() -> {
			mapSync.setShown(syncClient, false);
			mapView.setLatLon(latitudeBefore, longitudeBefore);
		});
		waitForIdle();
		runOnMain(() -> mapSync.setShown(syncClient, true));
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertCenterInside(syncClient.target);
	}

	@Test
	public void chartFollowOnlyForActiveScreenInSync() {
		FakeClient active = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		FakeClient withoutTarget = new FakeClient(null);
		runOnMain(() -> openClient(active, TrackMapSyncStart.SYNC));
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertTrue(canFollowChart(active));
		assertFalse(canFollowChart(client));

		runOnMain(() -> mapSync.turnOff());
		assertFalse(canFollowChart(active));

		runOnMain(() -> {
			openClient(withoutTarget, TrackMapSyncStart.SYNC);
		});
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertFalse(canFollowChart(withoutTarget));
		assertFalse(canFollowChart(active));
	}

	@Test
	public void targetChangeInSyncRefitsAfterMapMovedAway() {
		FakeClient syncClient = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> openClient(syncClient, TrackMapSyncStart.SYNC));
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertCenterInside(syncClient.target);

		runOnMain(() -> mapView.setLatLon(latitudeBefore, longitudeBefore));
		waitForIdle();
		assertEquals(latitudeBefore, mapView.getLatitude(), CENTER_TOLERANCE_DEGREES);
		assertEquals(longitudeBefore, mapView.getLongitude(), CENTER_TOLERANCE_DEGREES);

		runOnMain(() -> mapSync.onTargetChanged(syncClient));
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertCenterInside(syncClient.target);
	}

	@Test
	public void closingScreenRestoresSavedSyncOfScreenBelow() {
		FakeClient below = new FakeClient(createTarget(-TARGET_SHIFT_SCREEN_PART));
		FakeClient above = new FakeClient(createTarget(TARGET_SHIFT_SCREEN_PART));
		runOnMain(() -> {
			openClient(below, TrackMapSyncStart.SYNC);
			openClient(above, TrackMapSyncStart.OFF);
			mapSync.setShown(below, false);
		});
		waitForIdle();
		assertFalse(mapSync.isInSync());

		runOnMain(() -> {
			mapSync.close(above);
			mapSync.setShown(below, true);
		});
		waitForIdle();
		assertTrue(mapSync.isInSync());
	}

	@Test
	public void manualMapMoveTurnsSyncOff() {
		turnSyncOn();
		runOnMain(() -> mapView.notifyManualMapMove());
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void manualZoomTurnsSyncOff() {
		turnSyncOn();
		runOnMain(() -> mapView.changeZoomManually(1));
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void plainTouchKeepsSync() {
		turnSyncOn();
		runOnMain(() -> {
			dispatchTouch(MotionEvent.ACTION_DOWN);
			dispatchTouch(MotionEvent.ACTION_UP);
			dispatchTouch(MotionEvent.ACTION_DOWN);
			dispatchTouch(MotionEvent.ACTION_UP);
		});
		assertTrue(mapSync.isInSync());
	}

	@Test
	public void touchDuringMapAnimationTurnsSyncOff() {
		turnSyncOn();
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		withMapAnimations(() -> {
			runOnMain(() -> startMovingMap(thread));
			long deadline = SystemClock.uptimeMillis() + ANIMATION_START_TIMEOUT_MS;
			while (!thread.isAnimatingMapMove() && SystemClock.uptimeMillis() < deadline) {
				SystemClock.sleep(POLL_INTERVAL_MS);
			}
			assertTrue("The map move animation did not start", thread.isAnimatingMapMove());
			runOnMain(() -> dispatchTouch(MotionEvent.ACTION_DOWN));
			assertFalse(mapSync.isInSync());
		});
	}

	@Test
	public void touchRightAfterMapMoveStartTurnsSyncOff() {
		turnSyncOn();
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		withMapAnimations(() -> {
			runOnMain(() -> {
				startMovingMap(thread);
				dispatchTouch(MotionEvent.ACTION_DOWN);
			});
			assertFalse(mapSync.isInSync());
		});
	}

	private void startMovingMap(@NonNull AnimateDraggingMapThread thread) {
		QuadRect bounds = mapView.getRotatedTileBox().getLatLonBounds();
		double latitude = latitudeBefore + (bounds.top - bounds.bottom) * MOVE_SCREEN_PART;
		double longitude = longitudeBefore + (bounds.right - bounds.left) * MOVE_SCREEN_PART;
		thread.startMoving(latitude, longitude, zoomBefore);
	}

	private void withMapAnimations(@NonNull Runnable test) {
		settings.DO_NOT_USE_ANIMATIONS.set(false);
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		boolean mapActivityEnabled = settings.MAP_ACTIVITY_ENABLED;
		settings.MAP_ACTIVITY_ENABLED = true;
		runOnMain(thread::toggleAnimations);
		try {
			test.run();
		} finally {
			settings.MAP_ACTIVITY_ENABLED = mapActivityEnabled;
			runOnMain(thread::toggleAnimations);
		}
	}

	@Test
	public void touchAfterAnimationKeepsSync() {
		turnSyncOn();
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		withMapAnimations(() -> {
			runOnMain(() -> startMovingMap(thread));
			assertTrue("The map move animation did not start", thread.isAnimating());
			long deadline = SystemClock.uptimeMillis() + ANIMATION_START_TIMEOUT_MS;
			while (thread.isAnimating() && SystemClock.uptimeMillis() < deadline) {
				SystemClock.sleep(POLL_INTERVAL_MS);
			}
			assertFalse("The map move animation did not finish", thread.isAnimating());
			runOnMain(() -> dispatchTouch(MotionEvent.ACTION_DOWN));
			assertTrue(mapSync.isInSync());
		});
	}

	@Test
	public void buttonClickTurnsSyncOnUnlinksFromMyLocationAndFits() {
		runOnMain(() -> {
			mapSync.turnOff();
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(true);
		});
		assertFalse(mapSync.isInSync());
		runOnMain(() -> button.performClick());
		waitForIdle();
		assertTrue(mapSync.isInSync());
		assertFalse(app.getMapViewTrackingUtilities().isMapLinkedToLocation());
		assertCenterInside(client.target);
	}

	@Test
	public void linkingToMyLocationTurnsSyncOff() {
		turnSyncOn();
		assertTrue(mapSync.isInSync());
		runOnMain(() -> app.getMapViewTrackingUtilities().setMapLinkedToLocation(true));
		assertFalse(mapSync.isInSync());
	}

	private boolean canFollowChart(@NonNull FakeClient fakeClient) {
		boolean[] result = new boolean[1];
		runOnMain(() -> result[0] = mapSync.canFollowChart(fakeClient));
		return result[0];
	}

	private void turnSyncOn() {
		runOnMain(() -> mapSync.turnOn());
		waitForIdle();
		assertTrue(mapSync.isInSync());
	}

	private void openClient(@NonNull FakeClient fakeClient, @NonNull TrackMapSyncStart start) {
		openedClients.add(fakeClient);
		mapSync.open(fakeClient, start);
		mapSync.setShown(fakeClient, true);
		mapSync.onVisibleAreaChanged(fakeClient);
	}

	private void openClientWithPendingPosition(@NonNull FakeClient fakeClient) {
		openedClients.add(fakeClient);
		mapSync.open(fakeClient, TrackMapSyncStart.OFF);
		mapSync.setShown(fakeClient, true);
		mapSync.positionOnce(fakeClient);
	}

	@NonNull
	private KQuadRect createTarget(double shiftScreenPart) {
		double latitude = latitudeBefore + latitudeSpan * shiftScreenPart;
		double longitude = longitudeBefore + longitudeSpan * shiftScreenPart;
		double halfHeight = latitudeSpan * TARGET_SIZE_SCREEN_PART / 2;
		double halfWidth = longitudeSpan * TARGET_SIZE_SCREEN_PART / 2;
		return new KQuadRect(longitude - halfWidth, latitude + halfHeight, longitude + halfWidth, latitude - halfHeight);
	}

	private void assertCenterInside(@NonNull KQuadRect target) {
		Rect area = app.getMapViewTrackingUtilities().getMapDisplayPositionManager().calculateVisibleMapRect();
		assertNotNull("The visible map rect is not known", area);
		scenarioRule.getScenario().onActivity(activity -> {
			View topBar = activity.findViewById(R.id.widget_top_bar);
			if (topBar != null && topBar.getVisibility() == View.VISIBLE) {
				int mapTop = AndroidUtils.getLocationOnScreen(mapView.getView())[1];
				area.top = Math.max(area.top, AndroidUtils.getViewBoundOnScreen(topBar).bottom - mapTop);
			}
		});
		RotatedTileBox tileBox = mapView.getRotatedTileBox();
		double latitude = (target.getTop() + target.getBottom()) / 2;
		double longitude = (target.getLeft() + target.getRight()) / 2;
		float x = tileBox.getPixXFromLatLon(latitude, longitude);
		float y = tileBox.getPixYFromLatLon(latitude, longitude);
		assertEquals("The target center is at " + x + ", " + y + " px, the visible map part is " + area,
				area.exactCenterX(), x, CENTER_TOLERANCE_PX);
		assertEquals("The target center is at " + x + ", " + y + " px, the visible map part is " + area,
				area.exactCenterY(), y, CENTER_TOLERANCE_PX);
	}

	private void waitForIdle() {
		InstrumentationRegistry.getInstrumentation().waitForIdleSync();
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		long deadline = SystemClock.uptimeMillis() + ANIMATION_START_TIMEOUT_MS;
		while (thread.isAnimating() && SystemClock.uptimeMillis() < deadline) {
			SystemClock.sleep(POLL_INTERVAL_MS);
		}
		assertFalse("The map animation did not finish", thread.isAnimating());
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
