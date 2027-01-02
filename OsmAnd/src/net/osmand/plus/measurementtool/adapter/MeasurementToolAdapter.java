package net.osmand.plus.measurementtool.adapter;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.Pair;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;

import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.Location;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.views.controls.ReorderItemTouchHelperCallback;

import net.osmand.plus.measurementtool.MeasurementEditingContext;
import net.osmand.plus.measurementtool.RoadSegmentData;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.util.MapUtils;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class MeasurementToolAdapter extends RecyclerView.Adapter<MeasurementToolAdapter.MeasureToolItemVH>
		implements ReorderItemTouchHelperCallback.OnItemMoveCallback {

	private final MapActivity mapActivity;
	private List<WptPt> points;
	private MeasurementAdapterListener listener;
	private MeasurementEditingContext editingCtx;
	private final TreeMap<Integer, double[]> segmentHeaders = new TreeMap<>();
	private final Map<Integer, Pair<ApplicationMode, double[]>> sectionHeaders = new HashMap<>();
	private boolean nightMode;
	private int cutStartPosition = -1;
	private int cutFromPosition = -1;
	private int cutToPosition = -1;
	private Drawable cutBoundaryBackground;
	private static final String BULLET = "   •   ";

	public MeasurementToolAdapter(MapActivity mapActivity, List<WptPt> points) {
		this.mapActivity = mapActivity;
		this.points = points;
	}

	public void setAdapterListener(MeasurementAdapterListener listener) {
		this.listener = listener;
	}

	@Override
	public MeasureToolItemVH onCreateViewHolder(@NonNull ViewGroup viewGroup, int i) {
		nightMode = mapActivity.getApp().getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP);
		LayoutInflater inflater = UiUtilities.getInflater(mapActivity, nightMode);
		View view = inflater.inflate(R.layout.plan_route_point_item, viewGroup, false);
		return new MeasureToolItemVH(view);
	}

	@Override
	public void onBindViewHolder(@NonNull MeasureToolItemVH holder, int pos) {
		OsmandApplication app = mapActivity.getApp();
		UiUtilities iconsCache = app.getUIUtilities();
		holder.iconReorder.setImageDrawable(iconsCache.getThemedIcon(R.drawable.ic_action_item_move));
		holder.iconReorder.setOnTouchListener((view, event) -> {
			if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
				listener.onDragStarted(holder);
			}
			return false;
		});
		holder.number.setText(String.valueOf(pos + 1));
		bindHeaders(holder, pos);
		WptPt pt = points.get(pos);
		String pointTitle = pt.getAmenityOriginName();
		if (!TextUtils.isEmpty(pointTitle)) {
			holder.title.setText(pointTitle);
		} else {
			holder.title.setText(mapActivity.getString(R.string.ltr_or_rtl_combine_via_dash, mapActivity.getString(R.string.plugin_distance_point), String.valueOf(pos + 1)));
		}
		String pointDesc = pt.getDesc();
		if (!TextUtils.isEmpty(pointDesc)) {
			holder.descr.setText(pointDesc);
		} else {
			String text = "";
			Location l1;
			Location l2;
			if (pos < 1) {
				text = mapActivity.getString(R.string.start_point);
				if (app.getLocationProvider().getLastKnownLocation() != null) {
					l1 = app.getLocationProvider().getLastKnownLocation();
					l2 = getLocationFromLL(points.get(0).getLat(), points.get(0).getLon());
					text = text
						+ BULLET + OsmAndFormatter.getFormattedDistance(l1.distanceTo(l2), app)
						+ BULLET + OsmAndFormatter.getFormattedAzimuth(l1.bearingTo(l2), app);
				}
			} else {
				float dist = 0;
				for (int i = 1; i <= pos; i++) {
					l1 = getLocationFromLL(points.get(i - 1).getLat(), points.get(i - 1).getLon());
					l2 = getLocationFromLL(points.get(i).getLat(), points.get(i).getLon());
					if (!points.get(i - 1).isGap()) {
						dist += l1.distanceTo(l2);
					}
					text = OsmAndFormatter.getFormattedDistance(dist, app)
						+ BULLET + OsmAndFormatter.getFormattedAzimuth(l1.bearingTo(l2), app);
				}
			}
			holder.descr.setText(text);
		}
		double elevation = pt.getEle();
		if (!Double.isNaN(elevation)) {
			String eleStr = (mapActivity.getString(R.string.altitude)).substring(0, 1);
			holder.elevation.setText(mapActivity.getString(R.string.ltr_or_rtl_combine_via_colon,
					eleStr, OsmAndFormatter.getFormattedAlt(elevation, app)));
		} else {
			holder.elevation.setText("");
		}
		float speed = (float) pt.getSpeed();
		if (speed != 0) {
			String speedStr = (mapActivity.getString(R.string.shared_string_speed)).substring(0, 1);
			holder.speed.setText(mapActivity.getString(R.string.ltr_or_rtl_combine_via_colon,
					speedStr, OsmAndFormatter.getFormattedSpeed(speed, app)));
		} else {
			holder.speed.setText("");
		}
		if (cutStartPosition != -1) {
			boolean selected = cutFromPosition != -1;
			if (selected && pos >= cutFromPosition && pos <= cutToPosition) {
				int cutColor = ContextCompat.getColor(app, R.color.deletion_color_warning);
				holder.row.setBackgroundColor(ColorUtils.setAlphaComponent(cutColor, 0x33));
			} else if (pos == cutStartPosition || selected && (pos == cutFromPosition - 1 || pos == cutToPosition + 1)) {
				holder.row.setBackground(getCutBoundaryBackground());
			} else {
				holder.row.setBackground(getRowBackground(pos));
			}
			holder.deleteBtn.setVisibility(View.INVISIBLE);
		} else {
			holder.row.setBackground(getRowBackground(pos));
			holder.deleteBtn.setVisibility(View.VISIBLE);
			holder.deleteBtn.setImageDrawable(iconsCache.getIcon(R.drawable.ic_action_remove_dark,
					ColorUtilities.getDefaultIconColorId(nightMode)));
		}
		holder.deleteBtn.setOnClickListener(view -> listener.onRemoveClick(holder.getAdapterPosition()));
		holder.row.setOnClickListener(view -> listener.onItemClick(holder.getAdapterPosition()));
	}

	public void setEditingContext(@NonNull MeasurementEditingContext editingCtx) {
		this.editingCtx = editingCtx;
		rebuildHeaders();
	}

	private void rebuildHeaders() {
		segmentHeaders.clear();
		sectionHeaders.clear();
		if (editingCtx == null) {
			return;
		}
		Map<Pair<WptPt, WptPt>, RoadSegmentData> roads = editingCtx.getRoadSegmentData();
		double[] segment = null;
		double[] section = null;
		ApplicationMode sectionMode = null;
		for (int i = 0; i < points.size(); i++) {
			boolean start = i == 0 || points.get(i - 1).isGap();
			if (start) {
				segment = new double[1];
				segmentHeaders.put(i, segment);
				sectionMode = null;
			}
			WptPt legStart = points.get(start ? i : i - 1);
			ApplicationMode mode = legStart.isGap()
					? MeasurementEditingContext.DEFAULT_APP_MODE
					: ApplicationMode.valueOfStringKey(legStart.getProfileType(), MeasurementEditingContext.DEFAULT_APP_MODE);
			if (sectionMode != mode) {
				sectionMode = mode;
				section = new double[1];
				sectionHeaders.put(i, new Pair<>(mode, section));
			}
			if (!start) {
				WptPt point = points.get(i);
				RoadSegmentData road = roads.get(new Pair<>(legStart, point));
				double distance = road != null ? road.getDistance()
						: MapUtils.getDistance(legStart.getLat(), legStart.getLon(), point.getLat(), point.getLon());
				segment[0] += distance;
				section[0] += distance;
			}
		}
	}

	private void bindHeaders(@NonNull MeasureToolItemVH holder, int pos) {
		OsmandApplication app = mapActivity.getApp();
		double[] segment = segmentHeaders.get(pos);
		holder.segmentHeader.setVisibility(segment != null ? View.VISIBLE : View.GONE);
		if (segment != null) {
			boolean single = segmentHeaders.size() == 1;
			holder.segmentTitle.setText(single ? mapActivity.getString(R.string.route_points)
					: mapActivity.getString(R.string.segments_count, segmentHeaders.headMap(pos).size() + 1));
			holder.segmentDescr.setVisibility(single ? View.GONE : View.VISIBLE);
			holder.segmentDescr.setText(OsmAndFormatter.getFormattedDistance((float) segment[0], app));
		}
		Pair<ApplicationMode, double[]> section = sectionHeaders.get(pos);
		holder.sectionHeader.setVisibility(section != null ? View.VISIBLE : View.GONE);
		if (section != null) {
			boolean straight = section.first == MeasurementEditingContext.DEFAULT_APP_MODE;
			UiUtilities icons = app.getUIUtilities();
			holder.sectionIcon.setImageDrawable(straight
					? icons.getIcon(R.drawable.ic_action_split_interval, ColorUtilities.getDefaultIconColorId(nightMode))
					: icons.getPaintedIcon(section.first.getIconRes(), section.first.getProfileColor(nightMode)));
			holder.sectionTitle.setText(straight ? mapActivity.getString(R.string.routing_profile_straightline) : section.first.toHumanString());
			holder.sectionDistance.setText(OsmAndFormatter.getFormattedDistance((float) section.second[0], app));
			holder.sectionHeader.setBackground(createCardBackground(mapActivity, nightMode, segment != null, false));
		}
	}

	@NonNull
	private Drawable getRowBackground(int pos) {
		boolean last = pos == points.size() - 1 || points.get(pos).isGap();
		return createCardBackground(mapActivity, nightMode, false, last);
	}

	@NonNull
	public static Drawable createCardBackground(@NonNull Context ctx, boolean nightMode, boolean top, boolean bottom) {
		float t = top ? AndroidUtils.dpToPx(ctx, 16) : 0;
		float b = bottom ? AndroidUtils.dpToPx(ctx, 16) : 0;
		GradientDrawable drawable = new GradientDrawable();
		drawable.setColor(ColorUtilities.getListBgColor(ctx, nightMode));
		drawable.setCornerRadii(new float[] {t, t, t, t, b, b, b, b});
		return drawable;
	}

	private Location getLocationFromLL(double lat, double lon) {
		Location l = new Location("");
		l.setLatitude(lat);
		l.setLongitude(lon);
		return l;
	}

	@NonNull
	private Drawable getCutBoundaryBackground() {
		if (cutBoundaryBackground == null) {
			int size = AndroidUtils.dpToPx(mapActivity, 8);
			Bitmap tile = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
			Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
			paint.setColor(ColorUtils.setAlphaComponent(ColorUtilities.getActiveColor(mapActivity, nightMode), 0x40));
			paint.setStrokeWidth(size / 4f);
			Canvas canvas = new Canvas(tile);
			for (int i = 0; i <= 2; i++) {
				canvas.drawLine(-size, (i + 1) * size, (i + 1) * size, -size, paint);
			}
			BitmapDrawable drawable = new BitmapDrawable(mapActivity.getResources(), tile);
			drawable.setTileModeXY(Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
			cutBoundaryBackground = drawable;
		}
		return cutBoundaryBackground.getConstantState().newDrawable().mutate();
	}

	public void setCutRange(int cutStartPosition, int cutFromPosition, int cutToPosition) {
		this.cutStartPosition = cutStartPosition;
		this.cutFromPosition = cutFromPosition;
		this.cutToPosition = cutToPosition;
	}

	public void setPoints(@NonNull List<WptPt> points) {
		this.points = points;
		rebuildHeaders();
	}

	@Override
	public int getItemCount() {
		return points.size();
	}

	@Override
	public boolean onItemMove(int from, int to) {
		Collections.swap(points, from, to);
		notifyItemMoved(from, to);
		return true;
	}

	@Override
	public void onItemDismiss(@NonNull ViewHolder holder) {
		listener.onDragEnded(holder);
	}

	static class MeasureToolItemVH extends RecyclerView.ViewHolder {

		final ImageView iconReorder;
		final TextView number;
		final View row;
		final View segmentHeader;
		final TextView segmentTitle;
		final TextView segmentDescr;
		final View sectionHeader;
		final ImageView sectionIcon;
		final TextView sectionTitle;
		final TextView sectionDistance;
		final TextView title;
		final TextView descr;
		final TextView elevation;
		final TextView speed;
		final ImageButton deleteBtn;

		MeasureToolItemVH(View view) {
			super(view);
			iconReorder = view.findViewById(R.id.measure_point_reorder_icon);
			number = view.findViewById(R.id.measure_point_number);
			row = view.findViewById(R.id.point_row);
			segmentHeader = view.findViewById(R.id.segment_header);
			segmentTitle = view.findViewById(R.id.segment_title);
			segmentDescr = view.findViewById(R.id.segment_descr);
			sectionHeader = view.findViewById(R.id.section_header);
			sectionIcon = view.findViewById(R.id.section_icon);
			sectionTitle = view.findViewById(R.id.section_title);
			sectionDistance = view.findViewById(R.id.section_distance);
			title = view.findViewById(R.id.measure_point_title);
			descr = view.findViewById(R.id.measure_point_descr);
			elevation = view.findViewById(R.id.measure_point_ele);
			speed = view.findViewById(R.id.measure_point_speed);
			deleteBtn = view.findViewById(R.id.measure_point_remove_image_button);
		}
	}

	public interface MeasurementAdapterListener {

		void onRemoveClick(int position);

		void onItemClick(int position);

		void onDragStarted(RecyclerView.ViewHolder holder);

		void onDragEnded(RecyclerView.ViewHolder holder);
	}
}