package net.osmand.plus.notifications;

import static net.osmand.plus.NavigationService.DEEP_LINK_ACTION_OPEN_ROOT_SCREEN;
import static net.osmand.plus.NavigationService.USED_BY_NAVIGATION;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.notification.CarAppExtender;
import androidx.car.app.notification.CarPendingIntent;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationCompat.BigTextStyle;
import androidx.core.app.NotificationCompat.Builder;

import net.osmand.Location;
import net.osmand.data.TransportStop;
import net.osmand.plus.NavigationService;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.auto.NavigationCarAppService;
import net.osmand.plus.auto.NavigationSession;
import net.osmand.plus.helpers.TargetPoint;
import net.osmand.plus.routing.RouteCalculationResult;
import net.osmand.plus.routing.NextDirectionInfo;
import net.osmand.plus.routing.RouteDirectionInfo;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.routing.TransportRouteProgress;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.transport.TransportStopRoute;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.OsmAndFormatterParams;
import net.osmand.plus.views.mapwidgets.TurnDrawable;
import net.osmand.router.TransportRoutePlanner.TransportRouteResultSegment;
import net.osmand.router.TurnType;
import net.osmand.util.Algorithms;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

public class NavigationNotification extends OsmandNotification {

	public static final String OSMAND_PAUSE_NAVIGATION_SERVICE_ACTION = "OSMAND_PAUSE_NAVIGATION_SERVICE_ACTION";
	public static final String OSMAND_RESUME_NAVIGATION_SERVICE_ACTION = "OSMAND_RESUME_NAVIGATION_SERVICE_ACTION";
	public static final String OSMAND_STOP_NAVIGATION_SERVICE_ACTION = "OSMAND_STOP_NAVIGATION_SERVICE_ACTION";
	public static final String GROUP_NAME = "NAVIGATION";

	private boolean leftSide;
	private Bitmap turnBitmap;
	private TurnDrawable turnDrawable;

	public NavigationNotification(OsmandApplication app) {
		super(app, GROUP_NAME);
	}

	@SuppressLint("UnspecifiedRegisterReceiverFlag")
	@Override
	public void init() {
		leftSide = app.getSettings().DRIVING_REGION.get().leftHandDriving;
		BroadcastReceiver pauseReceiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				app.getRoutingHelper().pauseNavigation();
			}
		};
		AndroidUtils.registerBroadcastReceiver(app, OSMAND_PAUSE_NAVIGATION_SERVICE_ACTION, pauseReceiver, true);

		BroadcastReceiver resumeReceiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				app.getRoutingHelper().resumeNavigation();
			}
		};
		AndroidUtils.registerBroadcastReceiver(app, OSMAND_RESUME_NAVIGATION_SERVICE_ACTION, resumeReceiver, true);

		BroadcastReceiver stopReceiver = new BroadcastReceiver() {
			@Override
			public void onReceive(Context context, Intent intent) {
				app.stopNavigation();
			}
		};
		AndroidUtils.registerBroadcastReceiver(app, OSMAND_STOP_NAVIGATION_SERVICE_ACTION, stopReceiver, true);
	}

	@Override
	public NotificationType getType() {
		return NotificationType.NAVIGATION;
	}

	@Override
	public int getPriority() {
		return NotificationCompat.PRIORITY_HIGH;
	}

	@Override
	public boolean isActive() {
		RoutingHelper routingHelper = app.getRoutingHelper();
		return routingHelper.isFollowingMode()
				|| (routingHelper.isRoutePlanningMode() && routingHelper.isPauseNavigation());
	}

	@Override
	public boolean isUsedByService(@Nullable Service service) {
		NavigationService navService = service instanceof NavigationService
				? (NavigationService) service : app.getNavigationService();
		return navService != null && (navService.getUsedBy() & USED_BY_NAVIGATION) != 0;
	}

	@Override
	public Intent getContentIntent() {
		return new Intent(app, MapActivity.class);
	}

	@Override
	public Builder buildNotification(@Nullable Service service, boolean wearable) {
		if (!isEnabled(service)) {
			return null;
		}
		String notificationTitle;
		StringBuilder notificationText = new StringBuilder();
		color = 0;
		icon = R.drawable.ic_notification_start_navigation;
		Bitmap turnBitmap = null;
		ongoing = true;
		RoutingHelper routingHelper = app.getRoutingHelper();
		if (isUsedByService(service)) {
			color = app.getColor(R.color.osmand_orange);

			String distanceStr = OsmAndFormatter.getFormattedDistance(routingHelper.getLeftDistance(), app,
					OsmAndFormatterParams.USE_LOWER_BOUNDS);
			String timeStr = OsmAndFormatter.getFormattedDuration(routingHelper.getLeftTime(), app);
			String etaStr = SimpleDateFormat.getTimeInstance(DateFormat.SHORT)
					.format(new Date(System.currentTimeMillis() + routingHelper.getLeftTime() * 1000L));
			String speedStr = null;
			Location location = getLastKnownLocation();
			if (location != null && location.hasSpeed()) {
				speedStr = OsmAndFormatter.getFormattedSpeed(location.getSpeed(), app);
			}

			TurnType turnType = null;
			boolean deviatedFromRoute;
			int turnImminent = 0;
			int nextTurnDistance = 0;
			int nextNextTurnDistance = 0;
			RouteDirectionInfo ri = null;
			TransportRouteProgress transportProgress = routingHelper.isPublicTransportMode()
					? routingHelper.getTransportRoutingHelper().getRouteProgress() : null;
			if (transportProgress != null) {
				notificationTitle = getTransportTitle(transportProgress);
				notificationText.append(getTransportText(transportProgress));
			} else if (routingHelper.isRouteCalculated() && routingHelper.isFollowingMode()) {
				deviatedFromRoute = routingHelper.isDeviatedFromRoute();

				if (deviatedFromRoute) {
					turnType = TurnType.valueOf(TurnType.OFFR, leftSide);
					nextTurnDistance = (int) routingHelper.getRouteDeviation();
				} else {
					NextDirectionInfo calc1 = new NextDirectionInfo();
					NextDirectionInfo r = routingHelper.getNextRouteDirectionInfo(calc1, true);
					if (r != null && r.distanceTo > 0 && r.directionInfo != null) {
						ri = r.directionInfo;
						turnType = r.directionInfo.getTurnType();
						nextTurnDistance = r.distanceTo;
						turnImminent = r.imminent;
						NextDirectionInfo next = routingHelper.getNextRouteDirectionInfoAfter(r, calc1, true);
						nextNextTurnDistance = next.distanceTo;
					}
				}

				if (turnType != null) {
					turnBitmap = getTurnBitmap(turnType, turnImminent, deviatedFromRoute);
				}

				notificationTitle = OsmAndFormatter.getFormattedDistance(nextTurnDistance, app, OsmAndFormatterParams.USE_LOWER_BOUNDS)
						+ (turnType != null ? " • " + RouteCalculationResult.toString(turnType, app, true) : "");
				if (ri != null && !Algorithms.isEmpty(ri.getDescriptionRoutePart(app))) {
					notificationText.append(ri.getDescriptionRoutePart(app));
					if (nextNextTurnDistance > 0) {
						notificationText.append(" ").append(OsmAndFormatter.getFormattedDistance(nextNextTurnDistance, app,
								OsmAndFormatterParams.USE_LOWER_BOUNDS));
					}
					notificationText.append("\n");
				}

				int distanceToNextIntermediate = routingHelper.getLeftDistanceNextIntermediate();
				if (distanceToNextIntermediate > 0) {
					int nextIntermediateIndex = routingHelper.getRoute().getNextIntermediate();
					List<TargetPoint> intermediatePoints = app.getTargetPointsHelper().getIntermediatePoints();
					if (nextIntermediateIndex < intermediatePoints.size()) {
						TargetPoint nextIntermediate = intermediatePoints.get(nextIntermediateIndex);
						notificationText.append(OsmAndFormatter.getFormattedDistance(distanceToNextIntermediate, app,
										OsmAndFormatterParams.USE_LOWER_BOUNDS))
								.append(" • ")
								.append(nextIntermediate.getOnlyName());
						notificationText.append("\n");
					}
				}
				notificationText.append(distanceStr)
						.append(" • ").append(timeStr)
						.append(" • ").append(etaStr);
				if (speedStr != null) {
					notificationText.append(" • ").append(speedStr);
				}
			} else {
				notificationTitle = app.getString(R.string.shared_string_navigation);
				String error = routingHelper.getLastRouteCalcErrorShort();
				if (Algorithms.isEmpty(error)) {
					notificationText.append(app.getString(R.string.route_calculation)).append("...");
				} else {
					notificationText.append(error);
				}
			}
		} else if (routingHelper.isRoutePlanningMode() && routingHelper.isPauseNavigation()) {
			ongoing = false;
			notificationTitle = app.getString(R.string.shared_string_navigation);
			notificationText.append(app.getString(R.string.shared_string_paused));
		} else {
			return null;
		}

		Builder notificationBuilder = createBuilder(wearable)
				.setContentTitle(notificationTitle)
				.setCategory(NotificationCompat.CATEGORY_NAVIGATION)
				.setStyle(new BigTextStyle().bigText(notificationText))
				.setLargeIcon(turnBitmap);

		NavigationSession carNavigationSession = app.getCarNavigationSession();
		if (carNavigationSession != null) {
			Intent intent = new Intent(Intent.ACTION_VIEW)
					.setComponent(new ComponentName(app, NavigationCarAppService.class))
					.setData(NavigationCarAppService.createDeepLinkUri(DEEP_LINK_ACTION_OPEN_ROOT_SCREEN));
			notificationBuilder.extend(
					new CarAppExtender.Builder()
							//.setImportance(NotificationManagerCompat.IMPORTANCE_HIGH)
							.setContentIntent(CarPendingIntent.getCarApp(app, intent.filterHashCode(), intent, 0))
							.build());
		}

		Intent stopIntent = new Intent(OSMAND_STOP_NAVIGATION_SERVICE_ACTION);
		PendingIntent stopPendingIntent = PendingIntent.getBroadcast(app, 0, stopIntent,
				PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
		notificationBuilder.addAction(R.drawable.ic_notification_remove,
				app.getString(R.string.shared_string_control_stop), stopPendingIntent);

		if (routingHelper.isRouteCalculated() && routingHelper.isFollowingMode()) {
			Intent pauseIntent = new Intent(OSMAND_PAUSE_NAVIGATION_SERVICE_ACTION);
			PendingIntent pausePendingIntent = PendingIntent.getBroadcast(app, 0, pauseIntent,
					PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
			notificationBuilder.addAction(R.drawable.ic_notification_pause,
					app.getString(R.string.shared_string_pause), pausePendingIntent);
		} else if (routingHelper.isRouteCalculated() && routingHelper.isPauseNavigation()) {
			Intent resumeIntent = new Intent(OSMAND_RESUME_NAVIGATION_SERVICE_ACTION);
			PendingIntent resumePendingIntent = PendingIntent.getBroadcast(app, 0, resumeIntent,
					PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
			notificationBuilder.addAction(R.drawable.ic_notification_play,
					app.getString(R.string.shared_string_resume), resumePendingIntent);
		}

		return notificationBuilder;
	}

	@NonNull
	private String getTransportTitle(@NonNull TransportRouteProgress progress) {
		if (progress.isAwayFromRoute()) {
			return app.getString(R.string.away_from_transport_route);
		}
		TransportStop nextStop = progress.getNextStop();
		if (nextStop == null) {
			return app.getString(R.string.transport_walk_to_destination);
		}
		if (!progress.isRiding()) {
			return app.getString(R.string.transport_walk_to, getStopName(nextStop));
		}
		int stops = progress.getStopsToGo();
		String action = stops == 1 ? app.getString(R.string.transport_exit_at_next_stop)
				: app.getResources().getQuantityString(R.plurals.transport_stops_to_go, stops, stops);
		TransportStop exit = getTransportSegment(progress).getEnd();
		return app.getString(R.string.ltr_or_rtl_combine_via_bold_point, action, getStopName(exit));
	}

	@NonNull
	private String getTransportText(@NonNull TransportRouteProgress progress) {
		if (progress.isAwayFromRoute() || progress.getNextStop() == null) {
			return getDestinationName();
		}
		TransportRouteResultSegment segment = getTransportSegment(progress);
		if (!progress.isRiding()) {
			int stops = segment.getTravelStops().size() - 1;
			return app.getString(R.string.ltr_or_rtl_combine_via_bold_point, getTransportName(segment),
					stops + " " + app.getString(R.string.transport_stops));
		}
		List<TransportRouteResultSegment> segments = progress.getRoute().getSegments();
		int nextIndex = progress.getSegmentIndex() + 1;
		return progress.getStopsToGo() == 1 && nextIndex < segments.size()
				? app.getString(R.string.transport_then, getTransportName(segments.get(nextIndex)))
				: getTransportName(segment);
	}

	@NonNull
	private TransportRouteResultSegment getTransportSegment(@NonNull TransportRouteProgress progress) {
		return progress.getRoute().getSegments().get(progress.getSegmentIndex());
	}

	@NonNull
	private String getTransportName(@NonNull TransportRouteResultSegment segment) {
		String type = app.getString(TransportStopRoute.getTransportStopRoute(segment.route, segment.getStart()).getTypeStrRes());
		return type + " " + segment.route.getAdjustedRouteRef(false);
	}

	@NonNull
	private String getStopName(@NonNull TransportStop stop) {
		OsmandSettings settings = app.getSettings();
		return stop.getName(settings.MAP_PREFERRED_LOCALE.get(), settings.MAP_TRANSLITERATE_NAMES.get());
	}

	@NonNull
	private String getDestinationName() {
		TargetPoint destination = app.getTargetPointsHelper().getPointToNavigate();
		String name = destination != null ? destination.getOnlyName() : null;
		return Algorithms.isEmpty(name) ? app.getString(R.string.route_descr_destination) : name;
	}

	@Override
	public void setupNotification(Notification notification) {
		int smallIconViewId = app.getResources().getIdentifier("right_icon", "id", android.R.class.getPackage().getName());
		if (smallIconViewId != 0) {
			if (notification.contentView != null)
				notification.contentView.setViewVisibility(smallIconViewId, View.INVISIBLE);

			if (notification.headsUpContentView != null)
				notification.headsUpContentView.setViewVisibility(smallIconViewId, View.INVISIBLE);

			if (notification.bigContentView != null)
				notification.bigContentView.setViewVisibility(smallIconViewId, View.INVISIBLE);
		}
	}

	private Location getLastKnownLocation() {
		return app.getLocationProvider().getLastKnownLocation();
	}

	@NonNull
	private Bitmap getTurnBitmap(@NonNull TurnType turnType, int turnImminent, boolean deviatedFromRoute) {
		int width = (int) app.getResources().getDimension(android.R.dimen.notification_large_icon_width);
		int height = (int) app.getResources().getDimension(android.R.dimen.notification_large_icon_height);

		if (turnDrawable == null) {
			turnDrawable = new TurnDrawable(app, false);
		}
		if (turnBitmap == null || turnBitmap.isRecycled() || turnBitmap.getWidth() != width || turnBitmap.getHeight() != height) {
			turnBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
		}
		turnDrawable.setBounds(0, 0, width, height);
		turnDrawable.setTurnType(turnType);
		turnDrawable.setTurnImminent(turnImminent, deviatedFromRoute);
		turnDrawable.updateColors(!app.getSettings().isLightSystemTheme());

		Canvas canvas = new Canvas(turnBitmap);
		canvas.drawColor(0, PorterDuff.Mode.CLEAR);
		turnDrawable.draw(canvas);

		return turnBitmap;
	}

	@Override
	public int getOsmandNotificationId() {
		return NAVIGATION_NOTIFICATION_SERVICE_ID;
	}

	@Override
	public int getOsmandWearableNotificationId() {
		return WEAR_NAVIGATION_NOTIFICATION_SERVICE_ID;
	}
}
