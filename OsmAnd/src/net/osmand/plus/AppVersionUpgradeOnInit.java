package net.osmand.plus;

import static net.osmand.osm.OsmRouteType.BICYCLE;
import static net.osmand.osm.OsmRouteType.HIKING;
import static net.osmand.plus.configmap.ConfigureMapMenu.ALPINE_HIKING_SCALE_SCHEME_ATTR;
import static net.osmand.plus.configmap.routes.RouteUtils.CYCLE_NODE_NETWORK_ROUTES_ATTR;
import static net.osmand.plus.configmap.routes.RouteUtils.SHOW_MTB_SCALE_IMBA_TRAILS;
import static net.osmand.plus.configmap.routes.RouteLayersHelper.CAI_CLASS;
import static net.osmand.plus.configmap.routes.RouteLayersHelper.CAI_SCALE_SCHEME;
import static net.osmand.plus.configmap.routes.RouteLayersHelper.HIKING_MARKER_COLOR_VALUE;
import static net.osmand.plus.configmap.routes.RouteLayersHelper.HIKING_NETWORK_COLOR_VALUE;
import static net.osmand.plus.configmap.routes.RouteLayersHelper.HIKING_NODE_NETWORKS_VALUE;
import static net.osmand.plus.configmap.routes.RouteLayersHelper.SAC_CLASS;
import static net.osmand.plus.AppInitEvents.FAVORITES_INITIALIZED;
import static net.osmand.plus.download.local.LocalItemType.MAP_DATA;
import static net.osmand.plus.download.local.LocalItemType.ROAD_DATA;
import static net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin.AV_DEFAULT_ACTION_AUDIO;
import static net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin.AV_DEFAULT_ACTION_CHOOSE;
import static net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin.AV_DEFAULT_ACTION_PHOTO;
import static net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin.AV_DEFAULT_ACTION_VIDEO;
import static net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin.DEFAULT_ACTION_SETTING_ID;
import static net.osmand.plus.plugins.srtm.TerrainMode.DEFAULT_KEY;
import static net.osmand.plus.plugins.srtm.TerrainMode.TerrainType.HEIGHT;
import static net.osmand.plus.settings.backend.backup.exporttype.AbstractMapExportType.OFFLINE_MAPS_EXPORT_TYPE_KEY;
import static net.osmand.plus.settings.enums.LocalSortMode.COUNTRY_NAME_ASCENDING;
import static net.osmand.plus.settings.fragments.RouteParametersFragment.DISABLE_MODE;
import static net.osmand.plus.settings.fragments.RouteParametersFragment.DISABLE_OFFROUTE_RECALC;
import static net.osmand.plus.settings.fragments.RouteParametersFragment.ROUTING_RECALC_DISTANCE;
import static net.osmand.plus.views.mapwidgets.MapWidgetRegistry.COLLAPSED_PREFIX;
import static net.osmand.plus.views.mapwidgets.MapWidgetRegistry.HIDE_PREFIX;
import static net.osmand.plus.views.mapwidgets.MapWidgetRegistry.SETTINGS_SEPARATOR;
import static net.osmand.plus.views.mapwidgets.WidgetType.*;
import static net.osmand.plus.views.mapwidgets.WidgetsPanel.PAGE_SEPARATOR;
import static net.osmand.plus.views.mapwidgets.WidgetsPanel.WIDGET_SEPARATOR;
import static net.osmand.plus.views.mapwidgets.configure.buttons.QuickActionButtonState.DEFAULT_BUTTON_ID;
import static net.osmand.plus.views.mapwidgets.widgetstates.ResizableWidgetState.SIMPLE_WIDGET_SIZE_ID;
import static net.osmand.router.GeneralRouter.VEHICLE_HEIGHT;
import static net.osmand.router.GeneralRouter.VEHICLE_LENGTH;
import static net.osmand.router.GeneralRouter.VEHICLE_WEIGHT;
import static net.osmand.router.GeneralRouter.VEHICLE_WIDTH;

import android.annotation.SuppressLint;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import net.osmand.LocationConvert;
import net.osmand.data.LatLon;
import net.osmand.data.SpecialPointType;
import net.osmand.plus.api.SettingsAPI;
import net.osmand.plus.backup.BackupUtils;
import net.osmand.plus.card.color.palette.migration.ColorsMigrationAlgorithmV1;
import net.osmand.plus.card.color.palette.migration.ColorsMigrationAlgorithmV2;
import net.osmand.plus.download.local.LocalItemUtils;
import net.osmand.plus.keyevent.devices.KeyboardDeviceProfile;
import net.osmand.plus.keyevent.devices.ParrotDeviceProfile;
import net.osmand.plus.keyevent.devices.WunderLINQDeviceProfile;
import net.osmand.plus.gallery.attached.helpers.AttachedMediaDataHelper;
import net.osmand.plus.mapmarkers.MarkersDb39HelperLegacy;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.externalsensors.ExternalSensorsPlugin;
import net.osmand.plus.plugins.aistracker.AisTrackerPlugin;
import net.osmand.plus.plugins.audionotes.AudioVideoNotesPlugin;
import net.osmand.plus.plugins.srtm.TerrainMode;
import net.osmand.plus.profiles.LocationIcon;
import net.osmand.plus.profiles.ProfileIcons;
import net.osmand.plus.quickaction.MapButtonsHelper;
import net.osmand.plus.resources.migration.MergeAssetFilesVersionAlgorithm;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.ApplicationModeBean;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.WidgetsAvailabilityHelper;
import net.osmand.plus.settings.backend.backup.SettingsHelper;
import net.osmand.plus.settings.backend.backup.exporttype.ExportType;
import net.osmand.plus.settings.backend.preferences.*;
import net.osmand.plus.settings.coordinates.BuiltInCoordinateFormat;
import net.osmand.plus.settings.coordinates.CoordinateFormatSettingsStorage;
import net.osmand.plus.settings.enums.CompassMode;
import net.osmand.plus.settings.enums.GridFormat;
import net.osmand.plus.settings.enums.LocalSortMode;
import net.osmand.plus.settings.enums.PanelBackgroundMode;
import net.osmand.plus.settings.enums.ScreenLayoutMode;
import net.osmand.plus.settings.enums.WidgetSize;
import net.osmand.plus.views.layers.RadiusRulerControlLayer.RadiusRulerMode;
import net.osmand.plus.views.mapwidgets.MapWidgetInfo;
import net.osmand.plus.views.mapwidgets.WidgetGroup;
import net.osmand.plus.views.mapwidgets.WidgetType;
import net.osmand.plus.views.mapwidgets.WidgetsIdsMapper;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.configure.appearance.PanelAppearanceSettings;
import net.osmand.plus.views.mapwidgets.configure.buttons.QuickActionButtonState;
import net.osmand.plus.views.mapwidgets.widgetstates.RouteInfoWidgetState;
import net.osmand.shared.settings.coordinates.CoordinateFormatIds;
import net.osmand.util.Algorithms;

import org.json.JSONException;
import org.json.JSONObject;

import java.lang.reflect.Type;
import java.util.*;

public class AppVersionUpgradeOnInit {

	private static final String FIRST_TIME_APP_RUN = "FIRST_TIME_APP_RUN";
	private static final String VERSION_INSTALLED_NUMBER = "VERSION_INSTALLED_NUMBER";
	private static final String NUMBER_OF_STARTS = "NUMBER_OF_STARTS";
	private static final String FIRST_INSTALLED = "FIRST_INSTALLED";
	private static final String UPDATE_TIME_MS = "UPDATE_TIME_MS";

	// 22 - 2.2
	public static final int VERSION_2_2 = 22;
	// 23 - 2.3
	public static final int VERSION_2_3 = 23;
	// 32 - 3.2
	public static final int VERSION_3_2 = 32;
	// 35 - 3.5
	public static final int VERSION_3_5 = 35;
	// 36 - 3.6
	public static final int VERSION_3_6 = 36;
	// 37 - 3.7
	public static final int VERSION_3_7 = 37;
	// 3701 - 3.7-01 (4 digits version)
	// Each upgrade should have independent version!
	// So, we could have multiple upgrades per 1 release i.e. 3701, 3702, 3703, ... - will be for 3.7
	public static final int VERSION_3_7_01 = 3701;
	// 3800 - 3.8-00
	public static final int VERSION_3_8_00 = 3800;
	// 4000 - 4.0-00
	public static final int VERSION_4_0_00 = 4000;
	// 4001 - 4.0-01
	public static final int VERSION_4_0_01 = 4001;
	// 4002 - 4.0-02
	public static final int VERSION_4_0_02 = 4002;
	// 4003 - 4.0-03 (Migrate state dependent widgets)
	public static final int VERSION_4_0_03 = 4003;
	// 4004 - 4.0-04 (Migrate Radius ruler widget preference)
	public static final int VERSION_4_0_04 = 4004;
	// 4005 - 4.0-05 (Revert Radius ruler widget preference migration)
	public static final int VERSION_4_0_05 = 4005;
	// 4006 - 4.0-06 (Merge widgets: Intermediate time to go and Intermediate arrival time, Time to go and Arrival time)
	public static final int VERSION_4_0_06 = 4006;
	// 4007 - 4.0-07 (Update type of "Selected POI" preference)
	public static final int VERSION_4_3_01 = 4301;

	public static final int VERSION_4_4_01 = 4401;
	// 4402 - 4.4-02 (Increase accuracy of vehicle sizes limits)
	public static final int VERSION_4_4_02 = 4402;
	public static final int VERSION_4_6_05 = 4605;
	// 4606 - 4.6-06 (Change external input device preference type from integer to string)
	public static final int VERSION_4_6_06 = 4606;
	// 4607 - 4.6-07 (Migrate custom input devices preference from global to profile dependent)
	public static final int VERSION_4_6_07 = 4607;
	// 4608 - 4.6-08 (Expand the list of export types by dividing the general offline maps' type into subtypes)
	public static final int VERSION_4_6_08 = 4608;
	public static final int VERSION_4_6_09 = 4609;
	public static final int VERSION_4_6_10 = 4610;
	// 4701 - 4.7-01 (Migrate from simple color ints to using of wrapper with additional information PaletteColor)
	public static final int VERSION_4_7_01 = 4701;
	public static final int VERSION_4_7_02 = 4702;
	public static final int VERSION_4_7_03 = 4703;
	public static final int VERSION_4_7_04 = 4704;
	// 4705 - 4.7-05 (Migrate from using preferences for colors storing to using external file)
	public static final int VERSION_4_7_05 = 4705;
	// 4706 - 4.7-06 (Import location 3D icon models)
	public static final int VERSION_4_7_06 = 4706;
	// 4707 - 4.7-07 (Migrate chosen 3D model key to 2D icon base key)
	public static final int VERSION_4_7_07 = 4707;
	// 4801 - 4.8-01 (Migrate north is up compass mode to manually rotated)
	public static final int VERSION_4_8_01 = 4801;
	public static final int VERSION_4_8_02 = 4802;
	// 4803 - 4.8-03 (Merge asset files versions)
	public static final int VERSION_4_8_03 = 4803;
	public static final int VERSION_5_0_00 = 5000;
	public static final int VERSION_5_0_01 = 5001;
	// 5005 - (Resend user purchases)
	public static final int VERSION_5_0_05 = 5005;
	public static final int VERSION_5_1_00 = 5100;
	// 5101 - 5.1-01 (Migrate show_next_turn_info to widget-specific preference)
	public static final int VERSION_5_1_01 = 5101;
	public static final int VERSION_5_2_04 = 5204;
	public static final int VERSION_5_3_00 = 5300;
	public static final int VERSION_5_3_01 = 5301;
	public static final int VERSION_5_3_02 = 5302;
	public static final int VERSION_5_3_04 = 5304;
	public static final int VERSION_5_3_05 = 5305;
	public static final int VERSION_5_3_06 = 5306;
	public static final int VERSION_5_4_01 = 5401;
	// 5402 - 5.4-02 (Migrate the AIS CPA warning time to the CPA master switch)
	public static final int VERSION_5_4_02 = 5402;
	// 5403 - 5.4-03 (Keep the AIS connection of existing users on the default values set up)
	public static final int VERSION_5_4_03 = 5403;
	// 5500 - 5.5-00 (Ask once to update the maps older than the new search, see OutdatedMapsWarning)
	public static final int VERSION_5_5_00 = 5500;
	// 5501 - 5.5-01 (Keep a None chosen for external sensor track recording, see ExternalSensorsPlugin)
	public static final int VERSION_5_5_01 = 5501;
	// 5600 - 5.6-00 (Keep the Medium height of a Route info turned on before Small became its default in Browse map)
	public static final int VERSION_5_6_00 = 5600;

	public static final int VERSION_5_6_01 = 5601;

	public static final int LAST_APP_VERSION = VERSION_5_6_01;

	private static final String VERSION_INSTALLED = "VERSION_INSTALLED";

	private final OsmandApplication app;

	private int prevAppVersion;
	private boolean appVersionChanged;
	private boolean firstTime;

	AppVersionUpgradeOnInit(@NonNull OsmandApplication app) {
		this.app = app;
	}

	@SuppressLint("ApplySharedPref")
	void upgradeVersion(@NonNull SharedPreferences startPrefs, int lastVersion) {
		if (!startPrefs.contains(NUMBER_OF_STARTS)) {
			startPrefs.edit().putInt(NUMBER_OF_STARTS, 1).commit();
		} else {
			startPrefs.edit().putInt(NUMBER_OF_STARTS, startPrefs.getInt(NUMBER_OF_STARTS, 0) + 1).commit();
		}
		if (!startPrefs.contains(FIRST_INSTALLED)) {
			startPrefs.edit().putLong(FIRST_INSTALLED, System.currentTimeMillis()).commit();
		}
		if (!startPrefs.contains(UPDATE_TIME_MS)) {
			startPrefs.edit().putLong(UPDATE_TIME_MS, System.currentTimeMillis()).commit();
		}
		if (!startPrefs.contains(FIRST_TIME_APP_RUN)) {
			firstTime = true;
			startPrefs.edit().putBoolean(FIRST_TIME_APP_RUN, true).commit();
			startPrefs.edit().putString(VERSION_INSTALLED, Version.getFullVersion(app)).commit();
			startPrefs.edit().putInt(VERSION_INSTALLED_NUMBER, lastVersion).commit();
		} else {
			prevAppVersion = startPrefs.getInt(VERSION_INSTALLED_NUMBER, 0);
			if (needsUpgrade(startPrefs, lastVersion)) {
				OsmandSettings settings = app.getSettings();
				if (prevAppVersion < VERSION_2_2) {
					settings.SHOW_DASHBOARD_ON_START.set(true);
					settings.SHOW_DASHBOARD_ON_MAP_SCREEN.set(true);
					settings.SHOW_CARD_TO_CHOOSE_DRAWER.set(true);
				}
				if (prevAppVersion < VERSION_3_2) {
					settings.BILLING_PURCHASE_TOKENS_SENT.set("");
				}
				if (prevAppVersion < VERSION_3_5 || Version.getAppVersion(app).equals("3.5.3")
						|| Version.getAppVersion(app).equals("3.5.4")) {
					migratePreferences();
					app.getAppInitializer().addOnProgressListener(
							FAVORITES_INITIALIZED,
							init -> migrateHomeWorkParkingToFavorites()
					);
				}
				if (prevAppVersion < VERSION_3_6) {
					migratePreferences();
				}
				if (prevAppVersion < VERSION_3_7) {
					migrateEnumPreferences();
				}
				if (prevAppVersion < VERSION_3_7_01) {
					app.getAppInitializer().addOnProgressListener(
							FAVORITES_INITIALIZED,
							init -> app.getFavoritesHelper().fixBlackBackground()
					);
				}
				if (prevAppVersion < VERSION_3_8_00) {
					migrateQuickActionStates();
				}
				if (prevAppVersion < VERSION_4_0_00) {
					app.getAppInitializer().addOnStartListener(
							init -> new MarkersDb39HelperLegacy(app).migrateMarkersGroups()
					);
				}
				if (prevAppVersion < VERSION_4_0_03) {
					migrateStateDependentWidgets();
				}
				if (prevAppVersion == VERSION_4_0_04) {
					revertRadiusRulerWidgetPreferenceMigration();
				}
				if (prevAppVersion < VERSION_4_0_06) {
					mergeTimeToNavigationPointWidgets();
				}
				if (prevAppVersion < VERSION_4_3_01) {
					updateSelectedPoiPreference();
				}
				if (prevAppVersion < VERSION_4_4_02) {
					increaseVehicleSizeLimitsAccuracy();
				}
				if (prevAppVersion < VERSION_4_6_05) {
					updateWidgetPages(settings);
					migrateVerticalWidgetToCustomId(settings);
				}
				if (prevAppVersion < VERSION_4_6_06) {
					updateExternalInputDevicePreferenceType();
				}
				if (prevAppVersion < VERSION_4_6_07) {
					migrateCustomInputDevicesPreference();
				}
				if (prevAppVersion < VERSION_4_6_08) {
					migrateFromCommonMapsExportTypeToSubtypes();
				}
				if (prevAppVersion < VERSION_4_6_09) {
					migrateQuickActionButtons();
				}
				if (prevAppVersion < VERSION_4_7_01) {
					ColorsMigrationAlgorithmV1.execute(app);
				}
				if (prevAppVersion < VERSION_4_7_02) {
					migrateVerticalWidgetPanels(settings);
				}
				if (prevAppVersion < VERSION_4_7_03) {
					migrateLocalSorting(settings);
				}
				if (prevAppVersion < VERSION_4_7_04) {
					app.getAppInitializer().addOnStartListener(
							appInitializer -> migrateProfileQuickActionButtons()
					);
				}
				if (prevAppVersion < VERSION_4_7_05) {
					app.getAppInitializer().addOnFinishListener(
							init -> ColorsMigrationAlgorithmV2.execute(app)
					);
				}
				if (prevAppVersion < VERSION_4_7_07) {
					migrate3DModelKey(settings);
				}
				if (prevAppVersion < VERSION_4_8_01) {
					migrateFixedNorthToManualRotatedCompassMode(settings);
				}
				if (prevAppVersion < VERSION_4_8_02) {
					migrateTerrainModeDefaultPreferences(settings);
				}
				boolean mergingAssets = false;
				if (prevAppVersion < VERSION_5_0_00) {
					mergingAssets = true;
					app.getAppInitializer().addOnFinishListener(
							init -> MergeAssetFilesVersionAlgorithm.execute(app)
					);
				}
				if (prevAppVersion < VERSION_5_0_01) {
					migrateSideWidgetsSizePrefToSmall(settings);
				}
				if (prevAppVersion < VERSION_5_0_05) {
					settings.BILLING_PURCHASE_TOKENS_SENT.set("");
				}
				if (prevAppVersion < VERSION_5_1_00 && !mergingAssets) {
					app.getAppInitializer().addOnFinishListener(
							init -> MergeAssetFilesVersionAlgorithm.execute(app)
					);
				}
				if (prevAppVersion < VERSION_5_1_01) {
					migrateShowNextTurnInfoPrefToWidgetSpecific();
				}
				if (prevAppVersion < VERSION_5_2_04) {
					migrateRouteRecalculationValues();
				}
				if (prevAppVersion < VERSION_5_3_00) {
					migrateWidgetPanels();
				}
				if (prevAppVersion < VERSION_5_3_01) {
					migrateWidgetPanelsPages();
				}
				if (prevAppVersion < VERSION_5_3_02) {
					migrateAstronomyPreferences();
				}
				if (prevAppVersion < VERSION_5_3_04) {
					migrateProfileIconsToMx(settings);
				}
				if (prevAppVersion < VERSION_5_3_05) {
					app.getAppInitializer().addOnFinishListener(init -> migrateAudioVideoNotesToFavorites());
				}
				if (prevAppVersion < VERSION_5_3_06) {
					migrateCoordinateFormatSettings(settings);
				}
				if (prevAppVersion < VERSION_5_4_01) {
					app.getAppInitializer().addOnStartListener(
							init -> migrateTransparentWidgetsToPanelsAppearance()
					);
				}
				if (prevAppVersion < VERSION_5_4_02) {
					migrateAisCpaWarningTimeToSwitch(settings);
				}
				if (prevAppVersion < VERSION_5_4_03) {
					migrateAisDefaultConnectionToSetUp(settings);
				}
				if (prevAppVersion < VERSION_5_5_01) {
					app.getAppInitializer().addOnFinishListener(init -> migrateUnsetSensorTrackSources());
				}
				if (prevAppVersion < VERSION_5_6_00) {
					keepRouteInfoHeightTurnedOnByUser();
				}
				if (prevAppVersion < VERSION_5_6_01) {
					migrateRouteSettingsToRenderingClasses(settings);
				}
				startPrefs.edit().putInt(VERSION_INSTALLED_NUMBER, lastVersion).commit();
				startPrefs.edit().putString(VERSION_INSTALLED, Version.getFullVersion(app)).commit();
				startPrefs.edit().putLong(UPDATE_TIME_MS, System.currentTimeMillis()).commit();
				appVersionChanged = true;
			}
		}
	}

	private boolean needsUpgrade(SharedPreferences startPrefs, int maxVersion) {
		return !(Version.getFullVersion(app)).equals(startPrefs.getString(VERSION_INSTALLED, "")) || prevAppVersion < maxVersion;
	}

	boolean isAppVersionChanged() {
		return appVersionChanged;
	}

	int getPrevAppVersion() {
		return prevAppVersion;
	}

	public void resetFirstTimeRun(SharedPreferences startPrefs) {
		if (startPrefs != null) {
			startPrefs.edit().remove(FIRST_TIME_APP_RUN).commit();
		}
	}

	public int getNumberOfStarts(SharedPreferences startPrefs) {
		if (startPrefs == null) {
			return 0;
		}
		return startPrefs.getInt(NUMBER_OF_STARTS, 1);
	}

	public long getFirstInstalledDays(SharedPreferences startPrefs) {
		long time = getFirstInstalledTime(startPrefs);
		return (System.currentTimeMillis() - time) / (1000L * 24L * 60L * 60L);
	}

	public long getFirstInstalledTime(SharedPreferences startPrefs) {
		return startPrefs != null ? startPrefs.getLong(FIRST_INSTALLED, 0) : 0;
	}

	public long getUpdateVersionTime(SharedPreferences startPrefs) {
		return startPrefs != null ? startPrefs.getLong(UPDATE_TIME_MS, 0) : 0;
	}

	public boolean isFirstTime() {
		return firstTime;
	}

	public void migratePreferences() {
		OsmandSettings settings = app.getSettings();
		migrateEnumPreferences();
		SharedPreferences globalSharedPreferences = (SharedPreferences) settings.getGlobalPreferences();
		Map<String, ?> globalPrefsMap = globalSharedPreferences.getAll();
		for (Map.Entry<String, ?> entry : globalPrefsMap.entrySet()) {
			String key = entry.getKey();
			OsmandPreference<?> pref = settings.getPreference(key);
			if (pref instanceof CommonPreference) {
				CommonPreference<?> commonPreference = (CommonPreference<?>) pref;
				if (!commonPreference.isGlobal()) {
					for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
						if (!commonPreference.isSetForMode(mode) && !commonPreference.hasDefaultValueForMode(mode)) {
							settings.setPreference(key, entry.getValue(), mode);
						}
					}
				}
			}
		}
		SharedPreferences defaultProfilePreferences = (SharedPreferences) settings.getProfilePreferences(ApplicationMode.DEFAULT);
		Map<String, ?> defaultPrefsMap = defaultProfilePreferences.getAll();
		for (Map.Entry<String, ?> entry : defaultPrefsMap.entrySet()) {
			String key = entry.getKey();
			OsmandPreference<?> pref = settings.getPreference(key);
			if (pref instanceof CommonPreference) {
				CommonPreference<?> commonPreference = (CommonPreference<?>) pref;
				if (commonPreference.isGlobal() && !commonPreference.isSet()) {
					settings.setPreference(key, entry.getValue());
				}
			}
		}
		for (OsmandPreference<?> pref : getGeneralPrefs()) {
			if (pref instanceof CommonPreference) {
				CommonPreference<?> commonPref = (CommonPreference<?>) pref;
				Object defaultVal = commonPref.getModeValue(ApplicationMode.DEFAULT);
				for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
					if (!commonPref.isSetForMode(mode) && !commonPref.hasDefaultValueForMode(mode)) {
						settings.setPreference(commonPref.getId(), defaultVal, mode);
					}
				}
			}
		}
		String json = settings.getSettingsAPI().getString(settings.getGlobalPreferences(), "custom_app_profiles", "");
		if (!Algorithms.isEmpty(json)) {
			Gson gson = new GsonBuilder().excludeFieldsWithoutExposeAnnotation().create();
			Type t = new TypeToken<ArrayList<ApplicationModeBean>>() {
			}.getType();
			List<ApplicationModeBean> customProfiles = gson.fromJson(json, t);
			if (!Algorithms.isEmpty(customProfiles)) {
				for (ApplicationModeBean modeBean : customProfiles) {
					ApplicationMode.ApplicationModeBuilder builder = ApplicationMode.fromModeBean(app, modeBean);
					ApplicationMode.saveProfile(builder, app);
				}
			}
		}
	}

	public void migrateEnumPreferences() {
		OsmandSettings settings = app.getSettings();
		for (OsmandPreference<?> pref : settings.getRegisteredPreferences().values()) {
			if (pref instanceof EnumStringPreference) {
				EnumStringPreference<?> enumPref = (EnumStringPreference<?>) pref;
				if (enumPref.isGlobal()) {
					migrateEnumPref(enumPref, (SharedPreferences) settings.getGlobalPreferences());
				} else {
					for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
						migrateEnumPref(enumPref, (SharedPreferences) settings.getProfilePreferences(mode));
					}
				}
			}
		}
	}

	private void migrateQuickActionStates() {
		OsmandSettings settings = app.getSettings();
		String json = settings.getSettingsAPI().getString(settings.getGlobalPreferences(), "quick_action_new", "");
		if (!Algorithms.isEmpty(json)) {
			Gson gson = new GsonBuilder().create();
			Type type = new TypeToken<HashMap<String, Boolean>>() {}.getType();
			HashMap<String, Boolean> quickActions = gson.fromJson(json, type);
			if (!Algorithms.isEmpty(quickActions)) {
				for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
					setQuickActions(quickActions, mode);
				}
			}
		}
	}

	private void setQuickActions(@NonNull Map<String, Boolean> quickActions, @NonNull ApplicationMode mode) {
		OsmandSettings settings = app.getSettings();
		CommonPreference<Boolean> preference = settings.registerBooleanPreference("quick_action_state", false).makeProfile();
		if (!preference.isSetForMode(mode)) {
			Boolean actionState = quickActions.get(mode.getStringKey());
			if (actionState == null) {
				actionState = preference.getDefaultValue();
			}
			preference.setModeValue(mode, actionState);
		}
	}

	private void migrateEnumPref(EnumStringPreference enumPref, SharedPreferences sharedPreferences) {
		Object value = sharedPreferences.getAll().get(enumPref.getId());
		if (value instanceof Integer) {
			int enumIndex = (int) value;
			if (enumIndex >= 0 && enumIndex < enumPref.getValues().length) {
				Enum savedValue = enumPref.getValues()[enumIndex];
				enumPref.setValue(sharedPreferences, savedValue);
			}
		}
	}

	public void migrateHomeWorkParkingToFavorites() {
		OsmandSettings settings = app.getSettings();
		FavouritesHelper favorites = app.getFavoritesHelper();
		SettingsAPI settingsAPI = settings.getSettingsAPI();
		Object globalPreferences = settings.getGlobalPreferences();

		LatLon homePoint = null;
		float lat = settingsAPI.getFloat(globalPreferences, "home_point_lat", 0);
		float lon = settingsAPI.getFloat(globalPreferences, "home_point_lon", 0);
		if (lat != 0 || lon != 0) {
			homePoint = new LatLon(lat, lon);
		}
		LatLon workPoint = null;
		lat = settingsAPI.getFloat(globalPreferences, "work_point_lat", 0);
		lon = settingsAPI.getFloat(globalPreferences, "work_point_lon", 0);
		if (lat != 0 || lon != 0) {
			workPoint = new LatLon(lat, lon);
		}
		if (homePoint != null) {
			favorites.setSpecialPoint(homePoint, SpecialPointType.HOME, null);
		}
		if (workPoint != null) {
			favorites.setSpecialPoint(workPoint, SpecialPointType.WORK, null);
		}
	}


	public OsmandPreference<?>[] getGeneralPrefs() {
		OsmandSettings settings = app.getSettings();
		return new OsmandPreference[] {
				settings.EXTERNAL_INPUT_DEVICE,
				settings.POSITION_PLACEMENT_ON_MAP,
				settings.ROTATE_MAP,
				settings.MAP_SCREEN_ORIENTATION,
				settings.LIVE_MONITORING_URL,
				settings.LIVE_MONITORING_MAX_INTERVAL_TO_SEND,
				settings.LIVE_MONITORING_INTERVAL,
				settings.LIVE_MONITORING,
				settings.SHOW_TRIP_REC_NOTIFICATION,
				settings.AUTO_SPLIT_RECORDING,
				settings.SAVE_TRACK_MIN_SPEED,
				settings.SAVE_TRACK_PRECISION,
				settings.SAVE_TRACK_MIN_DISTANCE,
				settings.SAVE_TRACK_INTERVAL,
				settings.TRACK_STORAGE_DIRECTORY,
				settings.DISABLE_RECORDING_ONCE_APP_KILLED,
				settings.SAVE_TRACK_TO_GPX,
				settings.SAVE_GLOBAL_TRACK_REMEMBER,
				settings.SAVE_GLOBAL_TRACK_INTERVAL,
				settings.MAP_EMPTY_STATE_ALLOWED,
				settings.DO_NOT_USE_ANIMATIONS,
				settings.USE_KALMAN_FILTER_FOR_COMPASS,
				settings.USE_MAGNETIC_FIELD_SENSOR_COMPASS,
				settings.USE_TRACKBALL_FOR_MOVEMENTS,
				settings.SPEED_SYSTEM,
				settings.ANGULAR_UNITS,
				settings.METRIC_SYSTEM,
				settings.DRIVING_REGION,
				settings.DRIVING_REGION_AUTOMATIC
		};
	}

	private void migrateStateDependentWidgets() {
		OsmandSettings settings = app.getSettings();
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			WidgetsIdsMapper idsMapper = new WidgetsIdsMapper();
			idsMapper.addReplacement(INTERMEDIATE_TIME_WIDGET_LEGACY, getIntermediateTimeWidgetId(appMode));
			idsMapper.addReplacement(NAVIGATION_TIME_WIDGET_LEGACY, getTimeWidgetId(appMode));
			idsMapper.addReplacement(BEARING_WIDGET_LEGACY, getBearingWidgetId(appMode));
			idsMapper.addReplacement(AV_NOTES_WIDGET_LEGACY, getAudioVideoNotesWidgetId(appMode));

			if (settings.getMapInfoControls(null).isSetForMode(appMode)) {
				replaceWidgetIds(settings.getMapInfoControls(null), appMode, idsMapper, SETTINGS_SEPARATOR, null);
				hideNotReplacedWidgets(appMode);
			}
			if (settings.RIGHT_WIDGET_PANEL_ORDER.isSetForMode(appMode)) {
				replaceWidgetIds(settings.RIGHT_WIDGET_PANEL_ORDER, appMode, idsMapper, PAGE_SEPARATOR, WIDGET_SEPARATOR);
			}
		}
	}

	@NonNull
	private String getIntermediateTimeWidgetId(@NonNull ApplicationMode appMode) {
		CommonPreference<Boolean> preference = app.getSettings()
				.registerBooleanPreference("show_intermediate_arrival_time", true).makeProfile();
		boolean intermediateArrival = preference.getModeValue(appMode);
		return intermediateArrival ? INTERMEDIATE_ARRIVAL_TIME_LEGACY : INTERMEDIATE_TIME_TO_GO_LEGACY;
	}

	@NonNull
	private String getTimeWidgetId(@NonNull ApplicationMode appMode) {
		CommonPreference<Boolean> preference = app.getSettings()
				.registerBooleanPreference("show_arrival_time", true).makeProfile();
		boolean arrival = preference.getModeValue(appMode);
		return arrival ? ARRIVAL_TIME_LEGACY : TIME_TO_GO_LEGACY;
	}

	@NonNull
	private String getBearingWidgetId(@NonNull ApplicationMode appMode) {
		boolean relativeBearing = app.getSettings()
				.SHOW_RELATIVE_BEARING_OTHERWISE_REGULAR_BEARING.getModeValue(appMode);
		return relativeBearing ? RELATIVE_BEARING.id : MAGNETIC_BEARING.id;
	}

	@NonNull
	private String getAudioVideoNotesWidgetId(@NonNull ApplicationMode appMode) {
		CommonPreference<Integer> widgetState = app.getSettings()
				.registerIntPreference(DEFAULT_ACTION_SETTING_ID, AV_DEFAULT_ACTION_CHOOSE);
		int audioVideoNotesStateId = widgetState.getModeValue(appMode);
		if (audioVideoNotesStateId == AV_DEFAULT_ACTION_AUDIO) {
			return AV_NOTES_RECORD_AUDIO.id;
		} else if (audioVideoNotesStateId == AV_DEFAULT_ACTION_VIDEO) {
			return AV_NOTES_RECORD_VIDEO.id;
		} else if (audioVideoNotesStateId == AV_DEFAULT_ACTION_PHOTO) {
			return AV_NOTES_TAKE_PHOTO.id;
		} else {
			return AV_NOTES_ON_REQUEST.id;
		}
	}

	private void hideNotReplacedWidgets(@NonNull ApplicationMode appMode) {
		OsmandSettings settings = app.getSettings();

		String widgetsVisibilityString = settings.getMapInfoControls(null).getModeValue(appMode);
		List<String> widgetsVisibility = new ArrayList<>(Arrays.asList(widgetsVisibilityString.split(SETTINGS_SEPARATOR)));

		List<String> newWidgetsIds = new ArrayList<>();
		newWidgetsIds.addAll(Arrays.asList(INTERMEDIATE_ARRIVAL_TIME_LEGACY, INTERMEDIATE_TIME_TO_GO_LEGACY,
				ARRIVAL_TIME_LEGACY, TIME_TO_GO_LEGACY));
		newWidgetsIds.addAll(WidgetGroup.BEARING.getWidgetsIds());
		newWidgetsIds.addAll(WidgetGroup.AUDIO_VIDEO_NOTES.getWidgetsIds());

		for (String widgetId : newWidgetsIds) {
			boolean visibilityDefined = widgetsVisibility.contains(widgetId)
					|| widgetsVisibility.contains(COLLAPSED_PREFIX + widgetId)
					|| widgetsVisibility.contains(HIDE_PREFIX + widgetId);
			if (!visibilityDefined && WidgetsAvailabilityHelper.isWidgetVisibleByDefault(app, widgetId, appMode)) {
				widgetsVisibility.add(HIDE_PREFIX + widgetId);
			}
		}

		StringBuilder newWidgetsVisibilityString = new StringBuilder();
		for (String widgetVisibility : widgetsVisibility) {
			newWidgetsVisibilityString.append(widgetVisibility).append(SETTINGS_SEPARATOR);
		}
		settings.getMapInfoControls(null).setModeValue(appMode, newWidgetsVisibilityString.toString());
	}

	private void revertRadiusRulerWidgetPreferenceMigration() {
		OsmandSettings settings = app.getSettings();
		OsmandPreference<Boolean> showRadiusRulerOnMap =
				new BooleanPreference(settings, "show_radius_ruler_on_map", true).makeProfile();
		OsmandPreference<Boolean> showDistanceCircles =
				new BooleanPreference(settings, "show_distance_circles_on_radius_rules", true).makeProfile();
		OsmandPreference<Boolean> radiusRulerNightMode =
				new BooleanPreference(settings, "radius_ruler_night_mode", false).makeProfile();
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			boolean radiusRulerDisabled = showRadiusRulerOnMap.isSetForMode(appMode)
					&& !showRadiusRulerOnMap.getModeValue(appMode);
			boolean distanceCirclesDisabled = showDistanceCircles.isSetForMode(appMode)
					&& !showDistanceCircles.isSetForMode(appMode);
			if (radiusRulerDisabled || distanceCirclesDisabled) {
				settings.RADIUS_RULER_MODE.setModeValue(appMode, RadiusRulerMode.EMPTY);
			} else if (radiusRulerNightMode.isSetForMode(appMode)) {
				boolean nightMode = radiusRulerNightMode.getModeValue(appMode);
				RadiusRulerMode radiusRulerMode = nightMode ? RadiusRulerMode.SECOND : RadiusRulerMode.FIRST;
				settings.RADIUS_RULER_MODE.setModeValue(appMode, radiusRulerMode);
			}
		}
	}

	private void mergeTimeToNavigationPointWidgets() {
		OsmandSettings settings = app.getSettings();
		WidgetsIdsMapper idsMapper = new WidgetsIdsMapper();
		List<String> oldIntermediate = Arrays.asList(INTERMEDIATE_ARRIVAL_TIME_LEGACY, INTERMEDIATE_TIME_TO_GO_LEGACY);
		List<String> oldDestination = Arrays.asList(ARRIVAL_TIME_LEGACY, TIME_TO_GO_LEGACY);
		idsMapper.addReplacement(oldIntermediate, WidgetType.TIME_TO_INTERMEDIATE.id);
		idsMapper.addReplacement(oldDestination, WidgetType.TIME_TO_DESTINATION.id);

		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {

			idsMapper.resetAppliedVisibleReplacements();
			if (settings.LEFT_WIDGET_PANEL_ORDER.isSet()) {
				replaceWidgetIds(settings.LEFT_WIDGET_PANEL_ORDER, appMode, idsMapper, PAGE_SEPARATOR, WIDGET_SEPARATOR);
			}
			if (settings.RIGHT_WIDGET_PANEL_ORDER.isSet()) {
				replaceWidgetIds(settings.RIGHT_WIDGET_PANEL_ORDER, appMode, idsMapper, PAGE_SEPARATOR, WIDGET_SEPARATOR);
			}

			idsMapper.resetAppliedVisibleReplacements();
			if (settings.getMapInfoControls(null).isSet()) {
				replaceWidgetIds(settings.getMapInfoControls(null), appMode, idsMapper, SETTINGS_SEPARATOR, null);
			}
		}
	}

	private void replaceWidgetIds(@NonNull CommonPreference<String> preference,
	                              @NonNull ApplicationMode appMode,
	                              @NonNull WidgetsIdsMapper idsMapper,
	                              @NonNull String firstLevelSeparator,
	                              @Nullable String secondLevelSeparator) {
		String oldValue = preference.getModeValue(appMode);
		List<String> firstLevelSplits = new ArrayList<>(Arrays.asList(oldValue.split(firstLevelSeparator)));
		StringBuilder newValue = new StringBuilder();

		int newFirstLevelsCount = 0;

		for (int i = 0; i < firstLevelSplits.size(); i++) {
			String firstLevelSplit = firstLevelSplits.get(i);
			if (Algorithms.isEmpty(secondLevelSeparator) || !firstLevelSplit.contains(secondLevelSeparator)) {
				String newWidgetId = idsMapper.mapId(firstLevelSplit);
				if (newWidgetId != null) {
					newValue.append(newFirstLevelsCount > 0 ? firstLevelSeparator : "")
							.append(newWidgetId);
					newFirstLevelsCount++;
				}
			} else {
				List<String> secondLevelSplits = new ArrayList<>(Arrays.asList(firstLevelSplit.split(secondLevelSeparator)));
				int newSecondLevelsCount = 0;

				for (int j = 0; j < secondLevelSplits.size(); j++) {
					String oldWidgetId = secondLevelSplits.get(j);
					String newWidgetId = idsMapper.mapId(oldWidgetId);
					if (newWidgetId != null) {
						newValue.append(newSecondLevelsCount > 0 ? secondLevelSeparator : "")
								.append(newWidgetId);
						newSecondLevelsCount++;
					}
				}

				newValue.append(newFirstLevelsCount > 0 ? firstLevelSeparator : "");
				newFirstLevelsCount++;
			}
		}

		preference.setModeValue(appMode, newValue.toString());
	}

	private void updateSelectedPoiPreference() {
		OsmandSettings settings = app.getSettings();
		OsmandPreference<String> oldPreference = new StringPreference(settings,
				"selected_poi_filter_for_map", null).makeProfile();
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			String filterId = oldPreference.getModeValue(appMode);
			if (!Algorithms.isBlank(filterId)) {
				Set<String> selectedIds = new LinkedHashSet<>();
				Collections.addAll(selectedIds, filterId.split(","));
				settings.setSelectedPoiFilters(appMode, selectedIds);
			}
		}
	}

	private void increaseVehicleSizeLimitsAccuracy() {
		String[] parameterIds = new String[] {
				VEHICLE_HEIGHT,
				VEHICLE_WEIGHT,
				VEHICLE_LENGTH,
				VEHICLE_WIDTH
		};
		OsmandSettings settings = app.getSettings();
		for (String parameterId : parameterIds) {
			StringPreference preference = (StringPreference) settings.getCustomRoutingProperty(parameterId, "0.0f");
			for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
				String valueStr = preference.getModeValue(appMode);
				float value = (float) Algorithms.parseDoubleSilently(valueStr, 0.0f);
				if (value != 0.0f) {
					value += 0.01f;
					value -= 0.0001f;
					valueStr = String.valueOf(value);
					preference.setModeValue(appMode, valueStr);
				}
			}
		}
	}

	private void updateWidgetPages(@NonNull OsmandSettings settings) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			updateWidgetPage(mode, settings.TOP_WIDGET_PANEL_ORDER, settings.WIDGET_TOP_PANEL_ORDER);
			updateWidgetPage(mode, settings.BOTTOM_WIDGET_PANEL_ORDER, settings.WIDGET_BOTTOM_PANEL_ORDER);
		}
	}

	private void updateWidgetPage(@NonNull ApplicationMode mode, @NonNull ListStringPreference oldPreference, @NonNull ListStringPreference newPreference) {
		if (oldPreference.isSetForMode(mode)) {
			String oldString = oldPreference.getModeValue(mode);
			String newString = oldString.replace(WIDGET_SEPARATOR, oldPreference.getDelimiter());
			newPreference.setModeValue(mode, newString);
		}
		oldPreference.clearAll();
	}

	private void migrateVerticalWidgetToCustomId(@NonNull OsmandSettings settings) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			updateExistingWidgetIds(settings, mode, settings.WIDGET_TOP_PANEL_ORDER, settings.RIGHT_WIDGET_PANEL_ORDER);
			updateExistingWidgetIds(settings, mode, settings.WIDGET_TOP_PANEL_ORDER, settings.LEFT_WIDGET_PANEL_ORDER);
			updateExistingWidgetIds(settings, mode, settings.WIDGET_BOTTOM_PANEL_ORDER, settings.RIGHT_WIDGET_PANEL_ORDER);
			updateExistingWidgetIds(settings, mode, settings.WIDGET_BOTTOM_PANEL_ORDER, settings.LEFT_WIDGET_PANEL_ORDER);
		}
	}

	public static void updateExistingWidgetIds(@NonNull OsmandSettings settings,
	                                           @NonNull ApplicationMode appMode,
	                                           @NonNull ListStringPreference verticalPanelPreference,
	                                           @NonNull ListStringPreference sidePanelPreference) {
		List<String> allSideWidgets = new ArrayList<>();
		List<String> sideWidgets = sidePanelPreference.getStringsListForProfile(appMode);
		List<String> verticalWidgets = verticalPanelPreference.getStringsListForProfile(appMode);

		if (verticalWidgets != null && sideWidgets != null && verticalPanelPreference.isSetForMode(appMode)) {
			for (String widgetPage : sideWidgets) {
				allSideWidgets.addAll(Arrays.asList(widgetPage.split(",")));
			}
			for (int i = 0; i < verticalWidgets.size(); i++) {
				String widgetId = verticalWidgets.get(i);
				if (WidgetType.isOriginalWidget(widgetId) && allSideWidgets.contains(widgetId)) {
					String widgetsVisibilityString = settings.getMapInfoControls(null).getModeValue(appMode);
					List<String> widgetsVisibility = new ArrayList<>(Arrays.asList(widgetsVisibilityString.split(SETTINGS_SEPARATOR)));
					widgetsVisibility.remove(widgetId);
					widgetsVisibility.remove(COLLAPSED_PREFIX + widgetId);
					widgetsVisibility.remove(HIDE_PREFIX + widgetId);

					widgetId = WidgetType.getDuplicateWidgetId(widgetId);

					verticalWidgets.set(i, widgetId);
					verticalPanelPreference.setModeValues(appMode, verticalWidgets);
					settings.getCustomWidgetsKeys(null).addModeValue(appMode, widgetId);

					widgetsVisibility.add(widgetId);
					StringBuilder newVisibilityString = new StringBuilder();
					for (String visibility : widgetsVisibility) {
						newVisibilityString.append(visibility).append(SETTINGS_SEPARATOR);
					}
					settings.getMapInfoControls(null).setModeValue(appMode, newVisibilityString.toString());
				}
			}
		}
	}

	private void migrateVerticalWidgetPanels(@NonNull OsmandSettings settings) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			migrateVerticalWidgetPanel(mode, settings.WIDGET_TOP_PANEL_ORDER, settings.TOP_WIDGET_PANEL_ORDER);
			migrateVerticalWidgetPanel(mode, settings.WIDGET_BOTTOM_PANEL_ORDER, settings.BOTTOM_WIDGET_PANEL_ORDER);
		}
	}

	private void migrateVerticalWidgetPanel(@NonNull ApplicationMode mode,
	                                        @NonNull ListStringPreference oldPreference,
	                                        @NonNull ListStringPreference newPreference) {
		if (oldPreference.isSetForMode(mode)) {
			String value = oldPreference.getModeValue(mode);
			newPreference.setModeValue(mode, value);
		}
	}

	private void updateExternalInputDevicePreferenceType() {
		Map<Integer, String> updatedIds = new HashMap<>();
		updatedIds.put(1, KeyboardDeviceProfile.ID);
		updatedIds.put(2, ParrotDeviceProfile.ID);
		updatedIds.put(3, WunderLINQDeviceProfile.ID);

		OsmandSettings settings = app.getSettings();
		OsmandPreference<Integer> oldPreference = new IntPreference(settings, "external_input_device", 1).makeProfile();
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			Integer oldId = oldPreference.getModeValue(appMode);
			String newId = oldId != null ? updatedIds.get(oldId) : null;
			if (newId != null) {
				settings.EXTERNAL_INPUT_DEVICE.setModeValue(appMode, newId);
			} else {
				settings.EXTERNAL_INPUT_DEVICE.resetModeToDefault(appMode);
			}
			settings.EXTERNAL_INPUT_DEVICE_ENABLED.setModeValue(appMode, newId != null);
		}
	}

	private void migrateCustomInputDevicesPreference() {
		OsmandSettings settings = app.getSettings();
		CommonPreference<String> oldPreference = new StringPreference(settings, "custom_external_input_devices", "").makeGlobal();
		String oldPreferenceValue = oldPreference.get();
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.setModeValue(appMode, oldPreferenceValue);
		}
	}

	private void migrateFromCommonMapsExportTypeToSubtypes() {
		OsmandSettings settings = app.getSettings();

		String prefId = "save_version_history_" + OFFLINE_MAPS_EXPORT_TYPE_KEY;
		Boolean oldVersionHistoryPrefValue =
				settings.registerBooleanPreference(prefId, true).makeGlobal().get();

		prefId = "backup_type_" + OFFLINE_MAPS_EXPORT_TYPE_KEY;
		Boolean oldBackupTypePrefValue =
				settings.registerBooleanPreference(prefId, true).makeGlobal().get();

		for (ExportType newExportType : ExportType.mapValues()) {
			BackupUtils.getVersionHistoryTypePref(app, newExportType).set(oldVersionHistoryPrefValue);
			BackupUtils.getBackupTypePref(app, newExportType).set(oldBackupTypePrefValue);
		}
	}

	private void migrateQuickActionButtons() {
		OsmandSettings settings = app.getSettings();
		SharedPreferences globalPreferences = (SharedPreferences) settings.getGlobalPreferences();

		CommonPreference<Boolean> oldStatePref = new BooleanPreference(settings, "quick_action_state", false).makeProfile();
		CommonPreference<Boolean> newStatePref = new BooleanPreference(settings, DEFAULT_BUTTON_ID + "_state", false).makeProfile();

		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			newStatePref.setModeValue(appMode, oldStatePref.getModeValue(appMode));
			settings.QUICK_ACTION_BUTTONS.addModeValue(appMode, DEFAULT_BUTTON_ID);
		}

		String value = globalPreferences.getString("quick_action_list", "");
		if (!Algorithms.isEmpty(value)) {
			CommonPreference<String> actionsPref = new StringPreference(settings, DEFAULT_BUTTON_ID + "_list", "").makeProfile();
			for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
				actionsPref.setModeValue(appMode, value);
			}
		}
	}

	private void migrateProfileQuickActionButtons() {
		OsmandSettings settings = app.getSettings();
		MapButtonsHelper buttonsHelper = app.getMapButtonsHelper();
		Map<String, QuickActionButtonState> globalButtons = new LinkedHashMap<>();

		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			SharedPreferences preferences = (SharedPreferences) settings.getProfilePreferences(appMode);

			String ids = preferences.getString("quick_action_buttons", DEFAULT_BUTTON_ID + ";");
			List<String> actionsKeys = ListStringPreference.getStringsList(ids, ";");
			if (!Algorithms.isEmpty(actionsKeys)) {
				Set<String> uniqueKeys = new LinkedHashSet<>(actionsKeys);
				for (String key : uniqueKeys) {
					if (!Algorithms.isEmpty(key)) {
						String name = preferences.getString(key + "_name", "");
						if (!globalButtons.containsKey(name)) {
							QuickActionButtonState oldState = new QuickActionButtonState(app, key);
							QuickActionButtonState newState = buttonsHelper.createNewButtonState();

							newState.getNamePref().set(name);
							newState.getQuickActionsPref().set(preferences.getString(key + "_list", null));
							copyPreferenceForAllModes(oldState.getVisibilityPref(), newState.getVisibilityPref());

							globalButtons.put(name, newState);
						}
					}
				}
			}
		}
		if (!globalButtons.isEmpty()) {
			buttonsHelper.setQuickActionStates(globalButtons.values());
		}
	}

	private <T> void copyPreferenceForAllModes(@NonNull CommonPreference<T> oldPref, @NonNull CommonPreference<T> newPref) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			newPref.setModeValue(mode, oldPref.getModeValue(mode));
		}
	}

	private void migrateLocalSorting(@NonNull OsmandSettings settings) {
		CommonPreference<LocalSortMode> oldPref = settings.registerEnumStringPreference("local_maps_sort_mode", COUNTRY_NAME_ASCENDING, LocalSortMode.values(), LocalSortMode.class).makeGlobal().makeShared();
		if (oldPref.isSet()) {
			LocalSortMode sortMode = oldPref.get();
			LocalItemUtils.getSortModePref(app, MAP_DATA).set(sortMode);
			LocalItemUtils.getSortModePref(app, ROAD_DATA).set(sortMode);
		}
	}

	private void migrate3DModelKey(@NonNull OsmandSettings settings) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			String locationIcon = settings.LOCATION_ICON.getModeValue(mode);
			String migrateLocationIconKey = LocationIcon.getIconForDefaultModel(locationIcon);
			if (migrateLocationIconKey != null) {
				settings.LOCATION_ICON.setModeValue(mode, migrateLocationIconKey);
			}

			String navigationIcon = settings.NAVIGATION_ICON.getModeValue(mode);
			String migrateNavigationIconKey = LocationIcon.getIconForDefaultModel(navigationIcon);
			if (migrateNavigationIconKey != null) {
				settings.NAVIGATION_ICON.setModeValue(mode, migrateNavigationIconKey);
			}
		}
	}

	private void migrateFixedNorthToManualRotatedCompassMode(@NonNull OsmandSettings settings) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			if (settings.getCompassMode(mode) == CompassMode.NORTH_IS_UP) {
				settings.setCompassMode(CompassMode.MANUALLY_ROTATED, mode);
			}
		}
	}

	private void migrateTerrainModeDefaultPreferences(@NonNull OsmandSettings settings) {
		OsmandPreference<Integer> oldDefaultMinZoomPref = new IntPreference(settings, DEFAULT_KEY + "_min_zoom", 0);
		OsmandPreference<Integer> oldDefaultMaxZoomPref = new IntPreference(settings, DEFAULT_KEY + "_max_zoom", 0);
		OsmandPreference<Integer> oldDefaultTransparencyPref = new IntPreference(settings, DEFAULT_KEY + "_transparency", 0);

		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			Integer oldMinZoom = oldDefaultMinZoomPref.getModeValue(mode);
			Integer oldMaxZoom = oldDefaultMaxZoomPref.getModeValue(mode);
			Integer oldTransparencyZoom = oldDefaultTransparencyPref.getModeValue(mode);
			for (TerrainMode terrainMode : TerrainMode.values(app)) {
				if (terrainMode.isDefaultMode() && terrainMode.getType() != HEIGHT) {
					if (oldDefaultMinZoomPref.isSetForMode(mode) && oldDefaultMaxZoomPref.isSetForMode(mode)) {
						terrainMode.setZoomValues(oldMinZoom, oldMaxZoom);
					}
					if (oldDefaultTransparencyPref.isSetForMode(mode)) {
						terrainMode.setTransparency(oldTransparencyZoom);
					}
				}
			}
		}
	}

	private void migrateSideWidgetsSizePrefToSmall(@NonNull OsmandSettings settings) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			List<String> leftPages = settings.LEFT_WIDGET_PANEL_ORDER.getStringsListForProfile(mode);
			migrateSidePanelSizes(settings, mode, leftPages);

			List<String> rightPages = settings.RIGHT_WIDGET_PANEL_ORDER.getStringsListForProfile(mode);
			migrateSidePanelSizes(settings, mode, rightPages);
		}
	}

	private void migrateSidePanelSizes(@NonNull OsmandSettings settings, @NonNull ApplicationMode mode, @Nullable List<String> pages) {
		if (pages == null) {
			return;
		}
		for (String page : pages) {
			String[] widgetIds = page.split(WIDGET_SEPARATOR);
			for (String widgetId : widgetIds) {
				String sizePrefId;
				if (WidgetType.isOriginalWidget(widgetId)) {
					sizePrefId = SIMPLE_WIDGET_SIZE_ID + widgetId;
				} else {
					sizePrefId = SIMPLE_WIDGET_SIZE_ID + WidgetType.getDefaultWidgetId(widgetId) + widgetId;
				}
				if (settings.isSet(mode, sizePrefId)) {
					CommonPreference<WidgetSize> pref = settings.registerEnumStringPreference(sizePrefId, WidgetSize.SMALL, WidgetSize.values(), WidgetSize.class)
							.makeProfile();
					pref.resetModeToDefault(mode);
				}
			}
		}
	}

	private void migrateWidgetPanels() {
		OsmandSettings settings = app.getSettings();
		CommonPreference<String> originalMapControls = settings.getMapInfoControls(null);
		ListStringPreference originalCustomWidgetsKeys = settings.getCustomWidgetsKeys(null);
		CommonPreference<Boolean> originalTransparentPreference = settings.getTransparentMapThemePreference(null);

		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			if (originalMapControls.isSetForMode(appMode)) {
				String value = originalMapControls.getModeValue(appMode);
				for (ScreenLayoutMode layoutMode : ScreenLayoutMode.values()) {
					settings.getMapInfoControls(layoutMode).setModeValue(appMode, value);
				}
			}
			if (originalCustomWidgetsKeys.isSetForMode(appMode)) {
				String value = originalCustomWidgetsKeys.getModeValue(appMode);
				for (ScreenLayoutMode layoutMode : ScreenLayoutMode.values()) {
					settings.getCustomWidgetsKeys(layoutMode).setModeValue(appMode, value);
				}
			}
			if (originalTransparentPreference.isSetForMode(appMode)) {
				Boolean value = originalTransparentPreference.getModeValue(appMode);
				for (ScreenLayoutMode layoutMode : ScreenLayoutMode.values()) {
					settings.getTransparentMapThemePreference(layoutMode).setModeValue(appMode, value);
				}
			}
		}
	}

	private void migrateTransparentWidgetsToPanelsAppearance() {
		OsmandSettings settings = app.getSettings();
		List<ScreenLayoutMode> layoutModes = new ArrayList<>(Arrays.asList(ScreenLayoutMode.values()));
		layoutModes.add(null);

		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			for (ScreenLayoutMode layoutMode : layoutModes) {
				CommonPreference<Boolean> transparentPreference = settings.getTransparentMapThemePreference(layoutMode);
				if (transparentPreference.isSetForMode(appMode) && transparentPreference.getModeValue(appMode)) {
					for (WidgetsPanel panel : WidgetsPanel.values()) {
						PanelAppearanceSettings appearanceSettings = app.getPanelAppearanceSettingsManager().get(panel);
						appearanceSettings.getBackgroundModePref(layoutMode).setModeValue(appMode, PanelBackgroundMode.TRANSPARENT);
					}
				}
			}
		}
	}

	/**
	 * The Vessel tracker (AIS) plugin used to express "collision warning off" as a zero warning
	 * time. It has a master switch now, so a positive warning time the user had set means the
	 * switch is on, and a zero goes back to the default so the new screen shows a valid value.
	 * The preferences are registered with the defaults of the plugin: this runs before the plugin
	 * is created, and the plugin gets these very instances back from the settings.
	 * <p>
	 * The default safe distance moved from 1 nm to 0.02 nm with the redesign. The stored distance
	 * is not touched here, so a user who had the warning on with the default distance follows the
	 * new default.
	 */
	private void migrateAisCpaWarningTimeToSwitch(@NonNull OsmandSettings settings) {
		CommonPreference<Integer> warningTime = settings.registerIntPreference(
				AisTrackerPlugin.AIS_CPA_WARNING_TIME_ID, AisTrackerPlugin.AIS_CPA_DEFAULT_WARNING_TIME).makeProfile();
		CommonPreference<Boolean> cpaEnabled = settings.registerBooleanPreference(
				AisTrackerPlugin.AIS_CPA_ENABLED_ID, false).makeProfile();
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			if (warningTime.isSetForMode(mode)) {
				if (warningTime.getModeValue(mode) > 0) {
					cpaEnabled.setModeValue(mode, true);
				} else {
					warningTime.resetModeToDefault(mode);
				}
			}
		}
	}

	/**
	 * The Vessel tracker (AIS) plugin counts a connection as set up once one of its connection
	 * preferences is stored. Before the redesign the plugin listened on the default UDP port
	 * without storing anything, so a user who had the plugin on with those defaults would lose
	 * the connection after the upgrade. The protocol is stored for them, which keeps it set up.
	 * <p>
	 * TCP with the old default host (192.168.200.16) is not carried over: that default pointed at
	 * a LAN address of somebody else, so such a user sets the host up once.
	 */
	private void migrateUnsetSensorTrackSources() {
		ExternalSensorsPlugin plugin = PluginsHelper.getPlugin(ExternalSensorsPlugin.class);
		if (plugin != null) {
			plugin.migrateUnsetTrackSources();
		}
	}

	/* Small became the default height of Route info in Browse map and in the profiles derived from it.
	 * Route info was hidden there by default before, so where it is turned on, the user turned it on:
	 * keep the Medium the user sees, unless the user chose a height. */
	private void migrateRouteSettingsToRenderingClasses(@NonNull OsmandSettings settings) {
		CommonPreference<Boolean> cycleRoutes = settings.getCustomRenderBooleanProperty(BICYCLE.getRenderingPropertyAttr());
		CommonPreference<Boolean> cycleNodeNetworks = settings.getCustomRenderBooleanProperty(CYCLE_NODE_NETWORK_ROUTES_ATTR);
		CommonPreference<String> hikingRoutes = settings.getCustomRenderProperty(HIKING.getRenderingPropertyAttr());
		CommonPreference<String> alpineHikingScale = settings.getCustomRenderProperty(ALPINE_HIKING_SCALE_SCHEME_ATTR);

		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			CommonPreference<Boolean> cycleNodesPref = cycleRoutes.getModeValue(mode)
					? cycleNodeNetworks : settings.LAST_CYCLE_ROUTES_NODE_NETWORK_STATE;
			if (cycleNodesPref.getModeValue(mode)) {
				settings.getBooleanRenderClassProperty(".route.bicycle.node_network_nodes", false).setModeValue(mode, true);
				settings.getBooleanRenderClassProperty(".route.bicycle.node_network_segments", false).setModeValue(mode, true);
			}
			if (SHOW_MTB_SCALE_IMBA_TRAILS.equals(settings.LAST_MTB_ROUTES_CLASSIFICATION.getModeValue(mode))) {
				settings.getBooleanRenderClassProperty(".route.mtb.mtb_scale_imba", false).setModeValue(mode, true);
				settings.getBooleanRenderClassProperty(".route.mtb.mtb_scale", true).setModeValue(mode, false);
			}
			String hikingValue = hikingRoutes.getModeValue(mode);
			boolean hikingEnabled = !Algorithms.isEmpty(hikingValue);
			String lastHikingValue = hikingEnabled ? hikingValue : settings.LAST_HIKING_ROUTES_VALUE.getModeValue(mode);
			if (HIKING_NODE_NETWORKS_VALUE.equals(lastHikingValue)) {
				settings.getBooleanRenderClassProperty(".route.hiking.node_network_nodes", false).setModeValue(mode, true);
				settings.getBooleanRenderClassProperty(".route.hiking.node_network_segments", false).setModeValue(mode, true);
				settings.getBooleanRenderClassProperty(".route.hiking.routes", true).setModeValue(mode, false);
				settings.LAST_HIKING_ROUTES_VALUE.setModeValue(mode, HIKING_MARKER_COLOR_VALUE);
				if (hikingEnabled) {
					hikingRoutes.setModeValue(mode, HIKING_MARKER_COLOR_VALUE);
				}
			} else if (HIKING_NETWORK_COLOR_VALUE.equals(lastHikingValue)) {
				settings.getBooleanRenderClassProperty(".route.hiking.node_network_nodes", false).setModeValue(mode, true);
			}
			if (CAI_SCALE_SCHEME.equals(alpineHikingScale.getModeValue(mode))) {
				settings.getBooleanRenderClassProperty(CAI_CLASS, false).setModeValue(mode, true);
				settings.getBooleanRenderClassProperty(SAC_CLASS, true).setModeValue(mode, false);
			}
		}
	}

	private void keepRouteInfoHeightTurnedOnByUser() {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			for (String widgetId : getRouteInfoIdsTurnedOn(mode)) {
				String customId = ROUTE_INFO.id.equals(widgetId) ? null : widgetId;
				CommonPreference<WidgetSize> sizePref = new RouteInfoWidgetState(app, customId).getWidgetSizePref();
				if (!sizePref.isSetForMode(mode) && sizePref.getProfileDefaultValue(mode) != WidgetSize.MEDIUM) {
					sizePref.setModeValue(mode, WidgetSize.MEDIUM);
				}
			}
		}
	}

	@NonNull
	private Set<String> getRouteInfoIdsTurnedOn(@NonNull ApplicationMode mode) {
		Set<String> widgetIds = new HashSet<>();
		ScreenLayoutMode[] layoutModes = {null, ScreenLayoutMode.PORTRAIT, ScreenLayoutMode.LANDSCAPE};
		for (ScreenLayoutMode layoutMode : layoutModes) {
			for (String visibility : MapWidgetInfo.getWidgetsVisibility(app, mode, layoutMode)) {
				String widgetId = visibility.startsWith(COLLAPSED_PREFIX)
						? visibility.substring(COLLAPSED_PREFIX.length()) : visibility;
				if (ROUTE_INFO.id.equals(WidgetType.getDefaultWidgetId(widgetId))) {
					widgetIds.add(widgetId);
				}
			}
		}
		return widgetIds;
	}

	private void migrateAisDefaultConnectionToSetUp(@NonNull OsmandSettings settings) {
		if (!settings.getEnabledPlugins().contains(AisTrackerPlugin.AISTRACKER_ID)) {
			return;
		}
		/* registered with the default of the plugin: this runs before the plugin is created,
		 * and the plugin gets this very instance back from the settings */
		CommonPreference<Integer> protocol = settings.registerIntPreference(
				AisTrackerPlugin.AIS_NMEA_PROTOCOL_ID, AisTrackerPlugin.AIS_NMEA_PROTOCOL_UDP).makeProfile();
		String[] connectionIds = {AisTrackerPlugin.AIS_NMEA_PROTOCOL_ID, AisTrackerPlugin.AIS_NMEA_IP_ADDRESS_ID,
				AisTrackerPlugin.AIS_NMEA_TCP_PORT_ID, AisTrackerPlugin.AIS_NMEA_UDP_PORT_ID};
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			boolean stored = false;
			for (String id : connectionIds) {
				stored |= settings.isSet(mode, id);
			}
			if (!stored) {
				protocol.setModeValue(mode, AisTrackerPlugin.AIS_NMEA_PROTOCOL_UDP);
			}
		}
	}

	private void migrateWidgetPanelsPages() {
		OsmandSettings settings = app.getSettings();
		for (WidgetsPanel panel : WidgetsPanel.values()) {
			ListStringPreference originalPreference = panel.getOrderPreference(settings, null);
			for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
				if (originalPreference.isSetForMode(appMode)) {
					String value = originalPreference.getModeValue(appMode);
					for (ScreenLayoutMode layoutMode : ScreenLayoutMode.values()) {
						ListStringPreference preference = panel.getOrderPreference(settings, layoutMode);
						if (!preference.isSetForMode(appMode)) {
							preference.setModeValue(appMode, value);
						}
					}
				}
			}
		}
	}

	private void migrateAstronomyPreferences() {
		OsmandSettings settings = app.getSettings();
		CommonPreference<String> newPreference = settings.registerStringPreference("astronomy_settings", "").makeProfile().makeShared();
		CommonPreference<String> oldPreference = settings.registerStringPreference("star_watcher_settings", "").makeProfile().makeShared();

		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			if (oldPreference.isSetForMode(appMode)) {
				String value = oldPreference.getModeValue(appMode);
				newPreference.setModeValue(appMode, value);
			}
		}
	}

	private void migrateProfileIconsToMx(@NonNull OsmandSettings settings) {
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			String currentIconName = settings.ICON_RES_NAME.getModeValue(mode);
			String canonicalIconName = ProfileIcons.getCanonicalIconName(app, currentIconName);
			if (!Algorithms.isEmpty(canonicalIconName) && !Algorithms.stringsEqual(currentIconName, canonicalIconName)) {
				settings.ICON_RES_NAME.setModeValue(mode, canonicalIconName);
			}
		}
	}

	private void migrateRouteRecalculationValues() {
		OsmandSettings settings = app.getSettings();
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			boolean recalcDisabled = settings.DISABLE_OFFROUTE_RECALC.getModeValue(mode);
			float recalcDistance = settings.ROUTE_RECALCULATION_DISTANCE.getModeValue(mode);

			if (Float.compare(recalcDistance, DISABLE_MODE) == 0 && !recalcDisabled) {
				settings.ROUTE_RECALCULATION_DISTANCE.resetModeToDefault(mode);
			} else if (Float.compare(recalcDistance, DISABLE_MODE) != 0 && recalcDisabled) {
				settings.ROUTE_RECALCULATION_DISTANCE.setModeValue(mode, DISABLE_MODE);
			}
		}
	}

	private void migrateShowNextTurnInfoPrefToWidgetSpecific() {
		final String BASE_PREF_ID = "show_next_turn_info";
		final String BASE_WIDGET_ID = "street_name";
		final String CUSTOM_ID_DELIMITER = "__";

		OsmandSettings settings = app.getSettings();
		CommonPreference<Boolean> oldPref = new BooleanPreference(settings, BASE_PREF_ID, false).makeProfile();;

		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			if (!oldPref.isSetForMode(appMode)) {
				continue;
			}
			boolean showNextTurn = oldPref.getModeValue(appMode);

			// apply this setting to ALL existing StreetNameWidgets (customIds) for this profile
			List<String> widgetIds = settings.getCustomWidgetsKeys(null).getStringsListForProfile(appMode);
			if (widgetIds != null) {
				for (String widgetId : widgetIds) {
					if (widgetId.startsWith(BASE_WIDGET_ID) && widgetId.contains(CUSTOM_ID_DELIMITER)) {
						String prefId = BASE_PREF_ID + "_" + widgetId;
						settings.registerBooleanPreference(prefId, false)
								.makeProfile().cache().setModeValue(appMode, showNextTurn);
					}
				}
			}
		}
	}

	private void migrateAudioVideoNotesToFavorites() {
		AudioVideoNotesPlugin plugin = PluginsHelper.getPlugin(AudioVideoNotesPlugin.class);
		if (plugin != null) {
			plugin.indexingFiles(true, false);
			new AttachedMediaDataHelper(app).convertRecordingsToFavorites(plugin.getAllRecordings());
		}
	}

	private void migrateCoordinateFormatSettings(@NonNull OsmandSettings settings) {
		CoordinateFormatSettingsStorage storage = settings.getCoordinateFormatSettingsStorage();
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			int legacyFormat = storage.getLegacyFormatPreference().getModeValue(appMode);
			if (!storage.isPreferredIdsSetForMode(appMode)) {
				storage.setPreferredIds(appMode, getLegacyCoordinateFormatPreferredIds(legacyFormat));
			}
			if (!settings.COORDINATE_GRID_FORMAT.isSetForMode(appMode)) {
				settings.COORDINATE_GRID_FORMAT.setModeValue(appMode,
						getLegacyCoordinateGridFormat(legacyFormat).getCoordinateFormatId());
			}
		}
	}

	@NonNull
	public static List<String> getLegacyCoordinateFormatPreferredIds(int legacyFormat) {
		LinkedHashSet<String> ids = new LinkedHashSet<>();
		String primaryId = BuiltInCoordinateFormat.fromOldFormat(legacyFormat);
		if (primaryId != null) {
			ids.add(primaryId);
		}
		ids.addAll(CoordinateFormatIds.ALL_BUILT_IN_FORMAT_IDS);
		return Collections.unmodifiableList(new ArrayList<>(ids));
	}

	@NonNull
	public static GridFormat getLegacyCoordinateGridFormat(int legacyFormat) {
		return switch (legacyFormat) {
			case LocationConvert.FORMAT_SECONDS -> GridFormat.DMS;
			case LocationConvert.FORMAT_MINUTES -> GridFormat.DM;
			case LocationConvert.FORMAT_DEGREES -> GridFormat.DIGITAL;
			case LocationConvert.UTM_FORMAT -> GridFormat.UTM;
			case LocationConvert.OLC_FORMAT -> GridFormat.OLC;
			case LocationConvert.MGRS_FORMAT -> GridFormat.MGRS;
			case LocationConvert.SWISS_GRID_FORMAT -> GridFormat.SWISS_GRID;
			case LocationConvert.SWISS_GRID_PLUS_FORMAT -> GridFormat.SWISS_GRID_PLUS;
			case LocationConvert.MAIDENHEAD_FORMAT -> GridFormat.MAIDENHEAD;
			default -> GridFormat.DIGITAL;
		};
	}

	private static final String DISABLE_MODE_STRING = "-1.0";
	private static final String DEFAULT_DISTANCE_STRING = "0.0";

	public static void migrateRouteRecalculationJsonValues(@NonNull JSONObject json) {
		if (json.has(DISABLE_OFFROUTE_RECALC) && json.has(ROUTING_RECALC_DISTANCE)) {
			try {
				String disableOffrouteRecalc = json.getString(DISABLE_OFFROUTE_RECALC);
				String routingRecalcDistance = json.getString(ROUTING_RECALC_DISTANCE);

				if (DISABLE_MODE_STRING.equals(routingRecalcDistance) && "false".equals(disableOffrouteRecalc)) {
					json.put(ROUTING_RECALC_DISTANCE, DEFAULT_DISTANCE_STRING);
				} else if (!DISABLE_MODE_STRING.equals(routingRecalcDistance) && "true".equals(disableOffrouteRecalc)) {
					json.put(ROUTING_RECALC_DISTANCE, DISABLE_MODE_STRING);
				}
			} catch (JSONException e) {
				SettingsHelper.LOG.error("Error migrating route recalculation JSON values", e);
			}
		}
	}
}
