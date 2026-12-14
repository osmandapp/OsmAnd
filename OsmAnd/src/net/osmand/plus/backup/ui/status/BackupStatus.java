package net.osmand.plus.backup.ui.status;

import static net.osmand.plus.backup.BackupHelper.SERVER_ERROR_CODE_NO_VALID_SUBSCRIPTION;
import static net.osmand.plus.backup.BackupHelper.SERVER_ERROR_CODE_SUBSCRIPTION_WAS_EXPIRED_OR_NOT_PRESENT;
import static net.osmand.plus.backup.BackupHelper.STATUS_NO_ORDER_ID_ERROR;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.backup.BackupError;
import net.osmand.plus.backup.BackupHelper;
import net.osmand.plus.backup.BackupInfo;
import net.osmand.plus.backup.PrepareBackupResult;
import net.osmand.plus.inapp.InAppPurchaseUtils;
import net.osmand.util.Algorithms;
import net.osmand.util.CollectionUtils;

import java.net.HttpURLConnection;

public enum BackupStatus {
	STORAGE_UNAVAILABLE(R.string.last_sync, R.drawable.ic_action_cloud_alert_colored, R.drawable.ic_action_alert,
			R.string.storage_unavailable_title, R.string.storage_unavailable_cloud_description, R.string.restart_now),
	BACKUP_COMPLETE(R.string.last_sync, R.drawable.ic_action_cloud_done_colored, -1, -1, -1, R.string.sync_now),
	MAKE_BACKUP(R.string.last_sync, R.drawable.ic_action_cloud_alert_colored, -1, -1, -1, R.string.sync_now),
	CONFLICTS(R.string.last_sync, R.drawable.ic_action_cloud_alert_colored, R.drawable.ic_action_alert, -1, -1, R.string.backup_view_conflicts),
	NO_INTERNET_CONNECTION(R.string.last_sync, R.drawable.ic_action_cloud_done_colored, R.drawable.ic_action_wifi_off, R.string.no_inet_connection, R.string.backup_no_internet_descr, R.string.retry),
	SUBSCRIPTION_EXPIRED(R.string.last_sync, R.drawable.ic_action_cloud_done_colored, R.drawable.ic_action_osmand_pro_logo_colored, R.string.backup_error_subscription_was_expired, R.string.backup_error_subscription_was_expired_descr, R.string.renew_subscription),
	PRO_NOT_FOUND(R.string.last_sync, R.drawable.ic_action_cloud_alert_colored, R.drawable.ic_action_osmand_pro_logo_colored, R.string.backup_pro_not_found, R.string.backup_pro_not_found_descr, R.string.restore_purchases),
	ERROR(R.string.last_sync, R.drawable.ic_action_cloud_alert_colored, R.drawable.ic_action_alert, -1, -1, R.string.contact_support_retry);

	@StringRes
	public final int statusTitleRes;
	@DrawableRes
	public final int statusIconRes;
	@DrawableRes
	public final int warningIconRes;
	@StringRes
	public final int warningTitleRes;
	@StringRes
	public final int warningDescriptionRes;
	@StringRes
	public final int actionTitleRes;

	BackupStatus(int statusTitleRes, int statusIconRes, int warningIconRes, int warningTitleRes,
			int warningDescriptionRes, int actionTitleRes) {
		this.statusTitleRes = statusTitleRes;
		this.statusIconRes = statusIconRes;
		this.warningIconRes = warningIconRes;
		this.warningTitleRes = warningTitleRes;
		this.warningDescriptionRes = warningDescriptionRes;
		this.actionTitleRes = actionTitleRes;
	}

	@NonNull
	public static BackupStatus getBackupStatus(@NonNull OsmandApplication app,
			@NonNull PrepareBackupResult backupResult) {
		if (app.getUnavailableStorageDirectoryAtStartup() != null) {
			return STORAGE_UNAVAILABLE;
		}
		BackupInfo info = backupResult.getBackupInfo();
		BackupHelper backupHelper = app.getBackupHelper();
		boolean proNotFound = InAppPurchaseUtils.isBackupAvailable(app) && backupHelper.isFreeAccountOnServer();

		if (!Algorithms.isEmpty(backupResult.getError())) {
			BackupError error = new BackupError(backupResult.getError());
			int errorCode = error.getCode();
			if (errorCode == SERVER_ERROR_CODE_SUBSCRIPTION_WAS_EXPIRED_OR_NOT_PRESENT
					|| errorCode == SERVER_ERROR_CODE_NO_VALID_SUBSCRIPTION
					|| errorCode == STATUS_NO_ORDER_ID_ERROR) {
				return proNotFound ? PRO_NOT_FOUND : SUBSCRIPTION_EXPIRED;
			} else if (errorCode == HttpURLConnection.HTTP_NOT_FOUND) {
				backupResult.setError(HttpURLConnection.HTTP_BAD_REQUEST + " " +
						app.getString(R.string.backup_error_failed_to_transfer_file));
				return ERROR;
			} else if (errorCode >= HttpURLConnection.HTTP_BAD_REQUEST) {
				return ERROR;
			}
		}
		if (backupHelper.isBackupSubscriptionsExpired()) {
			return SUBSCRIPTION_EXPIRED;
		}
		if (info != null) {
			if (proNotFound) {
				return PRO_NOT_FOUND;
			} else if (!Algorithms.isEmpty(info.filteredFilesToMerge)) {
				return CONFLICTS;
			} else if (!Algorithms.isEmpty(info.itemsToUpload) || !Algorithms.isEmpty(info.itemsToDelete)
					|| !Algorithms.isEmpty(info.itemsToLocalDelete)) {
				return MAKE_BACKUP;
			}
		} else if (!app.getSettings().isInternetConnectionAvailable()) {
			return NO_INTERNET_CONNECTION;
		} else if (backupResult.getError() != null) {
			return ERROR;
		}
		return BACKUP_COMPLETE;
	}

	public boolean canSync() {
		return CollectionUtils.equalsToAny(this, MAKE_BACKUP, CONFLICTS, BACKUP_COMPLETE, SUBSCRIPTION_EXPIRED, PRO_NOT_FOUND);
	}
}
