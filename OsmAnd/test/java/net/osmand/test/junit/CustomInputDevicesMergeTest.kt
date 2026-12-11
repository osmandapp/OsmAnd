package net.osmand.test.junit

import android.os.Looper
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.keyevent.InputDevicesHelper
import net.osmand.plus.keyevent.assignment.KeyAssignment
import net.osmand.plus.keyevent.commands.BackToLocationCommand
import net.osmand.plus.keyevent.commands.MapZoomCommand
import net.osmand.plus.keyevent.fragments.keyassignments.KeyAssignmentsController
import net.osmand.plus.keyevent.devices.CustomInputDeviceProfile
import net.osmand.plus.keyevent.devices.KeyboardDeviceProfile
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.OsmandSettings
import net.osmand.plus.settings.backend.backup.OsmandSettingsItemReader
import net.osmand.plus.settings.backend.backup.items.ProfileSettingsItem
import java.io.ByteArrayOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CustomInputDevicesMergeTest {

	private lateinit var app: OsmandApplication
	private lateinit var settings: OsmandSettings
	private lateinit var helper: InputDevicesHelper

	private var savedGlobalDevices: String? = null
	private var savedMergedDevices: String? = null
	private var savedCarEditTime = 0L
	private var savedGlobalEditTime = 0L
	private val savedLegacyDevices = mutableMapOf<ApplicationMode, String>()
	private val savedSelectedDevices = mutableMapOf<ApplicationMode, String>()

	@Before
	fun setUp() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		settings = app.settings
		helper = app.inputDeviceHelper

		savedCarEditTime = settings.getLastModePreferencesEditTime(ApplicationMode.CAR)
		savedGlobalEditTime = settings.lastGlobalPreferencesEditTime
		if (settings.CUSTOM_EXTERNAL_INPUT_DEVICES.isSet) {
			savedGlobalDevices = settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get()
		}
		for (appMode in ApplicationMode.allPossibleValues()) {
			if (settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(appMode)) {
				savedLegacyDevices[appMode] = settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.getModeValue(appMode)
			}
			if (settings.EXTERNAL_INPUT_DEVICE.isSetForMode(appMode)) {
				savedSelectedDevices[appMode] = settings.EXTERNAL_INPUT_DEVICE.getModeValue(appMode)
			}
		}
		if (settings.MERGED_LEGACY_INPUT_DEVICES.isSet) {
			savedMergedDevices = settings.MERGED_LEGACY_INPUT_DEVICES.get()
		}
		resetMergeState()
	}

	@After
	fun tearDown() {
		val globalDevices = savedGlobalDevices
		if (globalDevices != null) {
			settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(globalDevices)
		} else {
			settings.CUSTOM_EXTERNAL_INPUT_DEVICES.resetToDefault()
		}
		val mergedDevices = savedMergedDevices
		if (mergedDevices != null) {
			settings.MERGED_LEGACY_INPUT_DEVICES.set(mergedDevices)
		} else {
			settings.MERGED_LEGACY_INPUT_DEVICES.resetToDefault()
		}
		for (appMode in ApplicationMode.allPossibleValues()) {
			val legacyDevices = savedLegacyDevices[appMode]
			if (legacyDevices != null) {
				settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.setModeValue(appMode, legacyDevices)
			} else {
				settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.resetModeToDefault(appMode)
			}
			val selectedDevice = savedSelectedDevices[appMode]
			if (selectedDevice != null) {
				settings.EXTERNAL_INPUT_DEVICE.setModeValue(appMode, selectedDevice)
			} else {
				settings.EXTERNAL_INPUT_DEVICE.resetModeToDefault(appMode)
			}
		}
		settings.setLastModePreferencesEditTime(ApplicationMode.CAR, savedCarEditTime)
		settings.lastGlobalPreferencesEditTime = savedGlobalEditTime
		helper.releaseCustomizationCollection()
	}

	@Test
	fun duplicateIsKeptWhenAnotherProfileHasOneCopy() {
		assertMergeIgnoresOrder(
			legacy = mapOf(
				ApplicationMode.CAR to listOf(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)),
				ApplicationMode.BICYCLE to listOf(
					device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A),
					device("custom_2", "Keyboard X (1)", KeyEvent.KEYCODE_A))),
			selected = mapOf(ApplicationMode.BICYCLE to "custom_2"),
			expectedIds = listOf("custom_1", "custom_2"),
			expectedSelection = mapOf(ApplicationMode.BICYCLE to "custom_2"))
	}

	@Test
	fun identicalCopiesFromProfilesBecomeOneDeviceAndKeepSelection() {
		val devices = listOf(
			device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A),
			device("custom_2", "Keyboard X (1)", KeyEvent.KEYCODE_A))
		assertMergeIgnoresOrder(
			legacy = mapOf(ApplicationMode.CAR to devices, ApplicationMode.BICYCLE to devices),
			selected = mapOf(ApplicationMode.BICYCLE to "custom_2"),
			expectedIds = listOf("custom_1", "custom_2"),
			expectedSelection = mapOf(ApplicationMode.BICYCLE to "custom_2"))
	}

	@Test
	fun mergeTriggeredByAnotherCollectionRefreshesCachedDevices() {
		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))

		setLegacyDevices(ApplicationMode.BICYCLE, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		helper.reloadFunctionalityCollection(ApplicationMode.CAR)

		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
	}

	@Test
	fun repeatedImportOfSameListAddsNothing() {
		val device = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A, null)
		setLegacyDevices(ApplicationMode.CAR, device)
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))

		setLegacyDevices(ApplicationMode.BICYCLE, device)
		helper.releaseCustomizationCollection()

		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
	}

	@Test
	fun divergedCopyIsAddedUnderNewNameAndSelectionFollowsIt() {
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		setLegacyDevices(ApplicationMode.BICYCLE, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_B))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_1")

		val firstSelected = helper.getSelectedDevice(ApplicationMode.BICYCLE)
		assertEquals(listOf(KeyEvent.KEYCODE_B), firstSelected.assignmentsCopy.flatMap { it.keyCodes })
		val devices = customDevices(ApplicationMode.CAR)
		assertEquals(2, devices.size)
		assertEquals(2, devices.map { it.toHumanString(app) }.toSet().size)
		assertEquals(listOf(KeyEvent.KEYCODE_A), selectedDeviceKeyCodes(devices, ApplicationMode.CAR))
		assertEquals(listOf(KeyEvent.KEYCODE_B), selectedDeviceKeyCodes(devices, ApplicationMode.BICYCLE))
	}

	@Test
	fun emptyLegacyListsDoNotWriteGlobalDevices() {
		settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.setModeValue(ApplicationMode.CAR, "")
		settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.setModeValue(ApplicationMode.BICYCLE, "")

		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))
		assertFalse(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.isSet)
		assertFalse(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(ApplicationMode.CAR))
	}

	@Test
	fun legacyDeviceEditedOnOlderClientArrivesAsCopy() {
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))

		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_B))
		helper.releaseCustomizationCollection()

		assertEquals(2, customDeviceIds(ApplicationMode.CAR).size)
	}

	@Test
	fun removeCustomDeviceResetsSelectionInOtherProfiles() {
		settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(globalJson(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_1")

		helper.removeCustomDevice(ApplicationMode.CAR, "custom_1")

		assertEquals(KeyboardDeviceProfile.ID, settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))
		assertEquals(KeyboardDeviceProfile.ID, settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.BICYCLE))
		assertTrue(settings.EXTERNAL_INPUT_DEVICE.isSetForMode(ApplicationMode.CAR))
		assertTrue(settings.EXTERNAL_INPUT_DEVICE.isSetForMode(ApplicationMode.BICYCLE))
	}

	@Test
	fun writeToGlobalPreferenceOutsideHelperRefreshesDevices() {
		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))

		val instrumentation = InstrumentationRegistry.getInstrumentation()
		instrumentation.runOnMainSync {
			settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(globalJson(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)))
		}
		instrumentation.waitForIdleSync()

		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")

		assertNotNull(helper.getDeviceById(ApplicationMode.CAR, "custom_1"))
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
		assertNotNull(helper.getFunctionalityDevice(ApplicationMode.CAR)!!.findAction(KeyEvent.KEYCODE_A))
	}

	@Test
	fun removedDeviceDoesNotComeBackFromSameLegacyList() {
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
		helper.removeCustomDevice(ApplicationMode.CAR, "custom_1")

		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		helper.releaseCustomizationCollection()

		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))
	}

	@Test
	fun fileImportRestoresRemovedDevice() {
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
		helper.removeCustomDevice(ApplicationMode.CAR, "custom_1")

		helper.forgetImportedMergedDevices(globalJson(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)))
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		helper.releaseCustomizationCollection()

		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
	}

	@Test
	fun profileExportWritesSelectedDeviceOnlyWhenRequested() {
		settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(globalJson(
			device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A),
			device("custom_2", "Keyboard Y", KeyEvent.KEYCODE_B)))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_2")
		val key = settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id

		val cloud = exportProfileJson(false)
		assertFalse(cloud.has(key))

		val file = exportProfileJson(true)
		val items = JSONObject(file.getString(key)).getJSONArray("items")
		assertEquals(1, items.length())
		assertEquals("custom_2", items.getJSONObject(0).getString("id"))

		settings.EXTERNAL_INPUT_DEVICE.resetModeToDefault(ApplicationMode.CAR)
		assertFalse(exportProfileJson(true).has(settings.EXTERNAL_INPUT_DEVICE.id))

		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, KeyboardDeviceProfile.ID)
		setLegacyDevices(ApplicationMode.CAR, device("custom_3", "Keyboard Z", KeyEvent.KEYCODE_C))
		assertFalse(exportProfileJson(true).has(key))
	}

	@Test
	fun saveKeepsEditsOnTheDeviceOpenedForEditing() {
		val keyboardX = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A, "assignment_a")
		keyboardX.getJSONArray("assignments").put(JSONObject()
			.put("id", "assignment_c")
			.put("commandId", "zoom_in")
			.put("keycodes", JSONArray().put(JSONObject().put("keycode", KeyEvent.KEYCODE_C))))
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		instrumentation.runOnMainSync {
			settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(globalJson(
				keyboardX,
				device("custom_2", "Keyboard Y", KeyEvent.KEYCODE_B, "assignment_b")))
			settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		}
		instrumentation.waitForIdleSync()

		val controller = KeyAssignmentsController(app, ApplicationMode.CAR, false)
		instrumentation.runOnMainSync {
			controller.enterEditMode()
			val assignmentC = helper.getDeviceById(ApplicationMode.CAR, "custom_1")!!
				.assignmentsCopy.first { it.keyCodes.contains(KeyEvent.KEYCODE_C) }
			controller.askRemoveAssignment(assignmentC)
			settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_2")
			controller.askSaveChanges()
		}
		instrumentation.waitForIdleSync()

		val devices = customDevices(ApplicationMode.CAR)
		assertEquals(listOf("custom_1", "custom_2"), devices.map { it.id })
		assertEquals(listOf(KeyEvent.KEYCODE_A),
			devices.first { it.id == "custom_1" }.assignmentsCopy.flatMap { it.keyCodes })
		assertEquals(listOf(KeyEvent.KEYCODE_B),
			devices.first { it.id == "custom_2" }.assignmentsCopy.flatMap { it.keyCodes })
	}

	@Test
	fun fileImportKeepsFileBindingOfLocallyEditedDevice() {
		replayAfterLocalEdit(true)

		val devices = customDevices(ApplicationMode.CAR)
		assertEquals(2, devices.size)
		assertEquals(actionType(BackToLocationCommand.ID),
			devices.first { it.id == "custom_1" }.findAction(KeyEvent.KEYCODE_A)?.actionType?.stringId)
		assertEquals(actionType(MapZoomCommand.ZOOM_IN_ID), selectedActionType(ApplicationMode.CAR))
	}

	@Test
	fun cloudReplayKeepsLocalEditOfDevice() {
		replayAfterLocalEdit(false)

		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
		assertEquals(actionType(BackToLocationCommand.ID), selectedActionType(ApplicationMode.CAR))
	}

	@Test
	fun profileExportBeforeFirstLookupRestoresProfileAction() {
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		instrumentation.runOnMainSync {
			settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(globalJson(
				device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A, commandId = MapZoomCommand.ZOOM_IN_ID)))
		}
		instrumentation.waitForIdleSync()
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")

		val beforeLookup = exportProfileJson(true)
		customDeviceIds(ApplicationMode.CAR)
		val afterLookup = exportProfileJson(true)

		for (archive in listOf(beforeLookup, afterLookup)) {
			resetMergeState()
			settings.EXTERNAL_INPUT_DEVICE.resetModeToDefault(ApplicationMode.CAR)
			val inputDevicePrefs = JSONObject()
			for (key in listOf(settings.EXTERNAL_INPUT_DEVICE.id, settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id)) {
				inputDevicePrefs.put(key, archive.getString(key))
			}
			importProfile(inputDevicePrefs, true)
			assertEquals(actionType(BackToLocationCommand.ID), selectedActionType(ApplicationMode.CAR))
		}
	}

	private fun replayAfterLocalEdit(fileImport: Boolean) {
		val imported = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A, commandId = MapZoomCommand.ZOOM_IN_ID)
		setLegacyDevices(ApplicationMode.CAR, imported)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
		val instrumentation = InstrumentationRegistry.getInstrumentation()
		instrumentation.runOnMainSync {
			settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(globalJson(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)))
		}
		instrumentation.waitForIdleSync()
		assertEquals(actionType(BackToLocationCommand.ID), selectedActionType(ApplicationMode.CAR))

		importProfile(JSONObject().put(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id, globalJson(imported)), fileImport)
	}

	private fun importProfile(json: JSONObject, fileImport: Boolean) {
		val item = ProfileSettingsItem(app, ApplicationMode.CAR)
		if (fileImport) {
			item.markReadFromFileImport()
		}
		(item.reader as OsmandSettingsItemReader<*>).readPreferencesFromJson(json)
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
		helper.releaseCustomizationCollection()
	}

	private fun actionType(commandId: String): String {
		val assignment = device("custom_0", "Reference", KeyEvent.KEYCODE_A, commandId = commandId)
			.getJSONArray("assignments").getJSONObject(0)
		return KeyAssignment(app, assignment).action!!.actionType.stringId
	}

	private fun selectedActionType(appMode: ApplicationMode): String? {
		return helper.getSelectedDevice(appMode).findAction(KeyEvent.KEYCODE_A)?.actionType?.stringId
	}

	private fun resetMergeState() {
		for (appMode in ApplicationMode.allPossibleValues()) {
			settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.resetModeToDefault(appMode)
		}
		settings.CUSTOM_EXTERNAL_INPUT_DEVICES.resetToDefault()
		settings.MERGED_LEGACY_INPUT_DEVICES.resetToDefault()
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
		helper.releaseCustomizationCollection()
	}

	private fun assertMergeIgnoresOrder(legacy: Map<ApplicationMode, List<JSONObject>>,
	                                    selected: Map<ApplicationMode, String> = emptyMap(),
	                                    expectedIds: List<String>,
	                                    expectedSelection: Map<ApplicationMode, String> = emptyMap()) {
		val appModes = legacy.keys.toList()
		var combinations = listOf(emptyList<List<JSONObject>>())
		for (appMode in appModes) {
			combinations = combinations.flatMap { prefix ->
				permutations(legacy.getValue(appMode)).map { prefix + listOf(it) }
			}
		}
		var baseline: MergeOutcome? = null
		for (combination in combinations) {
			val label = appModes.indices.joinToString("; ") { index ->
				appModes[index].stringKey + "=" + combination[index].map { it.getString("id") }
			}
			resetMergeState()
			for (appMode in ApplicationMode.allPossibleValues()) {
				settings.EXTERNAL_INPUT_DEVICE.resetModeToDefault(appMode)
			}
			for (index in appModes.indices) {
				setLegacyDevices(appModes[index], *combination[index].toTypedArray())
			}
			for ((appMode, deviceId) in selected) {
				settings.EXTERNAL_INPUT_DEVICE.setModeValue(appMode, deviceId)
			}
			helper.releaseCustomizationCollection()

			val devices = customDevices(ApplicationMode.CAR)
			val outcome = MergeOutcome(
				devices.map { it.id },
				devices.associate { device -> device.id to device.assignmentsCopy.flatMap { it.keyCodes } },
				devices.associate { device -> device.id to device.toHumanString(app) },
				(appModes + selected.keys).distinct().associateWith {
					settings.EXTERNAL_INPUT_DEVICE.getModeValue(it)
				},
				readMergedDevices())
			for (appMode in appModes) {
				assertFalse(label, settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(appMode))
			}
			assertEquals("Legacy order $label", expectedIds, outcome.ids)
			assertEquals("Legacy order $label", expectedSelection,
				outcome.selection.filterKeys { expectedSelection.containsKey(it) })
			if (baseline == null) {
				baseline = outcome
			}
			assertEquals("Legacy order $label", baseline, outcome)
		}
	}

	private fun <T> permutations(items: List<T>): List<List<T>> {
		if (items.size <= 1) {
			return listOf(items)
		}
		return items.flatMapIndexed { index, item ->
			permutations(items.filterIndexed { other, _ -> other != index }).map { listOf(item) + it }
		}
	}

	private data class MergeOutcome(
		val ids: List<String>,
		val keys: Map<String, List<Int>>,
		val names: Map<String, String>,
		val selection: Map<ApplicationMode, String>,
		val merged: Map<String, String>)

	private fun readMergedDevices(): Map<String, String> {
		val value = settings.MERGED_LEGACY_INPUT_DEVICES.get()
		if (value.isNullOrEmpty()) {
			return emptyMap()
		}
		val json = JSONObject(value)
		return json.keys().asSequence().associateWith { json.getString(it) }
	}

	private fun exportProfileJson(writeSelectedDevice: Boolean): JSONObject {
		val item = ProfileSettingsItem(app, ApplicationMode.CAR)
		if (writeSelectedDevice) {
			item.enableSelectedInputDeviceExport()
		}
		val out = ByteArrayOutputStream()
		item.writer!!.writeToStream(out, null)
		return JSONObject(out.toString("UTF-8"))
	}

	private fun globalJson(vararg devices: JSONObject): String {
		return JSONObject().put("items", JSONArray(devices.toList())).toString()
	}

	private fun setLegacyDevices(appMode: ApplicationMode, vararg devices: JSONObject) {
		val json = JSONObject().put("items", JSONArray(devices.toList()))
		settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.setModeValue(appMode, json.toString())
		if (Looper.myLooper() != Looper.getMainLooper()) {
			InstrumentationRegistry.getInstrumentation().waitForIdleSync()
		}
	}

	private fun device(id: String, name: String, keyCode: Int,
	                   assignmentId: String? = "key_assignment_1",
	                   commandId: String = BackToLocationCommand.ID): JSONObject {
		val assignment = JSONObject()
			.put("commandId", commandId)
			.put("keycodes", JSONArray().put(JSONObject().put("keycode", keyCode)))
		if (assignmentId != null) {
			assignment.put("id", assignmentId)
		}
		return JSONObject()
			.put("id", id)
			.put("name", name)
			.put("assignments", JSONArray().put(assignment))
	}

	private fun selectedDeviceKeyCodes(devices: List<CustomInputDeviceProfile>,
	                                   appMode: ApplicationMode): List<Int> {
		val selectedId = settings.EXTERNAL_INPUT_DEVICE.getModeValue(appMode)
		return devices.first { it.id == selectedId }.assignmentsCopy.flatMap { it.keyCodes }
	}

	private fun customDevices(appMode: ApplicationMode): List<CustomInputDeviceProfile> {
		return helper.getAllDevices(appMode).filterIsInstance<CustomInputDeviceProfile>()
	}

	private fun customDeviceIds(appMode: ApplicationMode): List<String> {
		return customDevices(appMode).map { it.id }
	}
}
