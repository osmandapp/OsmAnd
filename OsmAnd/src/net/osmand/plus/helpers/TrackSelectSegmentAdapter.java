package net.osmand.plus.helpers;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;

import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.primitives.Route;
import net.osmand.shared.gpx.primitives.Track;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.helpers.TrackSelectSegmentAdapter.ItemViewHolder;
import net.osmand.plus.track.helpers.GpxDisplayHelper;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.List;

public class TrackSelectSegmentAdapter extends RecyclerView.Adapter<ItemViewHolder> {

	private static final int ROUTE_TYPE = 0;
	private static final int SEGMENT_TYPE = 1;
	private static final int TRACK_TYPE = 2;

	private final OsmandApplication app;
	private final UiUtilities iconsCache;
	private final LayoutInflater themedInflater;
	private final List<GpxItem> gpxItems;

	private OnItemClickListener listener;

	public TrackSelectSegmentAdapter(@NonNull Context ctx, @NonNull GpxFile gpxFile) {
		app = (OsmandApplication) ctx.getApplicationContext();
		themedInflater = UiUtilities.getInflater(ctx, app.getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP));
		iconsCache = app.getUIUtilities();
		this.gpxItems = getGpxItems(gpxFile);
	}

	public void setAdapterListener(@NonNull OnItemClickListener listener) {
		this.listener = listener;
	}

	@NonNull
	private List<GpxItem> getGpxItems(@NonNull GpxFile gpxFile) {
		List<GpxItem> gpxItems = new ArrayList<>();

		// the segment names depend on counts over the whole file: taken once here instead of for every segment
		int nonEmptySegmentsCount = gpxFile.getNonEmptySegmentsCount();
		int nonEmptyTracksCount = gpxFile.getNonEmptyTracksCount();
		List<Track> tracks = gpxFile.getTracks(false);
		boolean groupByTracks = shouldGroupByTracks(tracks);
		int segmentIndex = 0;
		for (int trackIndex = 0; trackIndex < tracks.size(); trackIndex++) {
			Track track = tracks.get(trackIndex);
			int segmentsCount = getNonEmptySegmentsCount(track);
			if (groupByTracks && segmentsCount > 0) {
				gpxItems.add(new TrackItem(track, GpxDisplayHelper.getTrackName(gpxFile, track, app), trackIndex));
			}
			List<TrkSegment> segments = track.getSegments();
			for (int i = 0; i < segments.size(); i++) {
				TrkSegment segment = segments.get(i);
				if (segment.getPoints().isEmpty()) {
					continue;
				}
				if (!groupByTracks || segmentsCount > 1) {
					String title = groupByTracks
							? GpxDisplayHelper.getSegmentTitle(segment, i, app)
							: GpxDisplayHelper.buildTrackSegmentName(gpxFile, track, segment, i,
							nonEmptySegmentsCount, nonEmptyTracksCount, app);
					gpxItems.add(new SegmentItem(segment, title, segmentIndex, groupByTracks));
				}
				segmentIndex++;
			}
		}

		for (int i = 0; i < gpxFile.getRoutes().size(); i++) {
			Route route = gpxFile.getRoutes().get(i);
			String title = GpxDisplayHelper.getRouteTitle(route, i, app);
			gpxItems.add(new RouteItem(route, title, i));
		}
		return gpxItems;
	}

	private boolean shouldGroupByTracks(@NonNull List<Track> tracks) {
		int tracksCount = 0;
		boolean hasMultipleSegments = false;
		for (Track track : tracks) {
			int segmentsCount = getNonEmptySegmentsCount(track);
			tracksCount += segmentsCount > 0 ? 1 : 0;
			hasMultipleSegments |= segmentsCount > 1;
		}
		return tracksCount > 1 && hasMultipleSegments;
	}

	private int getNonEmptySegmentsCount(@NonNull Track track) {
		int count = 0;
		for (TrkSegment segment : track.getSegments()) {
			count += segment.getPoints().isEmpty() ? 0 : 1;
		}
		return count;
	}

	@NonNull
	@Override
	public ItemViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		View view = themedInflater.inflate(R.layout.gpx_segment_list_item, parent, false);
		ImageView distanceIcon = view.findViewById(R.id.distance_icon);
		distanceIcon.setImageDrawable(iconsCache.getThemedIcon(R.drawable.ic_action_split_interval));
		ImageView timeIcon = view.findViewById(R.id.time_icon);
		timeIcon.setImageDrawable(iconsCache.getThemedIcon(R.drawable.ic_action_time_moving_16));

		switch (viewType) {
			case SEGMENT_TYPE:
				return new SegmentViewHolder(view);
			case ROUTE_TYPE:
				return new RouteViewHolder(view);
			case TRACK_TYPE:
				return new TrackViewHolder(view);
			default:
				throw new IllegalArgumentException("Unsupported view type");
		}
	}

	@Override
	public void onBindViewHolder(@NonNull ItemViewHolder holder, int position) {
		GpxItem gpxItem = gpxItems.get(position);
		int iconId = gpxItem instanceof TrackItem ? R.drawable.ic_action_polygom_dark : R.drawable.ic_action_split_interval;
		holder.iconSegment.setImageDrawable(iconsCache.getThemedIcon(iconId));

		boolean nested = gpxItem instanceof SegmentItem segmentItem && segmentItem.nested;
		int startPadding = nested ? app.getResources().getDimensionPixelSize(R.dimen.list_content_padding) : 0;
		holder.itemView.setPaddingRelative(startPadding, holder.itemView.getPaddingTop(), 0, holder.itemView.getPaddingBottom());
		holder.name.setText(gpxItem.name);

		long time = 0;
		double distance = 0;
		if (holder instanceof SegmentViewHolder) {
			SegmentItem item = (SegmentItem) gpxItem;
			time = getSegmentTime(item.segment.getPoints());
			distance = getDistance(item.segment.getPoints());
		} else if (holder instanceof RouteViewHolder) {
			RouteItem item = (RouteItem) gpxItem;
			time = getSegmentTime(item.route.getPoints());
			distance = getDistance(item.route.getPoints());
		} else if (gpxItem instanceof TrackItem item) {
			time = getTrackTime(item.track);
			distance = getTrackDistance(item.track);
		}
		String formattedTime = time > 0 ? OsmAndFormatter.getFormattedDurationShort((int) (time / 1000)) : "";
		holder.time.setText(formattedTime);
		holder.distance.setText(OsmAndFormatter.getFormattedDistance((float) distance, app));
		AndroidUiHelper.updateVisibility(holder.timeIcon, time > 0);

		holder.itemView.setOnClickListener(v -> {
			if (listener != null) {
				listener.onItemClick(gpxItems.get(holder.getAdapterPosition()));
			}
		});
	}

	@Override
	public int getItemViewType(int position) {
		GpxItem gpxItem = gpxItems.get(position);
		if (gpxItem instanceof SegmentItem) {
			return SEGMENT_TYPE;
		} else if (gpxItem instanceof RouteItem) {
			return ROUTE_TYPE;
		} else if (gpxItem instanceof TrackItem) {
			return TRACK_TYPE;
		} else {
			throw new IllegalArgumentException("Unsupported view type");
		}
	}

	@Override
	public int getItemCount() {
		return gpxItems.size();
	}

	public static long getSegmentTime(@NonNull List<WptPt> points) {
		long startTime = Long.MAX_VALUE;
		long endTime = Long.MIN_VALUE;
		for (WptPt point : points) {
			long time = point.getTime();
			if (time != 0) {
				startTime = Math.min(startTime, time);
				endTime = Math.max(endTime, time);
			}
		}
		return endTime - startTime;
	}

	public static double getDistance(@NonNull List<WptPt> points) {
		double distance = 0;
		WptPt prevPoint = null;
		for (WptPt point : points) {
			if (prevPoint != null) {
				distance += MapUtils.getDistance(prevPoint.getLatitude(), prevPoint.getLongitude(),
						point.getLatitude(), point.getLongitude());
			}
			prevPoint = point;
		}
		return distance;
	}

	public static long getTrackTime(@NonNull Track track) {
		long time = 0;
		for (TrkSegment segment : track.getSegments()) {
			long segmentTime = getSegmentTime(segment.getPoints());
			time += segmentTime > 1 ? segmentTime : 0;
		}
		return time;
	}

	public static double getTrackDistance(@NonNull Track track) {
		double distance = 0;
		for (TrkSegment segment : track.getSegments()) {
			distance += getDistance(segment.getPoints());
		}
		return distance;
	}

	public interface OnItemClickListener {

		void onItemClick(@NonNull GpxItem item);

	}

	abstract static class ItemViewHolder extends ViewHolder {

		ImageView iconSegment;
		ImageView timeIcon;
		TextView name;
		TextView distance;
		TextView time;

		ItemViewHolder(View itemView) {
			super(itemView);
			iconSegment = itemView.findViewById(R.id.icon);
			timeIcon = itemView.findViewById(R.id.time_icon);
			name = itemView.findViewById(R.id.name);
			distance = itemView.findViewById(R.id.distance);
			time = itemView.findViewById(R.id.time_interval);
		}
	}

	static class SegmentViewHolder extends ItemViewHolder {

		SegmentViewHolder(View itemView) {
			super(itemView);
		}
	}


	static class RouteViewHolder extends ItemViewHolder {

		RouteViewHolder(View itemView) {
			super(itemView);
		}
	}

	static class TrackViewHolder extends ItemViewHolder {

		TrackViewHolder(View itemView) {
			super(itemView);
		}
	}

	public abstract static class GpxItem {

		final String name;
		public final int index;

		GpxItem(@NonNull String name, int index) {
			this.name = name;
			this.index = index;
		}
	}

	public static class SegmentItem extends GpxItem {

		final TrkSegment segment;
		final boolean nested;

		SegmentItem(@NonNull TrkSegment segment, @NonNull String name, int index, boolean nested) {
			super(name, index);
			this.segment = segment;
			this.nested = nested;
		}
	}

	public static class TrackItem extends GpxItem {

		final Track track;

		TrackItem(@NonNull Track track, @NonNull String name, int index) {
			super(name, index);
			this.track = track;
		}
	}

	public static class RouteItem extends GpxItem {

		final Route route;

		RouteItem(@NonNull Route route, @NonNull String name, int index) {
			super(name, index);
			this.route = route;
		}
	}
}