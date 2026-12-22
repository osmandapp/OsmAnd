package net.osmand.plus.mapcontextmenu.controllers;

import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.appcompat.content.res.AppCompatResources;

import net.osmand.Location;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.plus.OsmAndLocationProvider.GPSInfo;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.gpsstatus.GpsStatusBottomSheet;
import net.osmand.plus.gpsstatus.LocationFix;
import net.osmand.plus.mapcontextmenu.MenuBuilder;
import net.osmand.plus.mapcontextmenu.MenuController;
import net.osmand.plus.utils.OsmAndFormatter;

public class MyLocationMenuController  extends MenuController {

	public MyLocationMenuController(@NonNull MapActivity mapActivity, @NonNull PointDescription pointDescription) {
		super(new MenuBuilder(mapActivity), pointDescription, mapActivity);
		builder.setShowNearestWiki(true);
	}

	@Override
	protected void setObject(Object object) {
	}

	@Override
	protected Object getObject() {
		return getLatLon();
	}

	@NonNull
	@Override
	public String getTypeStr() {
		return getPointDescription().getTypeName();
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

	@NonNull
	@Override
	public CharSequence getAdditionalInfoStr() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity == null) {
			return "";
		}
		OsmandApplication app = mapActivity.getApp();
		GPSInfo gpsInfo = app.getLocationProvider().getGPSInfo();
		String info = app.getString(R.string.ltr_or_rtl_combine_via_colon, app.getString(R.string.gps_satellites),
				gpsInfo.usedSatellites + "/" + gpsInfo.foundSatellites);
		Location location = app.getLocationProvider().getLastKnownLocation();
		if (location == null) {
			return info;
		}
		if (location.hasAccuracy()) {
			String accuracy = app.getString(R.string.ltr_or_rtl_combine_via_colon, app.getString(R.string.accuracy),
					OsmAndFormatter.getFormattedDistance(location.getAccuracy(), app));
			info = app.getString(R.string.ltr_or_rtl_combine_via_bold_point, accuracy, info);
		}
		LocationFix fix = LocationFix.of(location, gpsInfo);
		return fix == null ? info
				: app.getString(R.string.ltr_or_rtl_combine_via_bold_point, app.getString(fix.getTitleId()), info);
	}

	@Override
	public int getAdditionalInfoColorId() {
		return R.color.icon_color_default_light;
	}

	@Override
	public void addPlainMenuItems(String typeStr, PointDescription pointDescription, LatLon latLon) {
		super.addPlainMenuItems(typeStr, pointDescription, latLon);
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			GPSInfo gpsInfo = mapActivity.getApp().getLocationProvider().getGPSInfo();
			String satellites = mapActivity.getString(R.string.gps_satellites_used_visible,
					gpsInfo.usedSatellites, gpsInfo.foundSatellites);
			addPlainMenuItem(R.drawable.ic_action_antenna, null, satellites,
					mapActivity.getString(R.string.gps_satellites), false, false,
					v -> GpsStatusBottomSheet.showInstance(mapActivity.getSupportFragmentManager()));
		}
	}

	@Override
	public boolean needStreetName() {
		return true;
	}

	@Override
	public Drawable getRightIcon() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			return AppCompatResources.getDrawable(mapActivity, R.drawable.ic_action_location_color);
		} else {
			return null;
		}
	}
}
