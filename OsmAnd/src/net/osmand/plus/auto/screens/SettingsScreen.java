package net.osmand.plus.auto.screens;

import androidx.annotation.NonNull;
import androidx.car.app.CarContext;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.ListTemplate;
import androidx.car.app.model.OnClickListener;
import androidx.car.app.model.ParkedOnlyOnClickListener;
import androidx.car.app.model.Row;
import androidx.car.app.model.SectionedItemList;
import androidx.car.app.model.Template;
import androidx.car.app.model.Toggle;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.LifecycleOwner;

import net.osmand.StateChangedListener;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.Version;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.enums.AndroidAutoMapMode;


/**
 * Settings screen demo.
 */
public final class SettingsScreen extends BaseAndroidAutoScreen {

	@NonNull
	final OsmandSettings osmandSettings;

	private final StateChangedListener<Boolean> voiceMuteListener =
			change -> getApp().runInUIThread(this::invalidate);

	public SettingsScreen(@NonNull CarContext carContext) {
		super(carContext);
		osmandSettings = ((OsmandApplication) carContext.getApplicationContext()).getSettings();
		getLifecycle().addObserver(this);
	}

	@Override
	public void onStart(@NonNull LifecycleOwner owner) {
		super.onStart(owner);
		osmandSettings.VOICE_MUTE.addListener(voiceMuteListener);
	}

	@Override
	public void onStop(@NonNull LifecycleOwner owner) {
		osmandSettings.VOICE_MUTE.removeListener(voiceMuteListener);
		super.onStop(owner);
	}

	@NonNull
	private Row createAccountRow() {
		boolean signedIn = getApp().getBackupHelper().isRegistered();
		OnClickListener listener = () -> getScreenManager().push(
				signedIn ? new AccountScreen(getCarContext()) : new SignInScreen(getCarContext()));
		return new Row.Builder()
				.setTitle(getApp().getString(R.string.osmand_cloud))
				.addText(signedIn ? getApp().getBackupHelper().getEmail() : getApp().getString(R.string.car_sign_in_descr))
				.setImage(new CarIcon.Builder(IconCompat.createWithResource(getApp(), R.drawable.ic_action_user_account)).build())
				.setBrowsable(true)
				// the host shows the sign in only when the car is parked
				.setOnClickListener(signedIn ? listener : ParkedOnlyOnClickListener.create(listener))
				.build();
	}

	@NonNull
	@Override
	public Template getTemplate() {
		ListTemplate.Builder templateBuilder = new ListTemplate.Builder();

		ItemList.Builder mapsBuilder = new ItemList.Builder();
		mapsBuilder.addItem(new Row.Builder()
				.setTitle(getApp().getString(R.string.welmode_download_maps))
				.setImage(new CarIcon.Builder(IconCompat.createWithResource(getApp(), R.drawable.ic_action_import)).build())
				.setBrowsable(true)
				.setOnClickListener(() -> getScreenManager().push(new DownloadMapsScreen(getCarContext())))
				.build());
		templateBuilder.addSectionedList(
				SectionedItemList.create(mapsBuilder.build(), getApp().getString(R.string.shared_string_maps)));

		if (Version.isAutomotive(getApp())) {
			templateBuilder.addSectionedList(SectionedItemList.create(
					new ItemList.Builder().addItem(createAccountRow()).build(), getApp().getString(R.string.car_account)));
		}

		// Create 2 sections with three settings each.
		ItemList.Builder sectionABuilder = new ItemList.Builder();
		sectionABuilder.addItem(new Row.Builder()
				.setTitle(getApp().getString(R.string.voice_announcements))
				.setToggle(
						new Toggle.Builder(
								(value) -> osmandSettings.VOICE_MUTE.set(!value))
								.setChecked(!osmandSettings.VOICE_MUTE.get())
								.build())
				.build()
		);
		sectionABuilder.addItem(new Row.Builder()
				.setTitle(getApp().getString(R.string.display_distance_to_first_intermediate))
				.addText(getApp().getString(R.string.display_distance_to_first_intermediate_summary))
				.setToggle(
						new Toggle.Builder(osmandSettings.USE_LEFT_DISTANCE_TO_INTERMEDIATE::set)
								.setChecked(osmandSettings.USE_LEFT_DISTANCE_TO_INTERMEDIATE.get())
								.build())
				.build()
		);

		templateBuilder.addSectionedList(
				SectionedItemList.create(
						sectionABuilder.build(),
						getApp().getString(R.string.shared_string_navigation)));

		AndroidAutoMapMode mapMode = osmandSettings.AA_MAP_NIGHT_MODE.get();
		Row.Builder mapModeRowBuilder = new Row.Builder()
				.setTitle(getApp().getString(R.string.map_mode))
				.addText(getApp().getString(mapMode.getTitleId()))
				.setBrowsable(true)
				.setOnClickListener(() -> getScreenManager().pushForResult(
						new MapModeScreen(getCarContext()), result -> invalidate()));

		CarIcon icon = new CarIcon.Builder(IconCompat.createWithResource(getApp(), R.drawable.ic_action_map_magnifier)).build();
		Row.Builder magnifierRowBuilder = new Row.Builder()
				.setTitle(getApp().getString(R.string.map_magnifier))
				.addText(MapMagnifierScreen.formatPercent(
						Math.round(100 * getApp().getOsmandMap().getMapDensity())))
				.setImage(icon)
				.setBrowsable(true)
				.setOnClickListener(() -> getScreenManager().pushForResult(
						new MapMagnifierScreen(getCarContext()), result -> invalidate()));

		ItemList.Builder configureMapBuilder = new ItemList.Builder();
		configureMapBuilder.addItem(mapModeRowBuilder.build());
		configureMapBuilder.addItem(magnifierRowBuilder.build());

		templateBuilder.addSectionedList(
				SectionedItemList.create(
						configureMapBuilder.build(),
						getApp().getString(R.string.configure_map)));

        /*
        ItemList.Builder sectionBBuilder = new ItemList.Builder();
        sectionBBuilder.addItem(
                buildRow(R.string.settings_four_label, R.string.settings_four_pref));
        sectionBBuilder.addItem(
                buildRow(R.string.settings_five_label, R.string.settings_five_pref));
        sectionBBuilder.addItem(buildRow(R.string.settings_six_label, R.string.settings_six_pref));

        templateBuilder.addSectionedList(
                SectionedItemList.create(
                        sectionBBuilder.build(),
                        getApp().getString(R.string.settings_section_b_label)));
         */
		return templateBuilder
				.setHeaderAction(Action.BACK)
				.setTitle(getApp().getString(R.string.shared_string_settings))
				.build();
	}
}
