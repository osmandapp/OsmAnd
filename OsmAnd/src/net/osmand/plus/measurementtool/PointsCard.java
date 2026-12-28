package net.osmand.plus.measurementtool;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.measurementtool.MeasurementToolFragment.OnUpdateInfoListener;
import net.osmand.plus.measurementtool.adapter.MeasurementToolAdapter;
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.views.controls.FastScrollThumb;
import net.osmand.plus.views.controls.ReorderItemTouchHelperCallback;

public class PointsCard extends MapBaseCard implements OnUpdateInfoListener {

	private MeasurementToolAdapter adapter;
	private RecyclerView pointsRv;
	private FastScrollThumb fastScrollThumb;
	private final MeasurementToolFragment fragment;

	public PointsCard(@NonNull MapActivity mapActivity, MeasurementToolFragment fragment) {
		super(mapActivity);
		this.fragment = fragment;
	}

	@Override
	public void onUpdateInfo() {
		if (adapter != null) {
			adapter.setPoints(fragment.getEditingCtx().getPoints());
			adapter.setCutRange(fragment.getCutStartPosition(), fragment.getCutFromPosition(), fragment.getCutToPosition());
			adapter.notifyDataSetChanged();
		}
	}

	@Override
	public int getCardLayoutId() {
		return R.layout.measurement_tool_points_card;
	}

	@Override
	protected void updateContent() {
		MeasurementEditingContext editingCtx = fragment.getEditingCtx();
		adapter = new MeasurementToolAdapter(mapActivity, editingCtx.getPoints());
		adapter.setCutRange(fragment.getCutStartPosition(), fragment.getCutFromPosition(), fragment.getCutToPosition());
		pointsRv = view.findViewById(R.id.measure_points_recycler_view);
		ItemTouchHelper touchHelper = new ItemTouchHelper(new ReorderItemTouchHelperCallback(adapter));
		touchHelper.attachToRecyclerView(pointsRv);
		adapter.setAdapterListener(fragment.createMeasurementAdapterListener(touchHelper));
		pointsRv.setLayoutManager(new LinearLayoutManager(app));
		pointsRv.setAdapter(adapter);
		if (fastScrollThumb == null || !fastScrollThumb.isAttachedTo(pointsRv)) {
			fastScrollThumb = new FastScrollThumb(pointsRv, ColorUtilities.getActiveColor(mapActivity, nightMode));
		}
	}

	public void scrollToPoint(int position) {
		if (pointsRv != null && pointsRv.getLayoutManager() instanceof LinearLayoutManager manager) {
			if (position < manager.findFirstCompletelyVisibleItemPosition()
					|| position > manager.findLastCompletelyVisibleItemPosition()) {
				View row = manager.getChildAt(0);
				int rowHeight = row != null ? row.getHeight() : 0;
				manager.scrollToPositionWithOffset(position, (pointsRv.getHeight() - rowHeight) / 2);
			}
		}
	}
}
