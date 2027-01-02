package net.osmand.plus.mapcontextmenu.other;

import static android.text.format.DateUtils.HOUR_IN_MILLIS;

import static net.osmand.plus.charts.ChartModeBottomSheet.getAvailableDefaultYTypes;
import static net.osmand.plus.charts.GPXDataSetAxisType.TIME;
import static net.osmand.plus.charts.GPXDataSetAxisType.TIME_OF_DAY;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.util.Pair;
import android.view.MotionEvent;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.github.mikephil.charting.charts.ElevationChart;
import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.highlight.Highlight;
import com.github.mikephil.charting.interfaces.datasets.ILineDataSet;
import com.github.mikephil.charting.listener.ChartTouchListener.ChartGesture;
import com.github.mikephil.charting.listener.OnChartGestureListener;
import com.github.mikephil.charting.listener.OnChartValueSelectedListener;

import net.osmand.Location;
import net.osmand.PlatformUtil;
import net.osmand.core.android.MapRendererView;
import net.osmand.core.jni.PointI;
import net.osmand.data.LatLon;
import net.osmand.data.QuadRect;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.charts.ElevationChartAppearance;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.charts.ChartMapOverlays;
import net.osmand.plus.charts.ChartModeBottomSheet;
import net.osmand.plus.charts.ChartUtils;
import net.osmand.plus.charts.GPXDataSetAxisType;
import net.osmand.plus.charts.GPXDataSetType;
import net.osmand.plus.charts.GpxDataSetTypeGroup;
import net.osmand.plus.charts.GpxMarkerView;
import net.osmand.plus.charts.OrderedLineDataSet;
import net.osmand.plus.charts.TrackChartPoints;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.myplaces.tracks.dialogs.GPXItemPagerAdapter;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.weather.RouteStartTimeRow;
import net.osmand.plus.plugins.weather.RouteWeather;
import net.osmand.plus.plugins.weather.WeatherPlugin;
import net.osmand.plus.charts.GraphModeListener;
import net.osmand.plus.track.GpxSelectionParams;
import net.osmand.plus.track.helpers.GpxDisplayItem;
import net.osmand.plus.track.helpers.GpxSelectionHelper;
import net.osmand.plus.track.helpers.GpxUtils;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class TrackDetailsMenu {

	private static final Log log = PlatformUtil.getLog(TrackDetailsMenu.class);

	public static final int MAX_DISTANCE_LOCATION_PROJECTION = 20; // in meters

	@Nullable
	private MapActivity mapActivity;
	@Nullable
	private GpxDisplayItem gpxItem;
	@Nullable
	private SelectedGpxFile selectedGpxFile;
	@Nullable
	private TrackDetailsToolbarController toolbarController;
	@Nullable
	private TrkSegment segment;
	@Nullable
	private TrackChartPoints trackChartPoints;
	@Nullable
	private List<LatLon> xAxisPoints;
	private int topMarginPx;
	private boolean visible;
	private boolean hidding;
	private Location myLocation;

	private boolean fitTrackOnMapForbidden;
	@Nullable
	private RouteStartTimeRow startTimeRow;

	@Nullable
	public MapActivity getMapActivity() {
		return mapActivity;
	}

	public void setMapActivity(@Nullable MapActivity mapActivity) {
		this.mapActivity = mapActivity;
		if (mapActivity != null) {
			if (topMarginPx == 0) {
				topMarginPx = AndroidUtils.dpToPx(mapActivity, 48f);
			}
		}
	}

	@Nullable
	public GpxDisplayItem getGpxItem() {
		return gpxItem;
	}

	public void setGpxItem(@NonNull GpxDisplayItem gpxItem) {
		this.gpxItem = gpxItem;
	}

	@Nullable
	public SelectedGpxFile getSelectedGpxFile() {
		return selectedGpxFile;
	}

	public void setSelectedGpxFile(@NonNull SelectedGpxFile selectedGpxFile) {
		this.selectedGpxFile = selectedGpxFile;
	}

	public boolean isVisible() {
		return visible;
	}

	public void show() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null && getGpxItem() != null) {
			visible = true;
			TrackDetailsMenuFragment.showInstance(mapActivity);
		}
	}

	public void dismiss(boolean backPressed) {
		TrackDetailsMenuFragment fragment = getMenuFragment();
		if (fragment != null) {
			fragment.dismiss(backPressed);
		}
	}

	public void hide(boolean backPressed) {
		TrackDetailsMenuFragment fragment = getMenuFragment();
		if (fragment != null) {
			hidding = true;
			fragment.dismiss(backPressed);
		} else {
			reset();
		}
	}

	public void updateMyLocation(@NonNull View mainView, @NonNull Location location) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			ElevationChart chart = mainView.findViewById(R.id.chart);
			GpxDisplayItem gpxItem = getGpxItem();
			TrkSegment segment = getTrackSegment(chart);
			LineData lineData = chart.getLineData();
			List<ILineDataSet> ds = lineData != null ? lineData.getDataSets() : null;
			if (!Algorithms.isEmpty(ds) && gpxItem != null && segment != null) {
				MapRendererView mapRenderer = mapActivity.getMapView().getMapRenderer();
				RotatedTileBox tb = mapActivity.getMapView().getCurrentRotatedTileBox();
				LatLon latLon = new LatLon(location.getLatitude(), location.getLongitude());
				Pair<WptPt, WptPt> points = getTrackLineNearPoint(mapRenderer, tb, latLon, segment);
				if (points != null) {
					gpxItem.locationOnMap = GpxUtils.createProjectionPoint(points.first, points.second, latLon);

					float pos;
					if (gpxItem.chartAxisType == TIME || gpxItem.chartAxisType == TIME_OF_DAY) {
						pos = gpxItem.locationOnMap.getTime() / 1000f;
					} else {
						double totalDistance = 0;
						int index = segment.getPoints().indexOf(points.first);
						if (index != -1) {
							WptPt previousPoint = null;
							for (int i = 0; i < index; i++) {
								WptPt currentPoint = segment.getPoints().get(i);
								if (previousPoint != null) {
									totalDistance += MapUtils.getDistance(previousPoint.getLat(), previousPoint.getLon(), currentPoint.getLat(), currentPoint.getLon());
								}
								previousPoint = currentPoint;
							}
							totalDistance += MapUtils.getDistance(gpxItem.locationOnMap.getLat(), gpxItem.locationOnMap.getLon(), points.first.getLat(), points.first.getLon());
						}
						pos = (float) (totalDistance / ((OrderedLineDataSet) ds.get(0)).getDivX());
					}

					float lowestVisibleX = chart.getLowestVisibleX();
					float highestVisibleX = chart.getHighestVisibleX();
					float nextVisibleX = lowestVisibleX + (pos - gpxItem.chartHighlightPos);
					float oneFourthDiff = (highestVisibleX - lowestVisibleX) / 4f;
					if (pos > oneFourthDiff) {
						nextVisibleX = pos - oneFourthDiff;
					}
					gpxItem.chartHighlightPos = pos;

					chart.moveViewToX(nextVisibleX);
					chart.highlightValue(gpxItem.chartHighlightPos, 0);
				}
				myLocation = location;
			}
		}
	}

	@Nullable
	private Pair<WptPt, WptPt> getTrackLineNearPoint(@Nullable MapRendererView mapRenderer,
	                                                 @NonNull RotatedTileBox tileBox,
	                                                 @NonNull LatLon pointLatLon,
	                                                 @NonNull TrkSegment segment) {
		PointF pixel = NativeUtilities.getElevatedPixelFromLatLon(mapRenderer, tileBox, pointLatLon);
		float radius = (float) (MAX_DISTANCE_LOCATION_PROJECTION * tileBox.getPixDensity());

		if (mapRenderer != null) {
			List<PointI> polygon31 = NativeUtilities.getPolygon31FromPixelAndRadius(mapRenderer, pixel, radius);
			return polygon31 != null ? GpxUtils.findLineInPolygon31(polygon31, segment.getPoints()) : null;
		} else {
			return GpxUtils.findLineNearPoint(tileBox, segment.getPoints(), (int) radius, (int) pixel.x, (int) pixel.y);
		}
	}

	protected Location getMyLocation() {
		return myLocation;
	}

	public void update() {
		TrackDetailsMenuFragment fragment = getMenuFragment();
		if (fragment != null) {
			fragment.updateInfo();
		}
	}

	private TrackDetailsMenuFragment getMenuFragment() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			TrackDetailsMenuFragment fragment = (TrackDetailsMenuFragment) mapActivity.getSupportFragmentManager()
					.findFragmentByTag(TrackDetailsMenuFragment.TAG);
			if (fragment != null && !fragment.isDetached()) {
				return fragment;
			}
		}
		return null;
	}

	public void onShow() {
		MapActivity mapActivity = getMapActivity();
		GpxDisplayItem gpxItem = getGpxItem();
		if (mapActivity != null && gpxItem != null) {
			OsmandApplication app = mapActivity.getApp();
			GpxFile groupGpx = gpxItem.group.getGpxFile();
			if (gpxItem.chartPointLayer == ChartPointLayer.GPX) {
				gpxItem.wasHidden = app.getSelectedGpxHelper().getSelectedFileByPath(groupGpx.getPath()) == null;
				app.getSelectedGpxHelper().setGpxFileToDisplay(groupGpx);
			}
			boolean portrait = AndroidUiHelper.isOrientationPortrait(mapActivity);
			if (portrait) {
				TrackDetailsToolbarController toolbarController = new TrackDetailsToolbarController();
				this.toolbarController = toolbarController;
				if (gpxItem.group != null) {
					toolbarController.setTitle(gpxItem.group.getGpxName());
				} else {
					toolbarController.setTitle(mapActivity.getString(R.string.rendering_category_details));
				}
				toolbarController.setOnBackButtonClickListener(v -> {
					MapActivity activity = getMapActivity();
					if (activity != null) {
						activity.onBackPressed();
					}
				});
				int navigationIconResId = AndroidUtils.getNavigationIconResId(mapActivity);
				toolbarController.setBackBtnIconIds(navigationIconResId, navigationIconResId);
				toolbarController.setOnCloseButtonClickListener(v -> hide(false));
				mapActivity.showTopToolbar(toolbarController);
			}
			mapActivity.getMapLayers().getContextMenuLayer().enterGpxDetailsMode();
			mapActivity.refreshMap();
		}
	}

	public void onDismiss() {
		GpxDisplayItem gpxItem = getGpxItem();
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			if (gpxItem != null && gpxItem.chartPointLayer == ChartPointLayer.GPX
					&& gpxItem.wasHidden && gpxItem.group != null) {
				GpxSelectionParams params = GpxSelectionParams.newInstance()
						.hideFromMap().syncGroup().saveSelection();
				GpxSelectionHelper helper = mapActivity.getApp().getSelectedGpxHelper();
				helper.selectGpxFile(gpxItem.group.getGpxFile(), params);
			}
			TrackDetailsToolbarController toolbarController = this.toolbarController;
			if (toolbarController != null) {
				mapActivity.hideTopToolbar(toolbarController);
			}
			mapActivity.getMapLayers().getContextMenuLayer().exitGpxDetailsMode();
			mapActivity.getMapLayers().getGpxLayer().setTrackChartPoints(null);
			mapActivity.getMapLayers().getMapInfoLayer().setTrackChartPoints(null);
			mapActivity.getMapLayers().getMeasurementToolLayer().setTrackChartPoints(null);
			mapActivity.refreshMap();
		}
		startTimeRow = null;
		RouteWeather routeWeather = getRouteWeather();
		if (routeWeather != null && routeWeather.isAttachedTo(gpxItem)) {
			routeWeather.detach();
		}
		if (hidding) {
			hidding = false;
			visible = false;
			reset();
		}
	}

	@Nullable
	private RouteWeather getRouteWeather() {
		WeatherPlugin plugin = PluginsHelper.getActivePlugin(WeatherPlugin.class);
		return plugin != null ? plugin.getRouteWeather() : null;
	}

	private void attachRouteWeather(@NonNull GpxDisplayItem gpxItem) {
		RouteWeather routeWeather = getRouteWeather();
		if (routeWeather != null && gpxItem.chartPointLayer == ChartPointLayer.ROUTE) {
			routeWeather.attach(gpxItem, this::updateKeepingMapPosition);
		}
	}

	private void updateKeepingMapPosition() {
		fitTrackOnMapForbidden = true;
		update();
		fitTrackOnMapForbidden = false;
	}

	private void setupStartTimeRow(@NonNull View parentView, boolean nightMode) {
		View rowView = parentView.findViewById(R.id.departure_container);
		RouteWeather routeWeather = getRouteWeather();
		boolean available = mapActivity != null && routeWeather != null && routeWeather.isAttachedTo(getGpxItem());
		startTimeRow = rowView != null && available ? new RouteStartTimeRow(mapActivity, rowView, routeWeather, nightMode) : null;
	}

	@Nullable
	private String formatPointTime(float position, @NonNull GPXDataSetAxisType axisType, float divX) {
		RouteWeather routeWeather = getRouteWeather();
		if (startTimeRow == null || routeWeather == null || !routeWeather.isUsed()) {
			return null;
		}
		return startTimeRow.formatPointTime(routeWeather.getTimeAtPosition(position, axisType, divX));
	}

	public void updateInfo(View main, boolean forceFitTrackOnMap) {
		updateView(main, forceFitTrackOnMap);
	}

	@Nullable
	private TrkSegment getTrackSegment(@NonNull LineChart chart) {
		if (segment == null) {
			segment = getTrackSegment(chart, getGpxItem());
		}
		return segment;
	}

	public static TrkSegment getTrackSegment(@NonNull LineChart chart,
	                                         @Nullable GpxDisplayItem gpxItem) {
		LineData lineData = chart.getLineData();
		List<ILineDataSet> ds = lineData != null ? lineData.getDataSets() : null;
		if (ds != null && ds.size() > 0 && gpxItem != null) {
			return GPXItemPagerAdapter.getSegmentForAnalysis(gpxItem, gpxItem.analysis);
		}
		return null;
	}

	@Nullable
	private LatLon getLocationAtPos(@NonNull LineChart chart, float pos) {
		GpxDisplayItem gpxItem = getGpxItem();
		TrkSegment segment = getTrackSegment(chart);
		boolean joinSegments = selectedGpxFile != null && selectedGpxFile.isJoinSegments();
		boolean timeWithoutGaps = gpxItem != null && shouldCalculateWithoutGaps(gpxItem);

		WptPt point = getPointAtChartPos(chart, gpxItem, segment, pos, joinSegments, true, timeWithoutGaps);
		return point == null ? null : new LatLon(point.getLat(), point.getLon());
	}

	@Nullable
	public static LatLon getLocationAtPos(@Nullable LineChart chart, @Nullable GpxDisplayItem gpxItem,
			@Nullable TrkSegment segment, float pos, boolean joinSegments, boolean timeWithoutGaps) {
		WptPt point = getPointAtChartPos(chart, gpxItem, segment, pos,
				joinSegments, true, timeWithoutGaps);
		return point == null ? null : new LatLon(point.getLat(), point.getLon());
	}

	@Nullable
	public static WptPt getPointAtChartPos(@Nullable LineChart chart, @Nullable GpxDisplayItem gpxItem,
			@Nullable TrkSegment segment, float pos, boolean joinSegments, boolean preciseLocation,
			boolean timeWithoutGaps) {
		LineData lineData = chart != null ? chart.getLineData() : null;
		List<ILineDataSet> dataSets = lineData != null ? lineData.getDataSets() : null;

		if (!Algorithms.isEmpty(dataSets) && gpxItem != null && segment != null) {
			GpxFile gpxFile = gpxItem.group.getGpxFile();
			if (gpxItem.chartAxisType == TIME || gpxItem.chartAxisType == TIME_OF_DAY) {
				float time = pos * 1000;
				return GpxUtils.getSegmentPointByTime(segment, gpxFile, time, preciseLocation, timeWithoutGaps);
			} else {
				OrderedLineDataSet dataSet = (OrderedLineDataSet) dataSets.get(0);
				float distance = pos * dataSet.getDivX();
				return GpxUtils.getSegmentPointByDistance(segment, gpxFile, distance, preciseLocation, joinSegments);
			}
		}
		return null;
	}

	private QuadRect getRect(LineChart chart, float startPos, float endPos) {
		double left = 0, right = 0;
		double top = 0, bottom = 0;
		LineData lineData = chart.getLineData();
		List<ILineDataSet> ds = lineData != null ? lineData.getDataSets() : null;
		GpxDisplayItem gpxItem = getGpxItem();
		if (ds != null && ds.size() > 0 && gpxItem != null) {
			TrkSegment segment = getTrackSegment(chart);
			if (segment != null) {
				OrderedLineDataSet dataSet = (OrderedLineDataSet) ds.get(0);
				if (gpxItem.chartAxisType == TIME || gpxItem.chartAxisType == TIME_OF_DAY) {
					float startTime = startPos * 1000;
					float endTime = endPos * 1000;
					for (WptPt p : segment.getPoints()) {
						if (p.getTime() - gpxItem.analysis.getStartTime() >= startTime && p.getTime() - gpxItem.analysis.getStartTime() <= endTime) {
							if (left == 0 && right == 0) {
								left = p.getLongitude();
								right = p.getLongitude();
								top = p.getLatitude();
								bottom = p.getLatitude();
							} else {
								left = Math.min(left, p.getLongitude());
								right = Math.max(right, p.getLongitude());
								top = Math.max(top, p.getLatitude());
								bottom = Math.min(bottom, p.getLatitude());
							}
						}
					}
				} else {
					float startDistance = startPos * dataSet.getDivX();
					float endDistance = endPos * dataSet.getDivX();
					double previousSplitDistance = 0;
					for (int i = 0; i < segment.getPoints().size(); i++) {
						WptPt currentPoint = segment.getPoints().get(i);
						if (i != 0) {
							WptPt previousPoint = segment.getPoints().get(i - 1);
							if (currentPoint.getDistance() < previousPoint.getDistance()) {
								previousSplitDistance += previousPoint.getDistance();
							}
						}
						if (previousSplitDistance + currentPoint.getDistance() >= startDistance && previousSplitDistance + currentPoint.getDistance() <= endDistance) {
							if (left == 0 && right == 0) {
								left = currentPoint.getLongitude();
								right = currentPoint.getLongitude();
								top = currentPoint.getLatitude();
								bottom = currentPoint.getLatitude();
							} else {
								left = Math.min(left, currentPoint.getLongitude());
								right = Math.max(right, currentPoint.getLongitude());
								top = Math.max(top, currentPoint.getLatitude());
								bottom = Math.min(bottom, currentPoint.getLatitude());
							}
						}
					}
				}
			}
		}
		return new QuadRect(left, top, right, bottom);
	}

	private void fitTrackOnMap(LineChart chart, LatLon location, boolean forceFit) {
		QuadRect rect = getRect(chart, chart.getLowestVisibleX(), chart.getHighestVisibleX());
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null && rect.left != 0 && rect.right != 0) {
			RotatedTileBox tb = mapActivity.getMapView().getRotatedTileBox();
			int tileBoxWidthPx = 0;
			int tileBoxHeightPx = 0;

			boolean portrait = AndroidUiHelper.isOrientationPortrait(mapActivity);
			if (!portrait) {
				int width = getFragmentWidth();
				tileBoxWidthPx = width != -1 ? tb.getPixWidth() - width : 0;
			} else {
				int height = getFragmentHeight();
				tileBoxHeightPx = height != -1 ? tb.getPixHeight() - height : 0;
			}
			if (tileBoxHeightPx > 0 || tileBoxWidthPx > 0) {
				if (forceFit) {
					mapActivity.getMapView().fitRectToMap(rect.left, rect.right, rect.top, rect.bottom,
							tileBoxWidthPx, tileBoxHeightPx, topMarginPx);
					return;
				}
				OsmandMapTileView mapView = mapActivity.getMapView();
				RotatedTileBox visibleBox = mapView.getTileBox(tileBoxWidthPx, tileBoxHeightPx, topMarginPx);
				boolean dragging = chart.getOnTouchListener().getLastGesture() == ChartGesture.DRAG;
				boolean following = mapView.getAnimatedDraggingThread().isFollowing();
				if (location == null || visibleBox.containsLatLon(location) && !(dragging && following)) {
					mapActivity.refreshMap();
				} else if (dragging || following) {
					followLocation(mapView, visibleBox, location);
					mapActivity.refreshMap();
				} else {
					boolean animating = mapView.getAnimatedDraggingThread().isAnimating();
					mapView.fitLocationToMap(location.getLatitude(), location.getLongitude(),
							mapView.getZoom(), tileBoxWidthPx, tileBoxHeightPx, topMarginPx, !animating);
				}
			}
		}
	}

	/**
	 * Drag events come faster than a move animation ends and the location steps from one chart entry
	 * to the next, so the map is not moved to each of them: it follows the point with a delay.
	 * Once the point has left the box the map aims to bring it deeper inside, which keeps the point
	 * on screen while the map is behind it.
	 */
	private void followLocation(@NonNull OsmandMapTileView mapView, @NonNull RotatedTileBox box, @NonNull LatLon location) {
		float x = box.getPixXFromLatLon(location.getLatitude(), location.getLongitude());
		float y = box.getPixYFromLatLon(location.getLatitude(), location.getLongitude());
		float marginX = box.getPixWidth() / 4f;
		float marginY = box.getPixHeight() / 4f;
		float dx = x < marginX ? x - marginX : Math.max(x - box.getPixWidth() + marginX, 0);
		float dy = y < marginY ? y - marginY : Math.max(y - box.getPixHeight() + marginY, 0);
		if (dx != 0 || dy != 0) {
			RotatedTileBox tb = mapView.getCurrentRotatedTileBox();
			LatLon target = tb.getLatLonFromPixel(tb.getCenterPixelX() + dx, tb.getCenterPixelY() + dy);
			mapView.getAnimatedDraggingThread().followTarget(target.getLatitude(), target.getLongitude());
		}
	}

	protected int getFragmentWidth() {
		TrackDetailsMenuFragment fragment = getMenuFragment();
		if (fragment != null) {
			return fragment.getWidth();
		}
		return -1;
	}

	protected int getFragmentHeight() {
		TrackDetailsMenuFragment fragment = getMenuFragment();
		if (fragment != null) {
			return fragment.getHeight();
		}
		return -1;
	}

	public void refreshChart(LineChart chart, boolean forceFit, boolean recalculateXAxis) {
		refreshChart(chart, true, forceFit, recalculateXAxis);
	}

	public void refreshChart(LineChart chart, boolean fitTrackOnMap, boolean forceFit, boolean recalculateXAxis) {
		MapActivity mapActivity = getMapActivity();
		GpxDisplayItem gpxItem = getGpxItem();
		if (mapActivity == null || gpxItem == null) {
			return;
		}

		Highlight[] highlights = chart.getHighlighted();
		LatLon location = null;

		TrackChartPoints trackChartPoints = this.trackChartPoints;
		if (trackChartPoints == null) {
			trackChartPoints = new TrackChartPoints();
			TrkSegment segment = getTrackSegment(chart);
			int segmentColor = segment != null ? segment.getColor(0) : 0;
			trackChartPoints.setSegmentColor(segmentColor);
			trackChartPoints.setGpx(gpxItem.group.getGpxFile());
			this.trackChartPoints = trackChartPoints;
		}

		float minimumVisibleXValue = chart.getLowestVisibleX();
		float maximumVisibleXValue = chart.getHighestVisibleX();

		if (highlights != null && highlights.length > 0) {
			if (minimumVisibleXValue != 0 && maximumVisibleXValue != 0) {
				if (highlights[0].getX() < minimumVisibleXValue) {
					float difference = (maximumVisibleXValue - minimumVisibleXValue) * 0.1f;
					gpxItem.chartHighlightPos = minimumVisibleXValue + difference;
					chart.highlightValue(minimumVisibleXValue + difference, 0);
				} else if (highlights[0].getX() > maximumVisibleXValue) {
					float difference = (maximumVisibleXValue - minimumVisibleXValue) * 0.1f;
					gpxItem.chartHighlightPos = maximumVisibleXValue - difference;
					chart.highlightValue(maximumVisibleXValue - difference, 0);
				} else {
					gpxItem.chartHighlightPos = highlights[0].getX();
				}
			} else {
				gpxItem.chartHighlightPos = highlights[0].getX();
			}
			location = getLocationAtPos(chart, gpxItem.chartHighlightPos);
			if (location != null) {
				trackChartPoints.setHighlightedPoint(location);
			}
		} else {
			gpxItem.chartHighlightPos = -1;
		}
		RouteWeather routeWeather = getRouteWeather();
		if (routeWeather != null && routeWeather.isAttachedTo(gpxItem)) {
			LineData lineData = chart.getLineData();
			float divX = lineData != null && lineData.getDataSetCount() > 0 ? ((OrderedLineDataSet) lineData.getDataSetByIndex(0)).getDivX() : 1f;
			routeWeather.setHighlightedPosition(gpxItem.chartHighlightPos, gpxItem.chartAxisType, divX);
			if (startTimeRow != null) {
				startTimeRow.update();
			}
		}
		if (recalculateXAxis && shouldShowXAxisPoints()) {
			trackChartPoints.setXAxisPoints(getXAxisPoints(chart));
		}
		if (gpxItem.chartPointLayer == ChartPointLayer.ROUTE) {
			mapActivity.getMapLayers().getRouteLayer().setTrackChartPoints(trackChartPoints);
		} else if (gpxItem.chartPointLayer == ChartPointLayer.GPX) {
			mapActivity.getMapLayers().getGpxLayer().setTrackChartPoints(trackChartPoints);
		} else if (gpxItem.chartPointLayer == ChartPointLayer.MEASUREMENT_TOOL) {
			mapActivity.getMapLayers().getMeasurementToolLayer().setTrackChartPoints(trackChartPoints);
		}
		if (location != null) {
			mapActivity.refreshMap();
		}
		if (!fitTrackOnMapForbidden && fitTrackOnMap) {
			fitTrackOnMap(chart, location, forceFit);
		}
	}

	public boolean shouldShowXAxisPoints() {
		return true;
	}

	public void reset() {
		segment = null;
		trackChartPoints = null;
	}

	private List<LatLon> getXAxisPoints(LineChart chart) {
		float[] entries = chart.getXAxis().mEntries;
		LineData lineData = chart.getLineData();
		float maxXValue = lineData != null ? lineData.getXMax() : -1;
		if (entries.length >= 2 && lineData != null) {
			float interval = entries[1] - entries[0];
			if (interval > 0) {
				List<LatLon> xAxisPoints = new ArrayList<>();
				float currentPointEntry = interval;
				while (currentPointEntry < maxXValue) {
					LatLon location = getLocationAtPos(chart, currentPointEntry);
					if (location != null) {
						xAxisPoints.add(location);
					}
					currentPointEntry += interval;
				}
				this.xAxisPoints = xAxisPoints;
			}
		}
		return xAxisPoints;
	}

	private void updateView(View parentView, boolean forceFitTrackOnMap) {
		MapActivity mapActivity = getMapActivity();
		GpxDisplayItem gpxItem = getGpxItem();
		if (mapActivity == null || gpxItem == null) {
			return;
		}
		OsmandApplication app = mapActivity.getApp();
		UiUtilities ic = app.getUIUtilities();
		boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP);
		GpxTrackAnalysis analysis = gpxItem.analysis;
		if (analysis == null || gpxItem.chartTypes == null) {
			parentView.setVisibility(View.GONE);
			if (analysis != null && analysis.isBoundsCalculated()) {
				mapActivity.getMapView()
						.fitRectToMap(analysis.getLeft(), analysis.getRight(), analysis.getTop(), analysis.getBottom(), 0, 0, 0);
			}
			return;
		}

		attachRouteWeather(gpxItem);

		ElevationChart chart = parentView.findViewById(R.id.chart);
		GPXDataSetType[] chartTypes = gpxItem.chartTypes;

		chart.setOnChartValueSelectedListener(new OnChartValueSelectedListener() {
			@Override
			public void onValueSelected(Entry e, Highlight h) {
				refreshChart(chart, false, false);
			}

			@Override
			public void onNothingSelected() {

			}
		});

		chart.setOnChartGestureListener(new OnChartGestureListener() {
			boolean hasTranslated;
			float highlightDrawX = -1;

			@Override
			public void onChartGestureStart(MotionEvent me, ChartGesture lastPerformedGesture) {
				hasTranslated = false;
				if (chart.getHighlighted() != null && chart.getHighlighted().length > 0) {
					highlightDrawX = chart.getHighlighted()[0].getDrawX();
				} else {
					highlightDrawX = -1;
				}
				MapActivity mapActivity = getMapActivity();
				if (lastPerformedGesture != ChartGesture.NONE && mapActivity != null
						&& mapActivity.getMapViewTrackingUtilities().isMapLinkedToLocation()) {
					mapActivity.getMapViewTrackingUtilities().setMapLinkedToLocation(false);
				}
			}

			@Override
			public void onChartGestureEnd(MotionEvent me, ChartGesture lastPerformedGesture) {
				GpxDisplayItem gpxItem = getGpxItem();
				if (gpxItem != null) {
					if ((lastPerformedGesture == ChartGesture.DRAG && hasTranslated) ||
							lastPerformedGesture == ChartGesture.X_ZOOM ||
							lastPerformedGesture == ChartGesture.Y_ZOOM ||
							lastPerformedGesture == ChartGesture.PINCH_ZOOM ||
							lastPerformedGesture == ChartGesture.DOUBLE_TAP ||
							lastPerformedGesture == ChartGesture.ROTATE) {

						gpxItem.chartMatrix = new Matrix(chart.getViewPortHandler().getMatrixTouch());
						refreshChart(chart, false, true);
					}
				}
			}

			@Override
			public void onChartLongPressed(MotionEvent me) {
			}

			@Override
			public void onChartDoubleTapped(MotionEvent me) {
			}

			@Override
			public void onChartSingleTapped(MotionEvent me) {
			}

			@Override
			public void onChartFling(MotionEvent me1, MotionEvent me2, float velocityX, float velocityY) {
			}

			@Override
			public void onChartScale(MotionEvent me, float scaleX, float scaleY) {
			}

			@Override
			public void onChartTranslate(MotionEvent me, float dX, float dY) {
				hasTranslated = true;
				if (highlightDrawX != -1) {
					Highlight h = chart.getHighlightByTouchPoint(highlightDrawX, 0f);
					if (h != null) {
						chart.highlightValue(h);
						refreshChart(chart, false, false);
					}
				}
			}
		});

		Context themedContext = UiUtilities.getThemedContext(mapActivity, nightMode);
		boolean useHours = analysis.getTimeSpan() != 0 && analysis.getTimeSpan() / HOUR_IN_MILLIS > 0;

		ElevationChartAppearance appearance = new ElevationChartAppearance();
		appearance.setContext(themedContext);
		GpxMarkerView markerView = new GpxMarkerView(themedContext, analysis.getStartTime(), useHours);
		markerView.setPointTimeFormatter(this::formatPointTime);
		appearance.setMarkerView(markerView);
		ChartUtils.setupElevationChart(chart, appearance);

		chart.getAxisLeft().resetAxisMaximum();
		chart.getAxisRight().resetAxisMaximum();
		List<ILineDataSet> dataSets = new ArrayList<>();
		if (chartTypes != null) {
			boolean withoutGaps = shouldCalculateWithoutGaps(gpxItem);
			for (int i = 0; i < chartTypes.length; i++) {
				GPXDataSetType dataSetType = chartTypes[i];
				GPXDataSetType otherDataSetType = chartTypes.length == 2 ? chartTypes[1 - i] : null;
				boolean useRightAxis = !dataSets.isEmpty();
				OrderedLineDataSet dataSet = ChartUtils.getDataSet(app, chart, analysis,
						dataSetType, otherDataSetType, gpxItem.chartAxisType, withoutGaps, useRightAxis);
				if (dataSet != null) {
					dataSets.add(dataSet);
				}
			}
		}

		Collections.sort(dataSets, (ds1, ds2) -> {
			OrderedLineDataSet dataSet1 = (OrderedLineDataSet) ds1;
			OrderedLineDataSet dataSet2 = (OrderedLineDataSet) ds2;
			return Float.compare(dataSet2.getPriority(), dataSet1.getPriority());
		});
		chart.setData(new LineData(dataSets));
		updateChart(chart);

		View yAxis = parentView.findViewById(R.id.y_axis);
		ImageView yAxisIcon = parentView.findViewById(R.id.y_axis_icon);
		TextView yAxisTitle = parentView.findViewById(R.id.y_axis_title);
		View yAxisArrow = parentView.findViewById(R.id.y_axis_arrow);
		List<GPXDataSetType> availableTypes = getAvailableYTypes(analysis);

		yAxisIcon.setImageDrawable(getImageDrawable(app, chartTypes));
		yAxisTitle.setText(getGpxDataSetsName(app, chartTypes));
		if (!availableTypes.isEmpty()) {
			yAxis.setOnClickListener(v -> ChartModeBottomSheet.showInstance(mapActivity.getSupportFragmentManager(), getGraphModeListener(analysis, gpxItem), true));
			yAxisArrow.setVisibility(View.VISIBLE);
		} else {
			yAxis.setOnClickListener(null);
			yAxis.setBackgroundResource(0);
			yAxisArrow.setVisibility(View.GONE);
		}

		View xAxis = parentView.findViewById(R.id.x_axis);
		ImageView xAxisIcon = parentView.findViewById(R.id.x_axis_icon);
		TextView xAxisTitle = parentView.findViewById(R.id.x_axis_title);
		View xAxisArrow = parentView.findViewById(R.id.x_axis_arrow);
		if (gpxItem.chartAxisType == TIME) {
			xAxisIcon.setImageDrawable(ic.getThemedIcon(R.drawable.ic_action_time));
			xAxisTitle.setText(app.getString(R.string.shared_string_time));
		} else if (gpxItem.chartAxisType == TIME_OF_DAY) {
			xAxisIcon.setImageDrawable(ic.getThemedIcon(R.drawable.ic_action_time_span));
			xAxisTitle.setText(app.getString(R.string.time_of_day));
		} else {
			xAxisIcon.setImageDrawable(ic.getThemedIcon(R.drawable.ic_action_marker_dark));
			xAxisTitle.setText(app.getString(R.string.distance));
		}
		if (analysis.isTimeSpecified()) {
			xAxis.setOnClickListener(v -> ChartModeBottomSheet.showInstance(mapActivity.getSupportFragmentManager(), getGraphModeListener(analysis, gpxItem), false));
			xAxisArrow.setVisibility(View.VISIBLE);
		} else {
			xAxis.setOnClickListener(null);
			xAxis.setBackgroundResource(0);
			xAxisArrow.setVisibility(View.GONE);
		}

		setupStartTimeRow(parentView, nightMode);
		refreshChart(chart, forceFitTrackOnMap, true);
	}

	private GraphModeListener getGraphModeListener(@NonNull GpxTrackAnalysis analysis, @NonNull GpxDisplayItem item){
		return new GraphModeListener() {
			@Override
			public void onGraphModeChanged(@NonNull GPXDataSetAxisType gpxDataSetAxisType, @NonNull List<GPXDataSetType> gpxDataSetTypes) {
				fitTrackOnMapForbidden = true;
				item.chartAxisType = gpxDataSetAxisType;
				item.chartHighlightPos = -1;
				item.chartMatrix = null;
				item.chartTypes = gpxDataSetTypes.toArray(new GPXDataSetType[0]);
				update();
				fitTrackOnMapForbidden = false;
				boolean weatherSelected = gpxDataSetTypes.stream().anyMatch(type -> type.getTypeGroup() == GpxDataSetTypeGroup.WEATHER);
				if (mapActivity != null && !weatherSelected) {
					OsmandSettings settings = mapActivity.getApp().getSettings();
					ChartUtils.saveGeneralXAxis(settings, gpxDataSetAxisType);
					ChartUtils.saveGeneralYAxis(settings, gpxDataSetTypes);
				}
			}

			@Override
			public GpxTrackAnalysis getAnalysis() {
				return analysis;
			}

			@Override
			public GPXDataSetAxisType getSelectedAxisType() {
				return item.chartAxisType;
			}

			@Override
			public List<GPXDataSetType> getSelectedDataSetTypes() {
				return Arrays.asList(item.chartTypes);
			}

			@Nullable
			@Override
			public ChartMapOverlays getMapOverlays() {
				RouteWeather routeWeather = getRouteWeather();
				return routeWeather != null && routeWeather.isAttachedTo(item) ? routeWeather : null;
			}
		};
	}

	private boolean shouldCalculateWithoutGaps(@NonNull GpxDisplayItem gpxItem) {
		if (selectedGpxFile == null || !gpxItem.isGeneralTrack()) {
			return false;
		}
		if (selectedGpxFile.isShowCurrentTrack()) {
			GpxFile gpxFile = selectedGpxFile.getGpxFileToDisplay();
			return !selectedGpxFile.isJoinSegments()
					&& gpxFile != null
					&& (Algorithms.isEmpty(gpxFile.getTracks()) || gpxFile.getTracks().get(0).isGeneralTrack());
		}
		return selectedGpxFile.isJoinSegments();
	}

	@NonNull
	public List<GPXDataSetType> getAvailableYTypes(@NonNull GpxTrackAnalysis analysis) {
		List<GPXDataSetType> availableTypes = getAvailableDefaultYTypes(analysis);

		PluginsHelper.getAvailableGPXDataSetTypes(analysis, availableTypes);

		return availableTypes;
	}

	private void updateChart(LineChart chart) {
		GpxDisplayItem gpxItem = getGpxItem();
		chart.notifyDataSetChanged();
		chart.invalidate();
		if (gpxItem != null) {
			if (gpxItem.chartMatrix != null) {
				chart.getViewPortHandler().refresh(new Matrix(gpxItem.chartMatrix), chart, true);
			}
			if (gpxItem.chartHighlightPos != -1) {
				chart.highlightValue(gpxItem.chartHighlightPos, 0);
			} else if (gpxItem.locationOnMap != null) {
				LineData lineData = chart.getLineData();
				List<ILineDataSet> ds = lineData != null ? lineData.getDataSets() : null;
				if (ds != null && ds.size() > 0) {
					OrderedLineDataSet dataSet = (OrderedLineDataSet) ds.get(0);
					gpxItem.chartHighlightPos = (float) (gpxItem.locationOnMap.getDistance() / dataSet.getDivX());
					chart.highlightValue(gpxItem.chartHighlightPos, 0);
				}
			} else {
				chart.highlightValue(null);
			}
		}
	}

	@Nullable
	private Drawable getImageDrawable(@NonNull OsmandApplication app, @NonNull GPXDataSetType[] types) {
		if (types.length > 0) {
			return app.getUIUtilities().getThemedIcon(types[0].getIconId());
		} else {
			return null;
		}
	}

	@NonNull
	public static String getGpxDataSetsName(@NonNull Context ctx, @NonNull GPXDataSetType[] types) {
		List<String> list = new ArrayList<>();
		for (GPXDataSetType type : types) {
			list.add(type.getName(ctx));
		}
		Collections.sort(list);
		StringBuilder builder = new StringBuilder();
		for (String s : list) {
			if (builder.length() > 0) {
				builder.append("/");
			}
			builder.append(s);
		}
		return builder.toString();
	}

	public enum ChartPointLayer {
		GPX,
		ROUTE,
		MEASUREMENT_TOOL
	}
}
