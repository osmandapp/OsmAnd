package net.osmand.plus.plugins.parking;

import static net.osmand.plus.views.mapwidgets.WidgetType.PARKING;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.views.mapwidgets.widgetstates.WidgetState;
import net.osmand.util.Algorithms;

public class ParkingWidgetState extends WidgetState {

	private static final String PARKING_WIDGET_MODE = "parking_widget_mode";

	private final OsmandPreference<ParkingWidgetMode> modePreference;

	public ParkingWidgetState(@NonNull OsmandApplication app, @Nullable String customId) {
		super(app);
		this.modePreference = registerModePreference(customId);
	}

	@NonNull
	public OsmandPreference<ParkingWidgetMode> getModePreference() {
		return modePreference;
	}

	@NonNull
	@Override
	public String getTitle() {
		String title = app.getString(PARKING.titleId);
		ParkingWidgetMode mode = modePreference.get();
		return mode == ParkingWidgetMode.DISTANCE
				? title
				: app.getString(R.string.ltr_or_rtl_combine_via_colon, title, app.getString(mode.titleId));
	}

	@Override
	public int getSettingsIconId(boolean nightMode) {
		return PARKING.getIconId(nightMode);
	}

	@Override
	public void changeToNextState() {
		modePreference.set(modePreference.get().next());
	}

	@Override
	public void copyPrefs(@NonNull ApplicationMode appMode, @Nullable String customId) {
		copyPrefsFromMode(appMode, appMode, customId);
	}

	@Override
	public void copyPrefsFromMode(@NonNull ApplicationMode sourceAppMode, @NonNull ApplicationMode appMode, @Nullable String customId) {
		registerModePreference(customId).setModeValue(appMode, modePreference.getModeValue(sourceAppMode));
	}

	@NonNull
	private OsmandPreference<ParkingWidgetMode> registerModePreference(@Nullable String customId) {
		String prefId = PARKING_WIDGET_MODE;
		if (!Algorithms.isEmpty(customId)) {
			prefId += customId;
		}
		return settings.registerEnumStringPreference(prefId, ParkingWidgetMode.DISTANCE,
				ParkingWidgetMode.values(), ParkingWidgetMode.class).makeProfile();
	}

	public enum ParkingWidgetMode {

		DISTANCE(R.string.distance),
		TIME_LEFT(R.string.shared_string_time_left),
		END_TIME(R.string.shared_string_end_time);

		@StringRes
		public final int titleId;

		ParkingWidgetMode(@StringRes int titleId) {
			this.titleId = titleId;
		}

		@NonNull
		public ParkingWidgetMode next() {
			return values()[(ordinal() + 1) % values().length];
		}
	}
}
