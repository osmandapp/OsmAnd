package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Template
import net.osmand.plus.R

class MapObjectsScreen(
	carContext: CarContext,
	private val mapObjects: List<CarMapObject>
) : BaseMapObjectScreen(carContext, mapObjects) {

	override fun getTemplate(): Template {
		val listBuilder = ItemList.Builder()
		for (mapObject in mapObjects.take(contentLimit)) {
			listBuilder.addItem(
				createRow(mapObject.getTitle(app), mapObject.description.itemIcon) { openMenu(mapObject) }
					.addText(createDistanceText(mapObject, mapObject.getType(app)?.takeIf { it != mapObject.getTitle(app) }))
					.setBrowsable(true)
					.build()
			)
		}
		val header = Header.Builder()
			.setTitle(app.getString(R.string.shared_string_select))
			.setStartHeaderAction(Action.BACK)
			.build()
		return createMapTemplate(
			ListTemplate.Builder().setHeader(header).setSingleList(listBuilder.build()).build()
		)
	}

	private fun openMenu(mapObject: CarMapObject) {
		screenManager.pushForResult(MapObjectMenuScreen(carContext, mapObject)) { result ->
			if (result != null) {
				finish()
			}
		}
	}
}
