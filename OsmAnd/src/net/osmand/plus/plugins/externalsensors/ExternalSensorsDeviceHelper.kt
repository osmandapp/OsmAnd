package net.osmand.plus.plugins.externalsensors

import net.osmand.plus.OsmandApplication
import net.osmand.plus.plugins.externalsensors.devices.ble.BLEAbstractDevice
import net.osmand.plus.plugins.externalsensors.devices.ble.BLEOBDDevice
import net.osmand.plus.plugins.externalsensors.devices.sensors.AbstractSensor
import net.osmand.plus.plugins.externalsensors.devices.sensors.SensorData
import net.osmand.plus.plugins.externalsensors.power.RidePower
import net.osmand.plus.settings.backend.preferences.CommonPreferenceProvider

class ExternalSensorsDeviceHelper(
	app: OsmandApplication,
	preferenceProvider: CommonPreferenceProvider<String>,
	private val ridePower: RidePower) : DevicesHelper(app, preferenceProvider) {

	override fun addFoundBLEDevice(device: BLEAbstractDevice) {
		val isOBDDevice = device is BLEOBDDevice
		if (!isOBDDevice) {
			devices[device.deviceId] = device
		}
	}

	override fun onSensorData(sensor: AbstractSensor, data: SensorData) {
		super.onSensorData(sensor, data)
		ridePower.onSensorData(sensor, data)
	}
}