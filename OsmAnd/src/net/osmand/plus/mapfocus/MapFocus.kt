package net.osmand.plus.mapfocus

data class MapFocus(
	val id: String,
	val name: String,
	val favoriteGroups: List<String> = emptyList(),
	val trackFolders: List<String> = emptyList(),
	val smartFolders: List<String> = emptyList(),
	val tracks: List<String> = emptyList(),
	val favoritesMode: MapFocusMode = MapFocusMode.HIDE,
	val tracksMode: MapFocusMode = MapFocusMode.HIDE
) {

	fun isEmpty(): Boolean = MapFocusItemType.entries.all { getItems(it).isEmpty() }

	fun normalized(): MapFocus {
		val focusFavorites = favoritesMode == MapFocusMode.SELECTED
		val focusTracks = tracksMode == MapFocusMode.SELECTED
		val hasTracks = trackFolders.isNotEmpty() || smartFolders.isNotEmpty() || tracks.isNotEmpty()
		return copy(
			favoriteGroups = if (focusFavorites) favoriteGroups else emptyList(),
			trackFolders = if (focusTracks) trackFolders else emptyList(),
			smartFolders = if (focusTracks) smartFolders else emptyList(),
			tracks = if (focusTracks) tracks else emptyList(),
			favoritesMode = if (focusFavorites && favoriteGroups.isEmpty()) MapFocusMode.HIDE else favoritesMode,
			tracksMode = if (focusTracks && !hasTracks) MapFocusMode.HIDE else tracksMode
		)
	}

	fun getItems(type: MapFocusItemType): List<String> = when (type) {
		MapFocusItemType.FAVORITES -> favoriteGroups
		MapFocusItemType.TRACK_FOLDERS -> trackFolders
		MapFocusItemType.SMART_FOLDERS -> smartFolders
		MapFocusItemType.TRACKS -> tracks
	}

	fun withItems(type: MapFocusItemType, ids: List<String>): MapFocus = when (type) {
		MapFocusItemType.FAVORITES -> copy(favoriteGroups = ids)
		MapFocusItemType.TRACK_FOLDERS -> copy(trackFolders = ids)
		MapFocusItemType.SMART_FOLDERS -> copy(smartFolders = ids)
		MapFocusItemType.TRACKS -> copy(tracks = ids)
	}
}
