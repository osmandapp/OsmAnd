package net.osmand.plus.views

import kotlin.math.abs
import kotlin.math.hypot

/** Estimates the release speed in zoom levels per second, independent of screen density. */
class PinchZoomInertia {

	class Glide(val velocity: Float, val durationMs: Int) {
		// Quadratic ease-out starts at twice its average speed.
		val deltaZoom = velocity * durationMs / 2000f

		fun durationForDistance(distance: Float): Float {
			// Stop sooner at a map boundary instead of stretching a shorter glide over the full time.
			return minOf(durationMs.toFloat(), 2000f * distance / velocity)
		}

		fun targetZoom(start: Float, minZoom: Float, maxZoom: Float): Float {
			val bounded = (start + deltaZoom).coerceIn(minZoom, maxZoom)
			return if ((bounded - start) * deltaZoom > 0f) bounded else start
		}
	}

	private class Sample(val timeMs: Long, val zoom: Float)

	private val samples = ArrayDeque<Sample>()
	private var velocity = 0f

	private var pendingGlide: Glide? = null
	private var firstLiftTime = 0L
	private var remainingX = 0f
	private var remainingY = 0f
	private var touchSlop = 0
	private var fingerSpeed = 0f
	private var directionX = 0f
	private var directionY = 0f
	private var followThrough = 0f

	val isTracking: Boolean get() = samples.isNotEmpty()

	fun reset() {
		samples.clear()
		velocity = 0f
		pendingGlide = null
	}

	fun addSample(timeMs: Long, zoom: Float) {
		if (!zoom.isFinite()) {
			reset()
			return
		}
		val last = samples.lastOrNull()
		if (last != null && timeMs <= last.timeMs) return
		if (last == null || timeMs - last.timeMs > MAX_PAUSE_MS) {
			reset()
		} else {
			val delta = zoom - last.zoom
			if (delta * velocity < 0) {
				// Ignore small lift jitter, but follow an intentional reversal immediately.
				if (abs(delta) < REVERSAL_THRESHOLD) return
				samples.clear()
				samples.addLast(last)
			}
			// Keep at least one interval, even if touch events arrive slower than the window.
			while (samples.size > 1 && timeMs - samples.first().timeMs > VELOCITY_WINDOW_MS) {
				samples.removeFirst()
			}
			val first = samples.first()
			velocity = (zoom - first.zoom) * 1000f / (timeMs - first.timeMs)
		}
		samples.addLast(Sample(timeMs, zoom))
	}

	// Pinch velocity ends at the first lift. The other finger can take a little longer to lift.
	fun onPointerUp(
		timeMs: Long, x: Float, y: Float, slop: Int, durationMs: Int,
		velocityX: Float = 0f, velocityY: Float = 0f
	) {
		pendingGlide = release(timeMs, durationMs)
		firstLiftTime = timeMs
		remainingX = x
		remainingY = y
		touchSlop = slop
		fingerSpeed = hypot(velocityX, velocityY)
		directionX = if (fingerSpeed > 0f) velocityX / fingerSpeed else 0f
		directionY = if (fingerSpeed > 0f) velocityY / fingerSpeed else 0f
		followThrough = 0f
	}

	fun pendingGlide(timeMs: Long, x: Float, y: Float): Glide? {
		val glide = pendingGlide ?: return null
		val dx = x - remainingX
		val dy = y - remainingY
		val elapsed = timeMs - firstLiftTime
		// If the stationary finger lifts first, the moving one can finish its stroke.
		// Only discount travel along its previous direction during the first few frames.
		if (elapsed in 0..FOLLOW_THROUGH_MS) {
			val forward = dx * directionX + dy * directionY
			val limit = minOf(2f * touchSlop, fingerSpeed * elapsed / 1000f)
			followThrough = maxOf(followThrough, minOf(forward, limit))
		}
		val driftX = dx - directionX * followThrough
		val driftY = dy - directionY * followThrough
		if (elapsed !in 0..MAX_LIFT_GAP_MS || driftX * driftX + driftY * driftY > touchSlop * touchSlop) {
			pendingGlide = null
			return null
		}
		return glide
	}

	fun release(timeMs: Long, durationMs: Int): Glide? {
		val last = samples.lastOrNull() ?: return null
		if (durationMs <= 0 || timeMs - last.timeMs !in 0..MAX_PAUSE_MS || abs(velocity) < MIN_SPEED) return null
		return Glide(velocity, durationMs)
	}

	private companion object {
		const val MAX_PAUSE_MS = 80L
		const val MAX_LIFT_GAP_MS = 150L
		const val FOLLOW_THROUGH_MS = 50L
		const val VELOCITY_WINDOW_MS = 32L
		const val REVERSAL_THRESHOLD = 0.02f
		const val MIN_SPEED = 0.6f
	}
}
