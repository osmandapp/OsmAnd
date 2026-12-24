package net.osmand.plus.views

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinchZoomInertiaTest {

	private val inertia = PinchZoomInertia()

	@Test
	fun durationSettingPreservesPinchSpeedInBothDirections() {
		for (direction in listOf(-1, 1)) {
			inertia.reset()
			inertia.addSample(0, 12f)
			inertia.addSample(40, 12f + direction)
			assertNull(release(durationMs = 0))
			assertNull(release(durationMs = -1))
			for (duration in listOf(100, 250, 400)) {
				val glide = release(durationMs = duration)!!
				assertEquals(duration, glide.durationMs)
				assertEquals(25f * direction, glide.velocity, 0.001f)
				assertEquals(glide.velocity, 2000f * glide.deltaZoom / duration, 0.001f)
			}
		}
	}

	@Test
	fun shortPinchesKeepTheirSpeedAboveFiveLevelsPerSecond() {
		for (elapsed in listOf(8L, 16L, 32L)) {
			inertia.reset()
			inertia.addSample(0, 12f)
			inertia.addSample(elapsed, 12.5f)
			val glide = release(time = elapsed + 4)!!
			assertEquals(500f / elapsed, glide.velocity, 0.001f)
		}
	}

	@Test
	fun releaseFollowsRecentAccelerationAndDeceleration() {
		inertia.addSample(0, 12f)
		inertia.addSample(32, 12.1f)
		inertia.addSample(48, 12.5f)
		inertia.addSample(64, 12.9f)
		assertEquals(25f, release(time = 65)!!.velocity, 0.001f)
		inertia.addSample(80, 12.95f)
		inertia.addSample(96, 13f)
		assertEquals(3.125f, release(time = 97)!!.velocity, 0.001f)
	}

	@Test
	fun hittingMapBoundsShortensTheGlideWithoutSlowingItsStart() {
		for (direction in listOf(-1, 1)) {
			inertia.reset()
			inertia.addSample(0, 12f)
			inertia.addSample(40, 12f + direction)
			val glide = release()!!
			val target = glide.targetZoom(12f, 11f, 13f)
			assertEquals(80f, glide.durationForDistance(target - 12f), 0.001f)
			assertEquals(250f, glide.durationForDistance(glide.deltaZoom), 0.001f)
		}
	}

	@Test
	fun reversalFollowsTheLastMovement() {
		inertia.addSample(0, 10f)
		inertia.addSample(20, 10.4f)
		inertia.addSample(40, 10.3f)
		assertTrue(release()!!.deltaZoom < 0f)
	}

	@Test
	fun smallReversalAtLiftDoesNotEraseMomentum() {
		for (direction in listOf(-1, 1)) {
			inertia.reset()
			inertia.addSample(0, 12f)
			inertia.addSample(20, 12f + direction * 0.2f)
			inertia.addSample(36, 12f + direction * 0.185f)
			assertTrue(release()!!.deltaZoom * direction > 0f)
		}
	}

	@Test
	fun staggeredLiftKeepsTheSpeedAtTheFirstLift() {
		inertia.addSample(0, 12f)
		inertia.addSample(40, 12.2f)
		inertia.onPointerUp(50, 100f, 100f, 22, 250)
		val first = inertia.pendingGlide(50, 100f, 100f)!!
		assertEquals(first, inertia.pendingGlide(75, 101f, 102f))
		assertEquals(first, inertia.pendingGlide(180, 108f, 107f))
		assertNull(inertia.pendingGlide(340, 108f, 107f))
	}

	@Test
	fun liftingMovingOrStationaryFingerFirstProducesTheSameGlide() {
		for (direction in listOf(-1, 1)) {
			inertia.reset()
			inertia.addSample(0, 12f)
			inertia.addSample(40, 12f + direction * 0.2f)
			inertia.onPointerUp(50, 100f, 100f, 22, 250)
			val stationary = inertia.pendingGlide(86, 100f, 100f)!!

			// The moving finger continues 40 px in 32 ms, then lifts.
			inertia.onPointerUp(50, 100f, 100f, 22, 250, 750f * direction, 1000f * direction)
			val moving = inertia.pendingGlide(82, 100f + 24 * direction, 100f + 32 * direction)!!
			assertEquals(stationary.deltaZoom, moving.deltaZoom, 0f)
			assertEquals(moving, inertia.pendingGlide(158, 100f + 24 * direction, 100f + 32 * direction))
		}
	}

	@Test
	fun remainingFingerCanOnlyContinueItsOwnBriefMotion() {
		inertia.addSample(0, 12f)
		inertia.addSample(40, 12.2f)
		fun lift() = inertia.onPointerUp(50, 100f, 100f, 22, 250, 1250f, 0f)
		lift()
		assertNull(inertia.pendingGlide(82, 100f, 140f)) // Sideways
		lift()
		assertNull(inertia.pendingGlide(82, 60f, 100f)) // Reversed
		lift()
		assertNull(inertia.pendingGlide(66, 160f, 100f)) // Faster than the pinch
		lift()
		assertNull(inertia.pendingGlide(150, 140f, 100f)) // Started too late
		lift()
		assertTrue(inertia.pendingGlide(82, 140f, 100f) != null)
		assertNull(inertia.pendingGlide(130, 180f, 100f)) // Continued into a pan
	}

	@Test
	fun movingPastTouchSlopCancelsEvenIfTheFingerReturns() {
		inertia.addSample(0, 12f)
		inertia.addSample(40, 12.2f)
		inertia.onPointerUp(50, 100f, 100f, 22, 250)
		assertTrue(inertia.pendingGlide(60, 110f, 110f) != null)
		assertNull(inertia.pendingGlide(70, 116f, 116f))
		assertNull(inertia.pendingGlide(80, 100f, 100f))
	}

	@Test
	fun waitingBeforeTheFirstLiftOrCancellingPreventsGlide() {
		inertia.addSample(0, 12f)
		inertia.addSample(40, 12.2f)
		inertia.onPointerUp(150, 100f, 100f, 22, 250)
		assertNull(inertia.pendingGlide(160, 100f, 100f))
		inertia.addSample(200, 12.3f)
		inertia.addSample(240, 12.5f)
		inertia.onPointerUp(250, 100f, 100f, 22, 250)
		inertia.reset()
		assertNull(inertia.pendingGlide(260, 100f, 100f))
	}

	@Test
	fun precisePinchesAndPausesStopImmediately() {
		inertia.addSample(0, 10f)
		inertia.addSample(20, 10.005f)
		assertNull(release())
		inertia.addSample(40, 10.25f)
		assertNull(release(time = 150))
		inertia.addSample(160, 10.26f)
		assertNull(release(time = 165))
	}

	@Test
	fun cancellationAndDuplicateTimestampsCannotCarryMomentumIntoAnotherPinch() {
		inertia.addSample(0, 11f)
		inertia.addSample(20, 11.2f)
		inertia.reset()
		assertFalse(inertia.isTracking)
		inertia.addSample(40, 11.2f)
		inertia.addSample(40, 11.5f)
		assertNull(release())
	}

	@Test
	fun respectsFractionalRendererBounds() {
		inertia.addSample(0, 19f)
		inertia.addSample(40, 19.7f)
		val zoomIn = release()!!
		assertEquals(19.8f, zoomIn.targetZoom(19.7f, 2.2f, 19.8f), 0f)
		assertEquals(19.8f, zoomIn.targetZoom(19.8f, 2.2f, 19.8f), 0f)
		inertia.reset()
		inertia.addSample(0, 3f)
		inertia.addSample(40, 2.3f)
		val zoomOut = release()!!
		assertEquals(2.2f, zoomOut.targetZoom(2.3f, 2.2f, 19.8f), 0f)
		assertEquals(2.2f, zoomOut.targetZoom(2.2f, 2.2f, 19.8f), 0f)
	}

	@Test
	fun changeInSurfaceZoomAtPinchCenterPreservesDirection() {
		inertia.addSample(0, 12f)
		inertia.addSample(40, 12.2f)
		assertTrue(release()!!.targetZoom(13f, 1f, 20f) > 13f)
	}

	private fun release(time: Long = 50, durationMs: Int = 250) = inertia.release(time, durationMs)
}
