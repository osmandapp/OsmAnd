package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import net.osmand.plus.R
import net.osmand.plus.settings.backend.OsmandSettings


class MissingMapsScreen(carContext: CarContext, screenType: MissingMapsScreenType) :
	BaseAndroidAutoScreen(carContext) {
	var screenType: MissingMapsScreenType = screenType
		private set

	fun updateScreenType(screenType: MissingMapsScreenType) {
		this.screenType = screenType
		invalidate()
	}

	override fun getTemplate(): Template {
		val title = app.getString(screenType.titleId)
		val message = app.getString(screenType.messageId)
		val header = Header.Builder()
			.setTitle(title)
			.setStartHeaderAction(Action.BACK)
			.build()
		val builder = MessageTemplate.Builder(message).setHeader(header)

		if (screenType == MissingMapsScreenType.POSSIBLE_MISSING_MAPS) {
			builder.addAction(
				Action.Builder()
					.setTitle(app.getString(R.string.route_calculation_use_existing_maps))
					.setOnClickListener {
						app.getSettings().setStopOnMissingMaps(false)
						OsmandSettings.IGNORE_MISSING_MAPS = true
						app.getRoutingHelper().onSettingsChanged(true)
						finish()
					}
					.build()
			)
		}

		return builder
			.addAction(
				Action.Builder()
					.setTitle(app.getString(R.string.welmode_download_maps))
					// The maps the route misses are listed first; the route is calculated again on return
					.setOnClickListener {
						screenManager.pushForResult(DownloadMapsScreen(carContext)) {
							app.getRoutingHelper().onSettingsChanged(true)
						}
					}
					.build()
			)
			.build()
	}
}

enum class MissingMapsScreenType(val titleId: Int, val messageId: Int) {
	MISSING_MAPS(
		R.string.route_calculation_missing_maps,
		R.string.android_auto_missing_maps_desc
	),
	POSSIBLE_MISSING_MAPS(
		R.string.route_calculation_missing_maps,
		R.string.android_auto_possible_missing_maps_desc
	)
}