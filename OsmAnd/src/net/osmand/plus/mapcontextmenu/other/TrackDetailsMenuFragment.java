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
import net.osmand.plus.helpers.MapDisplayPositionManager.ICoveredScreenRectProvider;
import net.osmand.plus.mapcontextmenu.MapContextMenu;
import net.osmand.plus.track.TrackMapSyncButton;
import net.osmand.plus.track.fragments.TrackMenuFragment;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.InsetTarget;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.plus.views.OsmandMapTileView.ViewportListener;
import net.osmand.plus.views.controls.MapHudLayout;
import net.osmand.util.MapUtils;

import java.util.Collections;
import java.util.List;

public class TrackDetailsMenuFragment extends BaseFullScreenFragment
		implements OsmAndLocationListener, ICoveredScreenRectProvider, ViewportListener {

	public static final String TAG = "TrackDetailsMenuFragment";

	private TrackDetailsMenu menu;
	private MapDisplayPositionManager displayPositionManager;
	private View view;
	private View mainView;
	private BoundsChangeListener boundsChangeListener;
	private View syncButtonContainer;
	private TrackMapSyncButton syncButton;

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

		MapContextMenu contextMenu = mapActivity.getContextMenu();
		boolean forceFitTrackOnMap;
		if (contextMenu.isActive()) {
			forceFitTrackOnMap = !(contextMenu.getPointDescription() != null && contextMenu.getPointDescription().isGpxPoint());
		} else {
			forceFitTrackOnMap = true;
		}
		if (!forceFitTrackOnMap && savedInstanceState == null) {
			app.getMapViewTrackingUtilities().setTrackMapInSync(false);
		}
		syncButtonContainer = inflate(R.layout.track_map_sync_button, getMapHudLayout(), false);
		syncButton = syncButtonContainer.findViewById(R.id.map_center_on_track);
		syncButton.setFitTrack(() -> updateInfo(true));
		updateInfo(forceFitTrackOnMap);

		ViewTreeObserver vto = mainView.getViewTreeObserver();
		vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {

			@Override
			public void onGlobalLayout() {
				ViewTreeObserver obs = mainView.getViewTreeObserver();
				obs.removeOnGlobalLayoutListener(this);
				if (getMapActivity() != null) {
					updateInfo(forceFitTrackOnMap);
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
		app.getOsmandMap().getMapView().addViewportListener(this);
		MapHudLayout mapHudLayout = getMapHudLayout();
		if (mapHudLayout != null && syncButtonContainer != null) {
			requireMapActivity().getMapLayers().getMapControlsLayer().addCustomizedDefaultMapButton(syncButton);
			mapHudLayout.addWidget(syncButtonContainer);
			if (!AndroidUiHelper.isOrientationPortrait(requireMapActivity())) {
				view.post(() -> updateMapHudVisibleArea(mapHudLayout));
			}
		}
	}

	@Override
	public void onPause() {
		super.onPause();
		stopLocationUpdate();
		updateBoundsChangeListener(false);
		app.getOsmandMap().getMapView().removeViewportListener(this);
		MapHudLayout mapHudLayout = getMapHudLayout();
		if (mapHudLayout != null && syncButtonContainer != null) {
			mapHudLayout.removeWidget(syncButtonContainer);
			requireMapActivity().getMapLayers().getMapControlsLayer().removeCustomMapButtons(Collections.singletonList(syncButton));
			mapHudLayout.clearExternalVisibleArea();
		}
	}

	/**
	 * In landscape the chart is a panel beside the map: the map controls, the sync button among them, have to be
	 * laid out on the map part beside it, not under it.
	 */
	private void updateMapHudVisibleArea(@NonNull MapHudLayout mapHudLayout) {
		if (isResumed()) {
			Rect visibleArea = AndroidUtils.getViewBoundOnScreen(mapHudLayout);
			Rect panel = AndroidUtils.getViewBoundOnScreen(view);
			if (panel.centerX() < visibleArea.centerX()) {
				visibleArea.left = panel.right;
			} else {
				visibleArea.right = panel.left;
			}
			mapHudLayout.setExternalVisibleArea(visibleArea);
		}
	}

	/**
	 * After a rotation the map gets its new size only after this screen has fitted the track: in sync, fit it again.
	 */
	@Override
	public void onViewportChanged() {
		// a size change of the Android Auto map is not a turn of this screen
		if (mainView != null && app.getMapViewTrackingUtilities().isTrackMapInSync()
				&& !app.getOsmandMap().getMapView().isCarView()) {
			mainView.post(() -> {
				if (isResumed() && app.getMapViewTrackingUtilities().isTrackMapInSync()) {
					updateInfo(true);
				}
			});
		}
	}

	@Nullable
	private MapHudLayout getMapHudLayout() {
		MapActivity mapActivity = getMapActivity();
		return mapActivity != null ? mapActivity.findViewById(R.id.map_hud_layout) : null;
	}

	private void updateBoundsChangeListener(boolean listen) {
		displayPositionManager.updateCoveredScreenRectProvider(this, listen);
		if (mainView != null) {
			if (listen) {
				mainView.addOnLayoutChangeListener(boundsChangeListener);
			} else {
				mainView.removeOnLayoutChangeListener(boundsChangeListener);
			}
		}
		displayPositionManager.updateMapDisplayPosition();
	}

	@NonNull
	@Override
	public List<Rect> getCoveredScreenRects() {
		View view = getView();
		Rect rect = view == null ? null : AndroidUtils.getViewBoundOnScreen(view);
		return rect != null ? Collections.singletonList(rect) : Collections.emptyList();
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
	public void onDestroyView() {
		super.onDestroyView();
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

	public static boolean showInstance(@NonNull MapActivity mapActivity) {
		FragmentManager manager = mapActivity.getSupportFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			boolean portrait = AndroidUiHelper.isOrientationPortrait(mapActivity);
			TrackDetailsMenuFragment fragment = new TrackDetailsMenuFragment();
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