package net.osmand.plus.plugins.odb

import net.osmand.plus.auto.CarWidget
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.shared.obd.OBDDataComputer
import net.osmand.shared.obd.OBDDataComputer.OBDTypeWidget

class OBDCarWidget(
	private val plugin: VehicleMetricsPlugin,
	override val widgetType: WidgetType,
	private val fieldType: OBDTypeWidget
) : CarWidget {

	private val computer by lazy {
		OBDDataComputer.registerWidget(fieldType, fieldType.defaultAverageTime)
	}

	override val value: String
		get() = plugin.getWidgetValue(computer)

	override val units: String?
		get() = plugin.getWidgetUnit(fieldType)
}
