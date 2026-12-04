package net.osmand.plus.base;

import static net.osmand.aidlapi.OsmAndCustomizationConstants.BACK_TO_LOC_HUD_ID;
import static net.osmand.aidlapi.OsmAndCustomizationConstants.ZOOM_IN_HUD_ID;
import static net.osmand.aidlapi.OsmAndCustomizationConstants.ZOOM_OUT_HUD_ID;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.LockableScrollView;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.ContextMenuFragment.ContextMenuFragmentListener;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.helpers.MapDisplayPositionManager;
import net.osmand.plus.helpers.MapDisplayPositionManager.ICoveredScreenRectProvider;
import net.osmand.plus.track.TrackMapSync;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.MapLayers;
import net.osmand.plus.views.controls.maphudbuttons.MapButton;
import net.osmand.plus.views.controls.maphudbuttons.TrackMapSyncButton;
import net.osmand.plus.views.layers.MapControlsLayer;
import net.osmand.plus.views.layers.MapInfoLayer;
import net.osmand.plus.views.mapwidgets.widgets.RulerWidget;
import net.osmand.shared.data.KQuadRect;
import net.osmand.shared.gpx.GpxFile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public abstract class ContextMenuScrollFragment extends ContextMenuFragment implements ContextMenuFragmentListener,
		ICoveredScreenRectProvider {

	public static final String TAG = ContextMenuScrollFragment.class.getSimpleName();

	protected static final String ZOOM_IN_BUTTON_ID = ZOOM_IN_HUD_ID + TAG;
	protected static final String ZOOM_OUT_BUTTON_ID = ZOOM_OUT_HUD_ID + TAG;
	protected static final String BACK_TO_LOC_BUTTON_ID = BACK_TO_LOC_HUD_ID + TAG;

	@Nullable
	private View mapBottomHudButtons;

	@Nullable
	private RulerWidget rulerWidget;
	private List<MapButton> mapButtons = new ArrayList<>();

	@Nullable
	protected TrackMapSync mapSync;
	private boolean fitOnFirstLayout;
	protected MapDisplayPositionManager mapDisplayPositionManager;
	private int menuPosY;

	public float getMiddleStateKoef() {
		return 0.5f;
	}

	public boolean isShowMapBottomHudButtons() {
		return true;
	}

	@Override
	public int getSupportedMenuStatesPortrait() {
		return MenuState.HEADER_ONLY | MenuState.HALF_SCREEN;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		mapDisplayPositionManager = app.getMapViewTrackingUtilities().getMapDisplayPositionManager();
	}

	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
		View view = super.onCreateView(inflater, container, savedInstanceState);
		if (view != null) {
			setListener(this);

			View bottomScrollView = getBottomScrollView();
			if (bottomScrollView instanceof LockableScrollView) {
				((LockableScrollView) bottomScrollView).setScrollingEnabled(true);
			}

			mapBottomHudButtons = view.findViewById(R.id.map_controls_container);
			if (mapBottomHudButtons != null) {
				if (isShowMapBottomHudButtons()) {
					setupControlButtons(mapBottomHudButtons);
				} else {
					AndroidUiHelper.updateVisibility(mapBottomHudButtons, false);
				}
			}
		}
		return view;
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		if (usesSharedMapSync()) {
			fitOnFirstLayout = true;
		}
	}

	@Override
	public void onResume() {
		super.onResume();
		if (usesSharedMapSync()) {
			mapDisplayPositionManager.registerCoveredScreenRectProvider(this);
			mapDisplayPositionManager.updateMapDisplayPosition(true);
		}
	}

	@Override
	public void onPause() {
		super.onPause();
		if (usesSharedMapSync()) {
			mapDisplayPositionManager.unregisterCoveredScreenRectProvider(this);
			mapDisplayPositionManager.updateMapDisplayPosition(true);
		}
	}

	@Override
	protected void updateMainViewLayout(int posY) {
		super.updateMainViewLayout(posY);
		if (usesSharedMapSync()) {
			menuPosY = posY;
			if (posY == getViewY()) {
				mapDisplayPositionManager.updateMapDisplayPosition(true);
			}
		}
	}

	@NonNull
	@Override
	public List<Rect> getCoveredScreenRects() {
		View mainView = getMainView();
		if (isHidden() || mainView == null) {
			return Collections.emptyList();
		}
		List<Rect> rects = new ArrayList<>();
		addCoveredScreenRects(rects);
		Rect menuRect = AndroidUtils.getViewBoundOnScreen(mainView);
		if (isPortrait()) {
			menuRect.offset(0, menuPosY - getViewY());
		}
		rects.add(menuRect);
		return rects;
	}

	protected void addCoveredScreenRects(@NonNull List<Rect> rects) {
	}

	@Override
	public void onContextMenuYPosChanged(@NonNull ContextMenuFragment fragment, int y, boolean needMapAdjust, boolean animated) {
		updateMapControlsPos(fragment, y, animated);
	}

	@Override
	public void onContextMenuStateChanged(@NonNull ContextMenuFragment fragment, int menuState, int previousMenuState) {
		updateMapControlsVisibility(menuState);
		if (usesSharedMapSync() && fitOnFirstLayout) {
			fitOnFirstLayout = false;
			if (isMapSyncActive()) {
				fitSyncedTrack(getMenuStatePosY(menuState));
			}
		}
	}

	@Override
	public void onContextMenuDismiss(@NonNull ContextMenuFragment fragment) {

	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		if (mapSync != null) {
			mapSync.detach();
		}

		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			MapLayers mapLayers = mapActivity.getMapLayers();

			MapControlsLayer mapControlsLayer = mapLayers.getMapControlsLayer();
			mapControlsLayer.removeCustomMapButtons(mapButtons);
			mapButtons = new ArrayList<>();

			if (rulerWidget != null) {
				MapInfoLayer mapInfoLayer = mapLayers.getMapInfoLayer();
				mapInfoLayer.removeRulerWidgets(Collections.singletonList(rulerWidget));
			}
		}
	}

	@Nullable
	protected View getMapBottomHudButtons() {
		return mapBottomHudButtons;
	}

	protected void setupControlButtons(@NonNull View view) {
		MapActivity activity = requireMapActivity();
		MapLayers mapLayers = activity.getMapLayers();
		if (!isPortrait() && hasMapControlsBesideMenuInLandscape()) {
			AndroidUiHelper.updateVisibility(view.findViewById(R.id.map_hud_controls), false);
		} else {
			MapControlsLayer layer = mapLayers.getMapControlsLayer();

			mapButtons = new ArrayList<>();
			mapButtons.add(view.findViewById(R.id.map_zoom_in_button));
			mapButtons.add(view.findViewById(R.id.map_zoom_out_button));
			mapButtons.add(view.findViewById(R.id.map_my_location_button));
			layer.addCustomizedDefaultMapButtons(mapButtons);
		}
		setupMapRulerWidget(view, mapLayers);
		setupMapSyncButton(view);
	}

	private void setupMapSyncButton(@NonNull View view) {
		View found = view.findViewById(R.id.map_center_on_track);
		if (!(found instanceof TrackMapSyncButton button)) {
			return;
		}
		if (mapSync == null) {
			mapSync = createMapSync();
		}
		if (mapSync == null) {
			return;
		}
		mapSync.attach(button, isNightMode());
		AndroidUiHelper.updateVisibility(button, true);
	}

	protected boolean usesSharedMapSync() {
		return false;
	}

	@Nullable
	protected TrackMapSync createMapSync() {
		if (!usesSharedMapSync()) {
			return null;
		}
		return new TrackMapSync(app, () -> fitSyncedTrack(getViewY()), this::hasTrackToFit);
	}

	protected boolean isMapSyncActive() {
		return app.getMapViewTrackingUtilities().isTrackMapInSync();
	}

	@Nullable
	protected SelectedGpxFile getSelectedGpxFile() {
		return null;
	}

	protected boolean hasTrackToFit() {
		SelectedGpxFile selectedGpxFile = getSelectedGpxFile();
		GpxFile gpxFile = selectedGpxFile != null ? selectedGpxFile.getGpxFileToDisplay() : null;
		return gpxFile != null && !gpxFile.isEmpty();
	}

	@Nullable
	protected KQuadRect getTrackBounds() {
		SelectedGpxFile selectedGpxFile = getSelectedGpxFile();
		if (selectedGpxFile == null) {
			return null;
		}
		GpxFile gpxFile = selectedGpxFile.getGpxFileToDisplay();
		return gpxFile != null ? gpxFile.getRect() : null;
	}

	protected void fitSyncedTrack(int y) {
		MapActivity mapActivity = getMapActivity();
		KQuadRect rect = getTrackBounds();
		if (mapActivity != null && rect != null) {
			menuPosY = y;
			mapActivity.getMapView().fitRectToVisibleMap(rect);
		}
	}

	@Override
	protected int applyPosY(int currentY, boolean needCloseMenu, boolean needMapAdjust,
	                        int previousMenuState, int newMenuState, int dZoom, boolean animated) {
		int y = super.applyPosY(currentY, needCloseMenu, needMapAdjust, previousMenuState, newMenuState, dZoom, animated);
		if (usesSharedMapSync() && needMapAdjust && isMapSyncActive()) {
			fitSyncedTrack(y);
		}
		return y;
	}

	protected boolean alwaysShowButtons() {
		return true;
	}

	public String getButtonId(String defaultId) {
		return defaultId + this.getClass().getName();
	}

	protected void setupMapRulerWidget(@NonNull View view, @NonNull MapLayers mapLayers) {
		MapInfoLayer layer = mapLayers.getMapInfoLayer();
		rulerWidget = layer.setupRulerWidget(view.findViewById(R.id.map_ruler_layout));
	}

	protected boolean hasMapControlsBesideMenuInLandscape() {
		return false;
	}

	public void updateMapControlsPos(@NonNull ContextMenuFragment fragment, int y, boolean animated) {
		View mapControlsView = this.mapBottomHudButtons;
		if (!isPortrait() && hasMapControlsBesideMenuInLandscape()) {
			View mainView = getMainView();
			if (mainView != null && mapControlsView != null) {
				int bottomPadding = getResources().getDimensionPixelSize(R.dimen.map_button_margin) + navBarHeight;
				AndroidUtils.setPadding(mapControlsView, mainView.getWidth(), 0, 0, bottomPadding);
			}
		} else if (mapControlsView != null) {
			int zoomY = y - getMapControlsHeight();
			if (animated) {
				fragment.animateView(mapControlsView, zoomY, null);
			} else {
				mapControlsView.setY(zoomY);
			}
		}
	}

	private int getMapControlsHeight() {
		View mapControlsContainer = this.mapBottomHudButtons;
		return mapControlsContainer != null ? mapControlsContainer.getHeight() : 0;
	}

	public boolean shouldShowMapControls(int menuState) {
		return menuState == MenuState.HEADER_ONLY;
	}

	private void updateMapControlsVisibility(int menuState) {
		if (mapBottomHudButtons != null) {
			if (shouldShowMapControls(menuState)) {
				if (mapBottomHudButtons.getVisibility() != View.VISIBLE) {
					mapBottomHudButtons.setVisibility(View.VISIBLE);
				}
			} else {
				if (mapBottomHudButtons.getVisibility() == View.VISIBLE) {
					mapBottomHudButtons.setVisibility(View.INVISIBLE);
				}
			}
		}
	}
}