package net.osmand.plus.auto.screens

import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.CarColor
import androidx.car.app.model.CarIcon
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.SectionedItemList
import androidx.car.app.model.Template
import androidx.car.app.model.Toggle
import androidx.core.graphics.drawable.IconCompat
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.R
import net.osmand.plus.backup.BackupHelper
import net.osmand.plus.backup.PrepareBackupResult
import net.osmand.plus.backup.PrepareBackupTask.OnPrepareBackupListener
import net.osmand.plus.backup.SyncBackupTask.OnBackupSyncListener
import net.osmand.plus.backup.ui.BackupUiUtils
import net.osmand.plus.inapp.InAppPurchaseUtils
import net.osmand.plus.settings.backend.backup.exporttype.ExportType

/** The OsmAnd Cloud account of the car: its plan, the automatic sync and the log out. */
class AccountScreen(carContext: CarContext) : BaseAndroidAutoScreen(carContext),
	OnPrepareBackupListener, OnBackupSyncListener {

	private val backupHelper: BackupHelper = app.backupHelper
	private var syncError: String? = null
	private val handler = Handler(Looper.getMainLooper())

	/** The purchases of the account come from the server some time after the sign in. */
	private val planRefresh = object : Runnable {
		private var plan = getPlan()

		override fun run() {
			val newPlan = getPlan()
			if (newPlan != plan) {
				plan = newPlan
				invalidate()
			}
			handler.postDelayed(this, PLAN_REFRESH_INTERVAL_MS)
		}
	}

	init {
		lifecycle.addObserver(this)
	}

	override fun onStart(owner: LifecycleOwner) {
		backupHelper.addPrepareBackupListener(this)
		app.networkSettingsHelper.addBackupSyncListener(this)
		app.inAppPurchaseHelper.checkPromoAsync(null)
		handler.post(planRefresh)
	}

	override fun onStop(owner: LifecycleOwner) {
		backupHelper.removePrepareBackupListener(this)
		app.networkSettingsHelper.removeBackupSyncListener(this)
		handler.removeCallbacks(planRefresh)
	}

	override fun getTemplate(): Template {
		val account = ItemList.Builder()
			.addItem(Row.Builder()
				.setTitle(backupHelper.email)
				.addText(getPlan())
				.setImage(createIcon(R.drawable.ic_action_user_account))
				.build())
			.addItem(Row.Builder()
				.setTitle(app.getString(R.string.shared_string_logout))
				.setImage(createIcon(R.drawable.ic_action_logout))
				.setOnClickListener { askLogout() }
				.build())
		val sync = ItemList.Builder()
			.addItem(Row.Builder()
				.setTitle(app.getString(R.string.sync_now))
				.addText(getSyncState())
				.setImage(createIcon(R.drawable.ic_action_update))
				.setOnClickListener { syncNow() }
				.build())
		SYNC_TYPES.forEach { sync.addItem(createTypeRow(it)) }
		return ListTemplate.Builder()
			.setHeader(Header.Builder()
				.setTitle(app.getString(R.string.osmand_cloud))
				.setStartHeaderAction(Action.BACK)
				.build())
			.addSectionedList(SectionedItemList.create(account.build(), app.getString(R.string.car_account)))
			.addSectionedList(SectionedItemList.create(sync.build(), app.getString(R.string.car_automatic_sync)))
			.build()
	}

	private fun getPlan(): String = app.getString(when {
		InAppPurchaseUtils.hasOsmAndPro(app) -> R.string.osmand_pro
		InAppPurchaseUtils.hasPaidVersion(app) -> R.string.maps_plus
		else -> R.string.free_version_title
	})

	private fun createTypeRow(type: ExportType): Row {
		val row = Row.Builder()
			.setTitle(type.getTitle(app))
			.setImage(createIcon(type.iconId))
		if (InAppPurchaseUtils.isExportTypeAvailable(app, type)) {
			val pref = backupHelper.getBackupTypePref(type, true)
			row.setToggle(Toggle.Builder { checked ->
				pref.set(checked)
				if (checked) {
					app.autoBackupHelper.startAutoBackup()
				}
			}.setChecked(pref.get()).build())
		} else {
			row.addText(app.getString(R.string.option_available_only_in_osmand_pro))
		}
		return row.build()
	}

	private fun getSyncState(): String {
		if (app.networkSettingsHelper.isBackupSyncing || backupHelper.isBackupPreparing) {
			return app.getString(R.string.car_sync_in_progress)
		}
		return syncError ?: "${app.getString(R.string.last_sync)}: " + BackupUiUtils.getFormattedPassedTime(app,
			app.settings.LAST_AUTO_BACKUP_TIMESTAMP.get(), app.getString(R.string.shared_string_never), false)
	}

	private fun syncNow() {
		syncError = if (app.settings.isInternetConnectionAvailable) null else app.getString(R.string.no_internet_connection)
		if (syncError == null) {
			app.autoBackupHelper.startAutoBackup()
		}
		invalidate()
	}

	private fun askLogout() {
		screenManager.push(ConfirmScreen(carContext, app.getString(R.string.logout_from_osmand_cloud),
			app.getString(R.string.logout_from_osmand_cloud_decsr), {
				backupHelper.logout()
				finish()
			}))
	}

	private fun createIcon(iconId: Int): CarIcon =
		CarIcon.Builder(IconCompat.createWithResource(carContext, iconId)).setTint(CarColor.DEFAULT).build()

	override fun onBackupPreparing() {
		invalidate()
	}

	override fun onBackupPrepared(result: PrepareBackupResult?) {
		syncError = result?.error?.takeIf { it.isNotEmpty() }
		app.runInUIThread { invalidate() }
	}

	override fun onBackupSyncFinished(error: String?) {
		syncError = error?.takeIf { it.isNotEmpty() }
		app.runInUIThread { invalidate() }
	}

	companion object {
		private const val PLAN_REFRESH_INTERVAL_MS = 1000L

		val SYNC_TYPES = listOf(ExportType.FAVORITES, ExportType.ACTIVE_MARKERS, ExportType.TRACKS)
	}
}
