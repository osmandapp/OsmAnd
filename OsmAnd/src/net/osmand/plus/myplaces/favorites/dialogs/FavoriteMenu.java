package net.osmand.plus.myplaces.favorites.dialogs;

import static net.osmand.data.PointDescription.POINT_TYPE_MAP_MARKER;
import static net.osmand.plus.helpers.MapFragmentsHelper.CLOSE_ALL_FRAGMENTS;
import static net.osmand.plus.myplaces.favorites.dialogs.FavoritesTreeFragment.IMPORT_FAVOURITES_REQUEST;
import static net.osmand.plus.utils.AndroidUtils.truncateWithEllipsis;
import static net.osmand.plus.utils.UiUtilities.getThemedContext;
import static net.osmand.shared.gpx.GpxFile.DEFAULT_WPT_GROUP_NAME;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import net.osmand.data.FavouritePoint;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.gallery.library.DeletedFavoritesMedia;
import net.osmand.plus.helpers.TargetPoint;
import net.osmand.plus.importfiles.ImportHelper;
import net.osmand.plus.mapcontextmenu.editors.FavoriteAppearanceFragment;
import net.osmand.plus.mapcontextmenu.editors.FavoritePointEditor;
import net.osmand.plus.mapcontextmenu.editors.FavouriteGroupEditorFragment;
import net.osmand.plus.mapcontextmenu.editors.SelectFavouriteGroupBottomSheet;
import net.osmand.plus.mapcontextmenu.editors.SelectPointsCategoryBottomSheet.CategorySelectionListener;
import net.osmand.plus.mapcontextmenu.other.ShareMenu;
import net.osmand.plus.mapcontextmenu.other.SharePoiParams;
import net.osmand.plus.mapmarkers.MapMarkersGroup;
import net.osmand.plus.mapmarkers.MapMarkersHelper;
import net.osmand.plus.myplaces.MyPlacesActivity;
import net.osmand.plus.myplaces.favorites.FavoriteFolder;
import net.osmand.plus.myplaces.favorites.FavoriteFolderFormatter;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.myplaces.favorites.ShareFavoritesAsyncTask;
import net.osmand.plus.myplaces.favorites.ShareFavoritesAsyncTask.ShareFavoritesListener;
import net.osmand.plus.track.SelectTrackTabsFragment;
import net.osmand.plus.track.helpers.save.SaveGpxHelper;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.widgets.alert.AlertDialogData;
import net.osmand.plus.widgets.alert.AlertDialogExtra;
import net.osmand.plus.widgets.alert.CustomAlert;
import net.osmand.plus.widgets.popup.PopUpMenu;
import net.osmand.plus.widgets.popup.PopUpMenuDisplayData;
import net.osmand.plus.widgets.popup.PopUpMenuItem;
import net.osmand.shared.favorites.FavoriteFolderPath;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.GpxUtilities.PointsGroup;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class FavoriteMenu {
	private final static int MAX_TITLE_NAME_SYMBOLS = 24;
	private final OsmandApplication app;
	private final UiUtilities uiUtilities;
	private final MyPlacesActivity activity;

	public FavoriteMenu(@NonNull OsmandApplication app, @NonNull UiUtilities uiUtilities, @NonNull MyPlacesActivity activity) {
		this.app = app;
		this.activity = activity;
		this.uiUtilities = uiUtilities;
	}

	public void showPointOptionsMenu(@NonNull View view, @NonNull FavouritePoint favouritePoint, boolean nightMode,
	                                 @NonNull CategorySelectionListener selectionListener, @NonNull FavoriteActionListener actionListener,
	                                 @NonNull Fragment targetFragment) {
		if (!AndroidUtils.isActivityNotDestroyed(activity)) {
			return;
		}
		List<PopUpMenuItem> items = new ArrayList<>();

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitle(truncateWithEllipsis(favouritePoint.getDisplayName(app), MAX_TITLE_NAME_SYMBOLS))
				.setTitleColor(ColorUtilities.getSecondaryTextColor(app, nightMode))
				.setTitleSize(14)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_edit)
				.setIcon(getContentIcon(R.drawable.ic_action_edit_dark))
				.setOnClickListener(v -> {
					FavoriteGroup group = app.getFavoritesHelper().getGroup(favouritePoint);
					if (group != null) {
						FavoritePointEditor editor = new FavoritePointEditor(app);
						editor.edit(favouritePoint, activity, targetFragment);
						if (targetFragment instanceof DialogFragment dialogFragment) {
							dialogFragment.dismiss();
						}
					}
				}).create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_move)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_folder_move_outlined))
				.setOnClickListener(v -> {
					FragmentManager fragmentManager = activity.getSupportFragmentManager();
					SelectFavouriteGroupBottomSheet.showInstance(fragmentManager, favouritePoint.getCategory(), selectionListener);
				})
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_share)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_gshare_dark))
				.setOnClickListener(v -> {
					LatLon latLon = new LatLon(favouritePoint.getLatitude(), favouritePoint.getLongitude());
					SharePoiParams params = new SharePoiParams(latLon);
					params.addName(favouritePoint.getName());
					ShareMenu.show(latLon, favouritePoint.getName(), favouritePoint.getAddress(),
							ShareMenu.buildOsmandPoiUri(params), app, activity, true);
				})
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_add_to_map_markers)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_add_to_markers))
				.setOnClickListener(v -> addToMarkers(Collections.singleton(favouritePoint)))
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.add_to_track)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_track_add))
				.setOnClickListener(v -> {
					SelectTrackTabsFragment.GpxFileSelectionListener gpxFileSelectionListener = gpxFile -> {
						WptPt wptPt = favouritePoint.toWpt(app);
						wptPt.setCategory(DEFAULT_WPT_GROUP_NAME);
						gpxFile.addPoint(wptPt);
						saveGpx(app, gpxFile);
						syncGpx(gpxFile);
					};
					SelectTrackTabsFragment.showInstance(activity.getSupportFragmentManager(), gpxFileSelectionListener);

				})
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.add_to_navigation)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_navigation_outlined))
				.setOnClickListener(v -> {

					app.getTargetPointsHelper().navigateToPoint(new LatLon(favouritePoint.getLatitude(), favouritePoint.getLongitude()), true, -1);
					app.getSettings().navigateDialog();
					Bundle args = new Bundle();
					args.putBoolean(CLOSE_ALL_FRAGMENTS, true);

					if (targetFragment instanceof FragmentStateHolder fragmentStateHolder) {
						Bundle bundle = fragmentStateHolder.storeState();
						MapActivity.launchMapActivityMoveToTop(activity, bundle, null, args);
					}

				})
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_delete)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_delete_outlined))
				.setOnClickListener(v -> {
					OsmandApplication app = (OsmandApplication) activity.getApplication();
					AlertDialog.Builder builder = new AlertDialog.Builder(getThemedContext(activity, nightMode));
					builder.setMessage(app.getString(R.string.favourites_remove_dialog_msg, favouritePoint.getName()));
					builder.setNegativeButton(R.string.shared_string_no, null);
					builder.setPositiveButton(R.string.shared_string_yes, (dialog, which) -> {
						DeletedFavoritesMedia media = new DeletedFavoritesMedia(activity, nightMode, Collections.singletonList(favouritePoint));
						app.getFavoritesHelper().deleteFavourite(favouritePoint);
						actionListener.onActionFinish();
						media.offerToDelete();
					});
					builder.create().show();
				})
				.showTopDivider(true)
				.create());

		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = view;
		displayData.menuItems = items;
		displayData.nightMode = nightMode;
		displayData.layoutId = R.layout.popup_menu_item_full_divider;
		PopUpMenu.show(displayData);
	}

	private void saveGpx(OsmandApplication app, GpxFile gpxFile) {
		SaveGpxHelper.saveGpx(new File(gpxFile.getPath()), gpxFile, errorMessage -> {
			if (errorMessage == null) {
				app.getSelectedGpxHelper().setGpxFileToDisplay(gpxFile);
			}
		});
	}

	private void syncGpx(GpxFile gpxFile) {
		MapMarkersHelper helper = app.getMapMarkersHelper();
		MapMarkersGroup group = helper.getMarkersGroup(gpxFile);
		if (group != null) {
			helper.runSynchronization(group);
		}
	}

	public void showFolderOptionsMenu(@NonNull MyPlacesActivity activity, @NonNull View view, @NonNull FavoriteFolder selectedFolder,
	                                  boolean nightMode, @NonNull CategorySelectionListener selectionListener,
	                                  @NonNull FavoriteActionListener actionListener,
	                                  @NonNull BaseFavoriteListFragment fragment) {
		if (!AndroidUtils.isActivityNotDestroyed(activity)) {
			return;
		}
		List<PopUpMenuItem> items = new ArrayList<>();
		FavoriteGroup selectedGroup = selectedFolder.getGroup();
		String folderPath = selectedFolder.getFullPath();

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_select)
				.setIcon(getContentIcon(R.drawable.ic_action_deselect_all))
				.setOnClickListener(v -> {
					fragment.setSelectionMode(!fragment.selectionMode);
				}).create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.add_new_folder)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_folder_add_outlined))
				.setOnClickListener(v -> {
					FragmentManager manager = activity.getSupportFragmentManager();
					FavouriteGroupEditorFragment.showInstance(manager, null, selectionListener, false, folderPath);
				})
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_import)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_import))
				.setOnClickListener(v -> importFavourites(fragment))
				.showTopDivider(true)
				.create());

		if (selectedGroup != null) {
			items.add(new PopUpMenuItem.Builder(activity)
					.setTitleId(R.string.change_appearance)
					.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_appearance_outlined))
					.setOnClickListener(v -> {
						FragmentManager manager = activity.getSupportFragmentManager();
						PointsGroup pointsGroup = selectedGroup.toPointsGroup(app);
						FavoriteAppearanceFragment.showInstance(manager, pointsGroup, fragment);
					})
					.showTopDivider(true)
					.create());
		}

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_rename)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_edit_outlined))
				.setOnClickListener(v -> showRenameFolderDialog(selectedFolder, nightMode, actionListener, fragment))
				.showTopDivider(selectedGroup == null)
				.create());

		if (!Algorithms.isEmpty(folderPath)) {
			items.add(new PopUpMenuItem.Builder(activity)
					.setTitleId(R.string.shared_string_move)
					.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_folder_move_outlined))
					.setOnClickListener(v -> showMoveFavoriteFoldersDialog(
							activity.getSupportFragmentManager(),
							Collections.singletonList(folderPath),
							FavoriteFolderPath.parentPath(folderPath),
							destinationPath -> {
								String newPath = destinationPath.isEmpty()
										? selectedFolder.getName()
										: destinationPath + FavoriteFolderPath.DELIMITER + selectedFolder.getName();
								if (fragment instanceof FavoriteFolderFragment folderFragment) {
									folderFragment.setSelectedFolderPath(newPath);
								}
								actionListener.onActionFinish();
							}))
					.showTopDivider(true)
					.create());
		}

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_delete)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_delete_outlined))
				.setOnClickListener(v -> {
					AlertDialog.Builder b = new AlertDialog.Builder(getThemedContext(activity, nightMode));
					b.setTitle(R.string.delete_folder);
					b.setMessage(getDeleteFolderMessage(selectedFolder));
					b.setNeutralButton(R.string.shared_string_cancel, null);
					b.setPositiveButton(R.string.shared_string_delete, (dialog, which) -> {
						FavouritesHelper helper = app.getFavoritesHelper();
						FavoriteSortModesHelper sortModesHelper = app.getFavoriteSortModesHelper();
						DeletedFavoritesMedia media = new DeletedFavoritesMedia(activity, nightMode, helper.getFolderPoints(folderPath, selectedGroup));
						boolean deleted;
						if (Algorithms.isEmpty(folderPath) && selectedGroup != null) {
							deleted = helper.deleteGroup(selectedGroup, false);
							if (deleted) {
								sortModesHelper.clearRelatedKeys(selectedGroup.getName());
							}
						} else {
							deleted = helper.deleteFavoriteFolderSubtree(folderPath, false);
							if (deleted) {
								sortModesHelper.clearRelatedKeys(folderPath);
							}
						}
						if (deleted) {
							sortModesHelper.syncSettings();
							helper.saveCurrentPointsIntoFile(true);
							fragment.getParentFragmentManager().popBackStack();
							actionListener.onActionFinish();
							media.offerToDelete();
						}
					});
					b.show();
				})
				.showTopDivider(true)
				.create());

		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = view;
		displayData.menuItems = items;
		displayData.nightMode = nightMode;
		PopUpMenu.show(displayData);
	}

	private void showRenameFolderDialog(@NonNull FavoriteFolder selectedFolder, boolean nightMode,
	                                    @NonNull FavoriteActionListener actionListener,
	                                    @NonNull BaseFavoriteListFragment fragment) {
		int controlsColor = ColorUtilities.getDefaultIconColor(app, nightMode);
		AlertDialogData dialogData = new AlertDialogData(activity, nightMode)
				.setTitle(R.string.shared_string_rename)
				.setControlsColor(controlsColor)
				.setNegativeButton(R.string.shared_string_cancel, null);
		dialogData.setPositiveButton(R.string.shared_string_apply, (dialog, which) -> {
			Object extra = dialogData.getExtra(AlertDialogExtra.EDIT_TEXT);
			if (extra instanceof EditText editText) {
				String newPath = renameFolder(selectedFolder, editText.getText().toString().trim());
				if (newPath == null) {
					return;
				}
				if (fragment instanceof FavoriteFolderFragment folderFragment) {
					folderFragment.setSelectedFolderPath(newPath);
				}
				actionListener.onActionFinish();
			}
		});
		String caption = activity.getString(R.string.favorite_folder_name);
		String name = FavoriteFolderFormatter.getDisplayName(app, selectedFolder.getFullPath());
		CustomAlert.showInput(dialogData, activity, name, caption);
	}

	@Nullable
	private String renameFolder(@NonNull FavoriteFolder selectedFolder, @NonNull String newName) {
		String oldPath = selectedFolder.getFullPath();
		FavoriteGroup group = selectedFolder.getGroup();
		if (newName.isEmpty()) {
			return null;
		}
		boolean rootFolder = Algorithms.isEmpty(oldPath);
		String newSegment = rootFolder ? FavoriteGroup.convertDisplayNameToGroupIdName(app, newName) : newName;
		if (Algorithms.isEmpty(oldPath) && Algorithms.isEmpty(newSegment)) {
			return oldPath;
		}
		if (!FavoriteFolderPath.isValidSegment(newSegment)) {
			app.showShortToastMessage(R.string.favorite_folder_invalid_name, FavoriteFolderPath.SUBFOLDER_PLACEHOLDER);
			return null;
		}
		String parentPath = FavoriteFolderPath.parentPath(oldPath);
		String newPath = Algorithms.isEmpty(parentPath)
				? newSegment
				: parentPath + FavoriteFolderPath.DELIMITER + newSegment;
		if (Algorithms.stringsEqual(oldPath, newPath)) {
			return oldPath;
		}
		FavouritesHelper helper = app.getFavoritesHelper();
		if (!rootFolder && helper.hasRenameFavoriteFolderSubtreeConflict(oldPath, newPath)) {
			app.showShortToastMessage(R.string.favorite_folder_rename_conflict);
			return null;
		}
		boolean renamed;
		if (rootFolder && group != null) {
			renamed = !helper.groupExists(newPath);
			if (renamed) {
				helper.updateGroupName(group, newPath, true);
			}
		} else {
			renamed = helper.renameFavoriteFolderSubtree(oldPath, newPath, true);
		}
		if (renamed) {
			FavoriteSortModesHelper sortModesHelper = app.getFavoriteSortModesHelper();
			sortModesHelper.clearRelatedKeys(oldPath);
			sortModesHelper.syncSettings();
		} else {
			app.showShortToastMessage(R.string.favorite_folder_rename_conflict);
		}
		return renamed ? newPath : null;
	}

	@NonNull
	private String getDeleteFolderMessage(@NonNull FavoriteFolder selectedFolder) {
		FavoriteGroup group = selectedFolder.getGroup();
		if (Algorithms.isEmpty(selectedFolder.getFullPath()) && group != null) {
			String groupName = app.getString(R.string.shared_string_favorites);
			return app.getString(R.string.favorite_confirm_delete_group, groupName, group.getPoints().size());
		}
		String name = FavoriteFolderFormatter.getBreadcrumb(app, selectedFolder.getFullPath());
		return app.getString(R.string.favorite_confirm_delete_folder, name, selectedFolder.getSubtreePointsCount());
	}

	public void showFolderSelectionOptionsMenu(@NonNull MyPlacesActivity activity, @NonNull View view, @NonNull Set<FavoriteGroup> groups,
	                                           boolean nightMode, @NonNull BaseFavoriteListFragment fragment) {
		if (!AndroidUtils.isActivityNotDestroyed(activity)) {
			return;
		}
		List<PopUpMenuItem> items = new ArrayList<>();

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_export)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_export))
				.setOnClickListener(v -> {
					fragment.shareFavorites(new ArrayList<>(groups));
				})
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_delete)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_delete_outlined))
				.setOnClickListener(v -> {
					AlertDialog.Builder b = new AlertDialog.Builder(getThemedContext(activity, nightMode));
					b.setTitle(R.string.favorite_delete_group);
					b.setMessage(app.getString(R.string.delete_groups_confirmation));
					b.setNeutralButton(R.string.shared_string_cancel, null);
					b.setPositiveButton(R.string.shared_string_delete, (dialog, which) -> {
						FavouritesHelper helper = app.getFavoritesHelper();
						FavoriteSortModesHelper sortModesHelper = app.getFavoriteSortModesHelper();
						List<FavouritePoint> points = new ArrayList<>();
						for (FavoriteGroup group : groups) {
							points.addAll(group.getPoints());
						}
						DeletedFavoritesMedia media = new DeletedFavoritesMedia(activity, nightMode, points);
						for (FavoriteGroup group : groups) {
							helper.deleteGroup(group, false);
							sortModesHelper.onFavoriteFolderDeleted(group);
						}
						helper.saveCurrentPointsIntoFile(true);
						fragment.onActionFinish();
						media.offerToDelete();
					});
					b.show();
				})
				.showTopDivider(true)
				.create());

		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = view;
		displayData.menuItems = items;
		displayData.nightMode = nightMode;
		PopUpMenu.show(displayData);
	}

	void showDeleteSelectionOptionsMenu(@NonNull View view, @NonNull FavoriteSelection selection, boolean nightMode,
	                                    @NonNull BaseFavoriteListFragment fragment) {
		if (!AndroidUtils.isActivityNotDestroyed(activity)) {
			return;
		}
		List<PopUpMenuItem> items = new ArrayList<>();

		if (selection.canMoveFolders()) {
			List<String> folderPaths = selection.getFolderPaths();
			items.add(new PopUpMenuItem.Builder(activity)
					.setTitleId(R.string.shared_string_move)
					.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_folder_move_outlined))
					.setOnClickListener(v -> showMoveFavoritesDialog(
							activity.getSupportFragmentManager(), folderPaths, selection.getPoints(),
							getCommonParentPath(folderPaths), destinationPath -> fragment.onActionFinish()))
					.create());
		}

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_export)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_export))
				.setOnClickListener(v -> exportSelection(selection, fragment))
				.showTopDivider(selection.canMoveFolders())
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_delete)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_delete_outlined))
				.setOnClickListener(v -> {
					AlertDialog.Builder builder = new AlertDialog.Builder(getThemedContext(activity, nightMode));
					builder.setMessage(getDeleteSelectionMessage(selection));
					builder.setNegativeButton(R.string.shared_string_no, null);
					builder.setPositiveButton(R.string.shared_string_yes, (dialog, which) -> {
						DeletedFavoritesMedia media = new DeletedFavoritesMedia(activity, nightMode, getAllPoints(selection));
						deleteSelection(selection);
						fragment.onActionFinish();
						media.offerToDelete();
					});
					builder.create().show();
				})
				.showTopDivider(true)
				.create());

		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = view;
		displayData.menuItems = items;
		displayData.nightMode = nightMode;
		PopUpMenu.show(displayData);
	}

	public void showMoveFavoriteFoldersDialog(@NonNull FragmentManager fragmentManager,
	                                          @NonNull List<String> folderPaths,
	                                          @Nullable String selectedDestination,
	                                          @NonNull FavoriteMoveListener moveListener) {
		showMoveFavoritesDialog(fragmentManager, folderPaths, Collections.emptySet(),
				selectedDestination, moveListener);
	}

	private void showMoveFavoritesDialog(@NonNull FragmentManager fragmentManager,
	                                     @NonNull List<String> folderPaths,
	                                     @NonNull Set<FavouritePoint> points,
	                                     @Nullable String selectedDestination,
	                                     @NonNull FavoriteMoveListener moveListener) {
		SelectFavouriteGroupBottomSheet.showInstance(fragmentManager, selectedDestination, folderPaths, pointsGroup -> {
			String destinationPath = FavoriteGroup.getCategoryFromPointGroup(app, pointsGroup);
			FavouritesHelper helper = app.getFavoritesHelper();
			if (!helper.moveFavoriteFolderSubtrees(folderPaths, destinationPath, false)) {
				app.showShortToastMessage(R.string.favorite_folder_rename_conflict);
				return;
			}
			FavoriteSortModesHelper sortModesHelper = app.getFavoriteSortModesHelper();
			for (String folderPath : folderPaths) {
				sortModesHelper.clearRelatedKeys(folderPath);
			}
			sortModesHelper.syncSettings();
			if (points.isEmpty()) {
				helper.saveCurrentPointsIntoFile(true);
			} else {
				helper.editFavouritesGroup(new ArrayList<>(points), destinationPath);
			}
			moveListener.onFavoritesMoved(destinationPath);
		});
	}

	@Nullable
	private String getCommonParentPath(@NonNull List<String> folderPaths) {
		String commonParent = null;
		for (String folderPath : folderPaths) {
			String parentPath = FavoriteFolderPath.parentPath(folderPath);
			if (commonParent == null) {
				commonParent = parentPath;
			} else if (!Algorithms.stringsEqual(commonParent, parentPath)) {
				return null;
			}
		}
		return commonParent;
	}

	@NonNull
	private String getDeleteSelectionMessage(@NonNull FavoriteSelection selection) {
		return app.getString(R.string.shared_string_delete_all_q);
	}

	private void exportSelection(@NonNull FavoriteSelection selection, @Nullable ShareFavoritesListener listener) {
		List<FavoriteGroup> groups = collectGroupsForExport(selection);
		if (groups.isEmpty()) {
			app.showToastMessage(R.string.no_fav_to_save);
			return;
		}
		OsmAndTaskManager.executeTask(new ShareFavoritesAsyncTask(activity, groups, getSelectionFolderPath(selection), listener));
	}

	@Nullable
	private String getSelectionFolderPath(@NonNull FavoriteSelection selection) {
		if (selection.hasPoints() || !selection.getExactGroups().isEmpty() || selection.getFolders().size() != 1) {
			return null;
		}
		return selection.getFolders().get(0).getFullPath();
	}

	@NonNull
	private List<FavoriteGroup> collectGroupsForExport(@NonNull FavoriteSelection selection) {
		FavouritesHelper helper = app.getFavoritesHelper();
		Map<String, FavoriteGroup> groups = new LinkedHashMap<>();
		for (FavouritePoint point : selection.getPoints()) {
			FavoriteGroup group = groups.get(point.getCategory());
			if (group == null) {
				group = new FavoriteGroup(point);
				FavoriteGroup source = helper.getGroup(point.getCategory());
				if (source != null) {
					group.copyAppearance(source);
				}
				groups.put(group.getName(), group);
			}
			group.getPoints().add(point);
		}
		List<FavoriteGroup> wholeGroups = new ArrayList<>(selection.getExactGroups());
		for (FavoriteFolder folder : selection.getFolders()) {
			wholeGroups.addAll(helper.getFavoriteGroupsInSubtree(folder.getFullPath()));
		}
		for (FavoriteGroup group : wholeGroups) {
			groups.put(group.getName(), new FavoriteGroup(group));
		}
		return new ArrayList<>(groups.values());
	}

	public void showPointsSelectOptionsMenu(@NonNull View view, @NonNull Set<FavouritePoint> points, @Nullable FavoriteGroup selectedGroup, boolean nightMode,
	                                        @NonNull CategorySelectionListener selectionListener, @NonNull FavoriteActionListener actionListener,
	                                        @Nullable ShareFavoritesListener shareListener, @NonNull FragmentStateHolder fragmentStateHolder) {
		if (!AndroidUtils.isActivityNotDestroyed(activity)) {
			return;
		}
		List<PopUpMenuItem> items = new ArrayList<>();

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_move)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_folder_move_outlined))
				.setOnClickListener(v -> {
					FragmentManager fragmentManager = activity.getSupportFragmentManager();
					SelectFavouriteGroupBottomSheet.showInstance(
							fragmentManager,
							selectedGroup != null ? selectedGroup.getName() : null,
							selectionListener);
				})
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_export)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_export))
				.setOnClickListener(v -> exportSelection(new FavoriteSelection(points), shareListener))
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_add_to_map_markers)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_add_to_markers))
				.setOnClickListener(v -> addToMarkers(points))
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.add_to_track)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_track_add))
				.setOnClickListener(v -> {
					SelectTrackTabsFragment.GpxFileSelectionListener gpxFileSelectionListener = gpxFile -> {
						for (FavouritePoint point : points) {
							WptPt wptPt = point.toWpt(app);
							wptPt.setCategory(DEFAULT_WPT_GROUP_NAME);
							gpxFile.addPoint(wptPt);
						}
						saveGpx(app, gpxFile);
						syncGpx(gpxFile);
					};
					SelectTrackTabsFragment.showInstance(activity.getSupportFragmentManager(), gpxFileSelectionListener);

				})
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.add_to_navigation)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_navigation_outlined))
				.setOnClickListener(v -> addToNavigation(activity, points, fragmentStateHolder))
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_delete)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_delete_outlined))
				.setOnClickListener(v -> {
					OsmandApplication app = (OsmandApplication) activity.getApplication();
					AlertDialog.Builder builder = new AlertDialog.Builder(getThemedContext(activity, nightMode));
					builder.setMessage(app.getString(R.string.favourites_context_menu_delete));
					builder.setNegativeButton(R.string.shared_string_no, null);
					builder.setPositiveButton(R.string.shared_string_yes, (dialog, which) -> {
						Set<FavouritePoint> favouritePoints = new HashSet<>(points);
						DeletedFavoritesMedia media = new DeletedFavoritesMedia(activity, nightMode, favouritePoints);
						app.getFavoritesHelper().delete(null, favouritePoints);
						actionListener.onActionFinish();
						media.offerToDelete();
					});
					builder.create().show();
				})
				.showTopDivider(true)
				.create());

		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = view;
		displayData.menuItems = items;
		displayData.nightMode = nightMode;
		PopUpMenu.show(displayData);
	}

	static void addToNavigation(@NonNull Context context, @NonNull Collection<FavouritePoint> points,
	                            @NonNull FragmentStateHolder stateHolder) {
		OsmandApplication app = AndroidUtils.getApp(context);
		List<TargetPoint> targetPoints = new ArrayList<>();
		for (FavouritePoint point : points) {
			LatLon latLon = new LatLon(point.getLatitude(), point.getLongitude());
			targetPoints.add(new TargetPoint(latLon, point.getPointDescription(app)));
		}
		app.getTargetPointsHelper().reorderAllTargetPoints(targetPoints, true);
		app.getSettings().navigateDialog();

		Bundle args = new Bundle();
		args.putBoolean(CLOSE_ALL_FRAGMENTS, true);
		MapActivity.launchMapActivityMoveToTop(context, stateHolder.storeState(), null, args);
	}

	@NonNull
	private Set<FavouritePoint> getAllPoints(@NonNull FavoriteSelection selection) {
		Set<FavouritePoint> points = selection.getPoints();
		for (FavoriteGroup group : selection.getExactGroups()) {
			points.addAll(group.getPoints());
		}
		for (FavoriteFolder folder : selection.getFolders()) {
			points.addAll(app.getFavoritesHelper().getFolderPoints(folder.getFullPath(), folder.getGroup()));
		}
		return points;
	}

	private void deleteSelection(@NonNull FavoriteSelection selection) {
		FavouritesHelper helper = app.getFavoritesHelper();
		FavoriteSortModesHelper sortModesHelper = app.getFavoriteSortModesHelper();
		boolean changed = false;

		for (FavouritePoint point : selection.getPoints()) {
			changed |= helper.deleteFavourite(point, false);
		}
		for (FavoriteGroup group : selection.getExactGroups()) {
			changed |= deleteExactGroup(helper, sortModesHelper, group);
		}
		for (FavoriteFolder folder : selection.getFolders()) {
			String fullPath = folder.getFullPath();
			if (Algorithms.isEmpty(fullPath)) {
				FavoriteGroup group = folder.getGroup();
				if (group != null) {
					changed |= deleteExactGroup(helper, sortModesHelper, group);
				}
			} else if (helper.deleteFavoriteFolderSubtree(fullPath, false)) {
				sortModesHelper.clearRelatedKeys(fullPath);
				changed = true;
			}
		}

		if (changed) {
			sortModesHelper.syncSettings();
			helper.saveCurrentPointsIntoFile(true);
		}
	}

	private boolean deleteExactGroup(@NonNull FavouritesHelper helper, @NonNull FavoriteSortModesHelper sortModesHelper,
	                                 @NonNull FavoriteGroup group) {
		boolean deleted = helper.deleteGroup(group, false);
		if (deleted) {
			sortModesHelper.clearRelatedKeys(group.getName());
		}
		return deleted;
	}

	public void showFoldersOptionsMenu(@NonNull MyPlacesActivity activity, @NonNull View view, boolean nightMode,
	                                   @NonNull CategorySelectionListener selectionListener, @NonNull BaseFavoriteListFragment fragment) {
		if (!AndroidUtils.isActivityNotDestroyed(activity)) {
			return;
		}
		List<PopUpMenuItem> items = new ArrayList<>();

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_select)
				.setIcon(getContentIcon(R.drawable.ic_action_deselect_all))
				.setOnClickListener(v -> {
					fragment.setSelectionMode(!fragment.selectionMode);
				}).create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.add_new_folder)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_folder_add_outlined))
				.setOnClickListener(v -> {
					FragmentManager manager = activity.getSupportFragmentManager();
					FavouriteGroupEditorFragment.showInstance(manager, null, selectionListener, false);
				})
				.showTopDivider(true)
				.create());

		items.add(new PopUpMenuItem.Builder(activity)
				.setTitleId(R.string.shared_string_import)
				.setIcon(uiUtilities.getThemedIcon(R.drawable.ic_action_import))
				.setOnClickListener(v -> importFavourites(fragment))
				.showTopDivider(true)
				.create());

		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = view;
		displayData.menuItems = items;
		displayData.nightMode = nightMode;
		PopUpMenu.show(displayData);
	}

	private void importFavourites(@NonNull Fragment fragment) {
		Intent intent = ImportHelper.getImportFileIntent();
		AndroidUtils.startActivityForResultIfSafe(fragment, intent, IMPORT_FAVOURITES_REQUEST);
	}

	private void addToMarkers(@NonNull Set<FavouritePoint> favouritePoints) {
		MapMarkersHelper markersHelper = app.getMapMarkersHelper();
		List<LatLon> points = new ArrayList<>();
		List<PointDescription> names = new ArrayList<>();

		for (FavouritePoint point : favouritePoints) {
			points.add(new LatLon(point.getLatitude(), point.getLongitude()));
			names.add(new PointDescription(POINT_TYPE_MAP_MARKER, point.getName()));
		}
		markersHelper.addMapMarkers(points, names, null);
	}

	@Nullable
	private Drawable getContentIcon(@DrawableRes int id) {
		return uiUtilities.getThemedIcon(id);
	}

	public interface FavoriteActionListener {
		void onActionFinish();
	}

	public interface FavoriteMoveListener {
		void onFavoritesMoved(@NonNull String destinationPath);
	}
}

