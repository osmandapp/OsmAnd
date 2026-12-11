package net.osmand.plus.keyevent;

import static net.osmand.plus.keyevent.devices.DefaultInputDevices.KEYBOARD;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.StateChangedListener;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.keyevent.devices.DefaultInputDevices;
import net.osmand.plus.keyevent.listener.EventType;
import net.osmand.plus.keyevent.listener.InputDevicesEventListener;
import net.osmand.plus.keyevent.devices.CustomInputDeviceProfile;
import net.osmand.plus.keyevent.devices.InputDeviceProfile;
import net.osmand.plus.keyevent.assignment.KeyAssignment;
import net.osmand.plus.quickaction.QuickAction;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.util.Algorithms;
import net.osmand.util.CollectionUtils;

import org.apache.commons.logging.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

public class InputDevicesHelper {

	private static final int FUNCTIONALITY_PURPOSE_ID = 0;
	private static final int CUSTOMIZATION_PURPOSE_ID = 1;

	private static final Log LOG = PlatformUtil.getLog(InputDevicesHelper.class);
	private static final String CUSTOM_DEVICE_PREFIX = "custom_";
	private static final String REMOVED_MERGED_DEVICE_PREFIX = "removed:";

	private final OsmandApplication app;
	private final OsmandSettings settings;

	private final List<InputDevicesEventListener> listeners = new ArrayList<>();
	private final Map<Integer, InputDevicesCollection> cachedDevicesCollections = new HashMap<>();
	private volatile String selfWrittenJson;
	private final StateChangedListener<String> customDevicesChangedListener = this::onCustomDevicesChanged;
	private final StateChangedListener<String> legacyDevicesChangedListener = this::onLegacyDevicesChanged;

	private static class MergePlan {
		final Map<ApplicationMode, String> selections = new LinkedHashMap<>();
		final List<ApplicationMode> legacyClears = new ArrayList<>();
		final Map<String, String> mergedFingerprints = new LinkedHashMap<>();
	}

	public InputDevicesHelper(@NonNull OsmandApplication app) {
		this.app = app;
		settings = app.getSettings();
		DefaultInputDevices.initialize(app);
		settings.CUSTOM_EXTERNAL_INPUT_DEVICES.addListener(customDevicesChangedListener);
		settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.addListener(legacyDevicesChangedListener);
	}

	private void onCustomDevicesChanged(@Nullable String value) {
		if (!Objects.equals(value, selfWrittenJson)) {
			selfWrittenJson = null;
			reloadCachedDevices();
		}
	}

	private void onLegacyDevicesChanged(@Nullable String value) {
		if (!Algorithms.isEmpty(value)) {
			reloadCachedDevices();
		}
	}

	private void reloadCachedDevices() {
		app.runInUIThread(() -> {
			cachedDevicesCollections.clear();
			notifyListeners(settings.getApplicationMode(), EventType.CUSTOM_DEVICES_CHANGED);
		});
	}

	public void addListener(@NonNull InputDevicesEventListener listener) {
		listeners.add(listener);
	}

	public void removeListener(@NonNull InputDevicesEventListener listener) {
		listeners.remove(listener);
	}

	private void notifyListeners(@NonNull ApplicationMode appMode, @NonNull EventType event) {
		for (InputDevicesEventListener listener : listeners) {
			listener.processInputDevicesEvent(appMode, event);
		}
	}

	public void selectInputDevice(@NonNull ApplicationMode appMode, @NonNull String deviceId) {
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(appMode, deviceId);
		notifyListeners(appMode, EventType.SELECT_DEVICE);
	}

	public void createAndSaveCustomDevice(@NonNull ApplicationMode appMode,
	                                      @NonNull String newDeviceName) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		saveCustomDevice(devicesCollection, makeCustomDevice(newDeviceName));
	}

	public void createAndSaveDeviceDuplicate(@NonNull ApplicationMode appMode,
	                                         @NonNull InputDeviceProfile device) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		saveCustomDevice(devicesCollection, makeCustomDeviceDuplicate(devicesCollection, device));
	}

	public void renameCustomDevice(@NonNull ApplicationMode appMode, @NonNull String deviceId,
	                               @NonNull String newName) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		InputDeviceProfile device = devicesCollection.getDeviceById(deviceId);
		if (device instanceof CustomInputDeviceProfile) {
			((CustomInputDeviceProfile) device).setCustomName(newName);
			syncSettings(devicesCollection, EventType.RENAME_DEVICE);
		} else {
			LOG.debug("Trying to rename non-custom input device profile: " + deviceId);
		}
	}

	@NonNull
	private InputDeviceProfile makeCustomDeviceDuplicate(@NonNull InputDevicesCollection devicesCollection,
	                                                     @NonNull InputDeviceProfile device) {
		String prevName = device.toHumanString(app);
		String uniqueName = makeUniqueName(devicesCollection, prevName);
		return makeCustomDevice(uniqueName, device);
	}

	private String makeUniqueName(@NonNull InputDevicesCollection devicesCollection, @NonNull String oldName) {
		return Algorithms.makeUniqueName(oldName, newName -> !devicesCollection.hasDeviceNameDuplicate(app, newName));
	}

	@NonNull
	private InputDeviceProfile makeCustomDevice(@NonNull String newName) {
		return makeCustomDevice(newName, KEYBOARD);
	}

	@NonNull
	private InputDeviceProfile makeCustomDevice(@NonNull String newName,
	                                            @NonNull InputDeviceProfile baseDevice) {
		String uniqueId = CUSTOM_DEVICE_PREFIX + System.currentTimeMillis();
		return makeCustomDevice(uniqueId, newName, baseDevice);
	}

	@NonNull
	private InputDeviceProfile makeCustomDevice(@NonNull String newDeviceId, @NonNull String name,
	                                            @NonNull InputDeviceProfile parentDevice) {
		return new CustomInputDeviceProfile(newDeviceId, name, parentDevice).initialize(app);
	}

	private void saveCustomDevice(@NonNull InputDevicesCollection devicesCollection,
	                              @NonNull InputDeviceProfile device) {
		devicesCollection.addCustomDevice(device);
		syncSettings(devicesCollection, EventType.ADD_NEW_DEVICE);
	}

	public void removeCustomDevice(@NonNull ApplicationMode appMode, @NonNull String deviceId) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		devicesCollection.removeCustomDevice(deviceId);
		for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
			if (Objects.equals(settings.EXTERNAL_INPUT_DEVICE.getModeValue(mode), deviceId)) {
				settings.EXTERNAL_INPUT_DEVICE.setModeValue(mode, KEYBOARD.getId());
			}
		}
		markMergedDeviceRemoved(deviceId, devicesCollection.getCustomDevices());
		syncSettings(devicesCollection, EventType.DELETE_DEVICE);
	}

	public void forgetImportedMergedDevices(@NonNull String deviceListJson) {
		List<InputDeviceProfile> importedDevices = readCustomDevices(deviceListJson);
		if (importedDevices.isEmpty()) {
			return;
		}
		Map<String, String> fingerprints = readMergedFingerprints();
		List<InputDeviceProfile> devices = readCustomDevices(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get());
		Set<String> importedIds = new HashSet<>();
		Set<String> forgottenFingerprints = new HashSet<>();
		for (InputDeviceProfile device : importedDevices) {
			String fingerprint = getFingerprint(device);
			String knownId = fingerprint != null ? fingerprints.get(fingerprint) : null;
			if (knownId == null || device.getId().equals(getMergedTargetId(knownId))) {
				importedIds.add(device.getId());
			}
			if (knownId != null && (isRemovedMark(knownId) || !hasDeviceWithContent(devices, knownId, device))) {
				forgottenFingerprints.add(fingerprint);
			}
		}
		boolean changed = false;
		Iterator<Map.Entry<String, String>> iterator = fingerprints.entrySet().iterator();
		while (iterator.hasNext()) {
			Map.Entry<String, String> entry = iterator.next();
			String storedId = entry.getValue();
			String targetId = getMergedTargetId(storedId);
			if (forgottenFingerprints.contains(entry.getKey())) {
				iterator.remove();
				changed = true;
			} else if (isRemovedMark(storedId) && importedIds.contains(targetId)) {
				// Older states of a type the file brings back, e.g. before it was edited, map to it again
				entry.setValue(targetId);
				changed = true;
			}
		}
		if (changed) {
			settings.MERGED_LEGACY_INPUT_DEVICES.set(new JSONObject(fingerprints).toString());
		}
	}

	private void markMergedDeviceRemoved(@NonNull String deviceId,
	                                     @NonNull List<InputDeviceProfile> remainingDevices) {
		Map<String, String> fingerprints = readMergedFingerprints();
		boolean changed = false;
		for (Map.Entry<String, String> entry : fingerprints.entrySet()) {
			if (Objects.equals(entry.getValue(), deviceId)) {
				entry.setValue(REMOVED_MERGED_DEVICE_PREFIX + deviceId);
				changed = true;
			}
		}
		if (changed) {
			writeMergedFingerprints(fingerprints, remainingDevices);
		}
	}

	public boolean hasDeviceNameDuplicate(@NonNull Context context,
	                                      @NonNull ApplicationMode appMode,
	                                      @NonNull String newName) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		return devicesCollection.hasDeviceNameDuplicate(context, newName);
	}

	@NonNull
	public List<InputDeviceProfile> getAllDevices(@NonNull ApplicationMode appMode) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		return devicesCollection.getAllDevices();
	}

	@Nullable
	public InputDeviceProfile getFunctionalityDevice(@NonNull ApplicationMode appMode) {
		return getEnabledSelectedDevice(FUNCTIONALITY_PURPOSE_ID, appMode);
	}

	@Nullable
	public InputDeviceProfile getCustomizationDevice(@NonNull ApplicationMode appMode) {
		return getEnabledSelectedDevice(CUSTOMIZATION_PURPOSE_ID, appMode);
	}

	@Nullable
	private InputDeviceProfile getEnabledSelectedDevice(int cacheId, @NonNull ApplicationMode appMode) {
		if (settings.EXTERNAL_INPUT_DEVICE_ENABLED.getModeValue(appMode)) {
			return getSelectedDevice(cacheId, appMode);
		}
		return null;
	}

	@NonNull
	public InputDeviceProfile getSelectedDevice(@NonNull ApplicationMode appMode) {
		return getSelectedDevice(CUSTOMIZATION_PURPOSE_ID, appMode);
	}

	@NonNull
	private InputDeviceProfile getSelectedDevice(int cacheId, @NonNull ApplicationMode appMode) {
		InputDevicesCollection collection = getInputDevicesCollection(cacheId, appMode);
		String id = getSelectedDeviceId(appMode);
		InputDeviceProfile device = id != null ? collection.getDeviceById(id) : null;
		return device != null ? device : KEYBOARD;
	}

	@Nullable
	private String getSelectedDeviceId(@NonNull ApplicationMode appMode) {
		return settings.EXTERNAL_INPUT_DEVICE.getModeValue(appMode);
	}

	@Nullable
	public InputDeviceProfile getDeviceById(@NonNull ApplicationMode appMode,
	                                        @NonNull String deviceId) {
		return getDeviceById(CUSTOMIZATION_PURPOSE_ID, appMode, deviceId);
	}

	@Nullable
	private InputDeviceProfile getDeviceById(int cacheId, @NonNull ApplicationMode appMode,
	                                         @NonNull String deviceId) {
		return getInputDevicesCollection(cacheId, appMode).getDeviceById(deviceId);
	}

	public void renameAssignment(@NonNull ApplicationMode appMode, @NonNull String deviceId,
	                             @NonNull String assignmentId, @NonNull String newName) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		CustomInputDeviceProfile device = devicesCollection.getCustomDeviceById(deviceId);
		if (device != null) {
			device.renameAssignment(assignmentId, newName);
			syncSettings(devicesCollection, EventType.RENAME_ASSIGNMENT);
		}
	}

	public void addAssignment(@NonNull ApplicationMode appMode, @NonNull String deviceId,
	                          @NonNull KeyAssignment assignment) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		CustomInputDeviceProfile device = devicesCollection.getCustomDeviceById(deviceId);
		if (device != null) {
			device.addAssignment(assignment);
			syncSettings(devicesCollection, EventType.ADD_ASSIGNMENT);
		}
	}

	public void updateAssignment(@NonNull ApplicationMode appMode, @NonNull String deviceId,
	                             @NonNull String assignmentId, @NonNull QuickAction action,
	                             @NonNull List<Integer> keyCodes) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		CustomInputDeviceProfile device = devicesCollection.getCustomDeviceById(deviceId);
		if (device != null) {
			device.updateAssignment(assignmentId, action, keyCodes);
			syncSettings(devicesCollection, EventType.UPDATE_ASSIGNMENT);
		}
	}

	public void removeKeyAssignmentCompletely(@NonNull ApplicationMode appMode, @NonNull String deviceId,
	                                          @NonNull String assignmentId) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		CustomInputDeviceProfile device = devicesCollection.getCustomDeviceById(deviceId);
		if (device != null) {
			device.removeKeyAssignmentCompletely(assignmentId);
			syncSettings(devicesCollection, EventType.REMOVE_KEY_ASSIGNMENT_COMPLETELY);
		}
	}

	public void saveUpdatedAssignmentsList(@NonNull ApplicationMode appMode, @NonNull String deviceId,
	                                       @NonNull List<KeyAssignment> assignments) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		CustomInputDeviceProfile device = devicesCollection.getCustomDeviceById(deviceId);
		if (device != null) {
			device.saveUpdatedAssignmentsList(assignments);
			syncSettings(devicesCollection, EventType.SAVE_UPDATED_ASSIGNMENTS_LIST);
		}
	}

	public void clearAllAssignments(@NonNull ApplicationMode appMode, @NonNull String deviceId) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		CustomInputDeviceProfile device = devicesCollection.getCustomDeviceById(deviceId);
		if (device != null) {
			device.clearAllAssignments();
			syncSettings(devicesCollection, EventType.CLEAR_ALL_ASSIGNMENTS);
		}
	}

	@Nullable
	public KeyAssignment findAssignment(@NonNull ApplicationMode appMode, @NonNull String deviceId,
	                                    @NonNull String assignmentId) {
		InputDeviceProfile device = getDeviceById(CUSTOMIZATION_PURPOSE_ID, appMode, deviceId);
		return device != null ? device.findAssignment(assignmentId) : null;
	}

	public boolean hasAssignmentNameDuplicate(@NonNull OsmandApplication context,
	                                          @NonNull ApplicationMode appMode,
	                                          @NonNull String deviceId, @NonNull String newName) {
		InputDevicesCollection devicesCollection = getCustomizationCollection(appMode);
		InputDeviceProfile device = devicesCollection.getDeviceById(deviceId);
		return device != null && device.hasAssignmentNameDuplicate(context, newName);
	}

	@Nullable
	public ApplicationMode getFunctionalityAppMode() {
		InputDevicesCollection collection = cachedDevicesCollections.get(FUNCTIONALITY_PURPOSE_ID);
		return collection != null ? collection.getAppMode() : null;
	}

	@NonNull
	private InputDevicesCollection getCustomizationCollection(@NonNull ApplicationMode appMode) {
		return getInputDevicesCollection(CUSTOMIZATION_PURPOSE_ID, appMode);
	}

	@NonNull
	private InputDevicesCollection getInputDevicesCollection(int cacheId, @NonNull ApplicationMode appMode) {
		InputDevicesCollection collection = cachedDevicesCollections.get(cacheId);
		if (collection == null || !Objects.equals(appMode, collection.getAppMode())) {
			collection = reloadInputDevicesCollection(cacheId, appMode);
		}
		return collection;
	}

	public void reloadFunctionalityCollection(@NonNull ApplicationMode appMode) {
		reloadInputDevicesCollection(FUNCTIONALITY_PURPOSE_ID, appMode);
	}

	@NonNull
	private InputDevicesCollection reloadInputDevicesCollection(int cacheId, @NonNull ApplicationMode appMode) {
		InputDevicesCollection collection = new InputDevicesCollection(appMode, loadCustomDevices());
		cachedDevicesCollections.put(cacheId, collection);
		return collection;
	}

	public void releaseCustomizationCollection() {
		cachedDevicesCollections.remove(CUSTOMIZATION_PURPOSE_ID);
	}

	@NonNull
	private List<InputDeviceProfile> loadCustomDevices() {
		List<InputDeviceProfile> devices = readCustomDevices(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get());
		MergePlan plan = new MergePlan();
		boolean changed = mergeLegacyCustomDevices(devices, plan);
		boolean saved = !changed || saveCustomDevices(devices);
		if (saved) {
			applyMergePlan(plan, devices);
			if (changed) {
				cachedDevicesCollections.clear();
			}
		}
		return devices;
	}

	private void applyMergePlan(@NonNull MergePlan plan, @NonNull List<InputDeviceProfile> devices) {
		saveMergedFingerprints(plan, devices);
		for (ApplicationMode appMode : plan.legacyClears) {
			String selectedId = plan.selections.get(appMode);
			if (selectedId != null) {
				settings.EXTERNAL_INPUT_DEVICE.setModeValue(appMode, selectedId);
			}
			settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.resetModeToDefault(appMode);
		}
	}

	@NonNull
	private Map<String, String> readMergedFingerprints() {
		Map<String, String> fingerprints = new LinkedHashMap<>();
		String value = settings.MERGED_LEGACY_INPUT_DEVICES.get();
		if (!Algorithms.isEmpty(value)) {
			try {
				JSONObject json = new JSONObject(value);
				for (Iterator<String> keys = json.keys(); keys.hasNext(); ) {
					String key = keys.next();
					fingerprints.put(key, json.getString(key));
				}
			} catch (JSONException e) {
				LOG.debug("Error while reading merged legacy devices from JSON ", e);
			}
		}
		return fingerprints;
	}

	private void saveMergedFingerprints(@NonNull MergePlan plan, @NonNull List<InputDeviceProfile> devices) {
		if (plan.mergedFingerprints.isEmpty()) {
			return;
		}
		Map<String, String> fingerprints = readMergedFingerprints();
		fingerprints.putAll(plan.mergedFingerprints);
		writeMergedFingerprints(fingerprints, devices);
	}

	private void writeMergedFingerprints(@NonNull Map<String, String> fingerprints,
	                                     @NonNull List<InputDeviceProfile> devices) {
		JSONObject json = new JSONObject();
		try {
			for (Map.Entry<String, String> entry : fingerprints.entrySet()) {
				String deviceId = entry.getValue();
				if (isRemovedMark(deviceId) || hasDeviceId(devices, deviceId)) {
					json.put(entry.getKey(), deviceId);
				}
			}
			settings.MERGED_LEGACY_INPUT_DEVICES.set(json.toString());
		} catch (JSONException e) {
			LOG.debug("Error while writing merged legacy devices to JSON ", e);
		}
	}

	@Nullable
	private String getFingerprint(@NonNull InputDeviceProfile device) {
		String content = getDeviceContent(device);
		if (content == null) {
			return null;
		}
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
					.digest((device.getId() + "\n" + content).getBytes(StandardCharsets.UTF_8));
			StringBuilder builder = new StringBuilder();
			for (byte b : hash) {
				builder.append(String.format("%02x", b));
			}
			return builder.toString();
		} catch (NoSuchAlgorithmException e) {
			return null;
		}
	}

	public void writeSelectedDevice(@NonNull ApplicationMode appMode, @NonNull JSONObject json) throws JSONException {
		List<InputDeviceProfile> devices = readCustomDevices(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get());
		MergePlan plan = new MergePlan();
		mergeLegacyCustomDevices(devices, plan);
		String id;
		if (plan.selections.containsKey(appMode)) {
			id = plan.selections.get(appMode);
			json.put(settings.EXTERNAL_INPUT_DEVICE.getId(), id);
		} else {
			id = getSelectedDeviceId(appMode);
			settings.EXTERNAL_INPUT_DEVICE.writeToJson(json, appMode);
		}
		if (id == null) {
			return;
		}
		for (InputDeviceProfile device : devices) {
			if (device instanceof CustomInputDeviceProfile && Objects.equals(device.getId(), id)) {
				JSONObject deviceJson = new JSONObject();
				writeToJson(app, deviceJson, Collections.singletonList(device));
				json.put(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.getId(), deviceJson.toString());
				return;
			}
		}
	}

	@NonNull
	private List<InputDeviceProfile> readCustomDevices(@Nullable String json) {
		if (!Algorithms.isEmpty(json)) {
			try {
				return readFromJson(app, new JSONObject(json));
			} catch (JSONException e) {
				LOG.debug("Error while reading custom devices from JSON ", e);
			}
		}
		return new ArrayList<>();
	}

	private boolean saveCustomDevices(@NonNull List<InputDeviceProfile> devices) {
		JSONObject json = new JSONObject();
		try {
			writeToJson(app, json, devices);
			String value = json.toString();
			selfWrittenJson = value;
			return settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(value);
		} catch (JSONException e) {
			LOG.debug("Error while writing custom devices to JSON ", e);
		}
		return false;
	}

	/**
	 * Custom devices were stored per profile before they became shared by all profiles.
	 * Such per-profile lists still come from the app upgrade, from imported profiles
	 * and from Cloud data of older clients, so they are merged into the global list.
	 */
	private boolean mergeLegacyCustomDevices(@NonNull List<InputDeviceProfile> devices,
	                                         @NonNull MergePlan plan) {
		CommonPreference<String> legacyPreference = settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES;
		boolean hasLegacyDevices = false;
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			if (legacyPreference.isSetForMode(appMode)) {
				hasLegacyDevices = true;
				break;
			}
		}
		if (!hasLegacyDevices) {
			return false;
		}
		int initialSize = devices.size();
		Set<String> globalIds = new HashSet<>();
		for (InputDeviceProfile device : devices) {
			globalIds.add(device.getId());
		}
		Map<String, String> mergedFingerprints = readMergedFingerprints();
		Set<String> removedTargetIds = new HashSet<>();
		for (String storedId : mergedFingerprints.values()) {
			if (isRemovedMark(storedId)) {
				removedTargetIds.add(getMergedTargetId(storedId));
			}
		}
		List<ApplicationMode> appModes = new ArrayList<>(ApplicationMode.allPossibleValues());
		Collections.sort(appModes, (first, second) -> first.getStringKey().compareTo(second.getStringKey()));
		for (ApplicationMode appMode : appModes) {
			if (!legacyPreference.isSetForMode(appMode)) {
				continue;
			}
			String selectedId = settings.EXTERNAL_INPUT_DEVICE.getModeValue(appMode);
			List<InputDeviceProfile> mergeCandidates = new ArrayList<>(devices);
			List<InputDeviceProfile> pending = readCustomDevices(legacyPreference.getModeValue(appMode));
			Collections.sort(pending, (first, second) -> {
				int byId = first.getId().compareTo(second.getId());
				if (byId != 0) {
					return byId;
				}
				int byContent = Objects.toString(getDeviceContent(first), "")
						.compareTo(Objects.toString(getDeviceContent(second), ""));
				if (byContent != 0) {
					return byContent;
				}
				return first.toHumanString(app).compareTo(second.toHumanString(app));
			});
			boolean selectedDeviceRemoved = false;
			boolean selectedDeviceKept = false;
			for (Iterator<InputDeviceProfile> iterator = pending.iterator(); iterator.hasNext(); ) {
				InputDeviceProfile device = iterator.next();
				String storedId = getKnownMergedId(mergedFingerprints, device);
				String targetId = getMergedTargetId(storedId);
				boolean removed = isRemovedMark(storedId) && (targetId == null || !globalIds.contains(targetId));
				if (Objects.equals(device.getId(), selectedId)) {
					if (removed) {
						selectedDeviceRemoved = true;
					} else {
						selectedDeviceKept = true;
					}
				}
				if (removed) {
					iterator.remove();
				}
			}
			BiConsumer<InputDeviceProfile, String> recorder = (device, mergedId) -> {
				String fingerprint = getFingerprint(device);
				if (fingerprint != null) {
					plan.mergedFingerprints.put(fingerprint, mergedId);
				}
				if (Objects.equals(device.getId(), selectedId) && !Objects.equals(device.getId(), mergedId)) {
					plan.selections.put(appMode, mergedId);
				}
			};
			mergeTier(pending, recorder, device -> takeFreeCandidate(mergeCandidates, device,
					candidate -> Objects.equals(candidate.getId(), device.getId())));
			mergeTier(pending, recorder, device ->
					takeKnownCandidate(mergeCandidates, mergedFingerprints, device, true));
			mergeTier(pending, recorder, device ->
					takeKnownCandidate(mergeCandidates, mergedFingerprints, device, false));
			mergeTier(pending, recorder, device -> takeFreeCandidate(mergeCandidates, device,
					candidate -> candidate.getId().startsWith(device.getId() + "_")));
			mergeTier(pending, recorder, device ->
					mergeLegacyDevice(appMode, devices, mergeCandidates, globalIds, removedTargetIds, device));
			if (selectedDeviceRemoved && !selectedDeviceKept) {
				plan.selections.put(appMode, KEYBOARD.getId());
			}
			plan.legacyClears.add(appMode);
		}
		return devices.size() > initialSize;
	}

	private boolean isRemovedMark(@Nullable String storedId) {
		return storedId != null && storedId.startsWith(REMOVED_MERGED_DEVICE_PREFIX);
	}

	@Nullable
	private String getMergedTargetId(@Nullable String storedId) {
		if (storedId == null) {
			return null;
		}
		if (storedId.startsWith(REMOVED_MERGED_DEVICE_PREFIX)) {
			return storedId.substring(REMOVED_MERGED_DEVICE_PREFIX.length());
		}
		return storedId;
	}

	@Nullable
	private String getKnownMergedId(@NonNull Map<String, String> mergedFingerprints,
	                                @NonNull InputDeviceProfile device) {
		String fingerprint = getFingerprint(device);
		return fingerprint != null ? mergedFingerprints.get(fingerprint) : null;
	}

	@Nullable
	private String takeKnownCandidate(@NonNull List<InputDeviceProfile> mergeCandidates,
	                                  @NonNull Map<String, String> mergedFingerprints,
	                                  @NonNull InputDeviceProfile device, boolean ownIdOnly) {
		String knownId = getMergedTargetId(getKnownMergedId(mergedFingerprints, device));
		if (knownId == null || ownIdOnly && !knownId.equals(device.getId())) {
			return null;
		}
		for (InputDeviceProfile candidate : mergeCandidates) {
			if (Objects.equals(candidate.getId(), knownId)) {
				mergeCandidates.remove(candidate);
				return knownId;
			}
		}
		return null;
	}

	private void mergeTier(@NonNull List<InputDeviceProfile> pending,
	                       @NonNull BiConsumer<InputDeviceProfile, String> recorder,
	                       @NonNull Function<InputDeviceProfile, String> matcher) {
		for (Iterator<InputDeviceProfile> iterator = pending.iterator(); iterator.hasNext(); ) {
			InputDeviceProfile device = iterator.next();
			String mergedId = matcher.apply(device);
			if (mergedId != null) {
				recorder.accept(device, mergedId);
				iterator.remove();
			}
		}
	}

	@Nullable
	private String takeFreeCandidate(@NonNull List<InputDeviceProfile> mergeCandidates,
	                                 @NonNull InputDeviceProfile device,
	                                 @NonNull Predicate<InputDeviceProfile> idMatches) {
		String content = getDeviceContent(device);
		if (content == null) {
			return null;
		}
		for (InputDeviceProfile candidate : mergeCandidates) {
			if (idMatches.test(candidate) && content.equals(getDeviceContent(candidate))) {
				mergeCandidates.remove(candidate);
				return candidate.getId();
			}
		}
		return null;
	}

	/**
	 * @return id of the device in the global list that now holds this legacy device
	 */
	@NonNull
	private String mergeLegacyDevice(@NonNull ApplicationMode appMode,
	                                 @NonNull List<InputDeviceProfile> devices,
	                                 @NonNull List<InputDeviceProfile> mergeCandidates,
	                                 @NonNull Set<String> globalIds,
	                                 @NonNull Set<String> reservedIds,
	                                 @NonNull InputDeviceProfile device) {
		String content = getDeviceContent(device);
		InputDeviceProfile acceptedDevice = null;
		for (InputDeviceProfile existing : mergeCandidates) {
			if (content != null && content.equals(getDeviceContent(existing))
					&& isContentMatchAccepted(device, existing, globalIds)) {
				if (Objects.equals(existing.getId(), device.getId())) {
					acceptedDevice = existing;
					break;
				}
				if (acceptedDevice == null) {
					acceptedDevice = existing;
				}
			}
		}
		if (acceptedDevice != null) {
			mergeCandidates.remove(acceptedDevice);
			return acceptedDevice.getId();
		}
		boolean idTaken = hasDeviceId(devices, device.getId()) || reservedIds.contains(device.getId());
		String name = device.toHumanString(app);
		boolean nameTaken = hasDeviceName(devices, name);
		if (idTaken || nameTaken) {
			String uniqueName = nameTaken ? Algorithms.makeUniqueName(name, newName -> !hasDeviceName(devices, newName)) : name;
			String newId = idTaken ? makeStableId(devices, reservedIds, device.getId(), appMode) : device.getId();
			device = makeCustomDevice(newId, uniqueName, device);
		}
		devices.add(device);
		return device.getId();
	}

	@Nullable
	private String getDeviceContent(@NonNull InputDeviceProfile device) {
		try {
			JSONObject json = ((CustomInputDeviceProfile) device).toJson(app);
			// A merged copy may get a new id and name, so only the assignments are compared.
			// Quick action ids are generated on every read, so they are not part of the content either
			json.remove("id");
			json.remove("name");
			JSONArray assignments = json.getJSONArray("assignments");
			for (int i = 0; i < assignments.length(); i++) {
				JSONObject assignment = assignments.getJSONObject(i);
				assignment.remove("id");
				JSONArray actions = assignment.optJSONArray("action");
				for (int j = 0; actions != null && j < actions.length(); j++) {
					actions.getJSONObject(j).remove("id");
				}
			}
			return json.toString();
		} catch (JSONException e) {
			return null;
		}
	}

	private boolean hasDeviceName(@NonNull List<InputDeviceProfile> customDevices, @NonNull String name) {
		List<InputDeviceProfile> allDevices = CollectionUtils.asOneList(DefaultInputDevices.values(), customDevices);
		return InputDevicesCollection.hasDeviceNameDuplicate(app, allDevices, name);
	}

	private boolean isContentMatchAccepted(@NonNull InputDeviceProfile legacyDevice,
	                                       @NonNull InputDeviceProfile matchedDevice,
	                                       @NonNull Set<String> globalIds) {
		String legacyId = legacyDevice.getId();
		return Objects.equals(matchedDevice.getId(), legacyId)
				|| !globalIds.contains(legacyId)
				|| matchedDevice.getId().startsWith(legacyId + "_");
	}

	@NonNull
	private String makeStableId(@NonNull List<InputDeviceProfile> devices, @NonNull Set<String> reservedIds,
	                            @NonNull String oldId, @NonNull ApplicationMode appMode) {
		String baseId = oldId + "_" + appMode.getStringKey();
		String id = baseId;
		for (int i = 2; hasDeviceId(devices, id) || reservedIds.contains(id); i++) {
			id = baseId + "_" + i;
		}
		return id;
	}

	private boolean hasDeviceWithContent(@NonNull List<InputDeviceProfile> devices, @NonNull String id,
	                                     @NonNull InputDeviceProfile otherDevice) {
		String content = getDeviceContent(otherDevice);
		for (InputDeviceProfile device : devices) {
			if (Objects.equals(device.getId(), id)) {
				return content != null && content.equals(getDeviceContent(device));
			}
		}
		return false;
	}

	private boolean hasDeviceId(@NonNull List<InputDeviceProfile> devices, @NonNull String id) {
		for (InputDeviceProfile device : devices) {
			if (Objects.equals(device.getId(), id)) {
				return true;
			}
		}
		return false;
	}

	private void syncSettings(@NonNull InputDevicesCollection devicesCollection,
	                          @NonNull EventType eventType) {
		saveCustomDevices(devicesCollection.getCustomDevices());
		notifyListeners(devicesCollection.getAppMode(), eventType);
	}

	private static List<InputDeviceProfile> readFromJson(@NonNull OsmandApplication app,
	                                                     @NonNull JSONObject json) throws JSONException {
		if (!json.has("items")) {
			return new ArrayList<>();
		}
		List<InputDeviceProfile> res = new ArrayList<>();
		JSONArray jsonArray = json.getJSONArray("items");
		for (int i = 0; i < jsonArray.length(); i++) {
			try {
				res.add(new CustomInputDeviceProfile(app, jsonArray.getJSONObject(i)).initialize(app));
			} catch (JSONException e) {
				LOG.debug("Error while reading a custom device from JSON ", e);
			}
		}
		return res;
	}

	private static void writeToJson(@NonNull OsmandApplication app, @NonNull JSONObject json,
	                                @NonNull List<InputDeviceProfile> customDevices) throws JSONException {
		JSONArray jsonArray = new JSONArray();
		for (InputDeviceProfile device : customDevices) {
			jsonArray.put(((CustomInputDeviceProfile) device).toJson(app));
		}
		json.put("items", jsonArray);
	}
}
