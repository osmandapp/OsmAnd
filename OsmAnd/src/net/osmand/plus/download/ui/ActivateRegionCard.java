package net.osmand.plus.download.ui;

import static net.osmand.IProgress.EMPTY_PROGRESS;
import static net.osmand.plus.download.local.OperationType.RESTORE_OPERATION;

import androidx.annotation.NonNull;

import net.osmand.map.WorldRegion;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.download.freeregion.FreeRegionActivationDialog;
import net.osmand.plus.download.local.LocalItem;
import net.osmand.plus.download.local.LocalOperationTask;
import net.osmand.plus.download.local.LocalOperationTask.OperationListener;
import net.osmand.plus.download.local.OperationType;

public class ActivateRegionCard extends RegionCard {

	private final LocalItem localItem;
	private final Runnable onActivated;

	public ActivateRegionCard(@NonNull MapActivity mapActivity, @NonNull WorldRegion region,
	                          @NonNull RegionBorder border, @NonNull LocalItem localItem,
	                          @NonNull Runnable onActivated, @NonNull Runnable onClose) {
		super(mapActivity, region, border, onClose);
		this.localItem = localItem;
		this.onActivated = onActivated;
		description.setText(R.string.deactivated_map);
		actionButton.setTitleId(R.string.local_index_mi_restore);
	}

	@Override
	public void update() {
	}

	@NonNull
	@Override
	protected Object getItem() {
		return localItem.getFile();
	}

	@Override
	protected void onActionClick() {
		new FreeRegionActivationDialog(app).activate(mapActivity, new LocalItem[] {localItem}, activated -> {
			actionButton.setEnabled(false);
			LocalOperationTask task = new LocalOperationTask(app, RESTORE_OPERATION, new OperationListener() {
				@Override
				public void onOperationFinished(@NonNull OperationType type, @NonNull String result) {
					app.getResourceManager().reloadIndexesAsync(EMPTY_PROGRESS, warnings -> onActivated.run());
				}
			});
			OsmAndTaskManager.executeTask(task, localItem);
		});
	}
}
