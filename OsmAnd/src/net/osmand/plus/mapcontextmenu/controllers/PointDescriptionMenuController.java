package net.osmand.plus.mapcontextmenu.controllers;

import static net.osmand.aidlapi.OsmAndCustomizationConstants.CONTEXT_MENU_AVOID_ROADS_ID;

import android.content.Intent;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;

import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.download.DownloadActivity;
import net.osmand.plus.download.DownloadResources;
import net.osmand.plus.download.local.LocalItemType;
import net.osmand.plus.download.local.LocalItemUtils;
import net.osmand.plus.helpers.FileNameTranslationHelper;
import net.osmand.plus.mapcontextmenu.MenuBuilder;
import net.osmand.plus.mapcontextmenu.MenuController;
import net.osmand.plus.mapcontextmenu.TitleButtonController;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.settings.backend.OsmAndAppCustomization;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.util.Algorithms;

import java.util.Date;

public class PointDescriptionMenuController extends MenuController {

	private boolean hasTypeInDescription;

	public PointDescriptionMenuController(@NonNull MapActivity mapActivity,
	                                      @NonNull PointDescription pointDescription) {
		super(new MenuBuilder(mapActivity), pointDescription, mapActivity);
		builder.setShowNearestWiki(true);
		initData();

		OsmandApplication app = mapActivity.getApp();
		RoutingHelper routingHelper = app.getRoutingHelper();
		OsmAndAppCustomization customization = app.getAppCustomization();
		if (customization.isFeatureEnabled(CONTEXT_MENU_AVOID_ROADS_ID)
				&& (routingHelper.isRoutePlanningMode() || routingHelper.isFollowingMode())) {
			leftTitleButtonController = new TitleButtonController(this) {
				@Override
				public void buttonPressed() {
					MapActivity activity = getMapActivity();
					if (activity != null) {
						app.getAvoidSpecificRoads().addImpassableRoad(activity, getLatLon(), false, false, null);
					}
				}
			};
			leftTitleButtonController.caption = mapActivity.getString(R.string.avoid_road);
			leftTitleButtonController.startIconId = R.drawable.ic_action_road_works_dark;
		}
	}

	private void initData() {
		hasTypeInDescription = !Algorithms.isEmpty(getPointDescription().getTypeName());
	}

	@Override
	protected void setObject(Object object) {
		initData();
	}

	@Override
	protected Object getObject() {
		return null;
	}

	@Override
	public boolean displayStreetNameInTitle() {
		return true;
	}

	@Override
	public boolean displayDistanceDirection() {
		return true;
	}

	@Override
	public Drawable getRightIcon() {
		return getIcon(getPointDescription().getItemIcon());
	}

	@Override
	public Drawable getSecondLineTypeIcon() {
		if (hasTypeInDescription) {
			return getIcon(R.drawable.ic_action_group_name_16);
		} else {
			return null;
		}
	}

	@NonNull
	@Override
	public String getTypeStr() {
		if (hasTypeInDescription) {
			return getPointDescription().getTypeName();
		} else {
			return "";
		}
	}

	@NonNull
	@Override
	public String getCommonTypeStr() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			return mapActivity.getString(R.string.shared_string_location);
		} else {
			return "";
		}
	}

	@Override
	public void addPlainMenuItems(String typeStr, PointDescription pointDescription, LatLon latLon) {
		super.addPlainMenuItems(typeStr, pointDescription, latLon);

		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			addOfflineMapItems(mapActivity, latLon);
		}
	}

	private void addOfflineMapItems(@NonNull MapActivity mapActivity, @NonNull LatLon latLon) {
		OsmandApplication app = mapActivity.getApp();
		DownloadResources downloadResources = app.getDownloadThread().getIndexes();
		for (String fileName : downloadResources.getRegionMapFileNamesAt(latLon)) {
			String mapName = FileNameTranslationHelper.getFileName(app, app.getRegions(), fileName, " ", false, false);
			if (Algorithms.isEmpty(mapName)) {
				continue;
			}
			Date date = LocalItemUtils.getInstalledDate(app, app.getAppPath(fileName), LocalItemType.MAP_DATA);
			String text = app.getString(R.string.ltr_or_rtl_combine_via_bold_point, mapName,
					OsmAndFormatter.getFormattedDate(app, date.getTime()));
			String buttonText = downloadResources.isItemOutdated(fileName) ? app.getString(R.string.update_is_available) : null;
			addPlainMenuItem(R.drawable.ic_map, buttonText, text, app.getString(R.string.shared_string_map), false, false,
					v -> openMapDownloads(mapName));
		}
	}

	private void openMapDownloads(@NonNull String mapName) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			Intent intent = new Intent(mapActivity, mapActivity.getApp().getAppCustomization().getDownloadActivity());
			intent.putExtra(DownloadActivity.REGION_TO_SEARCH, mapName);
			AndroidUtils.startActivityIfSafe(mapActivity, intent);
		}
	}

	@Override
	public boolean needStreetName() {
		return !getPointDescription().isAddress();
	}
}
