package net.osmand.plus.plugins.accessibility;

import static net.osmand.aidlapi.OsmAndCustomizationConstants.PLUGIN_ACCESSIBILITY;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.SoundPool;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.plugins.OsmandPlugin;
import net.osmand.plus.plugins.accessibility.walk.RejoinTrackAction;
import net.osmand.plus.plugins.accessibility.walk.WalkAssist;
import net.osmand.plus.plugins.accessibility.walk.WalkModeAction;
import net.osmand.plus.plugins.accessibility.walk.WhereAmIAction;
import net.osmand.plus.quickaction.QuickActionType;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.plus.settings.fragments.SettingsScreenType;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AccessibilityPlugin extends OsmandPlugin {

	public static final int DIRECTION_NOTIFICATION = 1;
	public static final int INCLINATION_LEFT = 2;
	public static final int INCLINATION_RIGHT = 3;

	/** Walking assistance, see {@link WalkAssist}: the position on the route or track, spoken regularly. */
	public final CommonPreference<Boolean> TRACK_POSITION_AUTO_ANNOUNCE;
	/** Milliseconds between two announcements of the position while on the route or track. */
	public final CommonPreference<Integer> TRACK_POSITION_ANNOUNCE_PERIOD;
	/** Each junction of the route or track, spoken before reaching it. */
	public final CommonPreference<Boolean> TRACK_INTERSECTION_ANNOUNCE;
	/** The junctions ahead on the way walked, without route or track; global, as it is a mode of the app. */
	public final CommonPreference<Boolean> WALK_MODE;
	/** The shape of the junctions (crossroads, T junction...) before their branches. */
	public final CommonPreference<Boolean> INTERSECTION_SHAPE_ANNOUNCE;
	/** The towns or villages entered, and the parks and other closed places entered or left. */
	public final CommonPreference<Boolean> PLACE_CHANGE_ANNOUNCE;
	/** The side entered by, the shape and the size of the places entered. */
	public final CommonPreference<Boolean> PLACE_SHAPE_ANNOUNCE;
	/** The metro entrances and bus or tram stops passed by. */
	public final CommonPreference<Boolean> TRANSIT_STOP_ANNOUNCE;
	/** The GPS accuracy with "Where am I?", and when it becomes poor or good again. */
	public final CommonPreference<Boolean> GPS_ACCURACY_ANNOUNCE;

	private SoundPool sounds;
	private final Map<Integer, Integer> soundIcons = new HashMap<Integer, Integer>();
	@Nullable
	private WalkAssist walkAssist;

	public AccessibilityPlugin(OsmandApplication app) {
		super(app);
		OsmandSettings settings = app.getSettings();
		pluginPreferences.add(settings.ACCESSIBILITY_MODE);
		pluginPreferences.add(settings.SPEECH_RATE);
		pluginPreferences.add(settings.ACCESSIBILITY_SMART_AUTOANNOUNCE);
		pluginPreferences.add(settings.ACCESSIBILITY_AUTOANNOUNCE_PERIOD);
		pluginPreferences.add(settings.ACCESSIBILITY_PINCH_ZOOM_MAGNIFICATION);
		pluginPreferences.add(settings.DIRECTION_STYLE);
		pluginPreferences.add(settings.DIRECTION_AUDIO_FEEDBACK);
		pluginPreferences.add(settings.DIRECTION_HAPTIC_FEEDBACK);

		TRACK_POSITION_AUTO_ANNOUNCE = registerBooleanPreference("accessibility_track_position_auto_announce", false).makeProfile();
		TRACK_POSITION_ANNOUNCE_PERIOD = registerIntPreference("accessibility_track_position_announce_period", 5 * 60 * 1000).makeProfile();
		TRACK_INTERSECTION_ANNOUNCE = registerBooleanPreference("accessibility_track_intersection_announce", false).makeProfile();
		WALK_MODE = registerBooleanPreference("accessibility_walk_mode", false).makeGlobal();
		INTERSECTION_SHAPE_ANNOUNCE = registerBooleanPreference("accessibility_intersection_shape_announce", true).makeProfile();
		PLACE_CHANGE_ANNOUNCE = registerBooleanPreference("accessibility_place_change_announce", false).makeProfile();
		PLACE_SHAPE_ANNOUNCE = registerBooleanPreference("accessibility_place_shape_announce", true).makeProfile();
		TRANSIT_STOP_ANNOUNCE = registerBooleanPreference("accessibility_transit_stop_announce", false).makeProfile();
		GPS_ACCURACY_ANNOUNCE = registerBooleanPreference("accessibility_gps_accuracy_announce", false).makeProfile();
	}

	@Override
	public boolean init(@NonNull OsmandApplication app, Activity activity) {
		AudioAttributes attr = new AudioAttributes.Builder()
				.setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
				.setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
				.build();
		sounds = new SoundPool.Builder().setAudioAttributes(attr).setMaxStreams(1).build();
		if (sounds != null) {
			soundIcons.put(DIRECTION_NOTIFICATION, loadSoundIcon("sounds/direction_notification.ogg"));
			soundIcons.put(INCLINATION_LEFT, loadSoundIcon("sounds/inclination_left.ogg"));
			soundIcons.put(INCLINATION_RIGHT, loadSoundIcon("sounds/inclination_right.ogg"));
		}
		if (walkAssist == null) {
			walkAssist = new WalkAssist(app, this);
			walkAssist.start();
		}
		return true;
	}

	@Override
	public void mapActivityResume(@NonNull MapActivity activity) {
		if (walkAssist != null) {
			walkAssist.updateWalkModeService();
		}
	}

	/** The walking assistance, null while the plugin is off. */
	@Nullable
	public WalkAssist getWalkAssist() {
		return walkAssist;
	}

	@Override
	public String getId() {
		return PLUGIN_ACCESSIBILITY;
	}

	@Override
	public CharSequence getDescription(boolean linksEnabled) {
		return app.getString(R.string.osmand_accessibility_description);
	}

	@Override
	public String getName() {
		return app.getString(R.string.shared_string_accessibility);
	}

	@Nullable
	@Override
	public SettingsScreenType getSettingsScreenType() {
		return SettingsScreenType.ACCESSIBILITY_SETTINGS;
	}

	@Override
	public String getPrefsDescription() {
		return app.getString(R.string.accessibility_prefs_descr);
	}

	@Override
	public void disable(@NonNull OsmandApplication app) {
		if (sounds != null) {
			sounds.release();
			sounds = null;
		}
		if (walkAssist != null) {
			walkAssist.stop();
			walkAssist = null;
		}
	}

	@Override
	protected List<QuickActionType> getQuickActionTypes() {
		return Arrays.asList(WhereAmIAction.TYPE, RejoinTrackAction.TYPE, WalkModeAction.TYPE);
	}

	@Override
	public int getLogoResourceId() {
		return R.drawable.ic_plugin_accessibility;
	}

	public void playSoundIcon(int iconId) {
		if ((sounds != null) && soundIcons.containsKey(iconId)) {
			int sound = soundIcons.get(iconId);
			if (sound != 0)
				sounds.play(sound, 1.0f, 1.0f, 0, 0, 1.0f);
		}
	}

	private int loadSoundIcon(String path) {
		try {
			return sounds.load(app.getAssets().openFd(path), 1);
		} catch (IOException e) {
			return 0;
		}
	}
}