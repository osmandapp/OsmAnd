package net.osmand.test.junit

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.StateChangedListener
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.keyevent.InputDevicesHelper
import net.osmand.plus.keyevent.devices.CustomInputDeviceProfile
import net.osmand.plus.keyevent.devices.DefaultInputDevices.KEYBOARD
import net.osmand.plus.keyevent.fragments.keyassignments.KeyAssignmentsController
import net.osmand.plus.keyevent.listener.EventType
import net.osmand.plus.keyevent.listener.InputDevicesEventListener
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.backend.OsmandSettings
import net.osmand.plus.settings.backend.backup.SettingsContext
import net.osmand.plus.settings.backend.backup.SettingsExporter
import net.osmand.plus.settings.backend.backup.SettingsHelper.ImportListener
import net.osmand.plus.settings.backend.backup.items.GlobalSettingsItem
import net.osmand.plus.settings.backend.backup.items.ProfileSettingsItem
import net.osmand.plus.settings.backend.backup.items.SettingsItem
import net.osmand.plus.utils.FileUtils
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class CustomInputDevicesMergeTest {

	private lateinit var app: OsmandApplication
	private lateinit var settings: OsmandSettings
	private lateinit var helper: InputDevicesHelper

	private var savedGlobalDevices: String? = null
	private var savedMergedDevices: String? = null
	private val savedLegacyDevices = mutableMapOf<ApplicationMode, String>()
	private val savedSelectedDevices = mutableMapOf<ApplicationMode, String>()
	private val createdFiles = mutableListOf<File>()
	private val createdModes = mutableListOf<ApplicationMode>()

	@Before
	fun setUp() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		settings = app.settings
		helper = app.inputDeviceHelper

		if (settings.CUSTOM_EXTERNAL_INPUT_DEVICES.isSet) {
			savedGlobalDevices = settings.CUSTOM_EXTERNAL_INPUT_DEVICES.get()
		}
		if (settings.MERGED_LEGACY_INPUT_DEVICES.isSet) {
			savedMergedDevices = settings.MERGED_LEGACY_INPUT_DEVICES.get()
		}
		for (appMode in ApplicationMode.allPossibleValues()) {
			if (settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(appMode)) {
				savedLegacyDevices[appMode] = settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.getModeValue(appMode)
			}
			if (settings.EXTERNAL_INPUT_DEVICE.isSetForMode(appMode)) {
				savedSelectedDevices[appMode] = settings.EXTERNAL_INPUT_DEVICE.getModeValue(appMode)
			}
			settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.resetModeToDefault(appMode)
		}
		settings.CUSTOM_EXTERNAL_INPUT_DEVICES.resetToDefault()
		settings.MERGED_LEGACY_INPUT_DEVICES.resetToDefault()
		helper.releaseCustomizationCollection()
	}

	@After
	fun tearDown() {
		if (createdModes.isNotEmpty()) {
			ApplicationMode.deleteCustomModes(createdModes, app)
			createdModes.clear()
		}
		createdFiles.forEach { it.delete() }
		createdFiles.clear()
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
		helper.releaseCustomizationCollection()
	}

	@Test
	fun batchMigrationKeepsConflictingDeviceSeparateFromAnotherDeviceWithSameKeys() {
		setLegacyDevices(ApplicationMode.BICYCLE,
			device("custom_1", "Pad 1", KeyEvent.KEYCODE_A),
			device("custom_2", "Pad 2", KeyEvent.KEYCODE_B))
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Pad 1", KeyEvent.KEYCODE_B))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")

		assertEquals("custom_1_car", helper.getSelectedDevice(ApplicationMode.CAR).id)
		assertEquals(setOf("custom_1", "custom_2", "custom_1_car"), customDeviceIds(ApplicationMode.CAR).toSet())
	}

	@Test
	fun combinedArchiveAppliesSelectedGlobalSettingsBeforeProfile() {
		val mode = createCustomMode("combined_${System.nanoTime()}")
		val archived = device("custom_1", "Pad", KeyEvent.KEYCODE_A)
		val local = device("custom_1", "Pad", KeyEvent.KEYCODE_B)
		val devices = JSONObject().put("items", JSONArray().put(archived)).toString()
		val global = JSONObject().put(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.id, devices)
		val profile = JSONObject().put(settings.EXTERNAL_INPUT_DEVICE.id, "custom_1")
			.put(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id, devices)
		val entries = listOf(ProfileSettingsItem(app, mode) to profile, GlobalSettingsItem(settings) to global)
		val file = File(app.cacheDir, "${mode.stringKey}.osf")
		createdFiles.add(file)
		for (order in listOf(entries.reversed(), entries)) {
			setGlobalDevices(local)
			importOsfFile(writeArchive(file, order))
			assertEquals(listOf("custom_1"), customDeviceIds(mode))
			assertEquals("custom_1", helper.getSelectedDevice(mode).id)
			assertEquals(listOf(KeyEvent.KEYCODE_A), selectedDeviceKeyCodes(customDevices(mode), mode))
		}

		setGlobalDevices(local)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(mode, KEYBOARD.id)
		importOsfFile(file) { it is GlobalSettingsItem }
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(mode))
		assertNotNull(helper.getDeviceById(mode, "custom_1")!!.findAction(KeyEvent.KEYCODE_A))

		setGlobalDevices(local)
		importOsfFile(file) { it is ProfileSettingsItem }
		assertEquals(2, customDevices(mode).size)
		assertEquals(listOf(KeyEvent.KEYCODE_A), selectedDeviceKeyCodes(customDevices(mode), mode))
		assertNotNull(helper.getDeviceById(mode, "custom_1")!!.findAction(KeyEvent.KEYCODE_B))
	}

	@Test
	fun externalWriteDuringMigrationRecordsDeviceAndNotifies() {
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Pad", KeyEvent.KEYCODE_A))
		val history = settings.MERGED_LEGACY_INPUT_DEVICES
		val external = JSONObject().put("items", JSONArray().put(device("external", "Other", KeyEvent.KEYCODE_B)))
		val writer = Thread { settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(external.toString()) }
		// Start the external write while migration is recording its first device.
		val duringMigration = StateChangedListener<String> {
			if (writer.state == Thread.State.NEW) {
				writer.start()
				val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
				while (writer.isAlive && writer.state != Thread.State.BLOCKED && System.nanoTime() < deadline) {
					writer.join(10)
				}
			}
		}
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
		val notifications = CountDownLatch(2) // Migration and external write must both notify.
		val listener = InputDevicesEventListener { _, event ->
			if (event == EventType.CUSTOM_DEVICES_CHANGED) notifications.countDown()
		}
		history.addListener(duringMigration)
		helper.addListener(listener)
		try {
			assertTrue(helper.migrateLegacyDevicesIfNeeded())
			writer.join(5000)
			assertEquals(Thread.State.TERMINATED, writer.state)
			// Loading the collection would repair missing history and hide the bug.
			assertTrue(history.get().contains("external"))
			assertTrue(notifications.await(5, TimeUnit.SECONDS))
			assertEquals(listOf("external"), customDeviceIds(ApplicationMode.CAR))
		} finally {
			history.removeListener(duringMigration)
			helper.removeListener(listener)
		}
	}

	@Test
	fun duplicateIsKeptWhenAnotherProfileHasOneCopy() {
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		setLegacyDevices(ApplicationMode.BICYCLE,
			device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A),
			device("custom_2", "Keyboard X (1)", KeyEvent.KEYCODE_A))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_2")

		assertEquals(listOf("custom_1", "custom_2"), customDeviceIds(ApplicationMode.CAR))
		assertEquals("custom_2", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.BICYCLE))
	}

	@Test
	fun identicalCopiesFromProfilesBecomeOneDeviceAndKeepSelection() {
		val devices = arrayOf(
			device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A),
			device("custom_2", "Keyboard X (1)", KeyEvent.KEYCODE_A))
		setLegacyDevices(ApplicationMode.CAR, *devices)
		setLegacyDevices(ApplicationMode.BICYCLE, *devices)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_2")

		assertEquals(listOf("custom_1", "custom_2"), customDeviceIds(ApplicationMode.BICYCLE))
		assertEquals("custom_2", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.BICYCLE))
		assertFalse(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(ApplicationMode.CAR))
		assertFalse(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(ApplicationMode.BICYCLE))
	}

	@Test
	fun mergeTriggeredByAnotherCollectionRefreshesCachedDevices() {
		val mode = createCustomMode("functionality_${System.nanoTime()}")
		settings.EXTERNAL_INPUT_DEVICE_ENABLED.setModeValue(mode, true)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(mode, "custom_1")
		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))

		setLegacyDevices(mode, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		assertNotNull(helper.getFunctionalityDevice(mode)?.findAction(KeyEvent.KEYCODE_A))
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))

		editDeviceKeyCode(mode, "custom_1", KeyEvent.KEYCODE_B)
		assertNotNull(helper.getFunctionalityDevice(mode)?.findAction(KeyEvent.KEYCODE_B))
		assertNull(helper.getFunctionalityDevice(mode)?.findAction(KeyEvent.KEYCODE_A))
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
	fun deletingCustomDeviceResetsEveryProfileSelectingIt() {
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_1")

		helper.removeCustomDevice(ApplicationMode.CAR, "custom_1")

		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.BICYCLE))
	}

	@Test
	fun staleCloudSyncDoesNotRevertEditOrRestoreDeletedDevice() {
		val original = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)
		setLegacyDevices(ApplicationMode.CAR, original)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))

		// Local edit A -> B, then stale Cloud profile arrives with A
		editDeviceKeyCode(ApplicationMode.CAR, "custom_1", KeyEvent.KEYCODE_B)
		readProfileViaSync(ApplicationMode.CAR, "custom_1", original)
		assertEquals(listOf("custom_1"), customDeviceIds(ApplicationMode.CAR))
		assertEquals(listOf(KeyEvent.KEYCODE_B), selectedDeviceKeyCodes(customDevices(ApplicationMode.CAR), ApplicationMode.CAR))

		// Local delete, then stale Cloud profile arrives with A
		helper.removeCustomDevice(ApplicationMode.CAR, "custom_1")
		readProfileViaSync(ApplicationMode.CAR, "custom_1", original)
		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))

		// Remote Cloud delete of global device, then stale old-client Cloud profile arrives
		setGlobalDevices(device("custom_2", "Keyboard Y", KeyEvent.KEYCODE_C))
		assertEquals(listOf("custom_2"), customDeviceIds(ApplicationMode.CAR))
		setGlobalDevices()
		readProfileViaSync(ApplicationMode.CAR, "custom_2", device("custom_2", "Keyboard Y", KeyEvent.KEYCODE_C))
		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))
	}

	@Test
	fun manualReimportAfterEditPreservesBothVersionsWithoutDuplicating() {
		val original = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)
		setLegacyDevices(ApplicationMode.CAR, original)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		val exportedFile = exportProfileArchive(ApplicationMode.CAR, "reimport_after_edit")

		// Edit locally A -> B
		editDeviceKeyCode(ApplicationMode.CAR, "custom_1", KeyEvent.KEYCODE_B)
		assertEquals(listOf(KeyEvent.KEYCODE_B), selectedDeviceKeyCodes(customDevices(ApplicationMode.CAR), ApplicationMode.CAR))

		// Manual re-import keeps edited custom_1(B) AND adds imported custom_1_car(A), selecting A
		importOsfFile(exportedFile)
		val afterSecondImport = customDevices(ApplicationMode.CAR)
		assertEquals(listOf("custom_1", "custom_1_car"), afterSecondImport.map { it.id })
		assertEquals("custom_1_car", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))
		assertEquals(listOf(KeyEvent.KEYCODE_A), selectedDeviceKeyCodes(afterSecondImport, ApplicationMode.CAR))
		assertEquals(listOf(KeyEvent.KEYCODE_B), afterSecondImport.first { it.id == "custom_1" }.assignmentsCopy.flatMap { it.keyCodes })

		// Third manual re-import of the same archive must not create a 3rd copy
		importOsfFile(exportedFile)
		assertEquals(listOf("custom_1", "custom_1_car"), customDeviceIds(ApplicationMode.CAR))
		assertEquals("custom_1_car", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))
	}

	@Test
	fun manualImportRestoresDeletedDeviceAndSplitCopySeparately() {
		val carDevice = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)
		val bikeDevice = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_B)
		setLegacyDevices(ApplicationMode.CAR, carDevice)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		val carFile = exportProfileArchive(ApplicationMode.CAR, "restore_car")

		setLegacyDevices(ApplicationMode.BICYCLE, bikeDevice)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_1")
		assertEquals(listOf("custom_1", "custom_1_bicycle"), customDeviceIds(ApplicationMode.CAR))
		val bikeFile = writeProfileArchive("restore_bike", ApplicationMode.BICYCLE, "custom_1", bikeDevice)

		// Delete both globally
		helper.removeCustomDevice(ApplicationMode.CAR, "custom_1")
		helper.removeCustomDevice(ApplicationMode.BICYCLE, "custom_1_bicycle")
		assertEquals(emptyList<String>(), customDeviceIds(ApplicationMode.CAR))

		// Importing old bicycle archive restores split copy without reviving deleted custom_1
		importOsfFile(bikeFile)
		assertEquals(listOf("custom_1_bicycle"), customDeviceIds(ApplicationMode.CAR))
		assertEquals("custom_1_bicycle", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.BICYCLE))

		// Stale Cloud sync of deleted custom_1 still does not revive it
		readProfileViaSync(ApplicationMode.CAR, "custom_1", carDevice)
		assertEquals(listOf("custom_1_bicycle"), customDeviceIds(ApplicationMode.CAR))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))

		// Manual import of car archive restores custom_1 under its original id
		importOsfFile(carFile)
		assertEquals(setOf("custom_1", "custom_1_bicycle"), customDeviceIds(ApplicationMode.CAR).toSet())
		assertEquals("custom_1", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))
	}

	@Test
	fun exportBeforeDelayedMigrationWritesMigratedDeviceAndCloudOmitsLegacy() {
		setGlobalDevices(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		setLegacyDevices(ApplicationMode.BICYCLE, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_B))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_1")

		// Export standalone .osf BEFORE calling getSelectedDevice/getAllDevices
		val osfFile = exportProfileArchive(ApplicationMode.BICYCLE, "export_before_migration")
		val profileJson = readZipProfileJson(osfFile, ApplicationMode.BICYCLE)
		assertEquals("custom_1_bicycle", profileJson.getString(settings.EXTERNAL_INPUT_DEVICE.id))
		val exportedDevices = JSONObject(profileJson.getString(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id)).getJSONArray("items")
		assertEquals(1, exportedDevices.length())
		assertEquals("custom_1_bicycle", exportedDevices.getJSONObject(0).getString("id"))
		val exportedKeyCode = exportedDevices.getJSONObject(0)
			.getJSONArray("assignments").getJSONObject(0)
			.getJSONArray("keycodes").getJSONObject(0).getInt("keycode")
		assertEquals(KeyEvent.KEYCODE_B, exportedKeyCode)

		// Cloud writer (default non-standalone) must not embed legacy custom devices
		val cloudJson = writeProfileViaCloud(ApplicationMode.BICYCLE)
		assertEquals("custom_1_bicycle", cloudJson.getString(settings.EXTERNAL_INPUT_DEVICE.id))
		assertFalse(cloudJson.has(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id))
	}

	@Test
	fun concurrentCloudExportBeforeMigrationSerializesConsistentGlobalAndProfile() {
		setGlobalDevices(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		setLegacyDevices(ApplicationMode.BICYCLE, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_B))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.BICYCLE, "custom_1")

		val pool = Executors.newFixedThreadPool(2)
		try {
			val start = CountDownLatch(1)
			val globalFuture = pool.submit<JSONObject> {
				start.await()
				val out = ByteArrayOutputStream()
				GlobalSettingsItem(settings).getWriter(SettingsContext.CLOUD)!!.writeToStream(out, null)
				JSONObject(out.toString(StandardCharsets.UTF_8.name()))
			}
			val profileFuture = pool.submit<JSONObject> {
				start.await()
				writeProfileViaCloud(ApplicationMode.BICYCLE)
			}
			start.countDown()

			val globalJson = globalFuture.get(10, TimeUnit.SECONDS)
			val profileJson = profileFuture.get(10, TimeUnit.SECONDS)
			val exportedGlobalItems = JSONObject(globalJson.getString(settings.CUSTOM_EXTERNAL_INPUT_DEVICES.id)).getJSONArray("items")
			val exportedGlobalIds = (0 until exportedGlobalItems.length()).map { exportedGlobalItems.getJSONObject(it).getString("id") }.toSet()

			assertEquals("custom_1_bicycle", profileJson.getString(settings.EXTERNAL_INPUT_DEVICE.id))
			assertFalse(profileJson.has(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id))
			assertEquals(setOf("custom_1", "custom_1_bicycle"), exportedGlobalIds)
		} finally {
			pool.shutdownNow()
		}
	}

	@Test
	fun customProfileResetDoesNotRestoreDeletedOrRevertEditedDevice() {
		val customMode = createCustomMode("custom_reset_test_${System.currentTimeMillis()}")
		val original = device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A)
		setLegacyDevices(customMode, original)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(customMode, "custom_1")
		assertEquals(listOf("custom_1"), customDeviceIds(customMode))

		// Save internal custom profile backup (same path ConfigureProfileFragment resets from)
		val backupFile = FileUtils.getBackupFileForCustomAppMode(app, customMode.stringKey)
		backupFile.parentFile?.mkdirs()
		createdFiles.add(backupFile)
		SettingsExporter(backupFile, null, true).apply {
			addSettingsItem(ProfileSettingsItem(app, customMode))
			export()
		}

		// Edit device A -> B and switch profile to Keyboard, then Reset to default -> keeps B, no duplicate
		editDeviceKeyCode(customMode, "custom_1", KeyEvent.KEYCODE_B)
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(customMode, KEYBOARD.id)
		restoreProfileSettings(backupFile)
		assertEquals(listOf("custom_1"), customDeviceIds(customMode))
		assertEquals("custom_1", settings.EXTERNAL_INPUT_DEVICE.getModeValue(customMode))
		assertEquals(listOf(KeyEvent.KEYCODE_B), selectedDeviceKeyCodes(customDevices(customMode), customMode))

		// Delete device globally, then Reset to default -> does NOT restore, selects Keyboard
		helper.removeCustomDevice(customMode, "custom_1")
		restoreProfileSettings(backupFile)
		assertEquals(emptyList<String>(), customDeviceIds(customMode))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(customMode))

		// Legacy-less 5.5 backup referencing deleted id also resets cleanly to Keyboard
		val v55Backup = writeProfileArchive(backupFile, customMode, "custom_1", null)
		restoreProfileSettings(v55Backup)
		assertEquals(emptyList<String>(), customDeviceIds(customMode))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(customMode))
	}

	@Test
	fun customProfileResetRestoresKeyboardWhenBackupOmitsSelectedDeviceKey() {
		val customMode = createCustomMode("custom_reset_default_key_${System.currentTimeMillis()}")
		// Custom profile created with default Keyboard -> backup JSON omits selected_external_input_device
		val backupFile = FileUtils.getBackupFileForCustomAppMode(app, customMode.stringKey)
		backupFile.parentFile?.mkdirs()
		createdFiles.add(backupFile)
		writeProfileArchive(backupFile, customMode, null, null)

		// Later select custom device X, then Reset to default -> must return to Keyboard
		setGlobalDevices(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(customMode, "custom_1")
		assertEquals("custom_1", settings.EXTERNAL_INPUT_DEVICE.getModeValue(customMode))

		restoreProfileSettings(backupFile)
		assertEquals(listOf("custom_1"), customDeviceIds(customMode))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(customMode))
	}

	@Test
	fun customProfileResetPreservesPendingUnmigratedLegacyDevice() {
		val customMode = createCustomMode("custom_reset_pending_legacy_${System.currentTimeMillis()}")
		val backupFile = FileUtils.getBackupFileForCustomAppMode(app, customMode.stringKey)
		backupFile.parentFile?.mkdirs()
		createdFiles.add(backupFile)
		writeProfileArchive(backupFile, customMode, null, null)

		// Unmigrated legacy device arrives (e.g. from old Cloud client), then Reset runs before migration
		setLegacyDevices(customMode, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(customMode, "custom_1")

		restoreProfileSettings(backupFile)
		assertEquals(listOf("custom_1"), customDeviceIds(customMode))
		assertEquals(KEYBOARD.id, settings.EXTERNAL_INPUT_DEVICE.getModeValue(customMode))
	}

	@Test
	fun copyProfileBeforeMigrationCopiesMigratedDeviceAndAssignments() {
		// onlySaved = false ("Copy from another profile") into a temporary custom profile
		setGlobalDevices(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		setLegacyDevices(ApplicationMode.CAR, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_B))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		val copiedAllMode = createCustomMode("custom_copy_all_${System.currentTimeMillis()}")

		settings.copyPreferencesFromProfile(ApplicationMode.CAR, copiedAllMode, false)

		val devices = customDevices(ApplicationMode.CAR)
		assertEquals("custom_1_car", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.CAR))
		assertEquals("custom_1_car", settings.EXTERNAL_INPUT_DEVICE.getModeValue(copiedAllMode))
		assertEquals(listOf(KeyEvent.KEYCODE_B), selectedDeviceKeyCodes(devices, copiedAllMode))
		assertFalse(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(copiedAllMode))

		// onlySaved = true (new custom profile created from parent before migration)
		setLegacyDevices(ApplicationMode.PEDESTRIAN, device("custom_1", "Keyboard X", KeyEvent.KEYCODE_C))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.PEDESTRIAN, "custom_1")
		val copiedSavedMode = createCustomMode("custom_copy_saved_${System.currentTimeMillis()}")

		settings.copyPreferencesFromProfile(ApplicationMode.PEDESTRIAN, copiedSavedMode, true)

		val updatedDevices = customDevices(copiedSavedMode)
		assertEquals("custom_1_pedestrian", settings.EXTERNAL_INPUT_DEVICE.getModeValue(ApplicationMode.PEDESTRIAN))
		assertEquals("custom_1_pedestrian", settings.EXTERNAL_INPUT_DEVICE.getModeValue(copiedSavedMode))
		assertEquals(listOf(KeyEvent.KEYCODE_C), selectedDeviceKeyCodes(updatedDevices, copiedSavedMode))
		assertFalse(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.isSetForMode(copiedSavedMode))
	}

	@Test
	fun profileReaderRecordsWarningOnPreferenceReadFailure() {
		val customMode = createCustomMode("custom_warn_dedup_${System.currentTimeMillis()}")
		val item = ProfileSettingsItem(app, customMode)
		// Both are IntPreferences, so both throw NumberFormatException and test warning deduplication
		val invalidJson = JSONObject()
			.put(settings.ACCESSIBILITY_AUTOANNOUNCE_PERIOD.id, "not_an_int_1")
			.put(settings.DISPLAYED_MARKERS_WIDGETS_COUNT.id, "not_an_int_2")
		item.getReader(SettingsContext.CLOUD)!!.readFromStream(
			ByteArrayInputStream(invalidJson.toString().toByteArray(StandardCharsets.UTF_8)), null, null)
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()

		assertEquals(listOf(app.getString(R.string.settings_item_read_error, item.name)), item.warnings)
	}

	@Test
	fun externalGlobalUpdateNotifiesAndKeepsEditControllerSafe() {
		setGlobalDevices(device("custom_1", "Keyboard X", KeyEvent.KEYCODE_A))
		settings.EXTERNAL_INPUT_DEVICE.setModeValue(ApplicationMode.CAR, "custom_1")
		val controller = KeyAssignmentsController(app, ApplicationMode.CAR, false)
		controller.enterEditMode()
		assertNotNull(controller.deviceOpenedForEditing)

		val latch = CountDownLatch(1)
		val listener = InputDevicesEventListener { _, event ->
			if (event == EventType.CUSTOM_DEVICES_CHANGED) {
				latch.countDown()
			}
		}
		helper.addListener(listener)
		try {
			setGlobalDevices()
			assertTrue(latch.await(5, TimeUnit.SECONDS))
			assertNull(controller.deviceOpenedForEditing)
			assertFalse(controller.isDeviceTypeEditable)
			controller.askSaveChanges()
			assertFalse(controller.isInEditMode)
		} finally {
			helper.removeListener(listener)
		}
	}

	private fun setGlobalDevices(vararg devices: JSONObject) {
		val json = JSONObject().put("items", JSONArray(devices.toList()))
		settings.CUSTOM_EXTERNAL_INPUT_DEVICES.set(json.toString())
	}

	private fun editDeviceKeyCode(appMode: ApplicationMode, deviceId: String, newKeyCode: Int) {
		val device = helper.getDeviceById(appMode, deviceId) as CustomInputDeviceProfile
		val assignment = device.assignmentsCopy.first()
		helper.updateAssignment(appMode, deviceId, assignment.id, assignment.action!!, listOf(newKeyCode))
	}

	private fun readProfileViaSync(appMode: ApplicationMode, selectedId: String, vararg legacyDevices: JSONObject) {
		val profileJson = JSONObject()
			.put(settings.EXTERNAL_INPUT_DEVICE.id, selectedId)
			.put(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id,
				JSONObject().put("items", JSONArray(legacyDevices.toList())).toString())
		val item = ProfileSettingsItem(app, appMode)
		item.getReader(SettingsContext.CLOUD)!!.readFromStream(
			ByteArrayInputStream(profileJson.toString().toByteArray(StandardCharsets.UTF_8)), null, null)
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
	}

	private fun writeProfileViaCloud(appMode: ApplicationMode): JSONObject {
		val out = ByteArrayOutputStream()
		ProfileSettingsItem(app, appMode).getWriter(SettingsContext.CLOUD)!!.writeToStream(out, null)
		return JSONObject(out.toString(StandardCharsets.UTF_8.name()))
	}

	private fun exportProfileArchive(appMode: ApplicationMode, name: String): File {
		val file = File(app.cacheDir, "${name}_${System.nanoTime()}.osf")
		createdFiles.add(file)
		SettingsExporter(file, null, true).apply {
			addSettingsItem(ProfileSettingsItem(app, appMode))
			export()
		}
		return file
	}

	private fun writeProfileArchive(name: String, appMode: ApplicationMode, selectedId: String, legacyDevice: JSONObject?): File {
		val file = File(app.cacheDir, "${name}_${System.nanoTime()}.osf")
		createdFiles.add(file)
		return writeProfileArchive(file, appMode, selectedId, legacyDevice)
	}

	private fun writeProfileArchive(file: File, appMode: ApplicationMode, selectedId: String?, legacyDevice: JSONObject?): File {
		val profileJson = JSONObject()
		if (selectedId != null) {
			profileJson.put(settings.EXTERNAL_INPUT_DEVICE.id, selectedId)
		}
		if (legacyDevice != null) {
			profileJson.put(settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.id,
				JSONObject().put("items", JSONArray().put(legacyDevice)).toString())
		}
		return writeArchive(file, listOf(ProfileSettingsItem(app, appMode) to profileJson))
	}

	private fun writeArchive(file: File, entries: List<Pair<SettingsItem, JSONObject>>): File {
		val items = JSONArray(entries.map { it.first.toJsonObj() })
		val manifest = JSONObject().put("version", 3).put("items", items)
		java.util.zip.ZipOutputStream(file.outputStream()).use { zos ->
			fun write(name: String, json: JSONObject) {
				zos.putNextEntry(java.util.zip.ZipEntry(name))
				zos.write(json.toString().toByteArray(StandardCharsets.UTF_8))
				zos.closeEntry()
			}
			write("items.json", manifest)
			entries.forEach { (item, json) -> write(item.defaultFileName, json) }
		}
		return file
	}

	private fun importOsfFile(file: File, select: (SettingsItem) -> Boolean = { true }) = awaitImport(file) { listener ->
		app.fileSettingsHelper.collectSettings(file, "", 1) { succeed, _, items ->
			if (!succeed) {
				listener.onImportFinished(false, false, emptyList())
				return@collectSettings
			}
			val selected = items.filter(select)
			selected.forEach { it.isShouldReplace = true }
			app.fileSettingsHelper.importSettings(file, selected, "", 1, listener)
		}
	}

	private fun restoreProfileSettings(file: File) = awaitImport(file) { listener ->
		app.fileSettingsHelper.restoreProfileSettings(file, listener)
	}

	private fun awaitImport(file: File, start: (ImportListener) -> Unit) {
		val latch = CountDownLatch(1)
		var imported = false
		start(object : ImportListener {
			override fun onImportFinished(succeed: Boolean, needRestart: Boolean, items: MutableList<SettingsItem>) {
				imported = succeed
				latch.countDown()
			}
		})
		assertTrue("Import timed out for ${file.name}", latch.await(15, TimeUnit.SECONDS))
		assertTrue("Import failed for ${file.name}", imported)
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
	}

	private fun readZipProfileJson(file: File, appMode: ApplicationMode): JSONObject {
		val entryName = ProfileSettingsItem(app, appMode).defaultFileName
		ZipFile(file).use { zip ->
			val entry = zip.getEntry(entryName)
			assertNotNull("Missing $entryName in ${file.name}", entry)
			return JSONObject(zip.getInputStream(entry).bufferedReader(StandardCharsets.UTF_8).readText())
		}
	}

	private fun createCustomMode(key: String): ApplicationMode {
		val builder = ApplicationMode.createCustomMode(ApplicationMode.CAR, key, app)
			.setUserProfileName(key)
		val mode = ApplicationMode.saveProfile(builder, app)
		createdModes.add(mode)
		return mode
	}

	private fun setLegacyDevices(appMode: ApplicationMode, vararg devices: JSONObject) {
		val json = JSONObject().put("items", JSONArray(devices.toList()))
		settings.LEGACY_CUSTOM_EXTERNAL_INPUT_DEVICES.setModeValue(appMode, json.toString())
	}

	private fun device(id: String, name: String, keyCode: Int,
	                   assignmentId: String? = "key_assignment_1"): JSONObject {
		val assignment = JSONObject()
			.put("commandId", "back_to_location")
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
