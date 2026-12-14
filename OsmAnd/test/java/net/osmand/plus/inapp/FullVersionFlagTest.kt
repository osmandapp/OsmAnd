package net.osmand.plus.inapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.inapp.InAppPurchaseHelper.InAppPurchaseTaskType
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The full version flag after a purchase check with no purchase in the store or in OsmAnd Cloud
 * (osmandapp/OsmAnd#27327 and its test sheet). #26966 takes the flag back when Google Play answered
 * without the purchase; #27328 keeps it when the app gets no answer from a store.
 */
@RunWith(AndroidJUnit4::class)
class FullVersionFlagTest {

	private lateinit var app: OsmandApplication
	private lateinit var fullVersionPurchased: OsmandPreference<Boolean>
	// the purchase check also revokes the subscriptions: all is put back after each test
	private lateinit var savedFlags: Map<OsmandPreference<Boolean>, Boolean>

	@Before
	fun setUp() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		val settings = app.settings
		fullVersionPurchased = settings.FULL_VERSION_PURCHASED
		savedFlags = listOf(fullVersionPurchased, settings.DEPTH_CONTOURS_PURCHASED, settings.LIVE_UPDATES_PURCHASED,
				settings.OSMAND_PRO_PURCHASED, settings.OSMAND_MAPS_PURCHASED,
				settings.getCustomRenderBooleanProperty("depthContours")).associateWith { it.get() }
		fullVersionPurchased.set(true)
	}

	@After
	fun tearDown() {
		savedFlags.forEach { (preference, value) -> preference.set(value) }
	}

	/** TC-01 to TC-03: Google Play is missing or not working (BILLING_UNAVAILABLE). */
	@Test
	fun keepsFullVersionWithoutGooglePlay() {
		PurchaseCheck(app, billingUnavailable = true).endInventoryRequest()

		assertTrue(fullVersionPurchased.get())
	}

	/** TC-04: a build without a store, such as OsmAnd Nightly. */
	@Test
	fun keepsFullVersionOnBuildWithoutStore() {
		PurchaseCheck(app, buildWithoutStore = true).requestInventoryWithoutStore()

		assertTrue(fullVersionPurchased.get())
	}

	/** TC-05: Google Play answered without the full version. */
	@Test
	fun removesFullVersionWhenGooglePlayAnsweredWithoutIt() {
		PurchaseCheck(app).applyStoreAnswer()

		assertFalse(fullVersionPurchased.get())
	}

	/** The account purchases count as loaded, so the result does not depend on an OsmAnd Cloud login. */
	private class PurchaseCheck(
		app: OsmandApplication,
		private val billingUnavailable: Boolean = false,
		buildWithoutStore: Boolean = false
	) : InAppPurchaseHelperImpl(app) {

		init {
			externalPurchasesRequested = true
			isDeveloperVersion = buildWithoutStore
		}

		override fun isLocalBillingUnavailable() = billingUnavailable

		fun endInventoryRequest() {
			activeTask = InAppPurchaseTaskType.REQUEST_INVENTORY
			stop(true)
		}

		fun requestInventoryWithoutStore() {
			exec(InAppPurchaseTaskType.REQUEST_INVENTORY, getRequestInventoryCommand(false))
		}

		fun applyStoreAnswer() {
			applyPurchases()
		}
	}
}
