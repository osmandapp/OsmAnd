package net.osmand.plus.inapp

import android.app.Activity
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClient.BillingResponseCode
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.InAppMessageParams
import com.android.billingclient.api.InAppMessageParams.InAppMessageCategoryId
import com.android.billingclient.api.InAppMessageResult
import com.android.billingclient.api.InAppMessageResult.InAppMessageResponseCode
import com.android.billingclient.api.PendingPurchasesParams
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.utils.AndroidUtils
import java.lang.ref.WeakReference

/**
 * Google Play in-app messages about subscriptions: Play itself shows a snackbar when a renewal
 * payment was declined (grace period, account hold) or a price increase waits for the user's
 * consent, and lets the user fix it without leaving the app. Play decides whether there is
 * anything to show and shows a message at most once a day; the app only asks and refreshes the
 * purchases when Play reports that a subscription changed.
 *
 * See https://developer.android.com/google/play/billing/subscriptions#in-app-messaging
 */
class SubscriptionMessages(
	private val app: OsmandApplication,
	private val purchaseHelper: InAppPurchaseHelper
) {

	private var client: BillingClient? = null
	private var lastRequestTime = 0L

	fun show(activity: Activity) {
		val now = System.currentTimeMillis()
		if (client != null || now - lastRequestTime < MIN_REQUEST_INTERVAL_MS) {
			return
		}
		lastRequestTime = now
		val activityRef = WeakReference(activity)
		val billingClient = BillingClient.newBuilder(app)
			.enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
			// Purchases are handled by InAppPurchaseHelperImpl, this client only shows messages.
			.setListener { _, _ -> }
			.build()
		client = billingClient
		billingClient.startConnection(object : BillingClientStateListener {
			override fun onBillingSetupFinished(result: BillingResult) {
				app.runInUIThread { onConnected(billingClient, result, activityRef.get()) }
			}

			override fun onBillingServiceDisconnected() {
				app.runInUIThread { close(billingClient) }
			}
		})
	}

	private fun onConnected(billingClient: BillingClient, result: BillingResult, activity: Activity?) {
		if (client !== billingClient) {
			return
		}
		if (result.responseCode != BillingResponseCode.OK) {
			LOG.debug("Billing setup failed: ${result.responseCode} ${result.debugMessage}")
			close(billingClient)
			return
		}
		// Play needs an activity with a valid window token.
		if (!AndroidUtils.isActivityNotDestroyed(activity) || activity?.window?.decorView?.windowToken == null) {
			lastRequestTime = 0
			close(billingClient)
			return
		}
		val params = InAppMessageParams.newBuilder()
			.addInAppMessageCategoryToShow(InAppMessageCategoryId.TRANSACTIONAL)
			.build()
		val showResult = billingClient.showInAppMessages(activity, params) { messageResult ->
			app.runInUIThread {
				onMessageResult(messageResult)
				close(billingClient)
			}
		}
		if (showResult.responseCode != BillingResponseCode.OK) {
			LOG.debug("showInAppMessages failed: ${showResult.responseCode} ${showResult.debugMessage}")
			close(billingClient)
		}
	}

	private fun onMessageResult(result: InAppMessageResult) {
		if (result.responseCode == InAppMessageResponseCode.SUBSCRIPTION_STATUS_UPDATED) {
			// The user fixed the payment or accepted a price change: bring Pro back now, not
			// on the next periodic check.
			LOG.info("Subscription status updated by an in-app message")
			purchaseHelper.revalidatePurchases()
		}
	}

	private fun close(billingClient: BillingClient) {
		if (client === billingClient) {
			client = null
		}
		billingClient.endConnection()
	}

	companion object {
		private val LOG = PlatformUtil.getLog(SubscriptionMessages::class.java)

		// Play limits the messages itself; this only keeps switching between screens from
		// opening a billing connection every time.
		private const val MIN_REQUEST_INTERVAL_MS = 60 * 60 * 1000L
	}
}
