package net.osmand.plus.myplaces.tracks.dialogs;

import static net.osmand.plus.configmap.tracks.TracksTabsFragment.CALLING_FRAGMENT_TAG;
import static net.osmand.plus.configmap.tracks.TracksTabsFragment.PRESELECTED_TAB_PARAMS_KEY;
import static net.osmand.plus.importfiles.ImportHelper.IMPORT_FILE_REQUEST;
import static net.osmand.plus.myplaces.MyPlacesActivity.GPX_TAB;
import static net.osmand.plus.myplaces.MyPlacesActivity.TAB_ID;
import static net.osmand.plus.myplaces.tracks.dialogs.TrackFoldersAdapter.TYPE_EMPTY_FOLDER;
import static net.osmand.plus.myplaces.tracks.dialogs.TrackFoldersAdapter.TYPE_EMPTY_SMART_FOLDER;
import static net.osmand.plus.myplaces.tracks.dialogs.TrackFoldersAdapter.TYPE_SORT_TRACKS;
import static net.osmand.plus.track.fragments.TrackMenuFragment.TrackMenuTab.OVERVIEW;
import static net.osmand.plus.utils.AndroidUtils.getViewOnScreenY;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.RecyclerView.ViewHolder;

import net.osmand.Location;
import net.osmand.plus.OsmAndLocationProvider;
import net.osmand.plus.OsmAndLocationProvider.OsmAndCompassListener;
import net.osmand.plus.OsmAndLocationProvider.OsmAndLocationListener;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.BaseFullScreenFragment;
import net.osmand.plus.configmap.tracks.PreselectedTabParams;
import net.osmand.plus.configmap.tracks.SortByBottomSheet;
import net.osmand.plus.configmap.tracks.TrackSortModesHelper;
import net.osmand.plus.configmap.tracks.TracksComparator;
import net.osmand.plus.configmap.tracks.appearance.DefaultAppearanceController;
import net.osmand.plus.configmap.tracks.viewholders.EmptyTracksViewHolder.EmptyTracksListener;
import net.osmand.plus.configmap.tracks.viewholders.SortTracksViewHolder.SortTracksListener;
import net.osmand.plus.configmap.tracks.viewholders.TrackViewHolder.TrackSelectionListener;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.importfiles.GpxImportListener;
import net.osmand.plus.importfiles.ImportHelper;
import net.osmand.plus.myplaces.MyPlacesActivity;
import net.osmand.plus.myplaces.favorites.dialogs.FragmentStateHolder;
import net.osmand.plus.myplaces.tracks.DialogClosedListener;
import net.osmand.plus.myplaces.tracks.ItemsSelectionHelper.SelectionHelperProvider;
import net.osmand.plus.myplaces.tracks.TrackFoldersHelper;
import net.osmand.plus.myplaces.tracks.TrackPreviews;
import net.osmand.plus.myplaces.tracks.TracksSearchFilter;
import net.osmand.plus.myplaces.tracks.controller.OrganizeTracksByController;
import net.osmand.plus.myplaces.tracks.controller.OrganizedTracksOptionsController;
import net.osmand.plus.myplaces.tracks.controller.OrganizedTracksOptionsListener;
import net.osmand.plus.myplaces.tracks.controller.SmartFolderOptionsController;
import net.osmand.plus.myplaces.tracks.controller.SmartFolderOptionsListener;
import net.osmand.plus.myplaces.tracks.controller.TrackFolderOptionsController;
import net.osmand.plus.myplaces.tracks.controller.TrackFolderOptionsListener;
import net.osmand.plus.myplaces.tracks.dialogs.AddNewTrackFolderBottomSheet.OnTrackFolderAddListener;
import net.osmand.plus.myplaces.tracks.dialogs.MoveGpxFileBottomSheet.OnTrackFileMoveListener;
import net.osmand.plus.myplaces.tracks.dialogs.viewholders.TracksGroupViewHolder.TrackGroupsListener;
import net.osmand.plus.myplaces.tracks.tasks.OpenGpxDetailsTask;
import net.osmand.plus.plugins.osmedit.oauth.OsmOAuthHelper.OsmAuthorizationListener;
import net.osmand.plus.routepreparationmenu.cards.BaseCard.CardListener;
import net.osmand.shared.gpx.enums.TracksSortScope;
import net.osmand.plus.settings.enums.TracksListLayout;
import net.osmand.plus.settings.enums.TracksSortMode;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.track.GpxSelectionParams;
import net.osmand.plus.track.fragments.TrackMenuFragment;
import net.osmand.plus.track.helpers.GpxSelectionHelper;
import net.osmand.plus.track.helpers.SelectGpxTask.SelectGpxTaskListener;
import net.osmand.plus.track.helpers.SelectedGpxFile;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.FileUtils.RenameCallback;
import net.osmand.plus.utils.InsetTarget.Type;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.shared.gpx.SmartFolderHelper;
import net.osmand.shared.gpx.TrackItem;
import net.osmand.shared.gpx.data.OrganizedTracksGroup;
import net.osmand.shared.gpx.data.SmartFolder;
import net.osmand.shared.gpx.data.TrackFolder;
import net.osmand.shared.gpx.data.TracksGroup;
import net.osmand.shared.gpx.filters.TrackFolderAnalysis;
import net.osmand.shared.io.KFile;
import net.osmand.shared.util.KAlgorithms;
import net.osmand.util.MapUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

public abstract class BaseTrackFolderFragment extends BaseFullScreenFragment implements FragmentStateHolder,
		SortTracksListener, TrackSelectionListener, TrackGroupsListener, EmptyTracksListener, OsmAuthorizationListener,
		SelectGpxTaskListener, OnTrackFolderAddListener, GpxImportListener, TrackFolderOptionsListener,
		OnTrackFileMoveListener, RenameCallback, SelectionHelperProvider<TrackItem>, SmartFolderOptionsListener,
		OrganizedTracksOptionsListener, OsmAndCompassListener, OsmAndLocationListener {

	private static final String TAG = BaseTrackFolderFragment.class.getSimpleName();

	public static final String SELECTED_SMART_FOLDER_KEY = "selected_smart_folder_key";
	public static final String SELECTED_ORGANIZED_GROUP_KEY = "selected_organized_group_key";
	public static final String SELECTED_FOLDER_KEY = "selected_folder_key";
	public static final String SELECTED_ITEM_PATH_KEY = "selected_item_path_key";

	protected GpxSelectionHelper gpxSelectionHelper;

	protected TrackFolder rootFolder;
	protected TrackFolder selectedFolder;
	protected OrganizedTracksGroup organizedGroup;
	protected SmartFolder smartFolder;

	protected TrackFoldersAdapter adapter;
	@Nullable
	private TrackPreviews trackPreviews;
	protected RecyclerView recyclerView;
	protected String selectedItemPath;
	protected String preSelectedFolder;
	protected SmartFolderHelper smartFolderHelper;

	private Location location;
	private Float heading;
	private boolean locationUpdateStarted;
	private boolean compassUpdateAllowed = true;

	@ColorRes
	public int getStatusBarColorId() {
		AndroidUiHelper.setStatusBarContentColor(getView(), nightMode);
		return ColorUtilities.getStatusBarColorId(nightMode);
	}

	public boolean getContentStatusBarNightMode() {
		return nightMode;
	}

	protected abstract int getLayoutId();

	@NonNull
	protected abstract String getFragmentTag();

	@Nullable
	public TrackFolder getRootFolder() {
		return rootFolder;
	}

	@Nullable
	public TrackFolder getSelectedFolder() {
		return selectedFolder;
	}

	public void setRootFolder(@NonNull TracksGroup rootFolder) {
		if (rootFolder instanceof TrackFolder) {
			this.rootFolder = (TrackFolder) rootFolder;
		}
	}

	public void setSelectedFolder(@NonNull TrackFolder selectedFolder) {
		this.selectedFolder = selectedFolder;
	}

	public void setSmartFolder(@NonNull SmartFolder folder) {
		smartFolder = folder;
	}

	public void setSelectedItemPath(@Nullable String selectedItemPath) {
		this.selectedItemPath = selectedItemPath;
	}

	public void setOrganizedGroup(@Nullable OrganizedTracksGroup organizedTracks) {
		this.organizedGroup = organizedTracks;
	}

	@Nullable
	protected TracksGroup getCurrentTrackGroup() {
		if (organizedGroup != null) {
			return organizedGroup;
		}
		return smartFolder != null ? smartFolder : selectedFolder;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		gpxSelectionHelper = app.getSelectedGpxHelper();
		smartFolderHelper = app.getSmartFolderHelper();
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		updateNightMode();
		View view = inflate(getLayoutId(), container, false);
		setupAdapter(view);
		return view;
	}

	@Override
	public InsetTargetsCollection getInsetTargets() {
		InsetTargetsCollection collection = super.getInsetTargets();
		collection.removeType(Type.ROOT_INSET);
		return collection;
	}

	@Override
	public void onResume() {
		super.onResume();

		TrackFoldersHelper foldersHelper = getTrackFoldersHelper();
		if (foldersHelper != null) {
			foldersHelper.setGpxImportListener(this);
		}
		gpxSelectionHelper.addListener(this);
		updateLocationUpdate();
	}

	@Override
	public void onPause() {
		super.onPause();

		TrackFoldersHelper foldersHelper = getTrackFoldersHelper();
		if (foldersHelper != null) {
			foldersHelper.setGpxImportListener(null);
		}
		gpxSelectionHelper.removeListener(this);
		stopLocationUpdate();
	}

	@Override
	public void updateLocation(Location location) {
		if (!MapUtils.areLatLonEqual(this.location, location)) {
			this.location = location;
			updateLocationUi();
		}
	}

	@Override
	public void updateCompassValue(float value) {
		// 99 in next line used to one-time initialize arrows (with reference vs. fixed-north direction)
		// on non-compass devices
		float lastHeading = heading != null ? heading : 99;
		heading = value;
		if (Math.abs(MapUtils.degreesDiff(lastHeading, heading)) > 5) {
			updateLocationUi();
		} else {
			heading = lastHeading;
		}
	}

	private void updateLocationUi() {
		if (compassUpdateAllowed && adapter != null) {
			app.runInUIThread(() -> {
				if (location == null) {
					location = app.getLocationProvider().getLastKnownLocation();
				}
				adapter.notifyItemRangeChanged(0, adapter.getItemCount());
			});
		}
	}

	private void updateLocationUpdate() {
		TracksSortMode sortMode = getTracksSortMode();
		boolean nearestSortMode = sortMode == TracksSortMode.NEAREST || sortMode == TracksSortMode.NEAREST_TO_MAP_CENTER;
		if (isResumed() && nearestSortMode) {
			startLocationUpdate();
		} else {
			stopLocationUpdate();
		}
		if (getActivity() instanceof MyPlacesActivity activity) {
			// MapActivity is paused under My Places, so the map center and rotation used by "Nearest to map center"
			// do not change there: only "Nearest to current location" needs location and compass updates
			if (locationUpdateStarted && sortMode == TracksSortMode.NEAREST) {
				activity.requestLocationUpdates(this);
			} else {
				activity.releaseLocationUpdates(this);
			}
		}
	}

	private void startLocationUpdate() {
		if (!locationUpdateStarted) {
			locationUpdateStarted = true;
			OsmAndLocationProvider locationProvider = app.getLocationProvider();
			locationProvider.removeCompassListener(locationProvider.getNavigationInfo());
			locationProvider.addCompassListener(this);
			locationProvider.addLocationListener(this);
			updateLocationUi();
		}
	}

	private void stopLocationUpdate() {
		if (locationUpdateStarted) {
			locationUpdateStarted = false;
			OsmAndLocationProvider locationProvider = app.getLocationProvider();
			locationProvider.removeLocationListener(this);
			locationProvider.removeCompassListener(this);
			locationProvider.addCompassListener(locationProvider.getNavigationInfo());
			if (getActivity() instanceof MyPlacesActivity activity) {
				activity.releaseLocationUpdates(this);
			}
		}
	}

	@Override
	public void onActivityResult(int requestCode, int resultCode, Intent data) {
		if (requestCode == IMPORT_FILE_REQUEST && resultCode == Activity.RESULT_OK && selectedFolder != null) {
			TrackFoldersHelper foldersHelper = getTrackFoldersHelper();
			if (foldersHelper != null) {
				foldersHelper.handleImport(data, SharedUtil.jFile(selectedFolder.getDirFile()));
			}
		} else {
			super.onActivityResult(requestCode, resultCode, data);
		}
	}

	@Nullable
	public TrackFoldersHelper getTrackFoldersHelper() {
		Fragment target = getTargetFragment();
		if (target instanceof BaseTrackFolderFragment) {
			return ((BaseTrackFolderFragment) target).getTrackFoldersHelper();
		}
		return null;
	}

	protected void setupAdapter(@NonNull View view) {
		adapter = new TrackFoldersAdapter(requireActivity(), nightMode, selectedFolder);
		adapter.setSortTracksListener(this);
		adapter.setTrackGroupsListener(this);
		adapter.setTrackSelectionListener(this);
		adapter.setEmptyTracksListener(this);
		if (this instanceof CardListener cardListener) {
			adapter.setCardListener(cardListener);
		}

		recyclerView = view.findViewById(R.id.recycler_view);
		updateTracksLayout();
		recyclerView.setLayoutManager(new LinearLayoutManager(app));
		recyclerView.setItemAnimator(null);
		recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrollStateChanged(@NonNull RecyclerView recyclerView, int newState) {
				super.onScrollStateChanged(recyclerView, newState);
				compassUpdateAllowed = newState == RecyclerView.SCROLL_STATE_IDLE;
			}
		});
		recyclerView.setAdapter(adapter);
	}

	@NonNull
	protected List<Object> getAdapterItems() {
		List<Object> items = new ArrayList<>();
		items.add(TYPE_SORT_TRACKS);

		List<TrackFolder> folders = null;
		List<TrackItem> trackItems = null;
		List<OrganizedTracksGroup> organizedTrackGroups = null;
		if (selectedFolder == null) {
			if (organizedGroup != null) {
				trackItems = organizedGroup.getTrackItems();
			} else if (smartFolder != null) {
				organizedTrackGroups = smartFolder.getOrganizedTrackItems();
				trackItems = smartFolder.getTrackItems();
			}
		} else {
			folders = selectedFolder.getSubFolders();
			trackItems = selectedFolder.getTrackItems();
		}
		if (KAlgorithms.INSTANCE.isEmpty(folders)
				&& KAlgorithms.INSTANCE.isEmpty(trackItems)
				&& KAlgorithms.INSTANCE.isEmpty(organizedTrackGroups)) {
			items.add(getEmptyItem());
		} else {
			if (!KAlgorithms.INSTANCE.isEmpty(folders)) {
				items.addAll(folders);
			}
			if (!KAlgorithms.INSTANCE.isEmpty(organizedTrackGroups)) {
				items.addAll(organizedTrackGroups);
			} else {
				items.addAll(trackItems);
			}

			if (shouldShowFolderStats()) {
				TracksGroup tracksGroup = getCurrentTrackGroup();
				if (tracksGroup != null) {
					TrackFolderAnalysis analysis = new TrackFolderAnalysis(tracksGroup);
					if (analysis.getTracksCount() > 0) {
						items.add(analysis);
					}
				}
			}
		}
		return items;
	}

	protected Object getEmptyItem() {
		return smartFolder == null ? TYPE_EMPTY_FOLDER : TYPE_EMPTY_SMART_FOLDER;
	}

	protected boolean shouldShowFolderStats() {
		return true;
	}

	public void updateContent() {
		List<Object> items = getAdapterItems();
		TracksSortMode sortMode = getTracksSortMode();
		sortItems(items, sortMode);

		adapter.setSortMode(sortMode);
		adapter.setItems(items);
		updateLocationUpdate();
	}

	private void sortItems(@NonNull List<Object> items, @NonNull TracksSortMode sortMode) {
		Collections.sort(items, new TracksComparator(sortMode, app));
	}

	public void showTrackOnMap(@NonNull TrackItem trackItem) {
		FragmentActivity activity = getActivity();
		if (activity != null) {
			selectedItemPath = trackItem.getPath();

			Bundle bundle = storeState();
			String screenName = app.getString(R.string.shared_string_tracks);
			boolean temporary = gpxSelectionHelper.getSelectedFileByPath(trackItem.getPath()) == null;
			KFile file = trackItem.getFile();

			TrackMenuFragment.openTrack(activity, file != null ? SharedUtil.jFile(file) : null,
					bundle, screenName, OVERVIEW, temporary);
		}
	}

	public void showAnalyzeOnMap(@NonNull TrackItem trackItem) {
		callActivity(activity -> {
			selectedItemPath = trackItem.getPath();

			Bundle bundle = storeState();
			KFile file = trackItem.getFile();

			GpxSelectionHelper.getGpxFile(activity, file == null ? null : SharedUtil.jFile(file), true, result -> {
				OpenGpxDetailsTask detailsTask = new OpenGpxDetailsTask(activity, result, null, bundle);
				OsmAndTaskManager.executeTask(detailsTask);
				return true;
			});
		});
	}

	public void dismiss() {
		callActivity(activity -> {
			FragmentManager fragmentManager = activity.getSupportFragmentManager();
			if (!fragmentManager.isStateSaved()) {
				fragmentManager.popBackStack(getFragmentTag(), FragmentManager.POP_BACK_STACK_INCLUSIVE);
			}
		});
	}

	@Override
	public void onTracksGroupOptionsSelected(@NonNull View view, @NonNull TracksGroup group) {
		TrackFoldersHelper foldersHelper = getTrackFoldersHelper();
		if (foldersHelper != null && group instanceof TrackFolder folder) {
			TrackFolderOptionsController.showDialog(foldersHelper, folder, this);
		} else if (group instanceof SmartFolder folder) {
			SmartFolderOptionsController.Companion.showDialog(app, getChildFragmentManager(), folder, this);
		} else if (group instanceof OrganizedTracksGroup organizedTracks) {
			OrganizedTracksOptionsController.Companion.showDialog(app, getChildFragmentManager(), organizedTracks, this);
		}
	}

	@Override
	public void showSortByDialog() {
		FragmentManager manager = getFragmentManager();
		if (manager != null) {
			SortByBottomSheet.showInstance(manager, getTrackSortScope(), getTracksSortMode(), this, isUsedOnMap());
		}
	}

	@NonNull
	@Override
	public TracksSortScope getTrackSortScope() {
		TracksGroup tracksGroup = getCurrentTrackGroup();
		return tracksGroup != null ? tracksGroup.getTracksSortScope() : TracksSortScope.TRACKS;
	}

	@NonNull
	@Override
	public TracksSortMode getTracksSortMode() {
		TrackSortModesHelper sortModesHelper = app.getTrackSortModesHelper();
		return sortModesHelper.requireSortMode(getSortEntryId(), getTrackSortScope());
	}

	@Nullable
	protected String getSortEntryId() {
		TracksGroup folder = getCurrentTrackGroup();
		return folder != null ? folder.getId() : null;
	}

	@NonNull
	@Override
	public TracksListLayout getTracksListLayout() {
		return settings.TRACKS_LIST_LAYOUT.get();
	}

	@Override
	public void setTracksListLayout(@NonNull TracksListLayout layout) {
		settings.TRACKS_LIST_LAYOUT.set(layout);
		app.showShortToastMessage(layout.getTitleId());
		updateTracksLayout();
		adapter.notifyDataSetChanged();
	}

	private void updateTracksLayout() {
		TracksListLayout layout = getTracksListLayout();
		if (layout.hasPreview() && trackPreviews == null) {
			trackPreviews = new TrackPreviews(app);
			trackPreviews.setListener(file -> {
				if (adapter != null) {
					adapter.onTrackPreviewReady(file);
				}
			});
		}
		adapter.setTracksLayout(layout, trackPreviews);
		if (recyclerView != null) {
			// tracks with previews are separate surfaces, the gaps between them have to be visible
			int surfaceColorId = nightMode ? R.color.surface_dark : R.color.surface_light;
			recyclerView.setBackgroundColor(layout.hasPreview() ? ColorUtilities.getColor(app, surfaceColorId) : Color.TRANSPARENT);
		}
	}

	@Override
	public void onTrackItemVisibilityChanged(@NonNull TrackItem trackItem, boolean visible) {
		if (visible) {
			// asynchronous: the card is updated in onGpxSelectionFinished
			gpxSelectionHelper.saveTracksVisibility(Collections.singleton(trackItem), false);
		} else {
			SelectedGpxFile selectedGpxFile = gpxSelectionHelper.getSelectedFileByPath(trackItem.getPath());
			if (selectedGpxFile != null) {
				GpxSelectionParams params = GpxSelectionParams.newInstance().hideFromMap().syncGroup().saveSelection();
				gpxSelectionHelper.selectGpxFile(selectedGpxFile.getGpxFile(), params);
			}
			adapter.updateItem(trackItem);
		}
	}

	@Override
	public void onGpxSelectionFinished() {
		if (adapter != null) {
			adapter.notifyDataSetChanged();
		}
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		if (trackPreviews != null) {
			trackPreviews.release();
			trackPreviews = null;
		}
	}

	@Override
	public void setTracksSortMode(@NonNull TracksSortMode sortMode, boolean sortSubFolders) {
		if (sortSubFolders) {
			sortSubFolder(sortMode);
		} else {
			TracksGroup tracksGroup = getCurrentTrackGroup();
			if (tracksGroup != null) {
				TrackSortModesHelper sortModesHelper = app.getTrackSortModesHelper();
				sortModesHelper.setSortMode(tracksGroup.getId(), getTrackSortScope(), sortMode);
				sortModesHelper.syncSettings();
				updateContent();
			}
		}
	}

	private void sortSubFolder(@NonNull TracksSortMode sortMode) {
		TrackSortModesHelper sortModesHelper = app.getTrackSortModesHelper();
		sortFolders(selectedFolder, sortModesHelper, sortMode);
		sortModesHelper.syncSettings();

		app.showToastMessage(R.string.sorted_sufolders_toast, selectedFolder.getName(), app.getString(sortMode.getNameId()));
	}

	private void sortFolders(@NonNull TrackFolder trackFolder,
	                         @NonNull TrackSortModesHelper sortModesHelper,
	                         @NonNull TracksSortMode sortMode) {
		for (TrackFolder folder : trackFolder.getFlattenedSubFolders()) {
			sortModesHelper.setSortMode(folder.getId(), getTrackSortScope(), sortMode);
		}
	}

	@Override
	public void importTracks() {
		Intent intent = ImportHelper.getImportFileIntent();
		intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
		AndroidUtils.startActivityForResultIfSafe(this, intent, IMPORT_FILE_REQUEST);
	}

	@Override
	public void fileRenamed(@NonNull File src, @NonNull File dest) {
		reloadTracks();
	}

	@Override
	public void onFileMove(@Nullable File src, @NonNull File dest) {
		TrackFoldersHelper foldersHelper = getTrackFoldersHelper();
		if (foldersHelper != null) {
			foldersHelper.onFileMove(src, dest);
		}
	}

	@Override
	public void onTrackFolderAdd(String folderName) {
		File dir = new File(SharedUtil.jFile(selectedFolder.getDirFile()), folderName);
		if (!dir.exists()) {
			dir.mkdirs();
			dir.setLastModified(System.currentTimeMillis());
		}
		reloadTracks(true);
	}

	@Override
	public Bundle storeState() {
		Bundle bundle = new Bundle();
		bundle.putInt(TAB_ID, GPX_TAB);
		bundle.putString(SELECTED_ITEM_PATH_KEY, selectedItemPath);
		if (selectedFolder != null) {
			bundle.putString(SELECTED_FOLDER_KEY, selectedFolder.getDirFile().absolutePath());
		}
		if (smartFolder != null) {
			bundle.putString(SELECTED_SMART_FOLDER_KEY, smartFolder.getFolderName());
		}
		if (organizedGroup != null) {
			bundle.putString(SELECTED_ORGANIZED_GROUP_KEY, organizedGroup.getId());
		}
		return bundle;
	}

	@Override
	public void restoreState(Bundle bundle) {
		if (bundle != null && bundle.getInt(TAB_ID) == GPX_TAB) {
			preSelectedFolder = bundle.getString(SELECTED_FOLDER_KEY, preSelectedFolder);
			selectedItemPath = bundle.getString(SELECTED_ITEM_PATH_KEY, selectedItemPath);

			String smartFolderName = bundle.getString(SELECTED_SMART_FOLDER_KEY);
			if (smartFolderName != null) {
				smartFolder = app.getSmartFolderHelper().getSmartFolder(smartFolderName);
			}
			String organizedGroupId = bundle.getString(SELECTED_ORGANIZED_GROUP_KEY);
			if (smartFolder != null && organizedGroupId != null) {
				TracksGroup subGroup = smartFolder.getSubgroupById(organizedGroupId);
				if (subGroup instanceof OrganizedTracksGroup) {
					organizedGroup = (OrganizedTracksGroup) subGroup;
				}
			}
			bundle.remove(SELECTED_FOLDER_KEY);
			bundle.remove(SELECTED_ITEM_PATH_KEY);
			bundle.remove(SELECTED_SMART_FOLDER_KEY);
			bundle.remove(SELECTED_ORGANIZED_GROUP_KEY);
		}
	}

	@Nullable
	protected TrackItem getTrackItem(@NonNull TrackFolder folder, @NonNull String path) {
		return findTrackItem(folder.getFlattenedTrackItems(), path);
	}

	@Nullable
	protected TrackItem getTrackItem(@NonNull SmartFolder folder, @NonNull String path) {
		return findTrackItem(folder.getTrackItems(), path);
	}

	@Nullable
	private TrackItem findTrackItem(@NonNull List<TrackItem> trackItems, @NonNull String path) {
		for (TrackItem trackItem : trackItems) {
			if (KAlgorithms.INSTANCE.stringsEqual(trackItem.getPath(), path)) {
				return trackItem;
			}
		}
		return null;
	}

	@Override
	public void onTrackItemsSelected(@NonNull Set<TrackItem> trackItems, boolean selected) {
		if (!trackItems.isEmpty()) {
			showTrackOnMap(trackItems.iterator().next());
		}
	}

	protected void reloadTracks() {
		reloadTracks(false);
	}

	protected void reloadTracks(boolean forceLoad) {
		TrackFoldersHelper foldersHelper = getTrackFoldersHelper();
		if (foldersHelper != null) {
			foldersHelper.reloadTracks(forceLoad);
		}
	}

	protected void showOrganizeByDialog(@NonNull String folderId) {
		callActivity(activity -> {
			FragmentManager manager = activity.getSupportFragmentManager();
			OrganizeTracksByController.Companion.showDialog(app, manager, folderId, appMode);
		});
	}

	@Nullable
	public ScreenPositionData getFirstSuitableItemScreenPosition() {
		LinearLayoutManager layoutManager = (LinearLayoutManager) recyclerView.getLayoutManager();
		if (layoutManager != null) {
			int firstVisiblePosition = layoutManager.findFirstVisibleItemPosition();
			int lastVisiblePosition = layoutManager.findLastVisibleItemPosition();
			for (int i = firstVisiblePosition; i <= lastVisiblePosition; i++) {
				Object item = adapter.getItemByPosition(firstVisiblePosition);
				if (item instanceof TrackItem || item instanceof TracksGroup) {
					ViewHolder viewHolder = recyclerView.findViewHolderForAdapterPosition(firstVisiblePosition);
					View view = viewHolder != null ? viewHolder.itemView : null;
					if (view != null) {
						return new ScreenPositionData(item, getViewOnScreenY(view));
					}
				}
			}
		}
		return null;
	}

	@Override
	public void onFolderRenamed(@NonNull File newDir) {
		updateContent();
	}

	@Override
	public void onFolderDeleted() {
		reloadTracks(true);
	}

	@Override
	public void showFolderTracksOnMap(@NonNull TrackFolder folder) {
		openTracksVisibilityDialog(PreselectedTabParams.selectAll(folder.getId()));
	}

	@Override
	public void showSmartFolderTracksOnMap(@NonNull SmartFolder smartFolder) {
		openTracksVisibilityDialog(PreselectedTabParams.selectAll(smartFolder.getId()));
	}

	@Override
	public void showOrganizedTracksOnMap(@NonNull OrganizedTracksGroup organizedTracks) {
		TracksGroup parent = organizedTracks.getParentGroup();
		openTracksVisibilityDialog(PreselectedTabParams.selectGroup(parent.getId(), organizedTracks.getId()));
	}

	protected void openTracksVisibilityDialog(@NonNull PreselectedTabParams params) {
		callActivity(activity -> {
			Bundle bundle = new Bundle();
			bundle.putParcelable(PRESELECTED_TAB_PARAMS_KEY, params);
			bundle.putString(CALLING_FRAGMENT_TAG, TAG);
			MapActivity.launchMapActivityMoveToTop(activity, storeState(), null, bundle);
		});
	}

	@Override
	public void showExportDialog(@NonNull TrackFolder folder) {
		showExportDialog(folder.getFlattenedTrackItems());
	}

	@Override
	public void showExportDialog(@NonNull SmartFolder folder) {
		showExportDialog(folder.getTrackItems());
	}

	@Override
	public void showExportDialog(@NonNull OrganizedTracksGroup organizedTracks) {
		showExportDialog(organizedTracks.getTrackItems());
	}

	@Override
	public void showOrganizedTracksDetails(@NonNull OrganizedTracksGroup organizedTracks) {
		setOrganizedGroup(organizedTracks);
		updateContent();
	}

	private void showExportDialog(@NonNull List<TrackItem> trackItems) {
		callActivity(activity -> {
			TrackFoldersHelper foldersHelper = getTrackFoldersHelper();
			if (foldersHelper != null) {
				foldersHelper.showExportDialog(trackItems, this);
			}
		});
	}

	@Override
	public void showChangeAppearanceDialog(@NonNull TrackFolder folder) {
		callActivity(activity -> DefaultAppearanceController.showDialog(activity, folder));
	}

	@Override
	public void showEditFiltersDialog(@NonNull SmartFolder folder, @Nullable DialogClosedListener dialogClosedListener) {
		FragmentManager manager = getFragmentManager();
		ArrayList<TrackItem> trackItems = new ArrayList<>(smartFolderHelper.getAllAvailableTrackItems());
		TracksSearchFilter filter = new TracksSearchFilter(app, trackItems, folder.getFilters());
		if (manager != null) {
			TracksFilterFragment.Companion.showInstance(app, manager, this, filter, dialogClosedListener, folder, null);
		}
	}

	@Override
	public void authorizationCompleted() {
		Bundle bundle = new Bundle();
		bundle.putInt(TAB_ID, GPX_TAB);

		Intent intent = new Intent(app, app.getAppCustomization().getMyPlacesActivity());
		intent.putExtra(MapActivity.INTENT_PARAMS, bundle);
		intent.setFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK);

		app.startActivity(intent);
	}

	@Nullable
	protected MyPlacesActivity getMyActivity() {
		return (MyPlacesActivity) getActivity();
	}

	@NonNull
	protected MyPlacesActivity requireMyActivity() {
		return (MyPlacesActivity) requireActivity();
	}
}
