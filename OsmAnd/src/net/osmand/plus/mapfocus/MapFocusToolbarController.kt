package net.osmand.plus.mapfocus

import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.views.mapwidgets.TopToolbarController

class MapFocusToolbarController(mapActivity: MapActivity, val focus: MapFocus) :
	TopToolbarController(TopToolbarControllerType.MAP_FOCUS) {

	init {
		setTitle(focus.name)
		setCloseButtonVisible(false)
		setSaveViewVisible(true)
		setSaveViewTextId(R.string.shared_string_save)
		val saveListener = { EditMapFocusFragment.showInstance(mapActivity.supportFragmentManager, focus.id) }
		setOnBackButtonClickListener {
			mapActivity.app.mapFocusManager.activate(null)
			mapActivity.launchPrevActivityIntent()
		}
		setOnTitleClickListener { saveListener() }
		setOnSaveViewClickListener { saveListener() }
	}
}
