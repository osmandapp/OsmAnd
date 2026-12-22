package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.constraints.ConstraintManager
import androidx.car.app.model.*
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.R
import net.osmand.plus.auto.HomeWorkPoints
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.utils.AndroidUtils

class FavoriteGroupsScreen(
    carContext: CarContext,
    private val settingsAction: Action) : BaseAndroidAutoScreen(carContext) {

    private val homeWorkPoints = HomeWorkPoints(app)

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                recenterMap()
            }
        })
    }

    @Suppress("DEPRECATION") // PlaceListNavigationTemplate, needs migration to MapWithContentTemplate
    override fun getTemplate(): Template {
        val templateBuilder = androidx.car.app.navigation.model.PlaceListNavigationTemplate.Builder()
        if (pageLoading) {
            templateBuilder.setLoading(true)
        } else {
            val listBuilder = ItemList.Builder()
            setupFavoriteGroups(listBuilder)
            templateBuilder.setItemList(listBuilder.build())
        }
        return templateBuilder
            .setTitle(app.getString(R.string.shared_string_favorites))
            .setActionStrip(ActionStrip.Builder().addAction(createSearchAction()).build())
            .setHeaderAction(Action.BACK)
            .build()
    }

    override fun getConstraintLimitType(): Int {
        return ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST
    }

    private fun setupFavoriteGroups(listBuilder: ItemList.Builder) {
        val rows = ArrayList<() -> Row>()
        for (point in homeWorkPoints.getPoints()) {
            rows.add {
                homeWorkPoints.createRow(point) {
                    openRoutePreview(settingsAction, homeWorkPoints.createSearchResult(point))
                }
            }
        }
        rows.add { createLastModifiedRow() }
        favoriteGroups.forEach { group -> rows.add { createGroupRow(group) } }

        pages.getPage(rows, contentLimit).forEach { createRow -> listBuilder.addItem(createRow()) }
        if (pages.hasNext) {
            listBuilder.addItem(createNextPageRow())
        }
    }

    private fun createLastModifiedRow(): Row {
        val icon = CarIcon.Builder(IconCompat.createWithResource(app, R.drawable.ic_action_history))
            .setTint(
                CarColor.createCustom(
                    app.getColor(R.color.icon_color_osmand_light),
                    app.getColor(R.color.icon_color_osmand_dark)))
            .build()
        return Row.Builder()
            .setTitle(app.getString(R.string.sort_last_modified))
            .setImage(icon)
            .setBrowsable(true)
            .setOnClickListener { onClickFavoriteGroup(null) }
            .build()
    }

    private fun createGroupRow(group: FavoriteGroup): Row {
        var groupIcon = app.favoritesHelper.getColoredIconForGroup(group.name)
        if (groupIcon == null) {
            val colorId =
                if (!carContext.isDarkMode) R.color.icon_color_default_light else R.color.icon_color_secondary_dark
            groupIcon = app.uiUtilities.getIcon(R.drawable.ic_action_group_name_16, colorId)
        }
        val rowBuilder = Row.Builder()
            .setTitle(group.getDisplayName(app))
            .setBrowsable(true)
            .setOnClickListener { onClickFavoriteGroup(group) }
        groupIcon?.let {
            rowBuilder.setImage(CarIcon.Builder(
                IconCompat.createWithBitmap(AndroidUtils.drawableToBitmap(it))).build())
        }
        return rowBuilder.build()
    }

    private fun onClickFavoriteGroup(group: FavoriteGroup?) {
        screenManager.push(
            FavoritesScreen(
                carContext,
                settingsAction,
                group)
        )
    }

    private val favoriteGroups: List<FavoriteGroup>
        private get() = app.favoritesHelper.favoriteGroups

}