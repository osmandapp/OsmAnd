package net.osmand.test.ui.track;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.LargeTest;
import androidx.test.platform.app.InstrumentationRegistry;

import net.osmand.data.QuadRect;
import net.osmand.plus.track.TrackMapSync;
import net.osmand.plus.views.AnimateDraggingMapThread;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton;
import net.osmand.test.common.AndroidTest;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

@LargeTest
@RunWith(AndroidJUnit4.class)
public class TrackMapSyncTest extends AndroidTest {

	private static final long ANIMATION_START_TIMEOUT_MS = 3_000;
	private static final long POLL_INTERVAL_MS = 10;
	private static final double MOVE_SCREEN_PART = 0.25;

	private OsmandMapTileView mapView;
	private TrackMapSync mapSync;
	private TrackMapSyncButton button;
	private final AtomicInteger fitCount = new AtomicInteger();
	private boolean mapLinkedBefore;
	private boolean mapInSyncBefore;
	private boolean noAnimationsBefore;
	private double latitudeBefore;
	private double longitudeBefore;
	private int zoomBefore;

	@Before
	@Override
	public void setup() {
		super.setup();
		mapView = app.getOsmandMap().getMapView();
		mapLinkedBefore = app.getMapViewTrackingUtilities().isMapLinkedToLocation();
		mapInSyncBefore = app.getMapViewTrackingUtilities().isTrackMapInSync();
		noAnimationsBefore = settings.DO_NOT_USE_ANIMATIONS.get();
		latitudeBefore = mapView.getLatitude();
		longitudeBefore = mapView.getLongitude();
		zoomBefore = mapView.getZoom();
		runOnMain(() -> {
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(false);
			app.getMapViewTrackingUtilities().setTrackMapInSync(true);
			button = new TrackMapSyncButton(app);
			button.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			mapSync = new TrackMapSync(app, fitCount::incrementAndGet);
			mapSync.attach(button, false);
		});
	}

	@After
	public void restoreMap() {
		runOnMain(() -> {
			mapSync.detach();
			mapView.getAnimatedDraggingThread().stopAnimatingSync();
			mapView.setLatLon(latitudeBefore, longitudeBefore);
			mapView.setIntZoom(zoomBefore);
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(mapLinkedBefore);
			app.getMapViewTrackingUtilities().setTrackMapInSync(mapInSyncBefore);
		});
		settings.setPreferenceForAllModes(settings.DO_NOT_USE_ANIMATIONS.getId(), noAnimationsBefore);
	}

	@Test
	public void startsInSyncWithoutFitting() {
		assertTrue(mapSync.isInSync());
		assertEquals(0, fitCount.get());
	}

	@Test
	public void manualMapMoveTurnsSyncOff() {
		runOnMain(() -> mapView.notifyManualMapMove());
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void manualZoomTurnsSyncOff() {
		runOnMain(() -> mapView.changeZoomManually(1));
		assertFalse(mapSync.isInSync());
	}

	@Test
	public void plainTouchKeepsSync() {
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
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		withMapAnimations(() -> {
			runOnMain(() -> startMovingMap(thread));
			long deadline = SystemClock.uptimeMillis() + ANIMATION_START_TIMEOUT_MS;
			while (!thread.isAnimatingMapMove() && SystemClock.uptimeMillis() < deadline) {
				SystemClock.sleep(POLL_INTERVAL_MS);
			}
			assertTrue("The map move animation did not start", thread.isAnimatingMapMove());
			runOnMain(() -> dispatchTouch(MotionEvent.ACTION_DOWN));
			assertTrue(thread.isTouchStoppedMove());
			assertFalse(mapSync.isInSync());
		});
	}

	@Test
	public void touchRightAfterMapMoveStartTurnsSyncOff() {
		AnimateDraggingMapThread thread = mapView.getAnimatedDraggingThread();
		withMapAnimations(() -> {
			runOnMain(() -> {
				startMovingMap(thread);
				dispatchTouch(MotionEvent.ACTION_DOWN);
			});
			assertTrue(thread.isTouchStoppedMove());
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
		settings.setPreferenceForAllModes(settings.DO_NOT_USE_ANIMATIONS.getId(), false);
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
			assertFalse(thread.isTouchStoppedMove());
			assertTrue(mapSync.isInSync());
		});
	}

	@Test
	public void buttonClickTurnsSyncOnUnlinksFromMyLocationAndFits() {
		runOnMain(() -> {
			app.getMapViewTrackingUtilities().setTrackMapInSync(false);
			app.getMapViewTrackingUtilities().setMapLinkedToLocation(true);
		});
		assertFalse(mapSync.isInSync());
		runOnMain(() -> button.performClick());
		assertTrue(mapSync.isInSync());
		assertFalse(app.getMapViewTrackingUtilities().isMapLinkedToLocation());
		assertEquals(1, fitCount.get());
	}

	@Test
	public void linkingToMyLocationTurnsSyncOff() {
		assertTrue(mapSync.isInSync());
		runOnMain(() -> app.getMapViewTrackingUtilities().setMapLinkedToLocation(true));
		assertFalse(mapSync.isInSync());
	}

	private void dispatchTouch(int action) {
		long time = SystemClock.uptimeMillis();
		MotionEvent event = MotionEvent.obtain(time, time, action, 100f, 100f, 0);
		mapView.getAnimatedDraggingThread().onTouchEvent(event);
		mapSync.onTouchEvent(event);
		event.recycle();
	}

	private void runOnMain(@NonNull Runnable runnable) {
		InstrumentationRegistry.getInstrumentation().runOnMainSync(runnable);
	}
}
