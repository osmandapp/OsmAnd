package net.osmand.plus.notifications

import android.app.Service
import android.content.Intent
import androidx.core.app.NotificationCompat
import net.osmand.plus.NavigationService
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity

/** Shown while the accessibility walk mode keeps the location running in the background. */
class WalkModeNotification(app: OsmandApplication) : OsmandNotification(app, GROUP_NAME) {

	override fun getType(): NotificationType = NotificationType.WALK_MODE

	override fun getPriority(): Int = NotificationCompat.PRIORITY_DEFAULT

	/** Only shown while the service runs for the walk mode, see [isUsedByService]. */
	override fun isActive(): Boolean = false

	override fun isUsedByService(service: Service?): Boolean {
		val navigationService = service as? NavigationService ?: app.navigationService
		return navigationService?.isUsedBy(NavigationService.USED_BY_WALK) == true
	}

	override fun getContentIntent(): Intent = Intent(app, MapActivity::class.java)

	override fun buildNotification(service: Service?, wearable: Boolean): NotificationCompat.Builder? {
		if (!isEnabled(service)) {
			return null
		}
		icon = R.drawable.ic_action_pedestrian_dark
		ongoing = true
		return createBuilder(wearable)
			.setContentTitle(app.getString(R.string.walk_mode))
			.setCategory(NotificationCompat.CATEGORY_SERVICE)
			.setStyle(NotificationCompat.BigTextStyle().bigText(app.getString(R.string.walk_mode_notification)))
	}

	override fun getOsmandNotificationId(): Int = WALK_MODE_NOTIFICATION_SERVICE_ID

	override fun getOsmandWearableNotificationId(): Int = WEAR_WALK_MODE_NOTIFICATION_SERVICE_ID

	private companion object {
		const val GROUP_NAME = "WALK_MODE"
	}
}
