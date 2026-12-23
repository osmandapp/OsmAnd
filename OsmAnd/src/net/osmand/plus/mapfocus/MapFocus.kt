package net.osmand.plus.mapfocus

data class MapFocus(
	val id: String,
	val name: String,
	val favoriteGroups: List<String> = emptyList(),
	val trackFolders: List<String> = emptyList(),
	val smartFolders: List<String> = emptyList(),
	val tracks: List<String> = emptyList(),
	val hideOtherFavorites: Boolean = true,
	val hideOtherTracks: Boolean = true
) {

	fun isEmpty(): Boolean = MapFocusItemType.entries.all { getItems(it).isEmpty() }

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
