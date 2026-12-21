package net.osmand.plus.auto

import net.osmand.plus.views.mapwidgets.WidgetType

interface CarWidget {
	val widgetType: WidgetType
	val value: String
	val units: String?
}
