package net.osmand.plus.download.local.dialogs;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.base.dialog.BaseDialogController;
import net.osmand.plus.base.dialog.DialogManager;
import net.osmand.plus.download.local.BaseLocalItem;
import net.osmand.plus.download.local.LocalItemType;
import net.osmand.plus.download.local.MultipleLocalItem;
import net.osmand.plus.download.local.WeatherCacheItem;

import java.util.Collections;

public class DeleteConfirmationDialogController extends BaseDialogController {

	private static final String PROCESS_ID = "delete_confirmation";

	private final BaseLocalItem localItem;
	private ConfirmDeletionListener listener;

	public DeleteConfirmationDialogController(@NonNull OsmandApplication app,
	                                          @NonNull BaseLocalItem localItem) {
		super(app);
		this.localItem = localItem;
	}

	public void setListener(@NonNull ConfirmDeletionListener listener) {
		this.listener = listener;
	}

	@NonNull
	@Override
	public String getProcessId() {
		return PROCESS_ID;
	}

	@NonNull
	public CharSequence getDialogTitle() {
		if (localItem.getType() == LocalItemType.CACHE) {
			return getString(R.string.delete_cache);
		} else if (localItem instanceof MultipleLocalItem) {
			return getString(R.string.delete_folder);
		} else {
			return getString(R.string.delete_map);
		}
	}

	@NonNull
	public CharSequence getDialogSummary() {
		if (localItem.getType() == LocalItemType.CACHE) {
			String message = getString(R.string.delete_confirmation_msg, localItem.getName(app));
			return WeatherCacheItem.appendDeleteWarning(app, message, Collections.singleton(localItem));
		} else if (localItem instanceof MultipleLocalItem folder) {
			return getString(R.string.delete_folder_description, folder.getName());
		} else {
			return getString(R.string.delete_map_description, localItem.getName(app));
		}
	}

	public void onDeleteConfirmed() {
		listener.onDeletionConfirmed(localItem);
	}

	public static void askUpdateListener(@NonNull OsmandApplication app,
	                                     @NonNull ConfirmDeletionListener listener) {
		DeleteConfirmationDialogController controller = getExistedInstance(app);
		if (controller != null) controller.setListener(listener);
	}

	@Nullable
	public static DeleteConfirmationDialogController getExistedInstance(@NonNull OsmandApplication app) {
		return (DeleteConfirmationDialogController) app.getDialogManager().findController(PROCESS_ID);
	}

	public static void showDialog(@NonNull OsmandApplication app,
	                              @NonNull FragmentManager manager,
	                              @NonNull BaseLocalItem localItem,
	                              @NonNull ConfirmDeletionListener listener) {
		DeleteConfirmationDialogController controller = new DeleteConfirmationDialogController(app, localItem);
		controller.setListener(listener);

		DialogManager dialogManager = app.getDialogManager();
		dialogManager.register(PROCESS_ID, controller);

		DeleteConfirmationBottomSheet.showInstance(manager);
	}

	public interface ConfirmDeletionListener {
		void onDeletionConfirmed(@NonNull BaseLocalItem localItem);
	}
}
