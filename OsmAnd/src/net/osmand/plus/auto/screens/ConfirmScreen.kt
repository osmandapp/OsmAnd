package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.navigation.model.MapWithContentTemplate
import net.osmand.plus.R

class ConfirmScreen(
	carContext: CarContext,
	private val title: String,
	private val description: String,
	private val onConfirm: () -> Unit,
	private val onCancel: () -> Unit = {}
) : BaseAndroidAutoScreen(carContext) {

	override fun getTemplate(): Template {
		val header = Header.Builder()
			.setTitle(title)
			.build()

		val yesAction = Action.Builder()
			.setTitle(app.getString(R.string.shared_string_yes))
			.setOnClickListener {
				screenManager.pop()
				onConfirm()
			}
			.build()

		val noAction = Action.Builder()
			.setTitle(app.getString(R.string.shared_string_no))
			.setOnClickListener {
				screenManager.pop()
				onCancel()
			}
			.build()

		val paneTemplate = PaneTemplate.Builder(
			Pane.Builder()
				.addRow(
					Row.Builder()
						.setTitle(description)
						.build()
				)
				.addAction(yesAction)
				.addAction(noAction)
				.build()
		)
			.setHeader(header)
			.build()

		if (carContext.carAppApiLevel < MAP_WITH_CONTENT_API_LEVEL) {
			return paneTemplate
		}
		return MapWithContentTemplate.Builder()
			.setContentTemplate(paneTemplate)
			.build()
	}

	companion object {
		private const val MAP_WITH_CONTENT_API_LEVEL = 7
	}
}
