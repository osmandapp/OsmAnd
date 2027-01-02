package net.osmand.plus.views.mapwidgets.utils

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication

class Barometer(app: OsmandApplication) : SensorEventListener {

	fun interface BarometerListener {
		fun onBarometerUpdated()
	}

	private val sensorManager = app.getSystemService(Context.SENSOR_SERVICE) as SensorManager
	private val sensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
	private val verticalSpeedFilter = VerticalSpeedFilter()
	private val listeners = LinkedHashSet<BarometerListener>()

	val isAvailable: Boolean
		get() = sensor != null

	var pressureHpa: Float? = null
		private set

	val verticalSpeed: Double?
		get() = verticalSpeedFilter.verticalSpeed

	fun addListener(listener: BarometerListener) {
		if (sensor != null && listeners.add(listener) && listeners.size == 1) {
			if (!sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)) {
				LOG.error("Pressure sensor could not be enabled")
			}
		}
	}

	fun removeListener(listener: BarometerListener) {
		if (listeners.remove(listener) && listeners.isEmpty()) {
			sensorManager.unregisterListener(this)
			verticalSpeedFilter.reset()
			pressureHpa = null
		}
	}

	override fun onSensorChanged(event: SensorEvent) {
		val pressure = event.values[0]
		if (listeners.isEmpty() || pressure <= 0) {
			return
		}
		pressureHpa = pressure
		val altitude = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, pressure)
		verticalSpeedFilter.addAltitude(altitude.toDouble(), event.timestamp)
		listeners.toList().forEach { it.onBarometerUpdated() }
	}

	override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) {
	}

	companion object {
		private val LOG = PlatformUtil.getLog(Barometer::class.java)
	}
}
