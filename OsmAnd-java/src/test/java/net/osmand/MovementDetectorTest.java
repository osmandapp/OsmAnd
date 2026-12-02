package net.osmand;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MovementDetectorTest {

	private static final double LAT = 50.37;
	private static final double LON = 30.448;
	private static final double METERS_PER_DEGREE_LAT = 111_320;

	// Fused fixes of a Samsung S23 lying still on a desk with GPS off, Wi-Fi positioning only (#26907):
	// time ms, lat, lon, accuracy m, speed m/s, speed accuracy m/s, bearing, bearing accuracy; -1 means absent
	private static final double[][] SAMSUNG_FIXES_AT_REST = {
			{0, 50.370343, 30.448345, 13.952f, -1f, -1f, -1f, -1f},
			{7718, 50.370376, 30.448395, 14.004f, -1f, -1f, -1f, -1f},
			{14963, 50.370350, 30.448328, 18.911f, 0.6047243f, 1.5f, 239.04811f, 45.0f},
			{21665, 50.370342, 30.448348, 12.849f, 0.21317948f, 1.5f, 198.14262f, 45.0f},
			{29163, 50.370340, 30.448396, 13.356f, 0.2864125f, 1.5f, 109.50554f, 45.0f},
			{36399, 50.370329, 30.448412, 13.037f, 0.24603516f, 1.5f, 125.45645f, 45.0f},
			{43684, 50.370334, 30.448358, 18.319f, 0.2590705f, 1.5f, 269.66174f, 45.0f},
			{50954, 50.370352, 30.448332, 17.28f, 0.29878706f, 1.5f, 301.81287f, 45.0f},
			{58207, 50.370357, 30.448323, 18.636f, 0.19538818f, 1.5f, 306.81702f, 45.0f},
			{65468, 50.370342, 30.448330, 17.494f, 0.089190185f, 1.5f, -1f, -1f},
			{72789, 50.370352, 30.448303, 18.161f, 0.17073193f, 1.5f, 286.66995f, 45.0f},
			{80026, 50.370345, 30.448343, 16.534f, 0.16484928f, 1.5f, 103.394714f, 45.0f},
			{87280, 50.370352, 30.448333, 18.847f, 0.047305368f, 1.5f, -1f, -1f},
			{94618, 50.370352, 30.448340, 18.307f, 0.04471539f, 1.5f, -1f, -1f},
			{101840, 50.370354, 30.448434, 13.086f, 0.55976623f, 1.5f, 86.95527f, 45.0f},
			{109110, 50.370346, 30.448349, 13.093f, 0.32635155f, 1.5f, 257.77908f, 45.0f},
			{116376, 50.370342, 30.448350, 13.088f, 0.13018507f, 1.5f, 238.89502f, 45.0f},
			{123648, 50.370335, 30.448340, 13.512f, 0.13340303f, 1.5f, 228.89246f, 45.0f},
	};

	@Test
	public void recordedFixesAtRestNeverCountAsMoving() {
		MovementDetector detector = new MovementDetector();
		int fixesWithOldArrow = 0;
		for (double[] f : SAMSUNG_FIXES_AT_REST) {
			Location location = recordedFix(f);
			if (location.hasBearing() && (!location.hasSpeed() || location.getSpeed() > 0.1f)) {
				fixesWithOldArrow++;
			}
			assertFalse("moving at " + (long) f[0] + " ms", detector.isMoving(location));
		}
		assertEquals("the old 0.1 m/s rule showed the arrow on these fixes", 13, fixesWithOldArrow);
	}

	@Test
	public void walkingWithGoodGpsMovesOnFirstFix() {
		MovementDetector detector = new MovementDetector();
		assertTrue(detector.isMoving(gpsFix(0, 0, 1.3f)));
		assertTrue(detector.isMoving(gpsFix(1000, 1.3, 1.3f)));
	}

	@Test
	public void speedThresholdIsInclusiveAtHalfMeterPerSecond() {
		assertTrue(MovementDetector.isSpeedReliable(gpsFix(0, 0, 0.5f)));
		assertFalse(MovementDetector.isSpeedReliable(gpsFix(0, 0, 0.49f)));
	}

	@Test
	public void speedWithinItsOwnErrorIsNotReliable() {
		Location location = gpsFix(0, 0, 1.5f);
		location.setSpeedAccuracy(1.5f);
		assertFalse(MovementDetector.isSpeedReliable(location));
		location.setSpeedAccuracy(1.49f);
		assertTrue(MovementDetector.isSpeedReliable(location));
	}

	@Test
	public void wideBearingIsNotReliable() {
		Location location = gpsFix(0, 0, 1.3f);
		location.setBearingAccuracy(30.01f);
		assertFalse(MovementDetector.isSpeedReliable(location));
		location.setBearingAccuracy(30f);
		assertTrue(MovementDetector.isSpeedReliable(location));
	}

	@Test
	public void speedWithoutAccuracyFieldsIsJudgedBySpeedAlone() {
		Location location = fix(0, 0, 5f);
		location.setSpeed(0.6f);
		location.setBearing(90f);
		assertTrue(MovementDetector.isSpeedReliable(location));
	}

	@Test
	public void zoneRadiusIsHalfAccuracyWithinBounds() {
		assertEquals(5f, MovementDetector.getZoneRadius(fix(0, 0, 4f)), 0.001f);
		assertEquals(7.5f, MovementDetector.getZoneRadius(fix(0, 0, 15f)), 0.001f);
		assertEquals(20f, MovementDetector.getZoneRadius(fix(0, 0, 40f)), 0.001f);
		assertEquals(20f, MovementDetector.getZoneRadius(fix(0, 0, 500f)), 0.001f);
		assertEquals(10f, MovementDetector.getZoneRadius(new Location("test", LAT, LON)), 0.001f);
	}

	@Test
	public void slowWalkWithPoorSignalMovesAfterLeavingTheZone() {
		MovementDetector detector = new MovementDetector();
		// 1.3 m/s, accuracy 40 m -> zone radius 20 m, speed within its error
		long firstMovingTime = -1;
		for (int second = 0; second <= 30; second++) {
			Location location = noisyFix(second * 1000L, second * 1.3, 40f);
			if (detector.isMoving(location)) {
				firstMovingTime = second;
				break;
			}
		}
		// 20 m are crossed after 15.4 s, the second fix outside comes at 17 s
		assertEquals(17, firstMovingTime);
	}

	@Test
	public void singleOutlierDoesNotMove() {
		MovementDetector detector = new MovementDetector();
		assertFalse(detector.isMoving(noisyFix(0, 0, 10f)));
		assertFalse(detector.isMoving(noisyFix(1000, 30, 10f)));
		assertFalse(detector.isMoving(noisyFix(2000, 1, 10f)));
		assertFalse(detector.isMoving(noisyFix(3000, 30, 10f)));
	}

	@Test
	public void sameFixSeenOnEveryFrameCountsOnce() {
		MovementDetector detector = new MovementDetector();
		assertFalse(detector.isMoving(noisyFix(0, 0, 10f)));
		Location outside = noisyFix(1000, 30, 10f);
		assertFalse(detector.isMoving(outside));
		assertFalse(detector.isMoving(outside));
		assertFalse(detector.isMoving(new Location(outside)));
	}

	@Test
	public void stopsThreeSecondsAfterReliableSpeedEnds() {
		MovementDetector detector = new MovementDetector();
		assertTrue(detector.isMoving(gpsFix(0, 0, 1.3f)));
		assertTrue(detector.isMoving(gpsFix(1000, 1, 0.1f)));
		assertTrue(detector.isMoving(gpsFix(3000, 1, 0.1f)));
		assertFalse(detector.isMoving(gpsFix(3001, 1, 0.1f)));
	}

	@Test
	public void zoneMovementHoldsLongerThanSpeedMovement() {
		MovementDetector detector = new MovementDetector();
		detector.isMoving(noisyFix(0, 0, 10f));
		detector.isMoving(noisyFix(1000, 6, 10f));
		assertTrue(detector.isMoving(noisyFix(2000, 12, 10f)));
		assertTrue(detector.isMoving(noisyFix(10000, 12, 10f)));
		assertTrue(detector.isMoving(noisyFix(22000, 12, 10f)));
		assertFalse(detector.isMoving(noisyFix(22001, 12, 10f)));
	}

	@Test
	public void stopPlaceBecomesTheNewZone() {
		MovementDetector detector = new MovementDetector();
		assertTrue(detector.isMoving(gpsFix(0, 0, 1.3f)));
		assertTrue(detector.isMoving(gpsFix(10000, 13, 1.3f)));
		assertFalse(detector.isMoving(noisyFix(14000, 13, 10f)));
		assertFalse(detector.isMoving(noisyFix(15000, 16, 10f)));
		assertFalse(detector.isMoving(noisyFix(16000, 10, 10f)));
	}

	@Test
	public void longGapStartsOver() {
		MovementDetector detector = new MovementDetector();
		assertTrue(detector.isMoving(gpsFix(0, 0, 1.3f)));
		assertFalse(detector.isMoving(noisyFix(60001, 0, 10f)));
	}

	@Test
	public void timeGoingBackStartsOver() {
		MovementDetector detector = new MovementDetector();
		assertTrue(detector.isMoving(gpsFix(10000, 0, 1.3f)));
		assertFalse(detector.isMoving(noisyFix(5000, 0, 10f)));
	}

	@Test
	public void copyKeepsSpeedAndBearingAccuracy() {
		Location location = gpsFix(0, 0, 1f);
		location.setSpeedAccuracy(0.4f);
		location.setBearingAccuracy(12f);
		Location copy = new Location(location);
		assertTrue(copy.hasSpeedAccuracy());
		assertEquals(0.4f, copy.getSpeedAccuracy(), 0f);
		assertTrue(copy.hasBearingAccuracy());
		assertEquals(12f, copy.getBearingAccuracy(), 0f);
		copy.reset();
		assertFalse(copy.hasSpeedAccuracy());
		assertFalse(copy.hasBearingAccuracy());
	}

	private static Location fix(long time, double metersNorth, float accuracy) {
		Location location = new Location("test", LAT + metersNorth / METERS_PER_DEGREE_LAT, LON);
		location.setTime(time);
		location.setAccuracy(accuracy);
		return location;
	}

	private static Location gpsFix(long time, double metersNorth, float speed) {
		Location location = fix(time, metersNorth, 4f);
		location.setSpeed(speed);
		location.setSpeedAccuracy(0.3f);
		location.setBearing(10f);
		location.setBearingAccuracy(10f);
		return location;
	}

	private static Location noisyFix(long time, double metersNorth, float accuracy) {
		Location location = fix(time, metersNorth, accuracy);
		location.setSpeed(0.4f);
		location.setSpeedAccuracy(1.5f);
		location.setBearing(200f);
		location.setBearingAccuracy(45f);
		return location;
	}

	private static Location recordedFix(double[] f) {
		Location location = new Location("fused", f[1], f[2]);
		location.setTime((long) f[0]);
		location.setAccuracy((float) f[3]);
		if (f[4] >= 0) {
			location.setSpeed((float) f[4]);
		}
		if (f[5] >= 0) {
			location.setSpeedAccuracy((float) f[5]);
		}
		if (f[6] >= 0) {
			location.setBearing((float) f[6]);
		}
		if (f[7] >= 0) {
			location.setBearingAccuracy((float) f[7]);
		}
		return location;
	}
}