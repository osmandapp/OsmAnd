package net.osmand.plus.mapcontextmenu.editors.icon

import android.view.ViewGroup
import androidx.fragment.app.FragmentActivity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.card.base.simple.DescriptionCard
import net.osmand.plus.card.icon.IconsPaletteCard
import net.osmand.plus.mapcontextmenu.editors.icon.data.IconsCategory
import net.osmand.plus.utils.UiUtilities
import net.osmand.shared.gpx.GpxUtilities.DEFAULT_ICON_NAME

/**
 * Icon picker of the Favorites folder editor, with "Original" as on the folder's Default appearance
 * screen: the folder has no icon of its own and a point put into it keeps its icon.
 *
 * The folder stores it as the star, which the point editor already reads as "no icon"
 * (FavoritePointEditorFragment.getChosenGroupIconName), so a folder with the star opens on "Original".
 * Browsing another category does not change the icon; it changes when an icon is tapped.
 */
class FolderEditorIconController(app: OsmandApplication) : EditorIconController(app) {

	override fun init() {
		if (selectedIconKey == DEFAULT_ICON_NAME) {
			selectedIconKey = null
		}
		super.init()
	}

	override fun initOriginalCategory() {
		categories.add(IconsCategory(ORIGINAL_KEY, app.getString(R.string.shared_string_original), mutableListOf(), true))
	}

	override fun findInitialIconCategory(): IconsCategory =
		if (selectedIconKey == null) getDefaultCategory() else super.findInitialIconCategory()

	override fun setSelectedCategory(category: IconsCategory) {
		super.setSelectedCategory(category)
		if (ORIGINAL_KEY == category.key) {
			onIconSelectedFromPalette(null, null)
		}
	}

	override fun createCardController(): EditorIconCardController =
		object : EditorIconCardController(app, this) {
			override fun onBindCardContent(
				activity: FragmentActivity, container: ViewGroup,
				nightMode: Boolean, usedOnMap: Boolean
			) {
				container.removeAllViews()
				val category = selectedState?.tag as? IconsCategory
				if (ORIGINAL_KEY == category?.key) {
					UiUtilities.getInflater(activity, nightMode)
						.inflate(R.layout.list_item_divider_with_padding_basic, container, true)
					container.addView(DescriptionCard(activity, R.string.original_icon_description).build())
				} else {
					paletteController.setIcons(selectedCategoryIconKeys)
					paletteController.setSelectedIcon(selectedIconKey)
					container.addView(IconsPaletteCard(activity, paletteController, usedOnMap).build())
				}
			}
		}
}
