package net.osmand.plus.inapp

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InAppPurchaseHelperTest {

	@Test
	fun noValidSubscriptionAnswerRevokesCloudPro() {
		// user-validate-sub's answer once the account's OsmAnd Pro has ended: an empty
		// order id makes CheckBackupSubscriptionTask store "no Pro", null keeps the old state
		val error = """{"error":{"errorCode":102,"message":"no valid subscription present; no inapp purchase present"}}"""
		assertEquals("", InAppPurchaseHelper.parseOrderId(null, error))
	}

	@Test
	fun requestWithoutAnswerLeavesCloudProUnverified() {
		assertNull(InAppPurchaseHelper.parseOrderId(null, "Action Validate user subscription: I/O error"))
		assertNull(InAppPurchaseHelper.parseOrderId(null, "500 Internal Server Error"))
	}
}
