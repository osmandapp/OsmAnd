package net.osmand.plus.settings.backend;

import static net.osmand.plus.settings.backend.ApplicationMode.CAR;
import static net.osmand.plus.settings.backend.ApplicationMode.CUSTOM_MODE_KEY_SEPARATOR;

import androidx.annotation.NonNull;

import com.google.gson.annotations.Expose;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.profiles.ProfileIcons;
import net.osmand.plus.profiles.ProfileIconColors;
import net.osmand.plus.routing.RouteService;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.util.Algorithms;

import java.util.Set;

public class ApplicationModeBean {
	@Expose
	public String stringKey;
	@Expose
	public String userProfileName;
	@Expose
	public String parent;
	@Expose
	public String iconName = "ic_world_globe_dark";
	@Expose
	public ProfileIconColors iconColor = ProfileIconColors.DEFAULT;
	@Expose
	public Integer customIconColor;
	@Expose
	public String routingProfile;
	@Expose
	public RouteService routeService = RouteService.OSMAND;
	@Expose
	public String locIcon;
	@Expose
	public String navIcon;
	@Expose
	public Float locIconSize;
	@Expose
	public Float navIconSize;
	@Expose
	public int order = -1;
	@Expose
	public int version = -1;


	public static void checkAndReplaceInvalidValues(@NonNull OsmandApplication app,
			@NonNull ApplicationModeBean modeBean) {
		if (ApplicationMode.isCustomProfile(modeBean.stringKey)) {
			checkAndReplaceInvalidParent(modeBean);
		}
		checkAndReplaceInvalidIconName(app, modeBean);
	}

	private static void checkAndReplaceInvalidParent(@NonNull ApplicationModeBean modeBean) {
		ApplicationMode parent = ApplicationMode.valueOfStringKey(modeBean.parent, null);
		if (parent == null) {
			if (!Algorithms.isEmpty(modeBean.parent)) {
				int index = modeBean.parent.indexOf(CUSTOM_MODE_KEY_SEPARATOR);
				if (index > 0) {
					String parentKey = modeBean.parent.substring(0, index);
					parent = ApplicationMode.valueOfStringKey(parentKey, null);
				}
			}
			if (parent == null) {
				parent = CAR;
			}
			modeBean.parent = parent.getStringKey();
		}
	}

	private static void checkAndReplaceInvalidIconName(@NonNull OsmandApplication app,
			@NonNull ApplicationModeBean modeBean) {
		String canonicalIconName = ProfileIcons.getCanonicalIconName(app, modeBean.iconName);
		if (!Algorithms.isEmpty(canonicalIconName)) {
			modeBean.iconName = canonicalIconName;
		}
		if (AndroidUtils.getDrawableId(app, modeBean.iconName) == 0) {
			ApplicationMode appMode = ApplicationMode.valueOfStringKey(modeBean.stringKey, null);
			if (appMode == null) {
				appMode = ApplicationMode.valueOfStringKey(modeBean.parent, null);
			}
			if (appMode != null) {
				modeBean.iconName = appMode.getIconName();
			}
		}
	}

	@NonNull
	public static Set<String> getAppModeBeanPrefsIds(@NonNull OsmandApplication app) {
		OsmandSettings settings = app.getSettings();
		return Set.of(
				settings.ICON_COLOR.getId(),
				settings.CUSTOM_ICON_COLOR.getId(),
				settings.ICON_RES_NAME.getId(),
				settings.PARENT_APP_MODE.getId(),
				settings.ROUTING_PROFILE.getId(),
				settings.ROUTE_SERVICE.getId(),
				settings.USER_PROFILE_NAME.getId(),
				settings.LOCATION_ICON.getId(),
				settings.NAVIGATION_ICON.getId(),
				settings.LOCATION_ICON_SIZE.getId(),
				settings.COURSE_ICON_SIZE.getId(),
				settings.APP_MODE_ORDER.getId()
		);
	}
}
