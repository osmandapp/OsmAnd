package net.osmand.plus.views.mapwidgets.widgets;

import static net.osmand.plus.views.mapwidgets.WidgetType.GPS_INFO;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.OsmAndLocationProvider.GPSInfo;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.activities.actions.GpsStatusApps;
import net.osmand.plus.activities.actions.StartGPSStatus;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.widgets.popup.PopUpMenuItem;

import java.util.ArrayList;
import java.util.List;

public class GpsInfoWidget extends SimpleWidget {

	private int usedSatellites = -1;
	private int foundSatellites = -1;

	public GpsInfoWidget(@NonNull OsmandApplication app, @Nullable MapActivity mapActivity, @Nullable String customId, @Nullable WidgetsPanel widgetsPanel) {
		super(app, mapActivity, GPS_INFO, customId, widgetsPanel);
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		setIcons(GPS_INFO);
		setText(null, null);
	}

	@Override
	protected View.OnClickListener getOnClickListener() {
		return v -> new StartGPSStatus(mapActivity).run();
	}

	@Nullable
	@Override
	protected List<PopUpMenuItem> getWidgetActions() {
		List<PopUpMenuItem> actions = new ArrayList<>();
		UiUtilities uiUtilities = app.getUIUtilities();
		int iconColor = ColorUtilities.getDefaultIconColor(app, nightMode);
		GpsStatusApps rememberedApp = getRememberedApp();
		String openTitle = rememberedApp != null
				? getString(R.string.ltr_or_rtl_combine_via_space, getString(R.string.shared_string_open), rememberedApp.stringRes)
				: getString(R.string.shared_string_open);
		actions.add(new PopUpMenuItem.Builder(app)
				.setIcon(uiUtilities.getPaintedIcon(R.drawable.ic_action_external_link, iconColor))
				.setTitle(openTitle)
				.setOnClickListener(item -> new StartGPSStatus(mapActivity).run())
				.showTopDivider(true)
				.create());
		if (rememberedApp != null) {
			actions.add(new PopUpMenuItem.Builder(app)
					.setIcon(uiUtilities.getPaintedIcon(R.drawable.ic_action_reset, iconColor))
					.setTitleId(R.string.gps_status_reset_app_choice)
					.setOnClickListener(item -> settings.GPS_STATUS_APP.resetToDefault())
					.create());
		}
		return actions;
	}

	@Nullable
	private GpsStatusApps getRememberedApp() {
		String appName = settings.GPS_STATUS_APP.get();
		for (GpsStatusApps gpsStatusApp : GpsStatusApps.values()) {
			if (!appName.isEmpty() && gpsStatusApp.appName.equals(appName)) {
				return gpsStatusApp;
			}
		}
		return null;
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		GPSInfo gpsInfo = locationProvider.getGPSInfo();
		if (isUpdateNeeded()
				|| gpsInfo.usedSatellites != usedSatellites
				|| gpsInfo.foundSatellites != foundSatellites) {
			usedSatellites = gpsInfo.usedSatellites;
			foundSatellites = gpsInfo.foundSatellites;
			setText(gpsInfo.usedSatellites + "/" + gpsInfo.foundSatellites, "");
		}
	}
}