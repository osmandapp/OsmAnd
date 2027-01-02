package net.osmand.plus.measurementtool;

import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.measurementtool.MeasurementToolFragment.OnUpdateInfoListener;
import net.osmand.plus.measurementtool.adapter.MeasurementToolAdapter;
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.shared.gpx.primitives.WptPt;

import java.util.List;

public class WaypointsCard extends MapBaseCard implements OnUpdateInfoListener {

	private final MeasurementToolFragment fragment;

	public WaypointsCard(@NonNull MapActivity mapActivity, @NonNull MeasurementToolFragment fragment) {
		super(mapActivity);
		this.fragment = fragment;
	}

	@Override
	public int getCardLayoutId() {
		return R.layout.plan_route_waypoints_card;
	}

	@Override
	public void onUpdateInfo() {
		if (view != null) {
			updateContent();
		}
	}

	@Override
	protected void updateContent() {
		LinearLayout container = view.findViewById(R.id.waypoints_container);
		container.removeAllViews();
		LayoutInflater inflater = UiUtilities.getInflater(mapActivity, nightMode);
		List<WptPt> waypoints = fragment.getEditingCtx().getWaypoints();
		if (waypoints.isEmpty()) {
			View empty = inflater.inflate(R.layout.plan_route_footer, container, false);
			empty.findViewById(R.id.start_new_segment).setVisibility(View.GONE);
			empty.findViewById(R.id.empty_title).setVisibility(View.GONE);
			((TextView) empty.findViewById(R.id.empty_descr)).setText(R.string.plan_route_no_waypoints_descr);
			container.addView(empty);
			return;
		}
		for (int i = 0; i < waypoints.size(); i++) {
			WptPt waypoint = waypoints.get(i);
			View row = inflater.inflate(R.layout.plan_route_point_item, container, false);
			row.findViewById(R.id.measure_point_remove_image_button).setVisibility(View.GONE);
			row.findViewById(R.id.measure_point_reorder_icon).setVisibility(View.GONE);
			TextView number = row.findViewById(R.id.measure_point_number);
			number.setText(String.valueOf(i + 1));
			((LinearLayout.LayoutParams) number.getLayoutParams()).setMarginStart(AndroidUtils.dpToPx(mapActivity, 16));
			((TextView) row.findViewById(R.id.measure_point_title)).setText(waypoint.getName());
			((TextView) row.findViewById(R.id.measure_point_descr)).setText(waypoint.getCategory());
			row.findViewById(R.id.point_row).setBackground(MeasurementToolAdapter.createCardBackground(
					mapActivity, nightMode, i == 0, i == waypoints.size() - 1));
			container.addView(row);
		}
	}
}
