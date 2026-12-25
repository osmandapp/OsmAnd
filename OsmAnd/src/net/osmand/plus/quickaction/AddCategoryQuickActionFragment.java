package net.osmand.plus.quickaction;

import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.R;
import net.osmand.plus.utils.AndroidUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;

public class AddCategoryQuickActionFragment extends AddQuickActionFragment {

	public static final String TAG = AddCategoryQuickActionFragment.class.getSimpleName();

	public static final String QUICK_ACTION_CATEGORY_KEY = "quick_action_category_key";

	@NonNull
	@Override
	protected String getDialogTag() {
		return TAG;
	}

	@Override
	protected boolean isRootScreen() {
		return false;
	}

	@Override
	protected int getTitleRes() {
		return getCategoryType().getNameRes();
	}

	@NonNull
	@Override
	protected Map<QuickActionType, List<QuickActionType>> getAdapterItems() {
		QuickActionType category = getCategoryType();
		return Collections.singletonMap(category, controller.getCategoryTypes(category));
	}

	@NonNull
	private QuickActionType getCategoryType() {
		return controller.getCategoryActionTypeFromId(requireArguments().getInt(QUICK_ACTION_CATEGORY_KEY));
	}

	public static void showInstance(@NonNull FragmentManager manager, int quickActionCategoryId) {
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			Bundle bundle = new Bundle();
			bundle.putInt(QUICK_ACTION_CATEGORY_KEY, quickActionCategoryId);

			AddCategoryQuickActionFragment fragment = new AddCategoryQuickActionFragment();
			fragment.setArguments(bundle);
			manager.beginTransaction()
					.replace(R.id.fragmentContainer, fragment, TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss();
		}
	}

	@Override
	public String getAnalyticsScreen() {
		return "add_category_quick_action";
	}
}
