package net.osmand.plus.plugins.externalsensors.power

import net.osmand.plus.OsmandApplication
import net.osmand.plus.plugins.externalsensors.devices.sensors.AbstractSensor
import net.osmand.plus.plugins.externalsensors.devices.sensors.SensorData
import net.osmand.plus.plugins.externalsensors.devices.sensors.SensorWidgetDataFieldType.BIKE_POWER
import net.osmand.shared.power.PowerAccumulator

class RidePower(private val app: OsmandApplication) {

	private val accumulators = HashMap<String, PowerAccumulator>()
	private var rideRecorded = false

	@Synchronized
	fun onSensorData(sensor: AbstractSensor, data: SensorData) {
		val watts = data.getWidgetField(BIKE_POWER)?.numberValue?.toDouble() ?: return
		val savingTrackHelper = app.savingTrackHelper
		val recording = savingTrackHelper.isRecording
		val hasRecordedTrack = recording || savingTrackHelper.trkPoints > 0
		if (hasRecordedTrack != rideRecorded) {
			rideRecorded = hasRecordedTrack
			accumulators.clear()
		}
		val paused = hasRecordedTrack && !recording
		if (!paused) {
			accumulators.getOrPut(sensor.device.deviceId) { PowerAccumulator() }
				.add(System.currentTimeMillis(), watts)
		}
	}

	@Synchronized
	fun getWatts(deviceId: String, mode: BikePowerMode, averageSeconds: Int): Double? {
		val accumulator = accumulators[deviceId] ?: return null
		return when (mode) {
			BikePowerMode.CURRENT, BikePowerMode.ZONE, BikePowerMode.COLORED_ZONE -> accumulator.recent
			BikePowerMode.AVERAGE ->
				if (averageSeconds > 0) accumulator.getAverage(averageSeconds) else accumulator.average
			BikePowerMode.MAX -> accumulator.max
			BikePowerMode.NORMALIZED, BikePowerMode.INTENSITY -> accumulator.normalized
		}
	}
}
