package net.osmand.plus.backup;

import static net.osmand.plus.backup.NetworkSettingsHelper.PREPARE_BACKUP_KEY;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.plus.AppInitializeListener;
import net.osmand.plus.AppInitializer;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.backup.BackupListeners.OnCollectLocalFilesListener;
import net.osmand.plus.backup.PrepareBackupResult.RemoteFilesType;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;

public class PrepareBackupTask {

	private static final Log log = PlatformUtil.getLog(PrepareBackupTask.class);

	private final OsmandApplication app;
	private final BackupHelper backupHelper;

	private PrepareBackupResult backup;
	private final OnPrepareBackupListener listener;
	private final boolean autoSync;

	private List<TaskType> pendingTasks = new ArrayList<>();
	private List<TaskType> finishedTasks = new ArrayList<>();

	private enum TaskType {
		COLLECT_LOCAL_FILES(null),
		COLLECT_REMOTE_FILES(new TaskType[] {COLLECT_LOCAL_FILES}),
		GENERATE_BACKUP_INFO(new TaskType[] {COLLECT_LOCAL_FILES, COLLECT_REMOTE_FILES});

		private final TaskType[] dependentTasks;

		TaskType(@Nullable TaskType[] dependentTasks) {
			this.dependentTasks = dependentTasks;
		}
	}

	public interface OnPrepareBackupListener {
		void onBackupPreparing();

		void onBackupPrepared(@Nullable PrepareBackupResult backupResult);
	}

	public PrepareBackupTask(@NonNull OsmandApplication app, boolean autoSync,
			@Nullable OnPrepareBackupListener listener) {
		this.app = app;
		this.backupHelper = app.getBackupHelper();
		this.autoSync = autoSync;
		this.listener = listener;
	}

	@Nullable
	public PrepareBackupResult getResult() {
		return backup;
	}

	public boolean prepare() {
		if (!pendingTasks.isEmpty()) {
			return false;
		}
		if (listener != null) {
			listener.onBackupPreparing();
		}
		initTasks();
		if (app.getUnavailableStorageDirectoryAtStartup() != null) {
			onError(app.getString(R.string.storage_unavailable_cloud_description));
			return false;
		}
		return runTasks();
	}

	private void initTasks() {
		this.backup = new PrepareBackupResult(autoSync);
		this.pendingTasks = new ArrayList<>(Arrays.asList(TaskType.values()));
		this.finishedTasks = new ArrayList<>();
	}

	private boolean runTasks() {
		if (pendingTasks.isEmpty()) {
			return false;
		} else {
			Iterator<TaskType> it = pendingTasks.iterator();
			while (it.hasNext()) {
				boolean shouldRun = true;
				TaskType taskType = it.next();
				if (taskType.dependentTasks != null) {
					for (TaskType dependentTask : taskType.dependentTasks) {
						if (!finishedTasks.contains(dependentTask)) {
							shouldRun = false;
							break;
						}
					}
				}
				if (shouldRun) {
					it.remove();
					runTask(taskType);
				}
			}
			return true;
		}
	}

	private void runTask(@NonNull TaskType taskType) {
		switch (taskType) {
			case COLLECT_LOCAL_FILES:
				doCollectLocalFiles();
				break;
			case COLLECT_REMOTE_FILES:
				doCollectRemoteFiles();
				break;
			case GENERATE_BACKUP_INFO:
				doGenerateBackupInfo();
				break;
		}
	}

	private void onTaskFinished(@NonNull TaskType taskType) {
		finishedTasks.add(taskType);
		if (!runTasks()) {
			onTasksDone();
		}
	}

	private void doCollectLocalFiles() {
		if (app.isApplicationInitializing()) {
			app.getAppInitializer().addListener(new AppInitializeListener() {

				@Override
				public void onFinish(@NonNull AppInitializer init) {
					init.removeListener(this);
					collectLocalFilesImpl();
				}
			});
		} else {
			collectLocalFilesImpl();
		}
	}

	private void collectLocalFilesImpl() {
		backupHelper.collectLocalFiles(autoSync, new OnCollectLocalFilesListener() {
			@Override
			public void onFileCollected(@NonNull LocalFile localFile) {
			}

			@Override
			public void onFilesCollected(@NonNull List<LocalFile> localFiles) {
				backup.setLocalFiles(localFiles);
				onTaskFinished(TaskType.COLLECT_LOCAL_FILES);
			}
		});
	}

	private void doCollectRemoteFiles() {
		try {
			app.getNetworkSettingsHelper().collectSettings(PREPARE_BACKUP_KEY, false,
					(succeed, empty, items, remoteFiles, error) -> {
						if (succeed) {
							backup.setSettingsItems(items);
							backup.setRemoteFiles(remoteFiles);
						} else {
							// only an error the server explained is shown, local and network failures keep the generic text
							boolean serverError = !Algorithms.isEmpty(error) && new BackupError(error).getCode() > 0;
							onError(serverError ? error : app.getString(R.string.backup_error_failed_to_fetch_remote_items));
						}
						onTaskFinished(TaskType.COLLECT_REMOTE_FILES);
					}, autoSync);
		} catch (IllegalStateException e) {
			String message = e.getMessage();
			if (message != null) {
				onError(message);
			}
			log.error(message, e);
		}
	}

	private void doGenerateBackupInfo() {
		if (backup.getLocalFiles() == null || backup.getRemoteFiles() == null) {
			onTaskFinished(TaskType.GENERATE_BACKUP_INFO);
			return;
		}
		backupHelper.generateBackupInfo(backup.getLocalFiles(), backup.getRemoteFiles(RemoteFilesType.UNIQUE),
				backup.getRemoteFiles(RemoteFilesType.UNIQUE_INFO), backup.getRemoteFiles(RemoteFilesType.DELETED),
				autoSync, (backupInfo, error) -> {
					if (Algorithms.isEmpty(error)) {
						backup.setBackupInfo(backupInfo);
					} else {
						onError(error);
					}
					onTaskFinished(TaskType.GENERATE_BACKUP_INFO);
				});
	}

	private void onError(@NonNull String message) {
		backup.setError(message);
		pendingTasks.clear();
		onTasksDone();
	}

	private void onTasksDone() {
		backupHelper.setBackup(backup);
		if (listener != null) {
			listener.onBackupPrepared(backup);
		}
	}
}
