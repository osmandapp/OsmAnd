package net.osmand.plus.settings.bottomsheets;

import static net.osmand.plus.settings.bottomsheets.BasePreferenceBottomSheet.PREFERENCE_ID;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.R;
import net.osmand.plus.base.MenuBottomSheetDialogFragment;
import net.osmand.plus.base.bottomsheetmenu.BaseBottomSheetItem;
import net.osmand.plus.base.bottomsheetmenu.SimpleBottomSheetItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.LongDescriptionItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.fragments.BaseSettingsFragment;
import net.osmand.plus.utils.AndroidUtils;

import java.io.Serializable;

public class ChangeGeneralProfilesPrefBottomSheet extends MenuBottomSheetDialogFragment {

	public static final String TAG = ChangeGeneralProfilesPrefBottomSheet.class.getSimpleName();

	private static final String NEW_VALUE_KEY = "new_value_key";
	private static final String CANCEL_TITLE_RES_KEY = "cancel_title_res_key";

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		Bundle args = getArguments();
		if (args == null) return;

		int cancelTitleRes = args.getInt(CANCEL_TITLE_RES_KEY);
		String prefId = args.getString(PREFERENCE_ID);
		Serializable newValue = AndroidUtils.getSerializable(args, NEW_VALUE_KEY, Serializable.class);
		if (newValue == null || prefId == null) {
			return;
		}

		items.add(new TitleItem(getString(R.string.change_default_settings)));
		items.add(new LongDescriptionItem(getString(R.string.apply_preference_to_all_profiles)));

		BaseBottomSheetItem applyToAllProfiles = new SimpleBottomSheetItem.Builder()
				.setTitle(getString(R.string.apply_to_all_profiles))
				.setIcon(getActiveIcon(R.drawable.ic_action_copy))
				.setLayoutId(R.layout.bottom_sheet_item_simple)
				.setOnClickListener(v -> applyChanges(prefId, true, newValue))
				.create();
		items.add(applyToAllProfiles);

		ApplicationMode selectedAppMode = getAppMode();

		BaseBottomSheetItem applyToCurrentProfile = new SimpleBottomSheetItem.Builder()
				.setTitle(getString(R.string.apply_to_current_profile, selectedAppMode.toHumanString()))
				.setIcon(getActiveIcon(selectedAppMode.getIconRes()))
				.setLayoutId(R.layout.bottom_sheet_item_simple)
				.setOnClickListener(v -> applyChanges(prefId, false, newValue))
				.create();
		items.add(applyToCurrentProfile);

		BaseBottomSheetItem discardChanges = new SimpleBottomSheetItem.Builder()
				.setTitle(getString(cancelTitleRes))
				.setIcon(getActiveIcon(R.drawable.ic_action_undo_dark))
				.setLayoutId(R.layout.bottom_sheet_item_simple)
				.setOnClickListener(v -> {
					if (getTargetFragment() instanceof BaseSettingsFragment target) {
						target.updateSetting(prefId);
					}
					dismiss();
				})
				.create();
		items.add(discardChanges);
	}

	@Override
	protected boolean hideButtonsContainer() {
		return true;
	}

	private void applyChanges(@NonNull String prefId, boolean applyToAllProfiles, @NonNull Object newValue) {
		Fragment target = getTargetFragment();
		if (target instanceof OnApplyPreferenceChange callback) {
			callback.onApplyPreferenceChange(prefId, applyToAllProfiles, newValue);
		}
		if (target instanceof BaseSettingsFragment settingsFragment) {
			settingsFragment.updateSetting(prefId);
			if (settingsFragment.shouldDismissOnChange()) {
				settingsFragment.dismiss();
			}
			FragmentManager manager = getFragmentManager();
			if (manager != null) {
				BasePreferenceBottomSheet sheet = BasePreferenceBottomSheet.findPreferenceBottomSheet(manager, prefId);
				if (sheet != null && sheet.shouldDismissOnChange()) {
					sheet.dismiss();
				}
			}
		}
		dismiss();
	}

	public static <T extends Fragment & OnApplyPreferenceChange> void showInstance(
			@NonNull FragmentManager fm, @NonNull String prefId, @NonNull Serializable newValue,
			@NonNull T target, @StringRes int cancelTitleRes, @NonNull ApplicationMode appMode) {
		if (AndroidUtils.isFragmentCanBeAdded(fm, TAG, true)) {
			Bundle args = new Bundle();
			args.putString(PREFERENCE_ID, prefId);
			args.putSerializable(NEW_VALUE_KEY, newValue);
			args.putInt(CANCEL_TITLE_RES_KEY, cancelTitleRes);

			ChangeGeneralProfilesPrefBottomSheet fragment = new ChangeGeneralProfilesPrefBottomSheet();
			fragment.setArguments(args);
			fragment.setUsedOnMap(false);
			fragment.setAppMode(appMode);
			fragment.setTargetFragment(target, 0);
			fragment.show(fm, TAG);
		}
	}

	public interface OnApplyPreferenceChange {
		void onApplyPreferenceChange(@NonNull String prefId, boolean applyToAllProfiles, @NonNull Object newValue);
	}
}
