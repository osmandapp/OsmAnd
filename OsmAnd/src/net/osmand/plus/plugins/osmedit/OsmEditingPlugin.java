package net.osmand.plus.plugins.osmedit;

import static net.osmand.aidlapi.OsmAndCustomizationConstants.*;
import static net.osmand.osm.edit.Entity.POI_TYPE_TAG;
import static net.osmand.plus.widgets.ctxmenu.data.ContextMenuItem.INVALID_ID;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.SpannableString;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.snackbar.Snackbar;

import net.osmand.NativeLibrary.RenderedObject;
import net.osmand.PlatformUtil;
import net.osmand.binary.ObfConstants;
import net.osmand.data.Amenity;
import net.osmand.data.BaseDetailsObject;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.data.TransportStop;
import net.osmand.osm.PoiType;
import net.osmand.osm.edit.Entity;
import net.osmand.osm.edit.Entity.EntityType;
import net.osmand.osm.edit.Node;
import net.osmand.osm.edit.Way;
import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.activities.TabActivity;
import net.osmand.plus.base.SelectionBottomSheet.DialogStateListener;
import net.osmand.plus.base.SelectionBottomSheet.SelectableItem;
import net.osmand.plus.configmap.ConfigureMapMenu;
import net.osmand.plus.dashboard.DashboardOnMap;
import net.osmand.plus.dashboard.DashboardType;
import net.osmand.plus.dashboard.tools.DashFragmentData;
import net.osmand.plus.mapcontextmenu.BuildRowAttrs;
import net.osmand.plus.mapcontextmenu.MenuBuilder;
import net.osmand.plus.mapcontextmenu.MenuController;
import net.osmand.plus.mapcontextmenu.controllers.AmenityMenuController;
import net.osmand.plus.mapcontextmenu.controllers.RenderedObjectMenuController;
import net.osmand.plus.measurementtool.LoginBottomSheetFragment;
import net.osmand.plus.myplaces.MyPlacesActivity;
import net.osmand.plus.plugins.OsmandPlugin;
import net.osmand.plus.plugins.osmedit.asynctasks.LoadEntityTask;
import net.osmand.plus.plugins.osmedit.data.OpenstreetmapPoint;
import net.osmand.plus.plugins.osmedit.data.OsmNotesPoint;
import net.osmand.plus.plugins.osmedit.data.OsmPoint;
import net.osmand.plus.plugins.osmedit.data.OsmPoint.Action;
import net.osmand.plus.plugins.osmedit.dialogs.EditPoiDialogFragment;
import net.osmand.plus.plugins.osmedit.dialogs.SendGpxBottomSheetFragment;
import net.osmand.plus.plugins.osmedit.dialogs.UploadMultipleGPXBottomSheet;
import net.osmand.plus.plugins.osmedit.fragments.DashOsmEditsFragment;
import net.osmand.plus.plugins.osmedit.fragments.OsmEditsFragment;
import net.osmand.plus.plugins.osmedit.helpers.OpenstreetmapLocalUtil;
import net.osmand.plus.plugins.osmedit.helpers.OpenstreetmapRemoteUtil;
import net.osmand.plus.plugins.osmedit.helpers.OpenstreetmapsDbHelper;
import net.osmand.plus.plugins.osmedit.helpers.OsmBugsDbHelper;
import net.osmand.plus.plugins.osmedit.helpers.OsmBugsLocalUtil;
import net.osmand.plus.plugins.osmedit.helpers.OsmBugsRemoteUtil;
import net.osmand.plus.plugins.osmedit.quickactions.AddOSMBugAction;
import net.osmand.plus.plugins.osmedit.quickactions.AddPOIAction;
import net.osmand.plus.plugins.osmedit.quickactions.ShowHideOSMBugAction;
import net.osmand.plus.plugins.osmedit.quickactions.ShowHideOSMEditsAction;
import net.osmand.plus.quickaction.QuickActionType;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.settings.fragments.SettingsScreenType;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.widgets.ctxmenu.ContextMenuAdapter;
import net.osmand.plus.widgets.ctxmenu.callback.ItemClickListener;
import net.osmand.plus.widgets.ctxmenu.callback.OnDataChangeUiAdapter;
import net.osmand.plus.widgets.ctxmenu.callback.OnRowItemClick;
import net.osmand.plus.widgets.ctxmenu.data.ContextMenuItem;
import net.osmand.plus.widgets.popup.PopUpMenuItem;
import net.osmand.plus.widgets.popup.PopUpMenuItem.Builder;
import net.osmand.render.RenderingRuleProperty;
import net.osmand.shared.gpx.TrackItem;
import net.osmand.shared.io.KFile;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import gnu.trove.list.array.TIntArrayList;

public class OsmEditingPlugin extends OsmandPlugin {

	private static final Log LOG = PlatformUtil.getLog(OsmEditingPlugin.class);
	public static final int OSM_EDIT_TAB = R.string.osm_edits;
	public static final String OSMAND_TAG = "osmand";
	public static final String OSM_MAPPER_PREFIX = "OSMMapper";
	public static final String RENDERING_CATEGORY_OSM_ASSISTANT = "osm_assistant";

	public final OsmandPreference<String> OSM_USER_NAME_OR_EMAIL;
	public final OsmandPreference<String> OSM_USER_DISPLAY_NAME;
	public final CommonPreference<UploadVisibility> OSM_UPLOAD_VISIBILITY;

	public final OsmandPreference<String> USER_OSM_BUG_NAME;
	public final OsmandPreference<String> OSM_USER_PASSWORD;
	public final OsmandPreference<String> OSM_USER_ACCESS_TOKEN;
	public final OsmandPreference<String> OSM_USER_ACCESS_TOKEN_SECRET;

	public final OsmandPreference<Boolean> OFFLINE_EDITION;
	public final OsmandPreference<Boolean> OSM_USE_DEV_URL;

	public final OsmandPreference<Boolean> SHOW_OSM_BUGS;
	public final OsmandPreference<Boolean> SHOW_OSM_EDITS;
	public final CommonPreference<Boolean> SHOW_CLOSED_OSM_BUGS;
	public final CommonPreference<Integer> SHOW_OSM_BUGS_MIN_ZOOM;

	// Constants for determining the order of items in the additional actions context menu
	private static final int CREATE_POI_ITEM_ORDER = 7300;
	private static final int MODIFY_POI_ITEM_ORDER = 7300;
	private static final int MODIFY_OSM_CHANGE_ITEM_ORDER = 7300;
	private static final int COPY_POI_ITEM_ORDER = 7400;
	private static final int PASTE_POI_ITEM_ORDER = 7500;
	private static final int OPEN_IN_OSM_EDITOR_ITEM_ORDER = 7550;
	private static final int OPEN_OSM_NOTE_ITEM_ORDER = 7600;
	private static final int MODIFY_OSM_NOTE_ITEM_ORDER = 7600;

	// Tags that describe this exact object or its exact place, so a copy placed elsewhere must not keep them
	private static final Set<String> NOT_COPYABLE_POI_TAGS = Set.of(
			"addr:housenumber", "addr:housename", "addr:street", "addr:place", "addr:unit",
			"addr:door", "addr:floor", "addr:flats", "addr:conscriptionnumber", "addr:streetnumber",
			"wikidata", "wikipedia", "wikimedia_commons", "image", "mapillary", "panoramax",
			"survey:date", "start_date", "note", "fixme", "FIXME");
	private static final double OSM_EDITOR_AREA_SIZE = 0.001;

	// Tags of the building or area a POI is mapped as, which a copy pasted as a node must not keep
	private static final Set<String> AREA_POI_TAGS = Set.of("building", "area", "indoor", "height", "min_height");

	private OpenstreetmapsDbHelper dbpoi;
	private OsmBugsDbHelper dbbug;
	private OpenstreetmapLocalUtil localUtil;
	private OpenstreetmapRemoteUtil remoteUtil;
	private OsmBugsRemoteUtil remoteNotesUtil;
	private OsmBugsLocalUtil localNotesUtil;
	@Nullable
	private Map<String, String> copiedPoiTags;

	private OsmBugsLayer osmBugsLayer;
	private OsmEditsLayer osmEditsLayer;

	public OsmEditingPlugin(OsmandApplication app) {
		super(app);

		OSM_USER_NAME_OR_EMAIL = registerStringPreference("user_name", "").makeGlobal();
		OSM_USER_DISPLAY_NAME = registerStringPreference("user_display_name", "").makeGlobal();
		OSM_UPLOAD_VISIBILITY = registerEnumStringPreference("upload_visibility", UploadVisibility.getDefaultValue(), UploadVisibility.getAvailableValues(), UploadVisibility.class).makeGlobal().makeShared();

		USER_OSM_BUG_NAME = registerStringPreference("user_osm_bug_name", "NoName/OsmAnd").makeGlobal().makeShared();
		OSM_USER_PASSWORD = registerStringPreference("user_password", "").makeGlobal();
		OSM_USER_ACCESS_TOKEN = registerStringPreference("user_access_token", "").makeGlobal();
		OSM_USER_ACCESS_TOKEN_SECRET = registerStringPreference("user_access_token_secret", "").makeGlobal();

		OFFLINE_EDITION = registerBooleanPreference("offline_osm_editing", true).makeGlobal().makeShared();
		OSM_USE_DEV_URL = registerBooleanPreference("use_dev_url", false).makeGlobal();

		SHOW_OSM_BUGS = registerBooleanPreference("show_osm_bugs", false).makeProfile().cache();
		SHOW_OSM_EDITS = registerBooleanPreference("show_osm_edits", true).makeProfile().cache();
		SHOW_CLOSED_OSM_BUGS = registerBooleanPreference("show_closed_osm_bugs", false).makeProfile().cache();
		SHOW_OSM_BUGS_MIN_ZOOM = registerIntPreference("show_osm_bugs_min_zoom", 8).makeProfile().cache();
	}

	@Override
	public String getId() {
		return PLUGIN_OSMAND_EDITING;
	}

	@NonNull
	public OpenstreetmapsDbHelper getDBPOI() {
		if (dbpoi == null) {
			dbpoi = new OpenstreetmapsDbHelper(app);
		}
		return dbpoi;
	}

	@NonNull
	public OpenstreetmapLocalUtil getPoiModificationLocalUtil() {
		if (localUtil == null) {
			localUtil = new OpenstreetmapLocalUtil(this);
		}
		return localUtil;
	}

	@NonNull
	public OpenstreetmapRemoteUtil getPoiModificationRemoteUtil() {
		if (remoteUtil == null) {
			remoteUtil = new OpenstreetmapRemoteUtil(app);
		}
		return remoteUtil;
	}

	@NonNull
	public OsmBugsRemoteUtil getOsmNotesRemoteUtil() {
		if (remoteNotesUtil == null) {
			remoteNotesUtil = new OsmBugsRemoteUtil(app);
		}
		return remoteNotesUtil;
	}

	@NonNull
	public OsmBugsLocalUtil getOsmNotesLocalUtil() {
		if (localNotesUtil == null) {
			localNotesUtil = new OsmBugsLocalUtil(app, getDBBug());
		}
		return localNotesUtil;
	}

	public String getOsmUrl() {
		String osmUrl;
		if (OSM_USE_DEV_URL.get()) {
			osmUrl = "https://master.apis.dev.openstreetmap.org/";
		} else {
			osmUrl = "https://api.openstreetmap.org/";
		}
		return osmUrl;
	}

	@NonNull
	public OsmBugsDbHelper getDBBug() {
		if (dbbug == null) {
			dbbug = new OsmBugsDbHelper(app);
		}
		return dbbug;
	}

	@Override
	protected List<QuickActionType> getQuickActionTypes() {
		List<QuickActionType> quickActionTypes = new ArrayList<>();
		quickActionTypes.add(AddPOIAction.TYPE);
		quickActionTypes.add(AddOSMBugAction.TYPE);
		quickActionTypes.add(ShowHideOSMBugAction.TYPE);
		quickActionTypes.add(ShowHideOSMEditsAction.TYPE);
		return quickActionTypes;
	}

	@Override
	public void updateLayers(@NonNull Context context, @Nullable MapActivity mapActivity) {
		OsmandMapTileView mapView = app.getOsmandMap().getMapView();
		if (isActive()) {
			if (osmBugsLayer == null) {
				registerLayers(context, mapActivity);
			}
			if (mapView.getLayers().contains(osmEditsLayer) != SHOW_OSM_EDITS.get()) {
				if (SHOW_OSM_EDITS.get()) {
					mapView.addLayer(osmEditsLayer, 3.5f);
				} else {
					mapView.removeLayer(osmEditsLayer);
				}
			}
			if (mapView.getLayers().contains(osmBugsLayer) != SHOW_OSM_BUGS.get()) {
				if (SHOW_OSM_BUGS.get()) {
					mapView.addLayer(osmBugsLayer, 2);
				} else {
					mapView.removeLayer(osmBugsLayer);
				}
			}
		} else {
			if (osmBugsLayer != null) {
				mapView.removeLayer(osmBugsLayer);
			}
			if (osmEditsLayer != null) {
				mapView.removeLayer(osmEditsLayer);
			}
		}
	}

	@Override
	public void registerLayers(@NonNull Context context, @Nullable MapActivity mapActivity) {
		if (osmBugsLayer != null) {
			app.getOsmandMap().getMapView().removeLayer(osmBugsLayer);
		}
		if (osmEditsLayer != null) {
			app.getOsmandMap().getMapView().removeLayer(osmEditsLayer);
		}
		osmBugsLayer = new OsmBugsLayer(context, this);
		osmEditsLayer = new OsmEditsLayer(context, this);
	}

	public OsmEditsLayer getOsmEditsLayer(@NonNull MapActivity mapActivity) {
		if (osmEditsLayer == null) {
			registerLayers(mapActivity, mapActivity);
		}
		return osmEditsLayer;
	}

	public OsmBugsLayer getBugsLayer(@NonNull MapActivity mapActivity) {
		if (osmBugsLayer == null) {
			registerLayers(mapActivity, mapActivity);
		}
		return osmBugsLayer;
	}

	@Nullable
	@Override
	public SettingsScreenType getSettingsScreenType() {
		return SettingsScreenType.OPEN_STREET_MAP_EDITING;
	}

	@Override
	public String getPrefsDescription() {
		return app.getString(R.string.osm_editing_prefs_descr);
	}

	@Override
	public void registerMapContextMenuActions(@NonNull MapActivity mapActivity,
											  double latitude,
											  double longitude,
											  @NonNull ContextMenuAdapter adapter,
											  Object selectedObj, boolean configureMenu) {
		ItemClickListener listener = (uiAdapter, view, item, isChecked) -> {
			int resId = item.getTitleId();
			if (resId == R.string.context_menu_item_create_poi) {
				EditPoiDialogFragment.showAddPoiInstance(mapActivity, latitude, longitude);
			} else if (resId == R.string.context_menu_item_open_note) {
				openOsmNote(mapActivity, latitude, longitude, "", false);
			} else if (resId == R.string.context_menu_item_modify_note) {
				modifyOsmNote(mapActivity, (OsmNotesPoint) selectedObj);
			} else if (resId == R.string.poi_context_menu_modify) {
				Amenity amenity = getAmenity(selectedObj);
				if (amenity != null) {
					EditPoiDialogFragment.showEditInstance(mapActivity, amenity);
				} else if (selectedObj instanceof MapObject mapObject) {
					EditPoiDialogFragment.showEditInstance(mapActivity, mapObject);
				}
			} else if (resId == R.string.poi_context_menu_modify_osm_change) {
				Entity entity = ((OpenstreetmapPoint) selectedObj).getEntity();
				EditPoiDialogFragment.showInstance(mapActivity, entity, false);
			} else if (resId == R.string.copy_poi) {
				copyPoi(mapActivity, selectedObj);
			} else if (resId == R.string.paste_poi) {
				pastePoi(mapActivity, latitude, longitude);
			} else if (resId == R.string.open_in_osm_editor) {
				AndroidUtils.startActivityIfSafe(mapActivity, createOsmEditorIntent(new LatLon(latitude, longitude), selectedObj));
			}
			return true;
		};
		boolean isEditable = false;
		Amenity amenity = getAmenity(selectedObj);
		if (amenity != null) {
			if (!amenity.getType().isWiki()) {
				if (settings.isInternetConnectionAvailable() && ObfConstants.isOsmUrlAvailable(amenity)) {
					isEditable = true;
				} else {
					PoiType poiType = amenity.getType().getPoiTypeByKeyName(amenity.getSubType());
					isEditable = poiType != null && !poiType.isNotEditableOsm();
				}
			}
		} else if (selectedObj instanceof MapObject) {
			isEditable = ObfConstants.isOsmUrlAvailable((MapObject) selectedObj);
		}
		boolean isOsmChange = selectedObj instanceof OpenstreetmapPoint point && point.getAction() != Action.DELETE;
		if (isEditable) {
			adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_CREATE_POI)
					.setTitleId(R.string.poi_context_menu_modify, mapActivity)
					.setIcon(R.drawable.ic_action_edit_dark)
					.setOrder(MODIFY_POI_ITEM_ORDER)
					.setListener(listener));
		} else if (isOsmChange) {
			adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_CREATE_POI)
					.setTitleId(R.string.poi_context_menu_modify_osm_change, mapActivity)
					.setIcon(R.drawable.ic_action_edit_dark)
					.setOrder(MODIFY_OSM_CHANGE_ITEM_ORDER)
					.setListener(listener));
		} else {
			adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_CREATE_POI)
					.setTitleId(R.string.context_menu_item_create_poi, mapActivity)
					.setIcon(R.drawable.ic_action_plus_dark)
					.setOrder(CREATE_POI_ITEM_ORDER)
					.setListener(listener));
			if (copiedPoiTags != null || configureMenu) {
				adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_PASTE_POI)
						.setTitleId(R.string.paste_poi, mapActivity)
						.setIcon(R.drawable.ic_action_clipboard_notes)
						.setOrder(PASTE_POI_ITEM_ORDER)
						.setListener(listener));
			}
		}
		if (isEditable || isOsmChange || configureMenu) {
			adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_COPY_POI)
					.setTitleId(R.string.copy_poi, mapActivity)
					.setIcon(R.drawable.ic_action_copy)
					.setOrder(COPY_POI_ITEM_ORDER)
					.setListener(listener));
		}
		if (isOsmEditorInstalled()) {
			adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_OPEN_IN_OSM_EDITOR)
					.setTitleId(R.string.open_in_osm_editor, mapActivity)
					.setIcon(R.drawable.ic_action_external_link)
					.setOrder(OPEN_IN_OSM_EDITOR_ITEM_ORDER)
					.setListener(listener));
		}
		if (selectedObj instanceof OsmNotesPoint) {
			adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_OPEN_OSM_NOTE)
					.setTitleId(R.string.context_menu_item_modify_note, mapActivity)
					.setIcon(R.drawable.ic_action_edit_dark)
					.setOrder(MODIFY_OSM_NOTE_ITEM_ORDER)
					.setListener(listener));
		} else {
			adapter.addItem(new ContextMenuItem(MAP_CONTEXT_MENU_OPEN_OSM_NOTE)
					.setTitleId(R.string.context_menu_item_open_note, mapActivity)
					.setIcon(R.drawable.ic_action_osm_note_add)
					.setOrder(OPEN_OSM_NOTE_ITEM_ORDER)
					.setListener(listener));
		}
	}

	private boolean isOsmEditorInstalled() {
		Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("josm:/load_and_zoom"));
		return intent.resolveActivity(app.getPackageManager()) != null;
	}

	/**
	 * Loads the surroundings and selects the object, see https://josm.openstreetmap.de/wiki/Help/RemoteControlCommands
	 */
	@NonNull
	private Intent createOsmEditorIntent(@NonNull LatLon location, @Nullable Object selectedObj) {
		String select = null;
		MapObject object = selectedObj instanceof RenderedObject renderedObject ? renderedObject
				: selectedObj != null ? getAmenity(selectedObj) : null;
		boolean wiki = object instanceof Amenity amenity && amenity.getType().isWiki();
		EntityType type = object != null && !wiki ? ObfConstants.getOsmEntityType(object) : null;
		if (type != null) {
			select = type.name().toLowerCase(Locale.US) + ObfConstants.getOsmObjectId(object);
			location = getNearestVertex(object, location);
		}
		Uri.Builder uri = new Uri.Builder().scheme("josm").path("/load_and_zoom")
				.appendQueryParameter("left", String.valueOf(location.getLongitude() - OSM_EDITOR_AREA_SIZE))
				.appendQueryParameter("right", String.valueOf(location.getLongitude() + OSM_EDITOR_AREA_SIZE))
				.appendQueryParameter("top", String.valueOf(location.getLatitude() + OSM_EDITOR_AREA_SIZE))
				.appendQueryParameter("bottom", String.valueOf(location.getLatitude() - OSM_EDITOR_AREA_SIZE));
		if (select != null) {
			uri.appendQueryParameter("select", select);
		}
		return new Intent(Intent.ACTION_VIEW, uri.build());
	}

	/**
	 * The server sends a way only if one of its nodes is in the area, which the middle of a park may be far from.
	 */
	@NonNull
	private LatLon getNearestVertex(@NonNull MapObject object, @NonNull LatLon location) {
		TIntArrayList x = object instanceof RenderedObject renderedObject ? renderedObject.getX() : ((Amenity) object).getX();
		TIntArrayList y = object instanceof RenderedObject renderedObject ? renderedObject.getY() : ((Amenity) object).getY();
		LatLon nearest = null;
		for (int i = 0; i < x.size(); i++) {
			LatLon vertex = new LatLon(MapUtils.get31LatitudeY(y.get(i)), MapUtils.get31LongitudeX(x.get(i)));
			if (nearest == null || MapUtils.getDistance(location, vertex) < MapUtils.getDistance(location, nearest)) {
				nearest = vertex;
			}
		}
		return nearest != null ? nearest : location;
	}

	private void copyPoi(@NonNull MapActivity mapActivity, @Nullable Object selectedObj) {
		if (selectedObj instanceof OpenstreetmapPoint point) {
			onPoiCopied(mapActivity, point.getEntity());
			return;
		}
		Amenity amenity = selectedObj != null ? getAmenity(selectedObj) : null;
		MapObject mapObject = amenity != null ? amenity
				: selectedObj instanceof MapObject object ? object : null;
		if (mapObject == null) {
			return;
		}
		LoadEntityTask task = new LoadEntityTask(app, mapObject, entity -> {
			if (!AndroidUtils.isActivityNotDestroyed(mapActivity)) {
				return true;
			}
			if (entity != null) {
				onPoiCopied(mapActivity, entity);
			} else {
				app.showToastMessage(R.string.poi_cannot_be_found);
			}
			return true;
		});
		OsmAndTaskManager.executeTask(task);
	}

	private void onPoiCopied(@NonNull MapActivity mapActivity, @NonNull Entity entity) {
		copiedPoiTags = getCopyableTags(entity);
		mapActivity.getContextMenu().close();
		showPastePoiSnackbar(mapActivity);
	}

	@NonNull
	private Map<String, String> getCopyableTags(@NonNull Entity entity) {
		boolean isWay = entity instanceof Way;
		Map<String, String> tags = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : entity.getTags().entrySet()) {
			String key = entry.getKey();
			if (!key.startsWith(Entity.REMOVE_TAG_PREFIX) && !isNotCopyableTag(key)
					&& !(isWay && isAreaTag(key))) {
				tags.put(key, entry.getValue());
			}
		}
		return tags;
	}

	private boolean isNotCopyableTag(@NonNull String key) {
		return NOT_COPYABLE_POI_TAGS.contains(key) || key.startsWith("check_date");
	}

	private boolean isAreaTag(@NonNull String key) {
		return AREA_POI_TAGS.contains(key) || key.startsWith("building:") || key.startsWith("roof:");
	}

	private void showPastePoiSnackbar(@NonNull MapActivity mapActivity) {
		boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP);
		Snackbar snackbar = Snackbar.make(mapActivity.getLayout(), R.string.poi_copied_paste_hint, Snackbar.LENGTH_LONG);
		UiUtilities.setupSnackbar(snackbar, nightMode, 3);
		snackbar.show();
	}

	private void pastePoi(@NonNull MapActivity mapActivity, double latitude, double longitude) {
		if (copiedPoiTags != null) {
			Node node = new Node(latitude, longitude, -1);
			node.replaceTags(copiedPoiTags);
			EditPoiDialogFragment.showInstance(mapActivity, node, true);
		}
	}

	@Nullable
	private Amenity getAmenity(@NonNull Object selectedObj) {
		if (selectedObj instanceof Amenity amenity) {
			return amenity;
		} else if (selectedObj instanceof TransportStop stop) {
			return stop.getAmenity();
		} else if (selectedObj instanceof BaseDetailsObject detailsObject) {
			return detailsObject.getSyntheticAmenity();
		}
		return null;
	}

	public void openOsmNote(@NonNull MapActivity mapActivity, double latitude, double longitude,
	                        String message, boolean autofill) {
		if (osmBugsLayer == null) {
			registerLayers(mapActivity, mapActivity);
		}
		osmBugsLayer.openBug(mapActivity, latitude, longitude, message, autofill);
	}

	public void modifyOsmNote(@NonNull MapActivity mapActivity, OsmNotesPoint point) {
		if (osmBugsLayer == null) {
			registerLayers(mapActivity, mapActivity);
		}
		osmBugsLayer.modifyBug(mapActivity, point);
	}

	@NonNull
	public OsmBugsLayer getOsmBugsLayer() {
		return osmBugsLayer;
	}

	@NonNull
	public OsmEditsLayer getOsmEditsLayer() {
		return osmEditsLayer;
	}

	@Override
	public void addMyPlacesTab(MyPlacesActivity myPlacesActivity, List<TabActivity.TabItem> mTabs, Intent intent) {
		mTabs.add(myPlacesActivity.getTabIndicator(OSM_EDIT_TAB, OsmEditsFragment.class));
		if (intent != null && "OSM".equals(intent.getStringExtra("TAB"))) {
			app.getSettings().FAVORITES_TAB.set(OSM_EDIT_TAB);
		}
	}

	@Override
	protected void registerConfigureMapCategoryActions(@NonNull ContextMenuAdapter adapter,
	                                                   @NonNull MapActivity mapActivity,
	                                                   @NonNull List<RenderingRuleProperty> customRules) {
		adapter.addItem(new ContextMenuItem(OPEN_STREET_MAP_CATEGORY_ID)
				.setCategory(true)
				.setTitleId(R.string.shared_string_open_street_map, mapActivity)
				.setLayout(R.layout.list_group_title_with_switch));

		adapter.addItem(new ContextMenuItem(OSM_NOTES)
				.setTitleId(R.string.layer_osm_bugs, mapActivity)
				.setSelected(SHOW_OSM_BUGS.get())
				.setIcon(R.drawable.ic_action_osm_note)
				.setColor(app, SHOW_OSM_BUGS.get() ? R.color.osmand_orange : INVALID_ID)
				.setSecondaryIcon(R.drawable.ic_action_additional_option)
				.setListener(new OnRowItemClick() {

					@Override
					public boolean onRowItemClick(@NonNull OnDataChangeUiAdapter uiAdapter,
					                              @NonNull View view, @NotNull ContextMenuItem item) {
						if (item.getTitleId() == R.string.layer_osm_bugs) {
							DashboardOnMap dashboard = mapActivity.getDashboard();
							dashboard.setDashboardVisibility(true, DashboardType.OSM_NOTES, AndroidUtils.getCenterViewCoordinates(view));
							return false;
						}
						return true;
					}

					@Override
					public boolean onContextMenuClick(OnDataChangeUiAdapter uiAdapter,
					                                  @Nullable View view, @NotNull ContextMenuItem item,
					                                  boolean isChecked) {
						if (item.getTitleId() == R.string.layer_osm_bugs) {
							SHOW_OSM_BUGS.set(isChecked);
							item.setColor(app, SHOW_OSM_BUGS.get() ? R.color.osmand_orange : INVALID_ID);
							uiAdapter.onDataSetChanged();
							updateLayers(mapActivity, mapActivity);
						}
						return true;
					}
				})
				.setItemDeleteAction(SHOW_OSM_BUGS));

		adapter.addItem(new ContextMenuItem(OSM_EDITS)
				.setTitleId(R.string.layer_osm_edits, mapActivity)
				.setSelected(SHOW_OSM_EDITS.get())
				.setIcon(R.drawable.ic_action_openstreetmap_logo)
				.setColor(app, SHOW_OSM_EDITS.get() ? R.color.osmand_orange : INVALID_ID)
				.setListener(new OnRowItemClick() {
					@Override
					public boolean onContextMenuClick(@Nullable OnDataChangeUiAdapter uiAdapter, @Nullable View view, @NotNull ContextMenuItem item, boolean isChecked) {
						OsmandPreference<Boolean> showOsmEdits = SHOW_OSM_EDITS;
						showOsmEdits.set(isChecked);
						item.setColor(app, showOsmEdits.get() ? R.color.osmand_orange : INVALID_ID);
						uiAdapter.onDataSetChanged();
						updateLayers(mapActivity, mapActivity);
						return true;
					}
				})
				.setItemDeleteAction(SHOW_OSM_EDITS));

		boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP);
		Iterator<RenderingRuleProperty> iterator = customRules.iterator();
		while (iterator.hasNext()) {
			RenderingRuleProperty property = iterator.next();
			if (RENDERING_CATEGORY_OSM_ASSISTANT.equals(property.getCategory())) {
				iterator.remove();
				String id = OPEN_STREET_MAP_ITEMS_ID_SCHEME + property.getAttrName();
				adapter.addItem(ConfigureMapMenu.createRenderingProperty(mapActivity, INVALID_ID, property, id, nightMode));
			}
		}
	}

	@Nullable
	@Override
	protected String getRenderPropertyPrefix() {
		return OSM_MAPPER_PREFIX;
	}

	@Override
	public CharSequence getDescription(boolean linksEnabled) {
		String docsUrl = app.getString(R.string.docs_plugin_osm);
		String description = app.getString(R.string.osm_editing_plugin_description, docsUrl);
		return linksEnabled ? UiUtilities.createUrlSpannable(app, description, docsUrl) : description;
	}

	@Override
	public void optionsMenuFragment(FragmentActivity activity, Fragment fragment, Set<TrackItem> selectedItems, List<PopUpMenuItem> items) {
		String title = app.getString(R.string.upload_to_openstreetmap);
		items.add(new Builder(app)
				.setTitle(title)
				.setIcon(app.getUIUtilities().getThemedIcon(R.drawable.ic_action_upload_to_openstreetmap))
				.setOnClickListener(v -> {
					if (selectedItems.isEmpty()) {
						String message = app.getString(R.string.local_index_no_items_to_do, title.toLowerCase());
						app.showShortToastMessage(Algorithms.capitalizeFirstLetter(message));
					} else {
						showUploadConfirmationDialog(activity, fragment, selectedItems);
					}
				})
				.create()
		);
	}

	private void showUploadConfirmationDialog(@NonNull FragmentActivity activity, @NonNull Fragment fragment, @NonNull Set<TrackItem> trackItems) {
		long[] size = new long[1];
		List<SelectableItem<TrackItem>> items = new ArrayList<>();
		for (TrackItem gpxInfo : trackItems) {
			KFile file = gpxInfo.getFile();
			if (file != null) {
				SelectableItem<TrackItem> item = new SelectableItem<>();
				item.setObject(gpxInfo);
				item.setTitle(gpxInfo.getName());
				item.setIconId(R.drawable.ic_notification_track);

				items.add(item);
				size[0] += file.length();
			}
		}
		FragmentManager manager = activity.getSupportFragmentManager();
		UploadMultipleGPXBottomSheet dialog = UploadMultipleGPXBottomSheet.showInstance(manager, items, items);
		if (dialog != null) {
			dialog.setDialogStateListener(new DialogStateListener() {
				@Override
				public void onDialogCreated() {
					dialog.setTitle(app.getString(R.string.upload_to_openstreetmap));
					dialog.setApplyButtonTitle(app.getString(R.string.shared_string_continue));
					String total = app.getString(R.string.shared_string_total);
					dialog.setTitleDescription(app.getString(R.string.ltr_or_rtl_combine_via_colon, total,
							AndroidUtils.formatSize(app, size[0])));
				}
			});
			dialog.setOnApplySelectionListener(selectedItems -> {
				List<File> files = new ArrayList<>();
				for (SelectableItem<TrackItem> item : selectedItems) {
					KFile file = item.getObject().getFile();
					if (file != null) {
						files.add(SharedUtil.jFile(file));
					}
				}
				sendGPXFiles(activity, fragment, files.toArray(new File[0]));
			});
		}
	}

	public boolean sendGPXFiles(FragmentActivity activity, Fragment fragment, File... files) {
		String name = OSM_USER_NAME_OR_EMAIL.get();
		String pwd = OSM_USER_PASSWORD.get();
		String authToken = OSM_USER_ACCESS_TOKEN.get();
		if ((Algorithms.isEmpty(name) || Algorithms.isEmpty(pwd)) && Algorithms.isEmpty(authToken)) {
			LoginBottomSheetFragment.showInstance(activity.getSupportFragmentManager(), fragment);
			return false;
		} else {
			SendGpxBottomSheetFragment.showInstance(activity.getSupportFragmentManager(), files, fragment);
			return true;
		}
	}

	@Override
	public boolean isMenuControllerSupported(MenuController menuController) {
		Amenity amenity = menuController.getBuilder().getAmenity();
		return AmenityMenuController.class.isAssignableFrom(menuController.getClass())
				|| menuController.getClass() == RenderedObjectMenuController.class || amenity != null;
	}

	@Override
	public void buildContextMenuRows(@NonNull MenuBuilder menuBuilder, @NonNull View view,
			@Nullable Object object, @Nullable Amenity amenity) {
		if (amenity == null) {
			if (object instanceof Amenity) {
				amenity = (Amenity) object;
			} else if (object instanceof BaseDetailsObject detailsObject) {
				amenity = detailsObject.getSyntheticAmenity();
			}
		}
		String link = null;
		if (amenity != null) {
			link = ObfConstants.getOsmUrlForId(amenity);
		} else if (object instanceof RenderedObject renderedObject) {
			link = ObfConstants.getOsmUrlForId(renderedObject);
		}
		if (!Algorithms.isEmpty(link)) {
			Drawable icon = menuBuilder.getRowIcon(R.drawable.ic_action_openstreetmap_logo);
			String textPrefix = app.getString(R.string.shared_string_osm_link);
			menuBuilder.buildRow(view, new BuildRowAttrs.Builder()
					.setIcon(icon).setTextPrefix(textPrefix).setText(link)
					.setNeedLinks(true).setUrl(true).build());
		}
	}

	@Override
	public String getName() {
		return app.getString(R.string.osm_editing_plugin_name);
	}

	@Override
	public int getLogoResourceId() {
		return R.drawable.ic_action_openstreetmap_logo;
	}

	@Override
	public Drawable getAssetResourceImage() {
		return app.getUIUtilities().getIcon(R.drawable.osm_editing);
	}

	public static String getEditName(OsmPoint point) {
		String prefix = getPrefix(point);
		String name = getName(point);
		if (point.getGroup() == OsmPoint.Group.POI) {
			String subtype = "";
			if (!Algorithms.isEmpty(((OpenstreetmapPoint) point).getSubtype())) {
				subtype = " (" + ((OpenstreetmapPoint) point).getSubtype() + ") ";
			}
			return prefix + subtype + name;
		} else if (point.getGroup() == OsmPoint.Group.BUG) {
			return prefix + name;
		} else {
			return prefix;
		}
	}

	public static SpannableString getTitle(OsmPoint osmPoint, Context ctx) {
		SpannableString title = new SpannableString(getName(osmPoint));
		if (TextUtils.isEmpty(title)) {
			title = SpannableString.valueOf(getCategory(osmPoint, ctx));
			title.setSpan(new StyleSpan(Typeface.ITALIC), 0, title.length(), 0);
		}
		return title;
	}

	public static String getName(OsmPoint point) {
		if (point.getGroup() == OsmPoint.Group.POI) {
			return ((OpenstreetmapPoint) point).getName();
		} else if (point.getGroup() == OsmPoint.Group.BUG) {
			return ((OsmNotesPoint) point).getText();
		} else {
			return "";
		}
	}

	public static String getCategory(OsmPoint osmPoint, Context context) {
		String category = "";
		if (osmPoint.getGroup() == OsmPoint.Group.POI) {
			category = ((OpenstreetmapPoint) osmPoint).getEntity().getTag(POI_TYPE_TAG);
			if (Algorithms.isEmpty(category)) {
				category = context.getString(R.string.shared_string_without_name);
			}
		} else if (osmPoint.getGroup() == OsmPoint.Group.BUG) {
			category = context.getString(R.string.osn_bug_name);
		}
		return category;
	}

	public static String getPrefix(OsmPoint osmPoint) {
		return (osmPoint.getGroup() == OsmPoint.Group.POI ? "POI" : "Bug") + " id: " + osmPoint.getId() + " ";
	}

	public static String getDescription(OsmPoint osmPoint, Context context, boolean needPrefix) {
		String action = "";
		if (osmPoint.getAction() == OsmPoint.Action.CREATE) {
			action = context.getString(R.string.shared_string_added);
		} else if (osmPoint.getAction() == OsmPoint.Action.MODIFY) {
			action = context.getString(R.string.shared_string_edited);
		} else if (osmPoint.getAction() == OsmPoint.Action.DELETE) {
			action = context.getString(R.string.shared_string_deleted);
		} else if (osmPoint.getAction() == OsmPoint.Action.REOPEN) {
			action = context.getString(R.string.shared_string_edited);
		}

		String category = getCategory(osmPoint, context);

		String description = "";
		if (!Algorithms.isEmpty(action)) {
			description += action + " • ";
		}
		if (!Algorithms.isEmpty(category)) {
			description += category;
		}
		if (needPrefix) {
			String prefix = getPrefix(osmPoint);
			description += " • " + prefix;
		}

		return description;
	}

	@Override
	public DashFragmentData getCardFragment() {
		return DashOsmEditsFragment.FRAGMENT_DATA;
	}
}
