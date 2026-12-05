package net.osmand.test.junit

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.core.android.MapRendererContext
import net.osmand.plus.Version
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.inapp.InAppPurchaseUtils
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.plugins.srtm.SRTMPlugin
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import net.osmand.plus.views.corenative.NativeCoreContext
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The 3D relief is an OsmAnd Pro feature. The map checks the purchase only when it sets up its
 * heightmaps - at start and on a change of the 3D relief or Terrain settings. When the purchase
 * check took OsmAnd Pro away after that, a Maps+ user kept the 3D relief while Configure map
 * already showed it locked, and a user who got OsmAnd Pro did not see it until the map restarted.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class Relief3DPurchaseStateTest : AndroidTest() {

	private val restoreActions = mutableListOf<() -> Unit>()

	@After
	fun restoreSettings() {
		InstrumentationRegistry.getInstrumentation().runOnMainSync {
			restoreActions.asReversed().forEach { it() }
		}
	}

	@Test
	fun reliefFollowsOsmAndProState() {
		// Pro that does not depend on the two flags cannot be taken away
		assumeFalse("Developer builds always have OsmAnd Pro", Version.isDeveloperBuild(app))
		assumeFalse("A brand promo gives OsmAnd Pro", InAppPurchaseUtils.isBrandPromoAvailable(app))
		assumeTrue("The 3D relief needs the OpenGL renderer (V2)", app.useOpenGlRenderer())

		ActivityScenario.launch(MapActivity::class.java).use { scenario ->
			waitForStartupPurchaseCheck(scenario)
			scenario.onActivity { activity ->
				// Runs last: locks the Terrain plugin again when the restored purchases do not cover it
				restoreActions.add { PluginsHelper.checkInstalledMarketPlugins(app, null) }
				pin(settings.OSMAND_MAPS_PURCHASED, true)
				pin(settings.OSMAND_PRO_PURCHASED, true)
				pin(settings.BACKUP_PURCHASE_ACTIVE, false)
				pin(settings.ENABLE_3D_MAPS, true)
				enableTerrainPlugin(activity)
			}
			// Let the settings listeners redraw the map first: a redraw after the revoke would hide the defect
			InstrumentationRegistry.getInstrumentation().waitForIdleSync()
			// The purchase checks write these flags on the main thread, so none can come in between
			runOnMainSync {
				// The map is set up while OsmAnd Pro is still stored as purchased
				mapContext().recreateHeightmapProvider()
				checkRelief(true, "with OsmAnd Pro")
				// InAppPurchaseHelper.applyPurchases() revokes OsmAnd Pro after the purchase check
				settings.OSMAND_PRO_PURCHASED.set(false)
			}
			assertRelief(false, "after OsmAnd Pro was revoked")

			// The OsmAnd Cloud subscription check grants OsmAnd Pro, then takes it away again
			runOnMainSync { settings.BACKUP_PURCHASE_ACTIVE.set(true) }
			assertRelief(true, "after OsmAnd Pro was granted by the OsmAnd Cloud subscription")
			runOnMainSync { settings.BACKUP_PURCHASE_ACTIVE.set(false) }
			assertRelief(false, "after the OsmAnd Cloud subscription ended")
		}
	}

	/**
	 * Once online, MapActivity checks the purchases when it starts, or the OsmAnd Cloud promo where
	 * the store is not supported, and that check writes the flags this test sets: without Google
	 * Play it revokes Maps+ and Pro. Wait until the check it started is over; offline it starts none.
	 */
	private fun waitForStartupPurchaseCheck(scenario: ActivityScenario<MapActivity>) {
		val purchaseHelper = app.inAppPurchaseHelper ?: return
		var storeCheck = false
		scenario.onActivity { storeCheck = it.purchaseHelper != null }
		val deadline = SystemClock.uptimeMillis() + PURCHASE_CHECK_TIMEOUT_MS
		var done = false
		while (!done && SystemClock.uptimeMillis() < deadline) {
			runOnMainSync {
				done = if (storeCheck) {
					!purchaseHelper.needRequestInventory() && purchaseHelper.activeTask == null
				} else {
					!purchaseHelper.needRequestPromo() || !settings.isInternetConnectionAvailable
				}
			}
			if (!done) {
				SystemClock.sleep(200)
			}
		}
	}

	private fun enableTerrainPlugin(activity: MapActivity) {
		val plugin = PluginsHelper.getPlugin(SRTMPlugin::class.java)
		assertNotNull("No Terrain plugin", plugin)
		val wasEnabled = plugin!!.isEnabled
		if (!wasEnabled) {
			restoreActions.add { PluginsHelper.enablePlugin(null, app, plugin, false) }
		}
		// Maps+ unlocks the Terrain plugin; activity null: no install dialog
		PluginsHelper.checkInstalledMarketPlugins(app, null)
		PluginsHelper.enablePluginIfNeeded(activity, app, plugin, true)
		assertTrue("Terrain plugin is not active", plugin.isActive)
	}

	private fun assertRelief(expected: Boolean, state: String) {
		InstrumentationRegistry.getInstrumentation().waitForIdleSync()
		runOnMainSync { checkRelief(expected, state) }
	}

	private fun checkRelief(expected: Boolean, state: String) {
		assertEquals("3D relief available $state", expected, InAppPurchaseUtils.is3dMapsAvailable(app))
		assertEquals("3D relief drawn $state", expected, mapContext().isHeightmapsActive)
	}

	private fun mapContext(): MapRendererContext {
		val mapContext = NativeCoreContext.getMapRendererContext()
		assertNotNull("The map has no OpenGL renderer context", mapContext)
		return mapContext!!
	}

	private fun runOnMainSync(action: () -> Unit) {
		InstrumentationRegistry.getInstrumentation().runOnMainSync(action)
	}

	private fun <T> pin(preference: OsmandPreference<T>, value: T) {
		val wasSet = preference.isSet
		val oldValue = preference.get()
		restoreActions.add {
			if (wasSet) preference.set(oldValue) else preference.resetToDefault()
		}
		preference.set(value)
	}

	companion object {
		private const val PURCHASE_CHECK_TIMEOUT_MS = 30_000L
	}
}
