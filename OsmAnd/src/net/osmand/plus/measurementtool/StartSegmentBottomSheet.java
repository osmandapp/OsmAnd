package net.osmand.plus.measurementtool;

import static net.osmand.plus.measurementtool.MeasurementEditingContext.DEFAULT_APP_MODE;
import static net.osmand.plus.routing.TransportRoutingHelper.PUBLIC_TRANSPORT_KEY;

import android.graphics.drawable.Drawable;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.R;
import net.osmand.plus.base.MenuBottomSheetDialogFragment;
import net.osmand.plus.base.bottomsheetmenu.BottomSheetItemWithDescription;
import net.osmand.plus.base.bottomsheetmenu.SimpleBottomSheetItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.DividerItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.LongDescriptionItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.AndroidUtils;

public class StartSegmentBottomSheet extends MenuBottomSheetDialogFragment {

	public static final String TAG = StartSegmentBottomSheet.class.getSimpleName();

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		if (!(getTargetFragment() instanceof MeasurementToolFragment fragment)) {
			return;
		}
		items.add(new TitleItem(getString(R.string.gpx_start_new_segment)));
		items.add(new LongDescriptionItem(getString(R.string.plan_route_new_segment_separate_hint)));
		items.add(new BottomSheetItemWithDescription.Builder()
				.setDescription(getString(R.string.plan_route_from_track_descr))
				.setIcon(getActiveIcon(R.drawable.ic_action_polygom_dark))
				.setTitle(getString(R.string.plan_route_from_track))
				.setLayoutId(R.layout.bottom_sheet_item_with_descr_56dp)
				.setOnClickListener(v -> {
					fragment.selectTrackToImport();
					dismiss();
				})
				.create());
		if (fragment.getEditingCtx().getPointsCount() == 1) {
			return;
		}
		items.add(new DividerItem(getContext()));
		addMode(fragment, DEFAULT_APP_MODE, getString(R.string.routing_profile_straightline),
				getContentIcon(R.drawable.ic_action_split_interval));
		for (ApplicationMode mode : ApplicationMode.getModesForRouting(app)) {
			if (!PUBLIC_TRANSPORT_KEY.equals(mode.getRoutingProfile())) {
				addMode(fragment, mode, mode.toHumanString(),
						getPaintedIcon(mode.getIconRes(), mode.getProfileColor(nightMode)));
			}
		}
	}

	private void addMode(@NonNull MeasurementToolFragment fragment, @NonNull ApplicationMode mode,
	                     @NonNull String title, Drawable icon) {
		items.add(new SimpleBottomSheetItem.Builder()
				.setIcon(icon)
				.setTitle(title)
				.setLayoutId(R.layout.bottom_sheet_item_simple_56dp)
				.setOnClickListener(v -> {
					fragment.startNewSegment(mode);
					dismiss();
				})
				.create());
	}

	public static void showInstance(@NonNull FragmentManager manager, @NonNull MeasurementToolFragment target) {
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			StartSegmentBottomSheet fragment = new StartSegmentBottomSheet();
			fragment.setTargetFragment(target, 0);
			fragment.show(manager, TAG);
		}
	}
}
