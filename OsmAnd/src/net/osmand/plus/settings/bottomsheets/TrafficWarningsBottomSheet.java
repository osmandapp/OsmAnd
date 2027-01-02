package net.osmand.plus.settings.bottomsheets;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.R;
import net.osmand.plus.base.bottomsheetmenu.BottomSheetItemWithCompoundButton;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem;
import net.osmand.plus.routing.AlarmInfoType;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.fragments.ApplyQueryType;
import net.osmand.plus.settings.fragments.OnConfirmPreferenceChange;
import net.osmand.plus.utils.AndroidUtils;

import java.util.ArrayList;

public class TrafficWarningsBottomSheet extends BasePreferenceBottomSheet {

	public static final String TAG = TrafficWarningsBottomSheet.class.getSimpleName();

	private static final String SILENT_TYPES = "silent_types";

	private ArrayList<String> silentTypes = new ArrayList<>();

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		if (savedInstanceState != null) {
			silentTypes = savedInstanceState.getStringArrayList(SILENT_TYPES);
		} else {
			for (AlarmInfoType type : AlarmInfoType.TRAFFIC_WARNINGS) {
				if (settings.SILENT_TRAFFIC_WARNINGS.containsValue(getAppMode(), type.name())) {
					silentTypes.add(type.name());
				}
			}
		}
		items.add(new TitleItem(getString(R.string.speak_traffic_warnings)));
		for (AlarmInfoType type : AlarmInfoType.TRAFFIC_WARNINGS) {
			items.add(createTypeItem(type));
		}
	}

	@NonNull
	private BottomSheetItemWithCompoundButton createTypeItem(@NonNull AlarmInfoType type) {
		String name = type.name();
		BottomSheetItemWithCompoundButton[] item = new BottomSheetItemWithCompoundButton[1];
		item[0] = (BottomSheetItemWithCompoundButton) new BottomSheetItemWithCompoundButton.Builder()
				.setChecked(!silentTypes.contains(name))
				.setTitle(type.getVisualName(requireContext()))
				.setLayoutId(R.layout.bottom_sheet_item_with_switch_no_icon)
				.setOnClickListener(v -> {
					boolean checked = !item[0].isChecked();
					if (checked) {
						silentTypes.remove(name);
					} else {
						silentTypes.add(name);
					}
					item[0].setChecked(checked);
				})
				.create();
		item[0].setCompoundButtonColor(getAppMode().getProfileColor(nightMode));
		return item[0];
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putStringArrayList(SILENT_TYPES, silentTypes);
	}

	@Override
	protected int getDismissButtonTextId() {
		return R.string.shared_string_cancel;
	}

	@Override
	protected int getRightBottomButtonTextId() {
		return R.string.shared_string_apply;
	}

	@Override
	protected void onRightBottomButtonClick() {
		if (getTargetFragment() instanceof OnConfirmPreferenceChange listener) {
			listener.onConfirmPreferenceChange(settings.SILENT_TRAFFIC_WARNINGS.getId(), silentTypes, getApplyQueryType());
		}
		dismiss();
	}

	public static void showInstance(@NonNull FragmentManager manager, @NonNull String prefId, @NonNull Fragment target,
	                                @NonNull ApplicationMode appMode, @Nullable ApplyQueryType applyQueryType) {
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			Bundle args = new Bundle();
			args.putString(PREFERENCE_ID, prefId);

			TrafficWarningsBottomSheet fragment = new TrafficWarningsBottomSheet();
			fragment.setArguments(args);
			fragment.setAppMode(appMode);
			fragment.setApplyQueryType(applyQueryType);
			fragment.setTargetFragment(target, 0);
			fragment.setProfileDependent(true);
			fragment.show(manager, TAG);
		}
	}
}
