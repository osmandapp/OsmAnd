package net.osmand.plus.keyevent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.keyevent.devices.KeyboardDeviceProfile;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.backup.SettingsContext;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.backend.preferences.StringPreference;
import net.osmand.util.Algorithms;

import org.json.JSONException;
import org.json.JSONObject;

public final class InputDevicePreferences {

	private InputDevicePreferences() {
	}

	@NonNull
	public static OsmandPreference<String> createSelectedDevicePreference(@NonNull OsmandSettings settings) {
		return new StringPreference(settings, "selected_external_input_device", KeyboardDeviceProfile.ID) {
			@Override
			public boolean copyModeValue(@NonNull ApplicationMode from, @NonNull ApplicationMode to) {
				InputDevicesHelper helper = getHelper(settings);
				if (helper != null && !helper.migrateLegacyDevicesIfNeeded()) {
					return false;
				}
				return super.copyModeValue(from, to);
			}

			@Override
			public boolean writeToJson(@NonNull JSONObject json, @Nullable ApplicationMode appMode,
			                           @NonNull SettingsContext settingsContext) throws JSONException {
				InputDevicesHelper helper = getHelper(settings);
				if (appMode != null && helper != null) {
					helper.migrateLegacyDevicesIfNeeded();
				}
				return super.writeToJson(json, appMode);
			}

			@Override
			public void readFromJson(@NonNull JSONObject json, @Nullable ApplicationMode appMode,
			                         @NonNull SettingsContext settingsContext) throws JSONException {
				InputDevicesHelper helper = getHelper(settings);
				if (appMode != null && helper != null) {
					String legacyId = settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.getId();
					if (settingsContext == SettingsContext.RESET) {
						String id = json.optString(getId(), KeyboardDeviceProfile.ID);
						setModeValue(appMode, helper.resolveExistingDeviceId(appMode, id, json.optString(legacyId, null)));
						return;
					}
					if (settingsContext == SettingsContext.FILE && !Algorithms.isEmpty(json.optString(legacyId))) {
						return;
					}
				}
				super.readFromJson(json, appMode);
			}
		}.makeProfile();
	}

	@NonNull
	public static CommonPreference<String> createGlobalDevicesPreference(@NonNull OsmandSettings settings) {
		return new StringPreference(settings, "custom_external_input_devices_global", "") {
			@Override
			public synchronized boolean set(String value) {
				return super.set(value);
			}

			@Override
			public boolean writeToJson(@NonNull JSONObject json, @Nullable ApplicationMode appMode,
			                           @NonNull SettingsContext settingsContext) throws JSONException {
				InputDevicesHelper helper = getHelper(settings);
				if (appMode == null && helper != null) {
					helper.migrateLegacyDevicesIfNeeded();
				}
				return super.writeToJson(json, appMode);
			}
		}.makeGlobal().makeShared();
	}

	@NonNull
	public static CommonPreference<String> createLegacyDevicesPreference(@NonNull OsmandSettings settings) {
		return new StringPreference(settings, "custom_external_input_devices", "") {
			@Override
			public boolean canBeCopiedOrReset() {
				return false;
			}

			@Override
			public boolean writeToJson(@NonNull JSONObject json, @Nullable ApplicationMode appMode,
			                           @NonNull SettingsContext settingsContext) throws JSONException {
				InputDevicesHelper helper = getHelper(settings);
				if (appMode != null && helper != null) {
					helper.migrateLegacyDevicesIfNeeded();
					if (settingsContext == SettingsContext.FILE) {
						String deviceJson = helper.getSelectedCustomDeviceJson(appMode);
						if (deviceJson != null) {
							json.put(getId(), deviceJson);
							return true;
						}
						return false;
					}
				}
				return super.writeToJson(json, appMode);
			}

			@Override
			public void readFromJson(@NonNull JSONObject json, @Nullable ApplicationMode appMode,
			                         @NonNull SettingsContext settingsContext) throws JSONException {
				if (appMode != null && settingsContext == SettingsContext.RESET) {
					return;
				}
				InputDevicesHelper helper = getHelper(settings);
				String legacyJson = json.optString(getId());
				if (appMode != null && settingsContext == SettingsContext.FILE && helper != null && !Algorithms.isEmpty(legacyJson)) {
					String selectedId = json.has(settings.EXTERNAL_INPUT_DEVICE.getId())
							? json.optString(settings.EXTERNAL_INPUT_DEVICE.getId()) : null;
					if (!helper.importLegacyDevices(appMode, legacyJson, selectedId)) {
						throw new IllegalStateException("Failed to save imported custom input devices");
					}
					return;
				}
				super.readFromJson(json, appMode);
			}
		}.makeProfile();
	}

	@Nullable
	private static InputDevicesHelper getHelper(@NonNull OsmandSettings settings) {
		OsmandApplication app = settings.getContext();
		return app != null ? app.getInputDeviceHelper() : null;
	}
}
