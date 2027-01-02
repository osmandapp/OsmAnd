package net.osmand.plus.mapfocus

import net.osmand.IndexConstants.GPX_FILE_EXT
import net.osmand.IndexConstants.GPX_INDEX_DIR
import net.osmand.PlatformUtil
import net.osmand.data.FavouritePoint
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.myplaces.favorites.FavoriteGroup
import net.osmand.plus.settings.backend.preferences.CommonPreference
import net.osmand.plus.shared.SharedUtil
import net.osmand.plus.track.helpers.GpxSelectionHelper.CURRENT_TRACK
import net.osmand.plus.track.helpers.SelectedGpxFile
import net.osmand.plus.myplaces.favorites.FavoriteFolderFormatter
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.views.mapwidgets.TopToolbarController.TopToolbarControllerType
import net.osmand.plus.utils.ColorUtilities
import net.osmand.shared.gpx.GpxParameter
import net.osmand.shared.gpx.TrackFolderLoaderTask
import net.osmand.shared.gpx.TrackFolderLoaderTask.LoadTracksListener
import net.osmand.shared.gpx.data.TrackFolder
import net.osmand.shared.io.KFile
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

class MapFocusManager(private val app: OsmandApplication) {

	private val preference: CommonPreference<String> =
		app.settings.registerStringPreference("map_focus_list", "").makeGlobal().makeShared()
	private val loadExecutor = Executors.newSingleThreadExecutor()

	private var items: List<MapFocus>? = null

	@Volatile
	private var active: MapFocus? = null

	@Volatile
	private var focusTracks: List<SelectedGpxFile> = emptyList()
		set(value) {
			field = value
			focusPaths = value.mapTo(HashSet()) { it.gpxFile.path }
		}

	@Volatile
	private var focusPaths: Set<String> = emptySet()

	@Volatile
	var version: Int = 0
		private set

	fun getItems(): List<MapFocus> = items ?: readItems().also { items = it }

	fun getItem(id: String?): MapFocus? = getItems().firstOrNull { it.id == id }

	fun getActive(): MapFocus? = active

	fun activate(focus: MapFocus?) {
		active = focus
		focusTracks = emptyList()
		notifyChanged()
		when {
			focus == null -> return
			focus.smartFolders.isNotEmpty() -> loadSmartFolders { loadExecutor.execute { loadTracks(focus) } }
			focus.trackFolders.isNotEmpty() || focus.tracks.isNotEmpty() -> loadExecutor.execute { loadTracks(focus) }
		}
	}

	fun getAvailableFocuses(): List<MapFocus> {
		val items = getItems()
		val unsaved = active?.takeIf { focus -> items.none { it.id == focus.id } }
		return if (unsaved != null) items + unsaved else items
	}

	fun showOnlyTrackFolder(dir: File) =
		showOnly(MapFocus(createId(), "", trackFolders = listOf(dir.relativeTo(getTracksDir()).path), tracksMode = MapFocusMode.SELECTED))

	fun showOnlySmartFolder(name: String) =
		showOnly(MapFocus(createId(), "", smartFolders = listOf(name), tracksMode = MapFocusMode.SELECTED))

	fun showOnlyFavoriteGroup(path: String) =
		showOnly(MapFocus(createId(), "", favoriteGroups = listOf(path), favoritesMode = MapFocusMode.SELECTED))

	private fun showOnly(focus: MapFocus) = activate(focus.copy(name = getDefaultName(focus)))

	fun updateToolbar() {
		app.runInUIThread {
			app.osmandMap.mapView.mapActivity?.let { mapActivity ->
				val unsaved = active?.takeIf { getItem(it.id) == null }
				val current = mapActivity.getTopToolbarController(TopToolbarControllerType.MAP_FOCUS)
				if (unsaved == null) {
					current?.let { mapActivity.hideTopToolbar(it) }
				} else if ((current as? MapFocusToolbarController)?.focus != unsaved) {
					mapActivity.showTopToolbar(MapFocusToolbarController(mapActivity, unsaved))
				}
			}
		}
	}

	fun save(focus: MapFocus) {
		val current = getItems()
		saveItems(if (current.any { it.id == focus.id }) {
			current.map { if (it.id == focus.id) focus else it }
		} else {
			current + focus
		})
		if (active?.id == focus.id) {
			activate(focus)
		}
	}

	fun delete(id: String) {
		saveItems(getItems().filterNot { it.id == id })
		if (active?.id == id) {
			activate(null)
		}
	}

	fun createId(): String = UUID.randomUUID().toString()

	fun hasActiveFavorites(): Boolean = active?.favoriteGroups?.isNotEmpty() == true

	fun isFavoriteVisible(point: FavouritePoint, shown: Boolean): Boolean {
		val focus = active ?: return shown
		return when (focus.favoritesMode) {
			MapFocusMode.HIDE -> false
			MapFocusMode.SELECTED -> focus.favoriteGroups.any { isInGroup(point.category, it) }
			MapFocusMode.NO_CHANGE -> shown
		}
	}

	private fun isInGroup(category: String, group: String): Boolean =
		category == group || group.isNotEmpty() && category.startsWith("$group/")

	fun isFocusTrack(path: String): Boolean =
		active != null && path in focusPaths

	fun getVisibleTracks(selected: List<SelectedGpxFile>): List<SelectedGpxFile> {
		val focus = active?.takeIf { it.tracksMode != MapFocusMode.NO_CHANGE } ?: return selected
		val tracks = focusTracks
		val paths = focusPaths
		val navigationPath = app.routingHelper.currentGPX?.path
		val others = selected.filter {
			val path = it.gpxFile.path
			it.isShowCurrentTrack || path !in paths && (isInFocus(focus, path) || path == navigationPath)
		}
		return others + tracks.filterNot { it.isShowCurrentTrack && it in others }
	}

	fun getDescription(focus: MapFocus): String {
		val names = getItemNames(focus).joinToString(", ")
		val unchangedId = when (MapFocusMode.NO_CHANGE) {
			focus.favoritesMode -> R.string.shared_string_favorites
			focus.tracksMode -> R.string.shared_string_tracks
			else -> return names
		}
		return app.getString(R.string.ltr_or_rtl_combine_via_bold_point, names,
			app.getString(R.string.ltr_or_rtl_combine_via_colon,
				app.getString(unchangedId), app.getString(R.string.map_focus_no_change)))
	}

	fun getItemNames(focus: MapFocus): List<String> =
		MapFocusItemType.entries.flatMap { getItemNames(focus, it) }

	fun getItemNames(focus: MapFocus, type: MapFocusItemType): List<String> =
		focus.getItems(type).map {
			when (type) {
				MapFocusItemType.FAVORITES -> FavoriteFolderFormatter.getDisplayName(app, it)
				MapFocusItemType.TRACK_FOLDERS -> File(it).name
				MapFocusItemType.SMART_FOLDERS -> it
				MapFocusItemType.TRACKS -> getTrackName(it)
			}
		}

	fun getAvailableItems(types: List<MapFocusItemType>): List<MapFocusItem> {
		val items = types.flatMap { getAvailableItems(it) }
		return if (types.size > 1) items.sortedBy { it.id.lowercase() } else items
	}

	private fun getAvailableItems(type: MapFocusItemType): List<MapFocusItem> = when (type) {
		MapFocusItemType.FAVORITES -> app.favoritesHelper.favoriteGroups.map { createFavoritesItem(it) }
		MapFocusItemType.TRACK_FOLDERS -> getTrackFolders().map { createFolderItem(it) }
		MapFocusItemType.SMART_FOLDERS -> app.smartFolderHelper.getSmartFolders().map {
			MapFocusItem(type, it.folderName, it.folderName, getTracksCountText(it.getTrackItems().size),
				R.drawable.ic_action_folder_smart, ColorUtilities.getActiveColor(app, isNightMode()))
		}
		MapFocusItemType.TRACKS -> emptyList()
	}

	private fun createFavoritesItem(group: FavoriteGroup): MapFocusItem {
		val count = group.points.size
		return MapFocusItem(MapFocusItemType.FAVORITES, group.name, group.getDisplayName(app),
			app.resources.getQuantityString(R.plurals.map_focus_favorites_count, count, count),
			R.drawable.ic_action_folder,
			if (group.color == 0) app.getColor(R.color.color_favorite) else group.color)
	}

	private fun createFolderItem(path: String): MapFocusItem {
		val dir = File(getTracksDir(), path)
		val count = getTracksCountText(listTracks(path).size)
		val parent = File(path).parent
		return MapFocusItem(MapFocusItemType.TRACK_FOLDERS, path, dir.name,
			if (parent == null) count else app.getString(R.string.ltr_or_rtl_combine_via_bold_point, parent, count),
			R.drawable.ic_action_folder, TrackFolder(KFile(dir.path), null).color)
	}

	private fun getTracksCountText(count: Int): String =
		app.resources.getQuantityString(R.plurals.tracks_count, count, count)

	private fun isNightMode(): Boolean = app.daynightHelper.isNightMode(ThemeUsageContext.APP)

	fun loadSmartFolders(onLoaded: () -> Unit) {
		val listener = object : LoadTracksListener {
			override fun loadTracksFinished(folder: TrackFolder) = onLoaded()
		}
		TrackFolderLoaderTask(TrackFolder(KFile(getTracksDir().path), null), listener).execute()
	}

	fun getDefaultName(focus: MapFocus): String {
		val names = getItemNames(focus)
		return if (names.size > 1) "${names[0]} +${names.size - 1}" else names.firstOrNull() ?: ""
	}

	private fun getTrackName(path: String): String =
		if (path == CURRENT_TRACK) app.getString(R.string.shared_string_currently_recording_track)
		else File(path).nameWithoutExtension

	private fun getTracksDir(): File = app.getAppPath(GPX_INDEX_DIR)

	private fun getTrackFolders(): List<String> {
		val root = getTracksDir()
		return root.walkTopDown()
			.filter { it.isDirectory && it != root }
			.map { it.relativeTo(root).path }
			.sortedBy { it.lowercase() }
			.toList()
	}

	private fun listTracks(folder: String): List<File> =
		File(getTracksDir(), folder).walkTopDown()
			.filter { it.isFile && it.name.lowercase().endsWith(GPX_FILE_EXT) }
			.toList()

	private fun isInFocus(focus: MapFocus, path: String): Boolean {
		val root = getTracksDir().path
		return path in focus.tracks || focus.trackFolders.any { path.startsWith("$root/$it/") }
	}

	private fun loadTracks(focus: MapFocus) {
		val files = LinkedHashSet<File>()
		focus.trackFolders.forEach { files.addAll(listTracks(it)) }
		focus.smartFolders.forEach { name ->
			app.smartFolderHelper.getSmartFolder(name)?.getTrackItems()?.mapTo(files) { File(it.path) }
		}
		focus.tracks.filter { it != CURRENT_TRACK }.mapTo(files) { File(it) }

		val loaded = ArrayList<SelectedGpxFile>()
		if (CURRENT_TRACK in focus.tracks) {
			loaded.add(app.savingTrackHelper.currentTrack)
		}
		for (file in files) {
			if (active !== focus) {
				return
			}
			loadTrack(file)?.let { loaded.add(it) }
			if (loaded.size % PUBLISH_STEP == 0) {
				publishTracks(focus, loaded)
			}
		}
		publishTracks(focus, loaded)
	}

	private fun loadTrack(file: File): SelectedGpxFile? {
		app.selectedGpxHelper.getSelectedFileByPath(file.path)?.let { return it }
		if (!file.exists()) {
			return null
		}
		val kFile = KFile(file.path)
		val gpxFile = SharedUtil.loadGpxFile(kFile)
		if (gpxFile.error != null) {
			LOG.error("Failed to load focus track ${file.name}")
			return null
		}
		val track = SelectedGpxFile()
		app.gpxDbHelper.getItem(kFile)?.let {
			track.setJoinSegments(it.getParameter<Boolean>(GpxParameter.JOIN_SEGMENTS) == true)
		}
		track.setGpxFile(gpxFile, app)
		return track
	}

	private fun publishTracks(focus: MapFocus, tracks: List<SelectedGpxFile>) {
		val published = ArrayList(tracks)
		app.runInUIThread {
			if (active === focus) {
				focusTracks = published
				app.osmandMap.refreshMap(true)
			}
		}
	}

	private fun notifyChanged() {
		version++
		updateToolbar()
		app.runInUIThread {
			app.osmandMap.mapLayers.mapQuickActionLayer?.refreshLayer(true)
			app.osmandMap.refreshMap(true)
		}
	}

	private fun saveItems(list: List<MapFocus>) {
		items = list
		val array = JSONArray()
		list.forEach { array.put(toJson(it)) }
		preference.set(array.toString())
	}

	private fun readItems(): List<MapFocus> {
		val json = preference.get()
		if (json.isNullOrEmpty()) {
			return emptyList()
		}
		return try {
			val array = JSONArray(json)
			(0 until array.length()).map { fromJson(array.getJSONObject(it)).normalized() }
		} catch (e: JSONException) {
			LOG.error("Failed to read focus list", e)
			emptyList()
		}
	}

	fun toJson(focus: MapFocus): JSONObject = JSONObject()
		.put("id", focus.id)
		.put("name", focus.name)
		.put("favoriteGroups", JSONArray(focus.favoriteGroups))
		.put("trackFolders", JSONArray(focus.trackFolders))
		.put("smartFolders", JSONArray(focus.smartFolders))
		.put("tracks", JSONArray(focus.tracks))
		.put("favoritesMode", focus.favoritesMode.name)
		.put("tracksMode", focus.tracksMode.name)

	fun fromJson(json: JSONObject): MapFocus = MapFocus(
		id = json.getString("id"),
		name = json.optString("name"),
		favoriteGroups = readStrings(json, "favoriteGroups"),
		trackFolders = readStrings(json, "trackFolders"),
		smartFolders = readStrings(json, "smartFolders"),
		tracks = readStrings(json, "tracks"),
		favoritesMode = readMode(json, "favoritesMode"),
		tracksMode = readMode(json, "tracksMode")
	)

	private fun readMode(json: JSONObject, key: String): MapFocusMode =
		MapFocusMode.entries.firstOrNull { it.name == json.optString(key) } ?: MapFocusMode.SELECTED

	private fun readStrings(json: JSONObject, key: String): List<String> {
		val array = json.optJSONArray(key) ?: return emptyList()
		return (0 until array.length()).map { array.getString(it) }
	}

	companion object {
		private val LOG = PlatformUtil.getLog(MapFocusManager::class.java)
		private const val PUBLISH_STEP = 10
	}
}
