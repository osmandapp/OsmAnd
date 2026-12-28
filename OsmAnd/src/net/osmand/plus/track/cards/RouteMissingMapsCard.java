package net.osmand.plus.track.cards;

import static net.osmand.data.Amenity.ROUTE_ID;
import static net.osmand.plus.download.DownloadActivityType.NORMAL_FILE;

import android.os.AsyncTask;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;

import net.osmand.PlatformUtil;
import net.osmand.data.LatLon;
import net.osmand.map.OsmandRegions;
import net.osmand.map.WorldRegion;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.download.DownloadIndexesThread;
import net.osmand.plus.download.DownloadResources;
import net.osmand.plus.download.DownloadValidationManager;
import net.osmand.plus.download.IndexItem;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.primitives.Track;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class RouteMissingMapsCard extends MapBaseCard {

	private static final Log LOG = PlatformUtil.getLog(RouteMissingMapsCard.class);
	private static final int POINTS_INTERVAL_M = 300;

	private final GpxFile gpxFile;
	private Set<WorldRegion> routeRegions;

	public RouteMissingMapsCard(@NonNull MapActivity mapActivity, @NonNull GpxFile gpxFile) {
		super(mapActivity);
		this.gpxFile = gpxFile;
	}

	public static boolean isRouteFromMap(@NonNull GpxFile gpxFile) {
		return !Algorithms.isEmpty(gpxFile.getExtensionsToRead().get(ROUTE_ID));
	}

	@Override
	public int getCardLayoutId() {
		return R.layout.gpx_info_card;
	}

	@Override
	protected void updateContent() {
		if (routeRegions == null) {
			routeRegions = Collections.emptySet();
			OsmAndTaskManager.executeTask(new FindRegionsTask());
		}
		List<WorldRegion> missing = new ArrayList<>();
		for (WorldRegion region : routeRegions) {
			if (!isDownloaded(region)) {
				missing.add(region);
			}
		}
		updateVisibility(!missing.isEmpty());

		((TextView) view.findViewById(R.id.header)).setText(R.string.route_continues_on_maps);
		LinearLayout container = view.findViewById(R.id.items_container);
		container.removeAllViews();

		if (!missing.isEmpty()) {
			DownloadIndexesThread downloadThread = app.getDownloadThread();
			if (!downloadThread.getIndexes().isDownloadedFromInternet && app.getSettings().isInternetConnectionAvailable()) {
				downloadThread.runReloadIndexFiles();
			}
			for (int i = 0; i < missing.size(); i++) {
				addMapRow(container, missing.get(i), i == missing.size() - 1);
			}
		}
	}

	private void addMapRow(@NonNull LinearLayout container, @NonNull WorldRegion region, boolean last) {
		DownloadIndexesThread downloadThread = app.getDownloadThread();
		List<IndexItem> items = DownloadResources.findIndexItemsAt(app,
				Collections.singletonList(region.getRegionDownloadName()), NORMAL_FILE, false, 1);
		IndexItem item = items.isEmpty() ? null : items.get(0);
		boolean downloading = item != null && downloadThread.isDownloading(item);

		View row = themedInflater.inflate(R.layout.list_item_icon_and_download, container, false);
		((ImageView) row.findViewById(R.id.icon)).setImageDrawable(getContentIcon(R.drawable.ic_map));
		((TextView) row.findViewById(R.id.title)).setText(
				app.getRegions().getLocaleName(region.getRegionDownloadName(), ", ", true, true));

		TextView description = row.findViewById(R.id.description);
		if (item != null) {
			description.setText(getString(R.string.ltr_or_rtl_combine_via_bold_point,
					NORMAL_FILE.getString(app), item.getSizeDescription(app)));
		}
		AndroidUiHelper.updateVisibility(description, item != null && !downloading);

		ProgressBar progressBar = row.findViewById(R.id.ProgressBar);
		AndroidUiHelper.updateVisibility(progressBar, downloading);
		if (downloading) {
			boolean current = item.equals(downloadThread.getCurrentDownloadingItem());
			progressBar.setIndeterminate(!current);
			progressBar.setProgress(current ? (int) downloadThread.getCurrentDownloadProgress() : 0);
		}

		ImageView action = row.findViewById(R.id.secondary_icon);
		AndroidUiHelper.updateVisibility(action, item != null);
		action.setImageDrawable(downloading
				? getContentIcon(R.drawable.ic_action_remove_dark)
				: getActiveIcon(R.drawable.ic_action_import));
		if (item != null) {
			row.setOnClickListener(v -> {
				if (downloadThread.isDownloading(item)) {
					downloadThread.cancelDownload(item);
				} else {
					new DownloadValidationManager(app).startDownload(mapActivity, item);
				}
				update();
			});
		}
		AndroidUiHelper.updateVisibility(row.findViewById(R.id.divider), !last);
		container.addView(row);
	}

	private boolean isDownloaded(@NonNull WorldRegion region) {
		for (WorldRegion r = region; r != null; r = r.getSuperregion()) {
			String name = r.getRegionDownloadName();
			if (!Algorithms.isEmpty(name) && app.getResourceManager().checkIfObjectDownloaded(name)) {
				return true;
			}
		}
		return false;
	}

	@NonNull
	private Set<WorldRegion> findRouteRegions() throws IOException {
		OsmandRegions regions = app.getRegions();
		Set<WorldRegion> result = new LinkedHashSet<>();
		for (Track track : gpxFile.getTracks()) {
			for (TrkSegment segment : track.getSegments()) {
				WptPt previous = null;
				List<WptPt> points = segment.getPoints();
				for (int i = 0; i < points.size(); i++) {
					WptPt point = points.get(i);
					if (previous != null && i < points.size() - 1 && MapUtils.getDistance(previous.getLat(),
							previous.getLon(), point.getLat(), point.getLon()) < POINTS_INTERVAL_M) {
						continue;
					}
					previous = point;
					List<WorldRegion> found = regions.getWorldRegionsAt(new LatLon(point.getLat(), point.getLon()));
					if (found.stream().noneMatch(this::isDownloaded)) {
						found.stream().filter(r -> found.stream().noneMatch(o -> o.getSuperregion() == r)).forEach(result::add);
					}
				}
			}
		}
		return result;
	}

	private class FindRegionsTask extends AsyncTask<Void, Void, Set<WorldRegion>> {

		@Override
		protected Set<WorldRegion> doInBackground(Void... params) {
			try {
				return findRouteRegions();
			} catch (IOException e) {
				LOG.error(e.getMessage(), e);
				return Collections.emptySet();
			}
		}

		@Override
		protected void onPostExecute(Set<WorldRegion> result) {
			routeRegions = result;
			update();
		}
	}
}
