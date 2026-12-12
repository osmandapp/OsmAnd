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
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;

public class InputDevicesHelper {

	private static final int FUNCTIONALITY_PURPOSE_ID = 0;
	private static final int CUSTOMIZATION_PURPOSE_ID = 1;

	private static final Log LOG = PlatformUtil.getLog(InputDevicesHelper.class);
	private static final String CUSTOM_DEVICE_PREFIX = "custom_";

	private final OsmandApplication app;
	private final OsmandSettings settings;

	private final List<InputDevicesEventListener> listeners = new ArrayList<>();
	private final Map<Integer, InputDevicesCollection> cachedDevicesCollections = new ConcurrentHashMap<>();
	private boolean savingCustomDevices;
	private final StateChangedListener<String> customDevicesChangedListener = this::onCustomDevicesChanged;
	private final StateChangedListener<String> legacyDevicesChangedListener = this::onLegacyDevicesChanged;

	public InputDevicesHelper(@NonNull OsmandApplication app) {
		this.app = app;
		settings = app.getSettings();
		DefaultInputDevices.initialize(app);
		settings.CUSTOM_EXTERNAL_INPUT_DEVICES.addListener(customDevicesChangedListener);
		settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.addListener(legacyDevicesChangedListener);
	}

	private void onCustomDevicesChanged(@Nullable String value) {
		if (!savingCustomDevices) {
			recordKnownDevices(readCustomDevices(value));
			reloadCachedDevices();
		}
	}

	private void onLegacyDevicesChanged(@Nullable String value) {
		if (!Algorithms.isEmpty(value)) {
			reloadCachedDevices();
		}
	}

	private void reloadCachedDevices() {
		cachedDevicesCollections.clear();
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
		syncSettings(devicesCollection, EventType.DELETE_DEVICE);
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

	public synchronized boolean migrateLegacyDevicesIfNeeded() {
		CommonPreference<String> legacyPreference = settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES;
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			if (legacyPreference.isSetForMode(appMode)) {
				List<InputDeviceProfile> devices = readCustomDevices(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get());
				recordKnownDevices(devices);
				return migratePendingLegacyDevices(devices);
			}
		}
		return true;
	}

	public synchronized boolean importLegacyDevices(@NonNull ApplicationMode appMode,
	                                                @NonNull String legacyJson,
	                                                @Nullable String selectedId) {
		List<InputDeviceProfile> devices = readCustomDevices(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get());
		recordKnownDevices(devices);
		if (!migratePendingLegacyDevices(devices)) {
			return false;
		}
		List<InputDeviceProfile> merged = new ArrayList<>(devices);
		Set<String> globalIds = collectDeviceIds(merged);
		Map<String, String> history = readMergedFingerprints();
		Set<String> deletedIds = new HashSet<>(history.values());
		deletedIds.removeAll(globalIds);
		Map<String, String> historyUpdates = new LinkedHashMap<>();
		String resolvedSelectedId = mergeProfileLegacyDevices(appMode, readCustomDevices(legacyJson),
				selectedId, true, merged, globalIds, deletedIds, history, historyUpdates);
		boolean changed = merged.size() > devices.size();
		if (changed && !saveCustomDevices(merged)) {
			LOG.error("Failed to save imported custom input devices for mode: " + appMode.getStringKey());
			return false;
		}
		if (!saveMergedFingerprints(historyUpdates)) {
			LOG.error("Failed to save imported custom input device fingerprints for mode: " + appMode.getStringKey());
			return false;
		}
		String finalSelectedId = resolvedSelectedId != null ? resolvedSelectedId : selectedId;
		if (finalSelectedId != null && !settings.EXTERNAL_INPUT_DEVICE.setModeValue(appMode, finalSelectedId)) {
			LOG.error("Failed to save imported input device selection for mode: " + appMode.getStringKey());
			return false;
		}
		settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.resetModeToDefault(appMode);
		reloadCachedDevices();
		return true;
	}

	@Nullable
	public synchronized String getSelectedCustomDeviceJson(@NonNull ApplicationMode appMode) {
		InputDeviceProfile selected = getSelectedDevice(appMode);
		if (selected instanceof CustomInputDeviceProfile) {
			try {
				JSONObject json = new JSONObject();
				writeToJson(app, json, Collections.singletonList(selected));
				return json.toString();
			} catch (JSONException e) {
				LOG.debug("Error while writing selected custom device to JSON ", e);
			}
		}
		return null;
	}

	@NonNull
	public synchronized String resolveExistingDeviceId(@NonNull ApplicationMode appMode, @Nullable String deviceId,
	                                                   @Nullable String legacyJson) {
		InputDevicesCollection collection = getCustomizationCollection(appMode);
		if (Algorithms.isEmpty(deviceId)) {
			return KEYBOARD.getId();
		}
		if (!Algorithms.isEmpty(legacyJson)) {
			Map<String, String> history = readMergedFingerprints();
			for (InputDeviceProfile legacyDevice : readCustomDevices(legacyJson)) {
				if (Objects.equals(legacyDevice.getId(), deviceId)) {
					String knownId = getKnownMergedId(history, legacyDevice);
					if (knownId != null) {
						return collection.getDeviceById(knownId) != null ? knownId : KEYBOARD.getId();
					}
				}
			}
		}
		return collection.getDeviceById(deviceId) != null ? deviceId : KEYBOARD.getId();
	}

	@NonNull
	private synchronized List<InputDeviceProfile> loadCustomDevices() {
		List<InputDeviceProfile> devices = readCustomDevices(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get());
		recordKnownDevices(devices);
		migratePendingLegacyDevices(devices);
		return devices;
	}

	private boolean migratePendingLegacyDevices(@NonNull List<InputDeviceProfile> devices) {
		List<InputDeviceProfile> merged = new ArrayList<>(devices);
		Map<ApplicationMode, String> selections = new LinkedHashMap<>();
		List<ApplicationMode> legacyClears = new ArrayList<>();
		Map<String, String> historyUpdates = new LinkedHashMap<>();
		boolean changed = mergeLegacyCustomDevices(merged, selections, legacyClears, historyUpdates);
		if (changed && !saveCustomDevices(merged)) {
			LOG.error("Failed to save migrated custom input devices");
			return false;
		}
		if (!saveMergedFingerprints(historyUpdates)) {
			LOG.error("Failed to save merged custom input device fingerprints");
			return false;
		}
		if (changed) {
			devices.clear();
			devices.addAll(merged);
			cachedDevicesCollections.clear();
		}
		boolean allSaved = true;
		for (ApplicationMode appMode : legacyClears) {
			String selectedId = selections.get(appMode);
			if (selectedId != null && !settings.EXTERNAL_INPUT_DEVICE.setModeValue(appMode, selectedId)) {
				LOG.error("Failed to save migrated input device selection for mode: " + appMode.getStringKey());
				allSaved = false;
				continue;
			}
			settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.resetModeToDefault(appMode);
		}
		return allSaved;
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
			savingCustomDevices = true;
			boolean saved = settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(json.toString());
			if (saved) {
				recordKnownDevices(devices);
			}
			return saved;
		} catch (JSONException e) {
			LOG.debug("Error while writing custom devices to JSON ", e);
		} finally {
			savingCustomDevices = false;
		}
		return false;
	}

	/**
	 * Custom devices were stored per profile before they became shared by all profiles.
	 * Such per-profile lists still come from the app upgrade and from Cloud data of older clients,
	 * so they are merged into the global list.
	 */
	private boolean mergeLegacyCustomDevices(@NonNull List<InputDeviceProfile> devices,
	                                         @NonNull Map<ApplicationMode, String> selections,
	                                         @NonNull List<ApplicationMode> legacyClears,
	                                         @NonNull Map<String, String> historyUpdates) {
		CommonPreference<String> legacyPreference = settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES;
		List<ApplicationMode> pendingModes = new ArrayList<>();
		for (ApplicationMode appMode : ApplicationMode.allPossibleValues()) {
			if (legacyPreference.isSetForMode(appMode)) {
				pendingModes.add(appMode);
			}
		}
		if (pendingModes.isEmpty()) {
			return false;
		}
		Collections.sort(pendingModes, (a, b) -> a.getStringKey().compareTo(b.getStringKey()));
		int initialSize = devices.size();
		Set<String> globalIds = collectDeviceIds(devices);
		Map<String, String> history = readMergedFingerprints();
		Set<String> deletedIds = new HashSet<>(history.values());
		deletedIds.removeAll(globalIds);

		for (ApplicationMode appMode : pendingModes) {
			String selectedId = settings.EXTERNAL_INPUT_DEVICE.getModeValue(appMode);
			String updatedSelectedId = mergeProfileLegacyDevices(appMode,
					readCustomDevices(legacyPreference.getModeValue(appMode)),
					selectedId, false, devices, globalIds, deletedIds, history, historyUpdates);
			if (updatedSelectedId != null) {
				selections.put(appMode, updatedSelectedId);
			}
			legacyClears.add(appMode);
		}
		return devices.size() > initialSize;
	}

	@Nullable
	private String mergeProfileLegacyDevices(@NonNull ApplicationMode appMode,
	                                         @NonNull List<InputDeviceProfile> pending,
	                                         @Nullable String selectedId,
	                                         boolean explicitImport,
	                                         @NonNull List<InputDeviceProfile> devices,
	                                         @NonNull Set<String> globalIds,
	                                         @NonNull Set<String> deletedIds,
	                                         @NonNull Map<String, String> history,
	                                         @NonNull Map<String, String> historyUpdates) {
		List<InputDeviceProfile> mergeCandidates = new ArrayList<>(devices);
		Collections.sort(pending, (a, b) -> {
			int cmp = a.getId().compareTo(b.getId());
			if (cmp == 0) {
				cmp = Objects.toString(getDeviceContent(a), "").compareTo(Objects.toString(getDeviceContent(b), ""));
			}
			return cmp != 0 ? cmp : a.toHumanString(app).compareTo(b.toHumanString(app));
		});
		boolean selectedRemoved = false;
		boolean selectedKept = false;
		if (!explicitImport) {
			for (Iterator<InputDeviceProfile> it = pending.iterator(); it.hasNext(); ) {
				InputDeviceProfile device = it.next();
				String knownId = getKnownMergedId(history, device);
				boolean removed = knownId != null && !globalIds.contains(knownId);
				if (Objects.equals(device.getId(), selectedId)) {
					selectedRemoved |= removed;
					selectedKept |= !removed;
				}
				if (removed) {
					it.remove();
				}
			}
		}
		String[] updatedSelection = {null};
		BiConsumer<InputDeviceProfile, String> recorder = (device, mergedId) -> {
			String fp = getFingerprint(device);
			if (fp != null) {
				String existingTarget = history.get(fp);
				if (!explicitImport || existingTarget == null || !globalIds.contains(existingTarget)) {
					historyUpdates.put(fp, mergedId);
				}
			}
			if (Objects.equals(device.getId(), selectedId) && !Objects.equals(device.getId(), mergedId)) {
				updatedSelection[0] = mergedId;
			}
		};
		mergeTier(pending, recorder, device -> takeMatchingCandidate(mergeCandidates, device,
				candidate -> Objects.equals(candidate.getId(), device.getId())));
		if (!explicitImport) {
			mergeTier(pending, recorder, device -> takeKnownCandidate(mergeCandidates, history, device, true));
			mergeTier(pending, recorder, device -> takeKnownCandidate(mergeCandidates, history, device, false));
		}
		mergeTier(pending, recorder, device -> takeMatchingCandidate(mergeCandidates, device,
				candidate -> candidate.getId().startsWith(device.getId() + "_")));
		mergeTier(pending, recorder, device -> mergeLegacyDevice(appMode, devices, mergeCandidates,
				globalIds, deletedIds, history, device));
		if (selectedRemoved && !selectedKept) {
			return KEYBOARD.getId();
		}
		return updatedSelection[0];
	}

	@NonNull
	private Set<String> collectDeviceIds(@NonNull List<InputDeviceProfile> devices) {
		Set<String> ids = new HashSet<>();
		for (InputDeviceProfile device : devices) {
			ids.add(device.getId());
		}
		return ids;
	}

	private void mergeTier(@NonNull List<InputDeviceProfile> pending,
	                       @NonNull BiConsumer<InputDeviceProfile, String> recorder,
	                       @NonNull Function<InputDeviceProfile, String> matcher) {
		for (Iterator<InputDeviceProfile> it = pending.iterator(); it.hasNext(); ) {
			InputDeviceProfile device = it.next();
			String mergedId = matcher.apply(device);
			if (mergedId != null) {
				recorder.accept(device, mergedId);
				it.remove();
			}
		}
	}

	@Nullable
	private String takeMatchingCandidate(@NonNull List<InputDeviceProfile> mergeCandidates,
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

	@Nullable
	private String takeKnownCandidate(@NonNull List<InputDeviceProfile> mergeCandidates,
	                                  @NonNull Map<String, String> history,
	                                  @NonNull InputDeviceProfile device, boolean ownIdOnly) {
		String knownId = getKnownMergedId(history, device);
		if (knownId == null || (ownIdOnly && !knownId.equals(device.getId()))) {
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

	/**
	 * @return id of the device in the global list that now holds this legacy device
	 */
	@NonNull
	private String mergeLegacyDevice(@NonNull ApplicationMode appMode,
	                                 @NonNull List<InputDeviceProfile> devices,
	                                 @NonNull List<InputDeviceProfile> mergeCandidates,
	                                 @NonNull Set<String> globalIds,
	                                 @NonNull Set<String> deletedIds,
	                                 @NonNull Map<String, String> history,
	                                 @NonNull InputDeviceProfile device) {
		if (!globalIds.contains(device.getId())) {
			String matchedId = takeMatchingCandidate(mergeCandidates, device, candidate -> true);
			if (matchedId != null) {
				return matchedId;
			}
		}
		String knownId = getKnownMergedId(history, device);
		boolean idTaken = hasDeviceId(devices, device.getId())
				|| (deletedIds.contains(device.getId()) && !Objects.equals(knownId, device.getId()));
		String name = device.toHumanString(app);
		boolean nameTaken = hasDeviceName(devices, name);
		if (idTaken || nameTaken) {
			String uniqueName = nameTaken ? Algorithms.makeUniqueName(name, newName -> !hasDeviceName(devices, newName)) : name;
			String newId = idTaken ? makeStableId(devices, deletedIds, knownId, device.getId(), appMode) : device.getId();
			device = makeCustomDevice(newId, uniqueName, device);
		}
		devices.add(device);
		return device.getId();
	}

	@NonNull
	private Map<String, String> readMergedFingerprints() {
		Map<String, String> history = new LinkedHashMap<>();
		String value = settings.MERGED_LEGACY_INPUT_DEVICES.get();
		if (!Algorithms.isEmpty(value)) {
			try {
				JSONObject json = new JSONObject(value);
				for (Iterator<String> keys = json.keys(); keys.hasNext(); ) {
					String key = keys.next();
					history.put(key, json.getString(key));
				}
			} catch (JSONException e) {
				LOG.debug("Error while reading merged legacy devices from JSON ", e);
			}
		}
		return history;
	}

	private void recordKnownDevices(@NonNull List<InputDeviceProfile> devices) {
		if (devices.isEmpty()) {
			return;
		}
		Map<String, String> updates = new LinkedHashMap<>();
		for (InputDeviceProfile device : devices) {
			String fp = getFingerprint(device);
			if (fp != null) {
				updates.put(fp, device.getId());
			}
		}
		saveMergedFingerprints(updates);
	}

	private boolean saveMergedFingerprints(@NonNull Map<String, String> updates) {
		if (updates.isEmpty()) {
			return true;
		}
		Map<String, String> history = readMergedFingerprints();
		boolean changed = false;
		for (Map.Entry<String, String> entry : updates.entrySet()) {
			if (!Objects.equals(history.get(entry.getKey()), entry.getValue())) {
				history.put(entry.getKey(), entry.getValue());
				changed = true;
			}
		}
		return !changed || settings.MERGED_LEGACY_INPUT_DEVICES.set(new JSONObject(history).toString());
	}

	@Nullable
	private String getKnownMergedId(@NonNull Map<String, String> history, @NonNull InputDeviceProfile device) {
		String fp = getFingerprint(device);
		return fp != null ? history.get(fp) : null;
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
			StringBuilder sb = new StringBuilder(hash.length * 2);
			for (byte b : hash) {
				sb.append(String.format("%02x", b));
			}
			return sb.toString();
		} catch (NoSuchAlgorithmException e) {
			return null;
		}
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

	@NonNull
	private String makeStableId(@NonNull List<InputDeviceProfile> devices, @NonNull Set<String> deletedIds,
	                            @Nullable String knownId, @NonNull String oldId, @NonNull ApplicationMode appMode) {
		String baseId = oldId + "_" + appMode.getStringKey();
		String id = baseId;
		for (int i = 2; hasDeviceId(devices, id) || (deletedIds.contains(id) && !Objects.equals(knownId, id)); i++) {
			id = baseId + "_" + i;
		}
		return id;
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
