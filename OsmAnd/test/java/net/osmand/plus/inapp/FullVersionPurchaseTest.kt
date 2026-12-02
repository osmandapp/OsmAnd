package net.osmand.plus.inapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.settings.backend.preferences.OsmandPreference
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * osmandapp/OsmAnd#27327: since #26966 a Google Play answer without the full version cleared
 * FULL_VERSION_PURCHASED. Google Play lists only the purchases of the account active in Play on the
 * device, so the answer can miss a full version that was bought, and the app took it back.
 */
@RunWith(AndroidJUnit4::class)
class FullVersionPurchaseTest {

	private lateinit var app: OsmandApplication
	private lateinit var fullVersionPurchased: OsmandPreference<Boolean>
	private lateinit var storePurchaseInfo: CommonPreference<String>
	private lateinit var storePurchaseJson: String
	// applyPurchases() also revokes the subscriptions of this empty answer: all is put back after each test
	private lateinit var savedFlags: Map<OsmandPreference<Boolean>, Boolean>
	private var savedStorePurchaseInfo = ""

	@Before
	fun setUp() {
		app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
		val settings = app.settings
		fullVersionPurchased = settings.FULL_VERSION_PURCHASED
		val sku = StoreAnswer(app).fullVersion!!.sku
		storePurchaseInfo = settings.registerStringPreference(sku + "_purchase_info", "").makeGlobal()
		storePurchaseJson = """{"sku":"$sku","orderId":"GPA.0000-0000-0000-00000","purchaseToken":"test",""" +
				""""purchaseTime":1761955200000,"purchaseState":1,"acknowledged":true,"autoRenewing":false}"""
		savedFlags = listOf(fullVersionPurchased, settings.DEPTH_CONTOURS_PURCHASED, settings.LIVE_UPDATES_PURCHASED,
				settings.OSMAND_PRO_PURCHASED, settings.OSMAND_MAPS_PURCHASED,
				settings.getCustomRenderBooleanProperty("depthContours")).associateWith { it.get() }
		savedStorePurchaseInfo = storePurchaseInfo.get()
	}

	@After
	fun tearDown() {
		savedFlags.forEach { (preference, value) -> preference.set(value) }
		storePurchaseInfo.set(savedStorePurchaseInfo)
	}

	@Test
	fun keepsFullVersionTheStoreConfirmedBefore() {
		fullVersionPurchased.set(true)
		storePurchaseInfo.set(storePurchaseJson)

		StoreAnswer(app).answerWithoutFullVersion()

		assertTrue(fullVersionPurchased.get())
	}

	@Test
	fun restoresFullVersionTakenBackDespiteStorePurchase() {
		fullVersionPurchased.set(false)
		storePurchaseInfo.set(storePurchaseJson)

		StoreAnswer(app).answerWithoutFullVersion()

		assertTrue(fullVersionPurchased.get())
	}

	@Test
	fun revokesFullVersionThatCameWithTheAccount() {
		fullVersionPurchased.set(true)
		storePurchaseInfo.set("")

		StoreAnswer(app).answerWithoutFullVersion()

		assertFalse(fullVersionPurchased.get())
	}

	/**
	 * The store answered, without the full version, and the account purchases were loaded: none.
	 * Revoking is allowed whether or not the device is logged in to OsmAnd Cloud.
	 */
	private class StoreAnswer(app: OsmandApplication) : InAppPurchaseHelperImpl(app) {

		init {
			externalPurchasesRequested = true
		}

		fun answerWithoutFullVersion() = applyPurchases()
	}
}
