package net.osmand.plus.settings.bottomsheets;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import net.osmand.PlatformUtil;
import net.osmand.plus.R;
import net.osmand.plus.base.bottomsheetmenu.BaseBottomSheetItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem;
import net.osmand.plus.settings.datastorage.PickedFolder;
import net.osmand.plus.settings.fragments.BaseSettingsFragment;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.FileUtils;

import org.apache.commons.logging.Log;

import java.io.File;

public class SelectFolderBottomSheet extends BasePreferenceBottomSheet {

	public static final String TAG = "SelectFolderBottomSheet";
	private static final Log LOG = PlatformUtil.getLog(SelectFolderBottomSheet.class);
	private static final int CHOOSE_FOLDER_REQUEST_CODE = 0;

	private static final String EDIT_TEXT_PREFERENCE_KEY = "edit_text_preference_key";
	private static final String DIALOG_TITLE = "dialog_title";
	private static final String DESCRIPTION = "description";
	private static final String BTN_TITLE = "btn_title";
	private static final String ET_WAS_FOCUSED = "edit_text_was_focused";
	public static final String NEW_PATH = "path";
	public static final String PATH_CHANGED = "changed";

	private EditText editText;

	private String currentPath;
	private String dialogTitle;
	private String btnTitle;
	private String description;
	private boolean etWasFocused;

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		Context ctx = getContext();

		String text = null;
		if (savedInstanceState != null) {
			String folderPath = savedInstanceState.getString(NEW_PATH);
			if (folderPath != null) {
				currentPath = folderPath;
			}
			text = savedInstanceState.getString(EDIT_TEXT_PREFERENCE_KEY);
			dialogTitle = savedInstanceState.getString(DIALOG_TITLE);
			description = savedInstanceState.getString(DESCRIPTION);
			btnTitle = savedInstanceState.getString(BTN_TITLE);
			etWasFocused = savedInstanceState.getBoolean(ET_WAS_FOCUSED);
		}

		if (ctx == null || currentPath == null) {
			return;
		}

		if (dialogTitle != null) {
			items.add(new TitleItem(dialogTitle));
		}

		View mainView = inflate(R.layout.bottom_sheet_select_folder);

		TextView tvDescription = mainView.findViewById(R.id.description);
		TextView tvBtnTitle = mainView.findViewById(R.id.button_text);
		editText = mainView.findViewById(R.id.text);

		View btnOpenChoseDialog = mainView.findViewById(R.id.button);

		ImageView btnIcon = mainView.findViewById(R.id.button_icon);
		btnIcon.setImageDrawable(getActiveIcon(R.drawable.ic_action_folder_open));
		tvBtnTitle.setText(btnTitle);
		btnOpenChoseDialog.setOnClickListener(v -> openFolderPicker());

		if (text != null) {
			editText.setText(text);
		}

		if (description != null) {
			tvDescription.setText(description);
		}

		editText.setOnFocusChangeListener((v, hasFocus) -> {
			if (hasFocus && !etWasFocused) {
				etWasFocused = true;
				editText.setText(currentPath);
			}
		});

		BaseBottomSheetItem baseItem = new BaseBottomSheetItem.Builder()
				.setCustomView(mainView)
				.create();
		items.add(baseItem);

	}

	@Override
	public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		if (requestCode == CHOOSE_FOLDER_REQUEST_CODE) {
			if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
				onFolderPicked(new PickedFolder(app, data.getData()).getDirectory());
			}
		} else {
			super.onActivityResult(requestCode, resultCode, data);
		}
	}

	private void openFolderPicker() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			// The root of the storage cannot be selected since Android 11, start where it is possible
			intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, PickedFolder.getDocumentsUri());
		}
		AndroidUtils.startActivityForResultIfSafe(this, intent, CHOOSE_FOLDER_REQUEST_CODE);
	}

	private void onFolderPicked(@Nullable File directory) {
		String error = null;
		if (directory == null) {
			error = getString(R.string.selected_folder_has_no_path);
		} else if (!FileUtils.isWritable(directory, true)) {
			error = getString(R.string.selected_folder_not_writable, directory.getAbsolutePath(), getString(R.string.storage_directory_media));
		}
		if (error != null) {
			new AlertDialog.Builder(requireContext())
					.setMessage(error)
					.setPositiveButton(R.string.shared_string_ok, null)
					.show();
		} else {
			etWasFocused = true;
			editText.setText(directory.getAbsolutePath());
		}
	}

	public static boolean showInstance(FragmentManager fm, String prefId, String currentPath, Fragment target,
	                                   String dialogTitle, String description, String btnTitle, boolean usedOnMap) {
		try {
			if (AndroidUtils.isFragmentCanBeAdded(fm, TAG, true)) {
				Bundle args = new Bundle();
				args.putString(PREFERENCE_ID, prefId);

				SelectFolderBottomSheet fragment = new SelectFolderBottomSheet();
				fragment.setCurrentPath(currentPath);
				fragment.setTargetFragment(target, 0);
				fragment.setDialogTitle(dialogTitle);
				fragment.setDescription(description);
				fragment.setBtnTitle(btnTitle);
				fragment.setUsedOnMap(usedOnMap);
				fragment.setArguments(args);
				fragment.show(fm, TAG);
			}
			return true;
		} catch (RuntimeException e) {
			return false;
		}
	}

	@Override
	protected int getDismissButtonTextId() {
		return R.string.shared_string_close;
	}

	@Override
	protected int getRightBottomButtonTextId() {
		return R.string.shared_string_apply;
	}

	@Override
	protected void onRightBottomButtonClick() {
		Fragment fragment = getTargetFragment();
		if (fragment instanceof BaseSettingsFragment) {
			String newPath = editText.getText().toString().trim();
			if (!newPath.isEmpty()) {
				boolean pathChanged = !newPath.equals(currentPath);
				Bundle bundle = new Bundle();
				bundle.putBoolean(TAG, true);
				bundle.putString(NEW_PATH, newPath);
				bundle.putBoolean(PATH_CHANGED, pathChanged);
				((BaseSettingsFragment) fragment).onPreferenceChange(getPreference(), bundle);
			}
		}
		dismiss();
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putString(EDIT_TEXT_PREFERENCE_KEY, editText.getText().toString());
		outState.putString(NEW_PATH, currentPath);
		outState.putString(DIALOG_TITLE, dialogTitle);
		outState.putString(DESCRIPTION, description);
		outState.putString(BTN_TITLE, btnTitle);
		outState.putBoolean(ET_WAS_FOCUSED, etWasFocused);
	}

	public void setCurrentPath(String currentPath) {
		this.currentPath = currentPath;
	}

	public void setDialogTitle(String dialogTitle) {
		this.dialogTitle = dialogTitle;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public void setBtnTitle(String btnTitle) {
		this.btnTitle = btnTitle;
	}

}