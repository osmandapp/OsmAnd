package net.osmand.plus.measurementtool.adapter;

import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.controls.ReorderItemTouchHelperCallback.UnmovableItem;

public class PlanRouteFooterAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

	private final MapActivity mapActivity;
	private final Runnable onStartNewSegment;
	private boolean empty;

	public PlanRouteFooterAdapter(@NonNull MapActivity mapActivity, boolean empty, @NonNull Runnable onStartNewSegment) {
		this.mapActivity = mapActivity;
		this.empty = empty;
		this.onStartNewSegment = onStartNewSegment;
	}

	public void setEmpty(boolean empty) {
		this.empty = empty;
		notifyItemChanged(0);
	}

	@NonNull
	@Override
	public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		OsmandApplication app = mapActivity.getApp();
		boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP);
		View view = UiUtilities.getInflater(mapActivity, nightMode).inflate(R.layout.plan_route_footer, parent, false);
		View start = view.findViewById(R.id.start_new_segment);
		start.setBackground(MeasurementToolAdapter.createCardBackground(mapActivity, nightMode, true, true));
		start.setOnClickListener(v -> onStartNewSegment.run());
		((ImageView) view.findViewById(R.id.start_icon)).setImageDrawable(app.getUIUtilities()
				.getIcon(R.drawable.ic_action_new_segment, ColorUtilities.getActiveColorId(nightMode)));
		return new FooterViewHolder(view);
	}

	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
		holder.itemView.findViewById(R.id.empty_state).setVisibility(empty ? View.VISIBLE : View.GONE);
	}

	@Override
	public int getItemCount() {
		return 1;
	}

	private static class FooterViewHolder extends RecyclerView.ViewHolder implements UnmovableItem {

		FooterViewHolder(@NonNull View itemView) {
			super(itemView);
		}

		@Override
		public boolean isMovingDisabled() {
			return true;
		}
	}
}
