package net.osmand.plus.plugins.osmedit.quickactions

import androidx.test.espresso.Espresso
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import com.google.gson.Gson
import net.osmand.osm.edit.Entity.POI_TYPE_TAG
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.osmedit.OsmEditingPlugin
import net.osmand.plus.plugins.osmedit.data.OpenstreetmapPoint
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Add OSM POI quick action without its dialog must keep the new POI in OSM edits when it
 * cannot upload it: when the user is not logged in to OSM, and when the upload fails.
 * The OSM development server is used, so nothing reaches the production OSM database.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class AddPOIActionUploadFailureTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private lateinit var plugin: OsmEditingPlugin
	private var pluginWasEnabled = false
	private val savedValues = LinkedHashMap<OsmandPreference<*>, Any?>()
	private val addedPoints = ArrayList<OpenstreetmapPoint>()

	@Before
	fun setUpOsmEditing() {
		plugin = PluginsHelper.getPlugin(OsmEditingPlugin::class.java)!!
		// The plugin's preferences read their defaults while it is off (offline editing is on by default)
		pluginWasEnabled = plugin.isEnabled
		scenarioRule.scenario.onActivity { PluginsHelper.enablePluginIfNeeded(it, app, plugin, true) }
		assertTrue("OSM editing is off", plugin.isActive)
		with(plugin) {
			listOf(OFFLINE_EDITION, OSM_USE_DEV_URL, OSM_USER_NAME_OR_EMAIL, OSM_USER_PASSWORD,
				OSM_USER_ACCESS_TOKEN, OSM_USER_ACCESS_TOKEN_SECRET).forEach {
				savedValues[it] = if (it.isSet) it.get() else null
			}
			OFFLINE_EDITION.set(false)
			OSM_USE_DEV_URL.set(true)
			OSM_USER_ACCESS_TOKEN.set("")
			OSM_USER_ACCESS_TOKEN_SECRET.set("")
		}
		assertFalse("Offline editing is on", plugin.OFFLINE_EDITION.get())
	}

	@After
	@Suppress("UNCHECKED_CAST")
	fun restoreOsmEditing() {
		addedPoints.forEach { plugin.getDBPOI().deletePOI(it) }
		savedValues.forEach { (preference, value) ->
			if (value != null) (preference as OsmandPreference<Any>).set(value) else preference.resetToDefault()
		}
		app.osmOAuthHelper.updateAdapter()
		scenarioRule.scenario.onActivity { PluginsHelper.enablePluginIfNeeded(it, app, plugin, pluginWasEnabled) }
	}

	@Test
	fun notLoggedInKeepsPoiInOsmEdits() {
		setOsmLogin("", "")
		assertQuickActionKeepsPoi()
	}

	@Test
	fun failedUploadKeepsPoiInOsmEdits() {
		// A login the OSM server rejects: the upload fails with 401 Unauthorized
		setOsmLogin("osmand-test-27110", "wrong-password")
		assertQuickActionKeepsPoi()
	}

	private fun setOsmLogin(user: String, password: String) {
		plugin.OSM_USER_NAME_OR_EMAIL.set(user)
		plugin.OSM_USER_PASSWORD.set(password)
		app.osmOAuthHelper.updateAdapter()
	}

	private fun assertQuickActionKeepsPoi() {
		assertTrue("Needs internet: offline the quick action saves locally anyway",
			settings.isInternetConnectionAvailable(true))
		val cafe = app.poiTypes.getPoiTypeByKey("cafe")!!
		val action = AddPOIAction().apply {
			params = hashMapOf(
				"select_location_manually" to "false",
				AddPOIAction.KEY_DIALOG to "false",
				AddPOIAction.KEY_TAG to Gson().toJson(mapOf(POI_TYPE_TAG to cafe.translation, "name" to "Test 27110"))
			)
		}
		val pointsBefore = plugin.getDBPOI().openstreetmapPoints.map { it.id }.toSet()
		scenarioRule.scenario.onActivity { action.execute(it, null) }
		// The upload and the local save run as AsyncTasks, which Espresso waits for
		Espresso.onIdle()
		val added = plugin.getDBPOI().openstreetmapPoints.filter { it.id !in pointsBefore }
		addedPoints.addAll(added)

		assertEquals("The POI is not in OSM edits", 1, added.size)
		val entity = added[0].entity
		assertNotNull(entity)
		assertEquals("Test 27110", entity.getTag("name"))
		assertEquals("cafe", entity.getTag("amenity"))
		assertEquals(cafe.translation, entity.getTag(POI_TYPE_TAG))
	}
}
