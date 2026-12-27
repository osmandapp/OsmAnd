package net.osmand.plus.download.ui;

import androidx.annotation.NonNull;

import net.osmand.map.WorldRegion;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.download.DownloadIndexesThread;
import net.osmand.plus.download.DownloadItem;
import net.osmand.plus.download.DownloadValidationManager;
import net.osmand.plus.download.IndexItem;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.widgets.dialogbutton.DialogButtonType;

public class DownloadRegionCard extends RegionCard {

	private final DownloadIndexesThread downloadThread;
	private final IndexItem indexItem;

	private Boolean shownDownloading;
	private boolean cancelling;

	public DownloadRegionCard(@NonNull MapActivity mapActivity, @NonNull WorldRegion region,
	                          @NonNull RegionBorder border, @NonNull IndexItem indexItem, @NonNull Runnable onClose) {
		super(mapActivity, region, border, onClose);
		this.downloadThread = app.getDownloadThread();
		this.indexItem = indexItem;
		update();
	}

	@Override
	public void update() {
		boolean downloading = downloadThread.isDownloading(indexItem);
		cancelling &= downloading;
		if (shownDownloading == null || shownDownloading != downloading) {
			shownDownloading = downloading;
			updateState(downloading);
		}
		if (actionButton.isEnabled() == cancelling) {
			actionButton.setEnabled(!cancelling);
		}
		if (downloading) {
			boolean current = downloadThread.isCurrentDownloading(indexItem);
			int percent = current ? Math.max(0, Math.round(downloadThread.getCurrentDownloadProgress())) : 0;
			progress.setProgressCompat(percent, false);
			description.setText(getProgressDescription(percent));
		}
	}

	private void updateState(boolean downloading) {
		AndroidUiHelper.updateVisibility(progress, downloading);
		actionButton.setButtonType(downloading ? DialogButtonType.SECONDARY : DialogButtonType.PRIMARY);
		if (downloading) {
			actionButton.setTitleId(R.string.shared_string_cancel);
		} else {
			description.setText(getParentNames());
			actionButton.setTitle(app.getString(R.string.ltr_or_rtl_combine_via_space,
					app.getString(R.string.shared_string_download), indexItem.getSizeDescription(mapActivity)));
		}
	}

	@NonNull
	private String getParentNames() {
		WorldRegion parent = region.getSuperregion();
		String names = parent != null ? parent.getLocaleName() : "";
		while (parent != null && !parent.isContinent()) {
			parent = parent.getSuperregion();
			if (parent != null && parent.getSuperregion() != null && !parent.isContinent()) {
				names = app.getString(R.string.ltr_or_rtl_combine_via_comma, parent.getLocaleName(), names);
			}
		}
		return names;
	}

	@NonNull
	private String getProgressDescription(int percent) {
		double total = indexItem.getSizeToDownloadInMb();
		String downloaded = DownloadItem.getFormattedMb(mapActivity, total * percent / 100);
		return percent + "% • " + downloaded + " / " + indexItem.getSizeDescription(mapActivity);
	}

	@NonNull
	@Override
	protected Object getItem() {
		return indexItem;
	}

	@Override
	protected void onActionClick() {
		if (downloadThread.isDownloading(indexItem)) {
			cancelling = true;
			downloadThread.cancelDownload(indexItem);
		} else {
			new DownloadValidationManager(app).startDownload(mapActivity, indexItem);
		}
		update();
	}
}
