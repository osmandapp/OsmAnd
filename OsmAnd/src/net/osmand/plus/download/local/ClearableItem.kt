package net.osmand.plus.download.local

import net.osmand.plus.OsmandApplication

/**
 * A Local storage item whose files the app keeps open: Delete empties them in place instead of unlinking them.
 */
interface ClearableItem {
	fun clear(app: OsmandApplication): Boolean
}
