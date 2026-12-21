package net.osmand.plus.mapcontextmenu.controllers;

import static net.osmand.IndexConstants.BINARY_WIKI_MAP_INDEX_EXT;
import static net.osmand.IndexConstants.TIF_EXT;
import static net.osmand.plus.download.DownloadActivityType.HILLSHADE_FILE;
import static net.osmand.plus.download.DownloadActivityType.SLOPE_FILE;
import static net.osmand.plus.download.DownloadActivityType.SRTM_COUNTRY_FILE;
import static net.osmand.plus.download.local.OperationType.BACKUP_OPERATION;
import static net.osmand.plus.download.local.OperationType.DELETE_OPERATION;
import static net.osmand.plus.download.local.OperationType.RESTORE_OPERATION;

import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.AsyncTask;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.snackbar.Snackbar;

import net.osmand.IProgress;
import net.osmand.IndexConstants;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.map.WorldRegion;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.chooseplan.ChoosePlanFragment;
import net.osmand.plus.chooseplan.OsmAndFeature;
import net.osmand.plus.download.DownloadActivity;
import net.osmand.plus.download.DownloadActivityType;
import net.osmand.plus.download.DownloadIndexesThread;
import net.osmand.plus.download.DownloadItem;
import net.osmand.plus.download.DownloadResources;
import net.osmand.plus.download.DownloadValidationManager;
import net.osmand.plus.download.IndexItem;
import net.osmand.plus.download.MultipleDownloadItem;
import net.osmand.plus.download.SelectIndexesHelper;
import net.osmand.plus.download.SelectIndexesHelper.MultiSelectionMode;
import net.osmand.plus.download.freeregion.FreeRegionActivationDialog;
import net.osmand.plus.download.SrtmDownloadItem;
import net.osmand.plus.download.local.BaseLocalItem;
import net.osmand.plus.download.local.LocalIndexHelper;
import net.osmand.plus.download.local.LocalItem;
import net.osmand.plus.download.local.LocalItemType;
import net.osmand.plus.download.local.LocalItemUtils;
import net.osmand.plus.download.local.LocalOperationTask;
import net.osmand.plus.download.local.LocalOperationTask.OperationListener;
import net.osmand.plus.download.local.OperationType;
import net.osmand.plus.helpers.FileNameTranslationHelper;
import net.osmand.plus.inapp.InAppPurchaseUtils;
import net.osmand.plus.liveupdates.LiveUpdatesFragment;
import net.osmand.plus.liveupdates.LiveUpdatesHelper;
import net.osmand.plus.mapcontextmenu.MenuController;
import net.osmand.plus.mapcontextmenu.TitleButtonController;
import net.osmand.plus.mapcontextmenu.TitleProgressController;
import net.osmand.plus.mapcontextmenu.builders.MapDataMenuBuilder;
import net.osmand.plus.plugins.OsmandPlugin;
import net.osmand.plus.plugins.PluginsFragment;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.srtm.SRTMPlugin;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider;
import net.osmand.plus.views.layers.DownloadedRegionsLayer.DownloadMapObject;
import net.osmand.plus.views.layers.SelectedMapObject;
import net.osmand.plus.widgets.popup.PopUpMenu;
import net.osmand.plus.widgets.popup.PopUpMenuDisplayData;
import net.osmand.plus.widgets.popup.PopUpMenuItem;
import net.osmand.plus.widgets.popup.PopUpMenuWidthMode;
import net.osmand.util.Algorithms;

import java.io.File;
import java.lang.ref.WeakReference;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

public class MapDataMenuController extends MenuController {

	private DownloadMapObject mapObject;
	private List<IndexItem> otherIndexItems;
	private final LocalItem localItem;
	private List<LocalItem> otherLocalItems;

	private final boolean srtmDisabled;
	private final boolean srtmNeedsInstallation;
	private boolean backuped;

	private final DownloadIndexesThread downloadThread;

	public MapDataMenuController(@NonNull MapActivity mapActivity, @NonNull PointDescription pointDescription, @NonNull DownloadMapObject mapObject) {
		super(new MapDataMenuBuilder(mapActivity), pointDescription, mapActivity);
		this.mapObject = mapObject;
		indexItem = mapObject.getIndexItem();
		localItem = mapObject.getLocalItem();
		OsmandApplication app = mapActivity.getApp();
		downloadThread = app.getDownloadThread();
		if (indexItem != null) {
			downloaded = indexItem.isDownloaded();
			backuped = indexItem.getBackupFile(app).exists();
			otherIndexItems = new LinkedList<>(downloadThread.getIndexes().getIndexItems(mapObject.getWorldRegion()));
			otherIndexItems.remove(indexItem);
		} else if (localItem != null) {
			downloaded = true;
			backuped = localItem.isBackuped(app);
			LocalIndexHelper helper = new LocalIndexHelper(app);
			otherLocalItems = helper.getLocalItems(mapObject.getWorldRegion().getRegionDownloadName());
			for (Iterator<LocalItem> iterator = otherLocalItems.iterator(); iterator.hasNext(); ) {
				LocalItem info = iterator.next();
				if (info.getPath().equals(localItem.getPath())) {
					iterator.remove();
					break;
				}
			}
		}

		srtmDisabled = !PluginsHelper.isActive(SRTMPlugin.class)
				&& !InAppPurchaseUtils.isContourLinesAvailable(app);
		OsmandPlugin srtmPlugin = PluginsHelper.getPlugin(SRTMPlugin.class);
		srtmNeedsInstallation = srtmPlugin == null || srtmPlugin.needsInstallation();

		leftDownloadButtonController = new TitleButtonController(this) {
			@Override
			public void buttonPressed() {
				MapActivity activity = getMapActivity();
				if (backuped) {
					restoreFromBackup();
				} else if (indexItem == null && activity != null) {
					selectRegionMapsToDownload(activity);
				} else if (indexItem != null && activity != null) {
					if ((indexItem.getType() == SRTM_COUNTRY_FILE
							|| indexItem.getType() == HILLSHADE_FILE
							|| indexItem.getType() == SLOPE_FILE)
							&& srtmDisabled) {
						activity.getContextMenu().close();

						if (srtmNeedsInstallation) {
							OsmandPlugin plugin = PluginsHelper.getPlugin(SRTMPlugin.class);
							if (plugin != null) {
								Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(plugin.getInstallURL()));
								AndroidUtils.startActivityIfSafe(activity, intent);
							} else {
								app.showToastMessage(R.string.activate_srtm_plugin);
							}
						} else {
							PluginsFragment.showInstance(activity.getSupportFragmentManager());
							app.showShortToastMessage(R.string.activate_srtm_plugin);
						}
					} else if (!downloaded || indexItem.isOutdated()) {
						startDownload(mapActivity, indexItem);
					} else {
						runLiveUpdate(activity);
					}
				}
			}
		};
		leftDownloadButtonController.caption = mapActivity.getString(R.string.shared_string_download);
		leftDownloadButtonController.startIconId = R.drawable.ic_action_import;

		rightDownloadButtonController = new TitleButtonController(this) {
			@Override
			public void buttonPressed() {
			}

			@Override
			public void buttonPressed(@NonNull View view) {
				showManageMenu(view);
			}
		};
		rightDownloadButtonController.caption = mapActivity.getString(R.string.shared_string_manage);
		rightDownloadButtonController.startIconId = R.drawable.ic_action_settings_outlined;

		titleProgressController = new TitleProgressController() {
			@Override
			public void buttonPressed() {
				if (indexItem != null) {
					downloadThread.cancelDownload(indexItem);
				}
			}
		};

		if (!downloadThread.getIndexes().isDownloadedFromInternet) {
			if (mapActivity.getSettings().isInternetConnectionAvailable()) {
				downloadThread.runReloadIndexFiles();
			}
		}

		updateData();
	}

	private void runLiveUpdate(@NonNull MapActivity activity) {
		OsmandApplication app = activity.getApp();
		if (!InAppPurchaseUtils.isLiveUpdatesAvailable(app)) {
			ChoosePlanFragment.showInstance(activity, OsmAndFeature.HOURLY_MAP_UPDATES);
		} else if (!app.getSettings().IS_LIVE_UPDATES_ON.get()) {
			LiveUpdatesFragment.showInstance(activity.getSupportFragmentManager(), null);
		} else {
			LiveUpdatesHelper.runLiveUpdate(activity, indexItem.getTargetFileName(), true, null);
		}
	}

	@Override
	public boolean displayDistanceDirection() {
		return true;
	}

	@Override
	public int getAdditionalInfoColorId() {
		return R.color.icon_color_default_light;
	}

	@Override
	public CharSequence getAdditionalInfoStr() {
		double mb = 0;
		if (backuped) {
			if (localItem != null) {
				mb = ((double) localItem.getSize()) / (1 << 20);
			} else if (indexItem != null) {
				mb = indexItem.getArchiveSizeMB();
			}
		} else if (indexItem != null) {
			mb = indexItem.getArchiveSizeMB();
		} else {
			MultipleDownloadItem partsItem = getRegionMultipleDownloadItem();
			MapActivity mapActivity = getMapActivity();
			if (partsItem != null && mapActivity != null) {
				return partsItem.getSizeWithMapsCount(mapActivity);
			}
		}
		if (mb != 0) {
			MapActivity mapActivity = getMapActivity();
			if (mapActivity != null) {
				return mapActivity.getString(R.string.file_size_in_mb, mb);
			}
		}
		return "";
	}

	@Override
	public int getAdditionalInfoIconRes() {
		return R.drawable.ic_sdcard_16;
	}

	@Override
	protected void setObject(Object object) {
		if (object instanceof DownloadMapObject) {
			this.mapObject = (DownloadMapObject) object;
			updateData();
		}
	}

	@Override
	protected Object getObject() {
		return mapObject;
	}

	@Override
	public boolean needTypeStr() {
		return true;
	}

	@Override
	public Drawable getRightIcon() {
		int iconResId;
		if (getDownloadActivityType() != null) {
			iconResId = getDownloadActivityType().getIconResource();
		} else {
			iconResId = R.drawable.ic_map;
		}
		if (backuped) {
			return getIcon(iconResId);
		} else {
			return getIcon(iconResId, R.color.osmand_orange);
		}
	}

	@NonNull
	@Override
	public String getTypeStr() {
		String res = "";
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			if (mapObject.getWorldRegion().getSuperregion() != null) {
				res = mapObject.getWorldRegion().getSuperregion().getLocaleName();
			} else {
				res = mapActivity.getString(R.string.shared_string_map);
			}
			String mapType = getMapType();
			if (!Algorithms.isEmpty(mapType)) {
				res += ", " + mapType;
			}
		}
		return res;
	}

	@NonNull
	private String getMapType() {
		String type = "";
		MapActivity mapActivity = getMapActivity();
		DownloadActivityType downloadActivityType = getDownloadActivityType();
		if (downloadActivityType != null && mapActivity != null) {
			type = downloadActivityType.getString(mapActivity);
			if (downloadActivityType == SRTM_COUNTRY_FILE) {
				Object object = indexItem != null ? indexItem : localItem;
				if (object != null) {
					type += " " + SrtmDownloadItem.getAbbreviationInScopes(mapActivity, object);
				}
			}
		}
		return type;
	}

	@Override
	public boolean needStreetName() {
		return false;
	}

	@Override
	public void addPlainMenuItems(String typeStr, PointDescription pointDescription, LatLon latLon) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity == null) {
			return;
		}
		if (indexItem != null) {
			addPlainMenuItem(R.drawable.ic_action_info_dark, null, getMapType(),
					getString(R.string.shared_string_type), false, false, null);
			StringBuilder sizeStr = new StringBuilder();
			sizeStr.append(indexItem.getSizeDescription(mapActivity));
			if (backuped) {
				sizeStr.append(" — ").append(mapActivity.getString(R.string.local_indexes_cat_backup));
			}
			addPlainMenuItem(R.drawable.ic_action_info_dark, null, sizeStr.toString(),
					getString(R.string.shared_string_size), false, false, null);
		} else if (localItem != null) {
			if (getDownloadActivityType() != null) {
				addPlainMenuItem(R.drawable.ic_action_info_dark, null, getMapType(),
						getString(R.string.shared_string_type), false, false, null);
			}
			StringBuilder sizeStr = new StringBuilder();
			if (localItem.getSize() >= 0) {
				sizeStr.append(localItem.getSizeDescription(mapActivity));
			}
			if (backuped) {
				if (sizeStr.length() > 0) {
					sizeStr.append(" — ").append(mapActivity.getString(R.string.local_indexes_cat_backup));
				} else {
					sizeStr.append(mapActivity.getString(R.string.local_indexes_cat_backup));
				}
			}
			addPlainMenuItem(R.drawable.ic_action_info_dark, null, sizeStr.toString(),
					getString(R.string.shared_string_size), false, false, null);
		} else {
			MultipleDownloadItem partsItem = getRegionMultipleDownloadItem();
			if (partsItem != null) {
				addPlainMenuItem(R.drawable.ic_action_info_dark, null, partsItem.getSizeWithMapsCount(mapActivity),
						getString(R.string.shared_string_size), false, false, null);
			}
		}
		if (!Algorithms.isEmpty(mapObject.getWorldRegion().getParams().getWikiLink())) {
			String[] items = mapObject.getWorldRegion().getParams().getWikiLink().split(":");
			String url;
			if (items.length > 1) {
				url = "https://" + items[0] + ".wikipedia.org/wiki/" + items[1].replace(' ', '_');
			} else {
				url = "https://wikipedia.org/wiki/" + items[0].replace(' ', '_');
			}
			addPlainMenuItem(R.drawable.ic_world_globe_dark, null, url,
					getString(R.string.shared_string_wikipedia), false, true, null);
		}
		if (!Algorithms.isEmpty(mapObject.getWorldRegion().getParams().getPopulation())) {
			String population = mapObject.getWorldRegion().getParams().getPopulation();
			StringBuilder b = new StringBuilder();
			int k = 0;
			for (int i = population.length() - 1; i >= 0; i--) {
				if (k == 3) {
					b.insert(0, " ");
					k = 0;
				}
				b.insert(0, population.charAt(i));
				k++;
			}
			addPlainMenuItem(R.drawable.ic_action_info_dark, null, b.toString(),
					getString(R.string.poi_population), false, false, null);
		}
		if (indexItem != null) {
			DateFormat dateFormat = android.text.format.DateFormat.getMediumDateFormat(mapActivity);
			addPlainMenuItem(R.drawable.ic_action_data, null, indexItem.getRemoteDate(dateFormat),
					getString(R.string.created_on), false, false, null);
		} else if (localItem != null) {
			addPlainMenuItem(R.drawable.ic_action_data, null, localItem.getDescription(mapActivity.getApp()),
					getString(R.string.created_on), false, false, null);
		}
	}

	@Override
	public boolean supportZoomIn() {
		return false;
	}

	@Override
	public boolean navigateButtonVisible() {
		return false;
	}

	@Override
	public boolean buttonsVisible() {
		return false;
	}

	@Override
	public void updateData() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity == null) {
			return;
		}
		if (indexItem == null) {
			otherIndexItems = new LinkedList<>(downloadThread.getIndexes().getIndexItems(mapObject.getWorldRegion()));
			Iterator<IndexItem> it = otherIndexItems.iterator();
			while (it.hasNext()) {
				IndexItem i = it.next();
				if (i.getType() == DownloadActivityType.NORMAL_FILE) {
					indexItem = i;
					it.remove();
					break;
				}
			}
		}

		if (indexItem != null) {
			downloaded = indexItem.isDownloaded();
		}

		leftDownloadButtonController.visible = true;
		leftDownloadButtonController.startIconId = R.drawable.ic_action_import;
		if (backuped) {
			leftDownloadButtonController.caption = mapActivity.getString(R.string.local_index_mi_restore);
		} else if (indexItem != null) {
			if ((indexItem.getType() == SRTM_COUNTRY_FILE
					|| indexItem.getType() == HILLSHADE_FILE
					|| indexItem.getType() == SLOPE_FILE)
					&& srtmDisabled) {
				leftDownloadButtonController.caption = mapActivity.getString(R.string.shared_string_get);
				leftDownloadButtonController.clearIcon(true);
			} else if (indexItem.isOutdated()) {
				leftDownloadButtonController.caption = mapActivity.getString(R.string.shared_string_update);
			} else if (!downloaded) {
				leftDownloadButtonController.caption = mapActivity.getString(R.string.shared_string_download);
			} else if (indexItem.getType() == DownloadActivityType.NORMAL_FILE) {
				// shown to everyone: without OsmAnd Live it leads to the purchase or to the Live updates settings
				leftDownloadButtonController.caption = mapActivity.getString(R.string.live_update);
			} else {
				leftDownloadButtonController.visible = false;
			}
		} else if (getRegionMultipleDownloadItem() != null) {
			leftDownloadButtonController.caption = mapActivity.getString(R.string.shared_string_download);
		} else {
			leftDownloadButtonController.visible = false;
		}

		rightDownloadButtonController.visible = downloaded || backuped || hasOtherMaps();

		boolean internetConnectionAvailable =
				mapActivity.getSettings().isInternetConnectionAvailable();

		boolean isDownloading = indexItem != null && downloadThread.isDownloading(indexItem);
		if (isDownloading) {
			titleProgressController.setMapDownloadMode();
			if (downloadThread.getCurrentDownloadingItem() == indexItem) {
				titleProgressController.indeterminate = false;
				titleProgressController.progress = downloadThread.getCurrentDownloadProgress();
			} else {
				titleProgressController.indeterminate = true;
				titleProgressController.progress = 0;
			}
			double mb = indexItem.getArchiveSizeMB();
			String v;
			if (titleProgressController.progress != -1) {
				v = mapActivity.getString(R.string.value_downloaded_of_max, mb * titleProgressController.progress / 100, mb);
			} else {
				v = mapActivity.getString(R.string.file_size_in_mb, mb);
			}
			if (indexItem.getType() == DownloadActivityType.ROADS_FILE) {
				titleProgressController.caption = indexItem.getType().getString(mapActivity) + " • " + v;
			} else {
				titleProgressController.caption = v;
			}
			titleProgressController.visible = true;
		} else if (downloadThread.shouldDownloadIndexes()) {
			titleProgressController.setIndexesDownloadMode(mapActivity);
			titleProgressController.visible = true;
		} else if (!internetConnectionAvailable) {
			titleProgressController.setNoInternetConnectionMode(mapActivity);
			titleProgressController.visible = true;
		} else {
			titleProgressController.visible = false;
		}
	}

	private void deleteItem(File file) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			OsmandApplication app = mapActivity.getApp();
			if (file.exists()) {
				AlertDialog.Builder confirm = new AlertDialog.Builder(getMapActivity());
				confirm.setPositiveButton(R.string.shared_string_yes, (dialog, which) -> {
					MapActivity activity = getMapActivity();
					LocalItemType itemType = LocalItemUtils.getItemType(app, file);
					if (activity != null && itemType != null) {
						activity.getContextMenu().close();
						OperationListener listener = new OperationListener() {
							@Override
							public void onOperationFinished(@NonNull OperationType type, @NonNull String result) {
								app.getOsmandMap().refreshMap();
							}
						};
						OsmAndTaskManager.executeTask(new LocalOperationTask(app, DELETE_OPERATION, listener),
								new LocalItem(file, itemType));
					}
				});
				confirm.setNegativeButton(R.string.shared_string_no, null);
				String fn;
				if (indexItem != null) {
					fn = FileNameTranslationHelper.getFileName(getMapActivity(), app.getRegions(),
							indexItem.getVisibleName(getMapActivity(), app.getRegions()));
				} else {
					fn = getPointDescription().getName();
				}
				confirm.setMessage(mapActivity.getString(R.string.delete_confirmation_msg, fn));
				confirm.show();
			}
		}
	}

	private void showManageMenu(@NonNull View anchorView) {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity == null) {
			return;
		}
		boolean fileExists = downloaded || backuped;
		List<PopUpMenuItem> items = new ArrayList<>();
		OperationType activation = backuped ? RESTORE_OPERATION : BACKUP_OPERATION;
		LocalItem currentItem = getCurrentLocalItem();
		if (backuped || (downloaded && currentItem != null && currentItem.getType().isBackupSupported())) {
			items.add(new PopUpMenuItem.Builder(mapActivity)
					.setTitleId(activation.getTitleId())
					.setIcon(getIcon(activation.getIconId()))
					.setOnClickListener(item -> {
						if (backuped) {
							restoreFromBackup();
						} else {
							deactivate();
						}
					})
					.create());
		}
		if (hasOtherMaps()) {
			items.add(new PopUpMenuItem.Builder(mapActivity)
					.setTitleId(R.string.download_select_map_types)
					.setIcon(getIcon(R.drawable.ic_plugin_srtm))
					.setOnClickListener(item -> showOtherMaps())
					.create());
		}
		items.add(new PopUpMenuItem.Builder(mapActivity)
				.setTitleId(R.string.maps_and_resources)
				.setIcon(getIcon(R.drawable.ic_action_folder_stroke))
				.setOnClickListener(item -> openInMapsAndResources())
				.create());
		if (fileExists) {
			items.add(new PopUpMenuItem.Builder(mapActivity)
					.setTitleId(DELETE_OPERATION.getTitleId())
					.setIcon(getIcon(DELETE_OPERATION.getIconId()))
					.setDestructive(true)
					.showTopDivider(true)
					.setOnClickListener(item -> deleteCurrentFile())
					.create());
		}

		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = anchorView;
		displayData.menuItems = items;
		displayData.nightMode = !isLight();
		displayData.widthMode = PopUpMenuWidthMode.STANDARD;
		PopUpMenu.show(displayData);
	}

	private boolean hasOtherMaps() {
		return !Algorithms.isEmpty(otherIndexItems) || !Algorithms.isEmpty(otherLocalItems);
	}

	private void showOtherMaps() {
		MapActivity activity = getMapActivity();
		if (activity != null) {
			activity.getContextMenu().close();

			List<SelectedMapObject> selectedObjects = new ArrayList<>();
			IContextMenuProvider provider = activity.getMapLayers().getDownloadedRegionsLayer();
			if (!Algorithms.isEmpty(otherIndexItems)) {
				for (IndexItem item : otherIndexItems) {
					selectedObjects.add(new SelectedMapObject(new DownloadMapObject(
							mapObject.getDataObject(), mapObject.getWorldRegion(),
							item, null), provider));
				}
			} else if (!Algorithms.isEmpty(otherLocalItems)) {
				for (LocalItem info : otherLocalItems) {
					selectedObjects.add(new SelectedMapObject(new DownloadMapObject(
							mapObject.getDataObject(), mapObject.getWorldRegion(),
							null, info), provider));
				}
			}
			activity.getContextMenu().getMultiSelectionMenu().show(
					activity.getContextMenu().getLatLon(), selectedObjects);
		}
	}

	private void deleteCurrentFile() {
		// updateData() sets indexItem to the standard map also in a menu for a local file
		if (localItem != null) {
			deleteItem(new File(localItem.getPath()));
		} else if (indexItem != null) {
			deleteItem(backuped ? indexItem.getBackupFile(app) : indexItem.getTargetFile(app));
		}
	}

	@Nullable
	private LocalItem getCurrentLocalItem() {
		return localItem != null ? localItem : indexItem != null ? indexItem.toLocalItem(app) : null;
	}

	private void deactivate() {
		MapActivity mapActivity = getMapActivity();
		LocalItem item = getCurrentLocalItem();
		if (mapActivity == null || item == null) {
			return;
		}
		mapActivity.getContextMenu().close();
		runActivationOperation(mapActivity, BACKUP_OPERATION, item, true);
	}

	private static void runActivationOperation(@NonNull MapActivity mapActivity, @NonNull OperationType type,
	                                           @NonNull LocalItem item, boolean offerUndo) {
		OsmandApplication app = mapActivity.getApp();
		WeakReference<MapActivity> activityRef = new WeakReference<>(mapActivity);
		File backupFile = getBackupFile(app, item);
		OperationListener listener = new OperationListener() {
			@Override
			public void onOperationFinished(@NonNull OperationType type, @NonNull String result) {
				MapActivity activity = activityRef.get();
				if (activity == null || !AndroidUtils.isActivityNotDestroyed(activity)) {
					return;
				}
				activity.refreshMap();
				if (offerUndo) {
					boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP);
					Snackbar snackbar = Snackbar.make(activity.getLayout(), result, Snackbar.LENGTH_LONG)
							.setAction(R.string.shared_string_undo, v -> {
								MapActivity a = activityRef.get();
								LocalItem restored = new LocalItem(backupFile, item.getType());
								if (a != null) {
									runActivationOperation(a, RESTORE_OPERATION, restored, false);
								}
							});
					UiUtilities.setupSnackbar(snackbar, nightMode);
					snackbar.show();
				} else if (!Algorithms.isEmpty(result)) {
					app.showShortToastMessage(result);
				}
			}
		};
		LocalOperationTask task = new LocalOperationTask(app, type, listener) {
			@Override
			protected String doInBackground(BaseLocalItem... params) {
				String result = super.doInBackground(params);
				app.getResourceManager().reloadIndexes(IProgress.EMPTY_PROGRESS, new ArrayList<>());
				app.getDownloadThread().updateLoadedFiles();
				return result;
			}
		};
		OsmAndTaskManager.executeTask(task, item);
	}

	@NonNull
	private static File getBackupFile(@NonNull OsmandApplication app, @NonNull LocalItem item) {
		File dir = item.isHidden(app)
				? app.getAppInternalPath(IndexConstants.HIDDEN_BACKUP_DIR)
				: app.getAppPath(IndexConstants.BACKUP_INDEX_DIR);
		return new File(dir, item.getFile().getName());
	}

	/** A region without a map of its own (e.g. a French region split into departments): the maps of its parts */
	@Nullable
	private MultipleDownloadItem getRegionMultipleDownloadItem() {
		WorldRegion region = mapObject.getWorldRegion();
		DownloadResources indexes = app.getDownloadThread().getIndexes();
		if (region != null && indexes.isDownloadedFromInternet) {
			for (DownloadItem item : indexes.getDownloadItems(region)) {
				if (item instanceof MultipleDownloadItem multipleItem && item.getType() == DownloadActivityType.NORMAL_FILE) {
					return multipleItem;
				}
			}
		}
		return null;
	}

	private void selectRegionMapsToDownload(@NonNull MapActivity mapActivity) {
		MultipleDownloadItem item = getRegionMultipleDownloadItem();
		if (item != null) {
			DateFormat dateFormat = android.text.format.DateFormat.getMediumDateFormat(mapActivity);
			SelectIndexesHelper.showDialog(item, mapActivity, dateFormat, true, MultiSelectionMode.DOWNLOAD,
					indexes -> new DownloadValidationManager(app).startDownload(mapActivity, indexes.toArray(new IndexItem[0])));
		}
	}

	private void openInMapsAndResources() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			LocalItem item = getCurrentLocalItem();
			Intent intent = new Intent(mapActivity, app.getAppCustomization().getDownloadIndexActivity());
			intent.putExtra(DownloadActivity.TAB_TO_OPEN, DownloadActivity.LOCAL_TAB);
			if (item != null) {
				intent.putExtra(DownloadActivity.LOCAL_ITEM_TYPE, item.getType().name());
			}
			mapActivity.startActivity(intent);
		}
	}

	private void restoreFromBackup() {
		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			RestoreFromBackupTask restoreFromBackupTask = null;
			if (localItem != null) {
				restoreFromBackupTask = new RestoreFromBackupTask(mapActivity, localItem);
			} else if (indexItem != null) {
				restoreFromBackupTask = new RestoreFromBackupTask(mapActivity, indexItem);
			}
			if (restoreFromBackupTask != null) {
				RestoreFromBackupTask task = restoreFromBackupTask;
				LocalItem item = localItem != null ? localItem : indexItem.toLocalItem(app);
				if (item != null) {
					// the free version asks first when the map makes another region free
					new FreeRegionActivationDialog(app).activate(mapActivity, new LocalItem[] {item},
							activated -> OsmAndTaskManager.executeTask(task));
				} else {
					OsmAndTaskManager.executeTask(task);
				}
			}
		}
	}

	private DownloadActivityType getDownloadActivityType() {
		if (indexItem != null) {
			return indexItem.getType();
		} else if (localItem != null) {
			if (localItem.getType() == LocalItemType.MAP_DATA) {
				return DownloadActivityType.NORMAL_FILE;
			} else if (localItem.getType() == LocalItemType.ROAD_DATA) {
				return DownloadActivityType.ROADS_FILE;
			} else if (localItem.getType() == LocalItemType.TERRAIN_DATA) {
				if (SrtmDownloadItem.isSrtmFile(localItem.getFileName())) {
					return SRTM_COUNTRY_FILE;
				} else if (localItem.getFileName().endsWith(TIF_EXT)) {
					return DownloadActivityType.GEOTIFF_FILE;
				}
			} else if (localItem.getType() == LocalItemType.WIKI_AND_TRAVEL_MAPS) {
				if (localItem.getFileName().endsWith(BINARY_WIKI_MAP_INDEX_EXT)) {
					return DownloadActivityType.WIKIPEDIA_FILE;
				} else {
					return DownloadActivityType.WIKIVOYAGE_FILE;
				}
			} else if (localItem.getType() == LocalItemType.TTS_VOICE_DATA
					|| localItem.getType() == LocalItemType.VOICE_DATA) {
				return DownloadActivityType.VOICE_FILE;
			} else if (localItem.getType() == LocalItemType.FONT_DATA) {
				return DownloadActivityType.FONT_FILE;
			} else if (localItem.getType() == LocalItemType.DEPTH_DATA) {
				return DownloadActivityType.DEPTH_MAP_FILE;
			}
		}
		return null;
	}

	private static class RestoreFromBackupTask extends AsyncTask<Void, Void, Void> {

		private final WeakReference<MapActivity> mapActivityRef;
		private final OsmandApplication app;

		private LocalItem localItem;
		private IndexItem indexItem;

		RestoreFromBackupTask(@NonNull MapActivity mapActivity, @NonNull LocalItem LocalItem) {
			this.mapActivityRef = new WeakReference<>(mapActivity);
			this.app = mapActivity.getApp();
			this.localItem = LocalItem;
		}

		RestoreFromBackupTask(@NonNull MapActivity mapActivity, @NonNull IndexItem indexItem) {
			this.mapActivityRef = new WeakReference<>(mapActivity);
			this.app = mapActivity.getApp();
			this.indexItem = indexItem;
		}

		@Override
		protected void onPreExecute() {
			MapActivity mapActivity = mapActivityRef.get();
			if (mapActivity != null) {
				mapActivity.getContextMenu().close();
			}
		}

		@Override
		protected Void doInBackground(Void... params) {
			if (localItem != null) {
				LocalItem info = localItem;
				if (move(new File(info.getPath()), getFileToRestore(info))) {
					app.getResourceManager().reloadIndexes(IProgress.EMPTY_PROGRESS, new ArrayList<>());
					app.getDownloadThread().updateLoadedFiles();
				}
			} else if (indexItem != null) {
				if (move(indexItem.getBackupFile(app), indexItem.getTargetFile(app))) {
					app.getResourceManager().reloadIndexes(IProgress.EMPTY_PROGRESS, new ArrayList<>());
					app.getDownloadThread().updateLoadedFiles();
				}
			}
			return null;
		}

		protected void onPostExecute(Void result) {
			MapActivity mapActivity = mapActivityRef.get();
			if (mapActivity != null) {
				mapActivity.refreshMap();
			}
		}

		@NonNull
		private File getFileToRestore(@NonNull LocalItem item) {
			String fileName = item.getFileName();
			if (item.isBackuped(app)) {
				File parent = new File(item.getPath()).getParentFile();
				if (item.getType() == LocalItemType.MAP_DATA) {
					parent = app.getAppPath(IndexConstants.MAPS_PATH);
				} else if (item.getType() == LocalItemType.ROAD_DATA) {
					parent = app.getAppPath(IndexConstants.ROADS_INDEX_DIR);
				} else if (item.getType() == LocalItemType.TILES_DATA) {
					if (fileName.endsWith(IndexConstants.TIF_EXT)) {
						parent = app.getAppPath(IndexConstants.GEOTIFF_DIR);
					} else {
						parent = app.getAppPath(IndexConstants.TILES_INDEX_DIR);
					}
				} else if (item.getType() == LocalItemType.TERRAIN_DATA) {
					if (SrtmDownloadItem.isSrtmFile(localItem.getFileName())) {
						parent = app.getAppPath(IndexConstants.SRTM_INDEX_DIR);
					} else if (localItem.getFileName().endsWith(TIF_EXT)) {
						parent = app.getAppPath(IndexConstants.GEOTIFF_DIR);
					}
				} else if (item.getType() == LocalItemType.WIKI_AND_TRAVEL_MAPS) {
					if (fileName.endsWith(BINARY_WIKI_MAP_INDEX_EXT)) {
						parent = app.getAppPath(IndexConstants.WIKI_INDEX_DIR);
					} else {
						parent = app.getAppPath(IndexConstants.WIKIVOYAGE_INDEX_DIR);
					}
				} else if (item.getType() == LocalItemType.TTS_VOICE_DATA) {
					parent = app.getAppPath(IndexConstants.VOICE_INDEX_DIR);
				} else if (item.getType() == LocalItemType.VOICE_DATA) {
					parent = app.getAppPath(IndexConstants.VOICE_INDEX_DIR);
				} else if (item.getType() == LocalItemType.DEPTH_DATA) {
					parent = app.getAppPath(IndexConstants.NAUTICAL_INDEX_DIR);
				}
				return new File(parent, fileName);
			}
			return new File(item.getPath());
		}

		private boolean move(File from, File to) {
			if (!to.getParentFile().exists()) {
				if (!to.getParentFile().mkdirs()) {
					return false;
				}
			}
			return from.renameTo(to);
		}
	}
}
