package net.osmand.plus.mapcontextmenu.other;

import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.osmand.Location;
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.BaseFullScreenFragment;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.helpers.MapDisplayPositionManager;
import net.osmand.plus.helpers.MapDisplayPositionManager.BoundsChangeListener;
import net.osmand.plus.mapcontextmenu.MapContextMenu;
import net.osmand.plus.track.TrackMapSyncStart;
import net.osmand.plus.track.TrackScreenMapSync;
import net.osmand.plus.track.helpers.GpxDisplayItem;
import net.osmand.plus.track.fragments.TrackMenuFragment;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.InsetTarget;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.plus.views.controls.MapHudLayout;
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton;
import net.osmand.plus.views.layers.MapControlsLayer.MapControlsThemeProvider;
import net.osmand.shared.data.KQuadRect;
import net.osmand.shared.gpx.GpxTrackAnalysis;
import net.osmand.util.MapUtils;

import java.util.Collections;
import java.util.List;

public class TrackDetailsMenuFragment extends BaseFullScreenFragment
		implements OsmAndLocationListener, MapControlsThemeProvider {

	public static final String TAG = "TrackDetailsMenuFragment";

	private static final String MAP_SYNC_START_KEY = "map_sync_start";

	private TrackDetailsMenu menu;
	private MapDisplayPositionManager displayPositionManager;
	private View view;
	private View mainView;
	private TrackScreenMapSync mapSync;
	private ChartMapFollower chartMapFollower;
	private final int[] coveredLocation = new int[2];
	private final Rect coveredRect = new Rect();
	private final List<Rect> coveredRects = Collections.singletonList(coveredRect);
	private MapHudLayout mapHudLayout;
	private View syncButtonContainer;
	private BoundsChangeListener boundsChangeListener;

	private boolean locationUpdateStarted;

	@Override
	protected boolean isUsedOnMap() {
		return true;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		MapActivity mapActivity = requireMapActivity();
		menu = mapActivity.getTrackDetailsMenu();
		mapSync = TrackScreenMapSync.attach(this, getMapSyncStart(), this::getMapSyncTarget, this::getMapSyncCoveredRects);
		chartMapFollower = mapSync.chartMapFollower(null);
		menu.setChartMapFollower(chartMapFollower);
		displayPositionManager = mapActivity.getMapViewTrackingUtilities().getMapDisplayPositionManager();
		boundsChangeListener = new BoundsChangeListener(displayPositionManager, false);

		mapActivity.getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			public void handleOnBackPressed() {
				if (menu.isVisible()) {
					menu.hide(true);

					MapContextMenu contextMenu = mapActivity.getContextMenu();
					if (contextMenu.isActive() && contextMenu.getPointDescription() != null
							&& contextMenu.getPointDescription().isGpxPoint()) {
						contextMenu.show();
					} else {
						TrackMenuFragment fragment = mapActivity.getFragmentsHelper().getTrackMenuFragment();
						if (fragment != null) {
							fragment.show();
						} else {
							mapActivity.launchPrevActivityIntent();
						}
					}
				}
			}
		});
	}

	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
	                         Bundle savedInstanceState) {
		updateNightMode();
		MapActivity mapActivity = requireMapActivity();
		view = inflate(R.layout.track_details, container, false);
		if (!AndroidUiHelper.isOrientationPortrait(mapActivity)) {
			AndroidUtils.addStatusBarPadding21v(mapActivity, view);
		}
		if (menu == null || menu.getGpxItem() == null) {
			return view;
		}

		mainView = view.findViewById(R.id.main_view);

		TextView topBarTitle = mainView.findViewById(R.id.top_bar_title);
		if (topBarTitle != null) {
			if (menu.getGpxItem().group != null) {
				topBarTitle.setText(menu.getGpxItem().group.getGpxName());
			} else {
				topBarTitle.setText(R.string.rendering_category_details);
			}
		}

		ImageButton backButton = mainView.findViewById(R.id.top_bar_back_button);
		ImageButton closeButton = mainView.findViewById(R.id.top_bar_close_button);
		if (backButton != null) {
			backButton.setOnClickListener(v -> {
				FragmentActivity activity = getActivity();
				if (activity != null) {
					activity.onBackPressed();
				}
			});
		}
		if (closeButton != null) {
			closeButton.setOnClickListener(v -> menu.hide(false));
		}

		if (view.findViewById(R.id.map_center_on_track) == null) {
			mapHudLayout = mapActivity.findViewById(R.id.map_hud_layout);
			syncButtonContainer = inflate(R.layout.track_map_sync_button, mapHudLayout, false);
			TrackMapSyncButton syncButton = syncButtonContainer.findViewById(R.id.map_center_on_track);
			mapSync.setButton(syncButton, null);
		}
		updateInfo(false);

		ViewTreeObserver vto = mainView.getViewTreeObserver();
		vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {

			@Override
			public void onGlobalLayout() {
				ViewTreeObserver obs = mainView.getViewTreeObserver();
				obs.removeOnGlobalLayoutListener(this);
				if (getMapActivity() != null) {
					updateInfo(false);
				}
			}
		});

		return view;
	}

	@Override
	public InsetTargetsCollection getInsetTargets() {
		InsetTargetsCollection collection = super.getInsetTargets();
		collection.replace(InsetTarget.createRootInset().portraitSides().build());
		collection.replace(InsetTarget.createLeftSideContainer(true, view).build());
		collection.replace(InsetTarget.createHorizontalLandscape(true,  R.id.top_bar_layout, R.id.chart_content).build());
		collection.replace(InsetTarget.createBottomContainer(R.id.chart_container).build());
		return collection;
	}

	@Override
	public void onResume() {
		super.onResume();
		if (menu == null || menu.getGpxItem() == null) {
			dismiss(false);
		} else {
			menu.onShow();
		}
		startLocationUpdate();
		updateBoundsChangeListener(true);
		if (mapHudLayout != null && syncButtonContainer != null) {
			mapHudLayout.addWidget(syncButtonContainer);
		}
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			mapActivity.getMapLayers().getMapControlsLayer().addThemeInfoProviderTag(TAG);
		}
	}

	@Override
	public void onPause() {
		super.onPause();
		stopLocationUpdate();
		updateBoundsChangeListener(false);
		if (mapHudLayout != null && syncButtonContainer != null) {
			mapHudLayout.removeWidget(syncButtonContainer);
		}
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			mapActivity.getMapLayers().getMapControlsLayer().removeThemeInfoProviderTag(TAG);
		}
	}

	@Override
	public boolean isNightModeForMapControls() {
		return nightMode;
	}

	@NonNull
	private TrackMapSyncStart getMapSyncStart() {
		Bundle args = getArguments();
		String start = args != null ? args.getString(MAP_SYNC_START_KEY) : null;
		return start != null ? TrackMapSyncStart.valueOf(start) : TrackMapSyncStart.CONTINUE;
	}

	@Nullable
	private KQuadRect getMapSyncTarget() {
		GpxDisplayItem gpxItem = menu != null ? menu.getGpxItem() : null;
		GpxTrackAnalysis analysis = gpxItem != null ? gpxItem.analysis : null;
		if (analysis != null && analysis.isBoundsCalculated()) {
			return new KQuadRect(analysis.getLeft(), analysis.getTop(), analysis.getRight(), analysis.getBottom());
		}
		return null;
	}

	@NonNull
	private List<Rect> getMapSyncCoveredRects() {
		View view = getView();
		if (view == null) {
			return Collections.emptyList();
		}
		if (view.getVisibility() == View.GONE) {
			coveredRect.setEmpty();
		} else {
			view.getLocationOnScreen(coveredLocation);
			coveredRect.set(coveredLocation[0], coveredLocation[1],
					coveredLocation[0] + view.getWidth(), coveredLocation[1] + view.getHeight());
		}
		return coveredRects;
	}

	private void updateBoundsChangeListener(boolean listen) {
		if (mainView != null) {
			if (listen) {
				mainView.addOnLayoutChangeListener(boundsChangeListener);
			} else {
				mainView.removeOnLayoutChangeListener(boundsChangeListener);
			}
		}
		displayPositionManager.updateMapDisplayPosition();
	}

	private void startLocationUpdate() {
		if (!locationUpdateStarted) {
			locationUpdateStarted = true;
			app.getLocationProvider().addLocationListener(this);
		}
	}

	private void stopLocationUpdate() {
		if (locationUpdateStarted) {
			locationUpdateStarted = false;
			app.getLocationProvider().removeLocationListener(this);
		}
	}

	@Override
	public void updateLocation(Location location) {
		if (location != null && !MapUtils.areLatLonEqual(menu.getMyLocation(), location)) {
			MapActivity mapActivity = getMapActivity();
			if (mapActivity != null && mapActivity.getMapViewTrackingUtilities().isMapLinkedToLocation()) {
				mapActivity.getApp().runInUIThread(() -> menu.updateMyLocation(mainView, location));
			}
		}
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		if (menu != null) {
			menu.removeChartMapFollower(chartMapFollower);
		}
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		mapHudLayout = null;
		syncButtonContainer = null;
		if (menu != null) {
			menu.onDismiss();
		}
	}

	@Override
	public int getStatusBarColorId() {
		return R.color.status_bar_transparent_gradient;
	}

	public int getHeight() {
		if (mainView != null) {
			return mainView.getHeight();
		} else {
			return 0;
		}
	}

	public int getWidth() {
		if (mainView != null) {
			return mainView.getWidth();
		} else {
			return 0;
		}
	}

	public void updateInfo() {
		updateInfo(true);
	}

	public void updateInfo(boolean forceFitTrackOnMap) {
		menu.updateInfo(mainView, forceFitTrackOnMap);
		applyDayNightMode();
	}

	public void dismiss(boolean backPressed) {
		callMapActivity(mapActivity -> {
			if (!backPressed) {
				MapActivity.clearPrevActivityIntent();
			}
			try {
				mapActivity.getSupportFragmentManager().popBackStackImmediate(TAG, FragmentManager.POP_BACK_STACK_INCLUSIVE);
				mapActivity.getMapRouteInfoMenu().onDismiss(this, 0, null, backPressed);
			} catch (Exception e) {
				// ignore
			}
		});
	}

	public void applyDayNightMode() {
		MapActivity ctx = getMapActivity();
		if (ctx != null) {
			boolean portraitMode = AndroidUiHelper.isOrientationPortrait(ctx);
			boolean landscapeLayout = !portraitMode;
			if (!landscapeLayout) {
				AndroidUtils.setBackground(ctx, mainView, nightMode, R.drawable.bg_bottom_menu_light, R.drawable.bg_bottom_menu_dark);
			} else {
				TypedValue typedValueAttr = new TypedValue();
				int bgAttrId = AndroidUtils.isLayoutRtl(ctx) ? R.attr.right_menu_view_bg : R.attr.left_menu_view_bg;
				ctx.getTheme().resolveAttribute(bgAttrId, typedValueAttr, true);
				mainView.setBackgroundResource(typedValueAttr.resourceId);
			}

			AndroidUtils.setTextPrimaryColor(ctx, mainView.findViewById(R.id.y_axis_title), nightMode);
			AndroidUtils.setTextPrimaryColor(ctx, mainView.findViewById(R.id.x_axis_title), nightMode);

			ImageView yAxisArrow = mainView.findViewById(R.id.y_axis_arrow);
			ImageView xAxisArrow = mainView.findViewById(R.id.x_axis_arrow);
			yAxisArrow.setImageDrawable(getContentIcon(R.drawable.ic_action_arrow_drop_down));
			xAxisArrow.setImageDrawable(getContentIcon(R.drawable.ic_action_arrow_drop_down));

			ImageButton backButton = mainView.findViewById(R.id.top_bar_back_button);
			if (backButton != null) {
				Drawable icBack = getIcon(AndroidUtils.getNavigationIconResId(ctx), R.color.card_and_list_background_light);
				backButton.setImageDrawable(icBack);
			}
		}
	}

	public static boolean showInstance(@NonNull MapActivity mapActivity, @NonNull TrackMapSyncStart start) {
		FragmentManager manager = mapActivity.getSupportFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			boolean portrait = AndroidUiHelper.isOrientationPortrait(mapActivity);
			TrackDetailsMenuFragment fragment = new TrackDetailsMenuFragment();
			Bundle args = new Bundle();
			args.putString(MAP_SYNC_START_KEY, start.name());
			fragment.setArguments(args);
			manager.beginTransaction()
					.add(portrait ? R.id.bottomFragmentContainer : R.id.routeMenuContainer, fragment, TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss();
			return true;
		}
		return false;
	}

	@Override
	public String getAnalyticsScreen() {
		return "track_details_menu";
	}
}