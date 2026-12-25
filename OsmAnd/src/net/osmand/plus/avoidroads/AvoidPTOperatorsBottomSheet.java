package net.osmand.plus.avoidroads;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.osmand.data.LatLon;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.avoidroads.PublicTransportOperators.OperatorLines;
import net.osmand.plus.base.MenuBottomSheetDialogFragment;
import net.osmand.plus.base.bottomsheetmenu.BottomSheetItemWithCompoundButton;
import net.osmand.plus.base.bottomsheetmenu.SimpleBottomSheetItem;
import net.osmand.plus.helpers.TargetPoint;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.InsetsUtils;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Operators of public transport lines to avoid (OsmAnd#27090), opened from "Avoid transport types".
 */
public class AvoidPTOperatorsBottomSheet extends MenuBottomSheetDialogFragment {

	public static final String TAG = AvoidPTOperatorsBottomSheet.class.getSimpleName();
	public static final int REQUEST_CODE = 2;

	private static final String AVOIDED_KEY = "avoided_operators";

	private PublicTransportOperators ptOperators;
	private Map<String, String> avoided; // key -> operator name
	private List<OperatorLines> nearby;
	private boolean loading;
	private final List<BottomSheetItemWithCompoundButton> operatorItems = new ArrayList<>();

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		if (ptOperators == null) {
			ptOperators = new PublicTransportOperators(app);
		}
		operatorItems.clear();
		if (avoided == null) {
			ArrayList<String> saved = savedInstanceState != null ? savedInstanceState.getStringArrayList(AVOIDED_KEY) : null;
			avoided = saved != null ? PublicTransportOperators.filterUniqueOperators(saved) : ptOperators.getAvoided(getTargetAppMode());
		}
		int color = getTargetAppMode().getProfileColor(nightMode);

		View titleView = inflate(R.layout.bottom_sheet_item_toolbar_title);
		((TextView) titleView.findViewById(R.id.title)).setText(R.string.pt_avoid_operators);
		Toolbar toolbar = titleView.findViewById(R.id.toolbar);
		if (InsetsUtils.isEdgeToEdgeSupported()) {
			toolbar.setFitsSystemWindows(false);
		}
		toolbar.setNavigationIcon(getContentIcon(AndroidUtils.getNavigationIconResId(app)));
		toolbar.setNavigationContentDescription(R.string.access_shared_string_navigate_up);
		toolbar.setNavigationOnClickListener(v -> dismiss());
		items.add(new SimpleBottomSheetItem.Builder().setCustomView(titleView).create());

		items.add(new SimpleBottomSheetItem.Builder()
				.setTitle(getString(R.string.pt_avoid_operators_descr))
				.setLayoutId(R.layout.bottom_sheet_item_title_long)
				.create());

		if (nearby == null) {
			items.add(new SimpleBottomSheetItem.Builder()
					.setTitle(getString(R.string.pt_operators_searching))
					.setLayoutId(R.layout.bottom_sheet_item_title_long)
					.create());
			loadNearby();
			return;
		}
		Set<String> shown = new LinkedHashSet<>();
		for (OperatorLines operator : nearby) {
			shown.add(operator.key);
			int n = operator.getLinesCount();
			String count = getResources().getQuantityString(R.plurals.pt_lines_count, n, n);
			String lines = ptOperators.getLinesDescription(operator);
			String description = Algorithms.isEmpty(lines) ? count : getString(R.string.ltr_or_rtl_combine_via_bold_point, count, lines);
			addItem(operator.key, operator.name, description, ptOperators.getIconId(operator), color);
		}
		for (Map.Entry<String, String> operator : avoided.entrySet()) {
			if (!shown.contains(operator.getKey())) {
				addItem(operator.getKey(), operator.getValue(), getString(R.string.pt_operator_not_nearby), R.drawable.ic_action_bus_dark, color);
			}
		}
	}

	private void addItem(@NonNull String key, @NonNull String name, @NonNull String description, int iconId, int color) {
		BottomSheetItemWithCompoundButton[] item = new BottomSheetItemWithCompoundButton[1];
		item[0] = (BottomSheetItemWithCompoundButton) new BottomSheetItemWithCompoundButton.Builder()
				.setCompoundButtonColor(color)
				.setChecked(avoided.containsKey(key))
				.setDescription(description)
				.setDescriptionMaxLines(1)
				.setTitle(ptOperators.getName(name))
				.setIcon(getContentIcon(iconId))
				.setLayoutId(R.layout.bottom_sheet_item_with_descr_and_switch_56dp)
				.setOnClickListener(v -> {
					boolean checked = !item[0].isChecked();
					item[0].setChecked(checked);
					if (checked) {
						avoided.put(key, name);
					} else {
						avoided.remove(key);
					}
				})
				.create();
		items.add(item[0]);
		operatorItems.add(item[0]);
	}

	@Override
	protected void inflateMenuItems() {
		super.inflateMenuItems();
		allowTwoLineTitles();
	}

	@Override
	public void updateMenuItems() {
		super.updateMenuItems();
		allowTwoLineTitles();
	}

	// long company names ("Empresa Municipal de Transportes de Madrid") get two lines, the lines list stays one line
	private void allowTwoLineTitles() {
		for (BottomSheetItemWithCompoundButton item : operatorItems) {
			View view = item.getView();
			TextView title = view != null ? view.findViewById(R.id.title) : null;
			if (title != null) {
				title.setMaxLines(2);
			}
		}
	}

	private void loadNearby() {
		if (loading) {
			return;
		}
		loading = true;
		List<LatLon> points = getRoutePoints();
		PublicTransportOperators operators = ptOperators;
		new Thread(() -> {
			List<OperatorLines> result = operators.collect(points);
			app.runInUIThread(() -> {
				nearby = result;
				loading = false;
				if (isAdded()) {
					updateMenuItems();
				}
			});
		}, "PTOperators").start();
	}

	@NonNull
	private List<LatLon> getRoutePoints() {
		List<LatLon> points = new ArrayList<>();
		LatLon start = app.getTransportRoutingHelper().getStartLocation();
		LatLon end = app.getTransportRoutingHelper().getEndLocation();
		if (start == null) {
			TargetPoint startPoint = app.getTargetPointsHelper().getPointToStart();
			start = startPoint != null ? startPoint.getLatLon() : app.getSettings().getLastKnownMapLocation();
		}
		if (end == null) {
			TargetPoint endPoint = app.getTargetPointsHelper().getPointToNavigate();
			end = endPoint != null ? endPoint.getLatLon() : null;
		}
		if (start != null) {
			points.add(start);
		}
		if (end != null) {
			points.add(end);
		}
		return points;
	}

	@NonNull
	private ApplicationMode getTargetAppMode() {
		// the profile of the route being planned, not the profile selected in the app
		return app.getRoutingHelper().getAppMode();
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		if (avoided != null) {
			outState.putStringArrayList(AVOIDED_KEY, new ArrayList<>(avoided.values()));
		}
	}

	@Override
	protected int getRightBottomButtonTextId() {
		return R.string.shared_string_apply;
	}

	@Override
	protected void onRightBottomButtonClick() {
		ApplicationMode mode = getTargetAppMode();
		ptOperators.setAvoided(mode, avoided);
		app.getRoutingHelper().onSettingsChanged(mode, true);
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			mapActivity.getMapRouteInfoMenu().updateMenu();
		}
		Fragment target = getTargetFragment();
		if (target != null) {
			target.onActivityResult(getTargetRequestCode(), REQUEST_CODE, null);
		}
		dismiss();
	}

	public static void showInstance(@NonNull FragmentActivity activity, @Nullable Fragment target) {
		FragmentManager manager = activity.getSupportFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			AvoidPTOperatorsBottomSheet fragment = new AvoidPTOperatorsBottomSheet();
			if (target != null) {
				fragment.setTargetFragment(target, REQUEST_CODE);
			}
			fragment.show(manager, TAG);
		}
	}
}
