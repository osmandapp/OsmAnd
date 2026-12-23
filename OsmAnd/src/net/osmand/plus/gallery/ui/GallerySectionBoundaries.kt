package net.osmand.plus.gallery.ui

import androidx.recyclerview.widget.RecyclerView
import net.osmand.plus.gallery.model.GalleryItem

interface GallerySectionSource {
	fun getSectionBoundary(position: Int): GallerySectionBoundary?

	fun getBoundSectionBoundary(holder: RecyclerView.ViewHolder): GallerySectionBoundary?

	fun isGridCell(position: Int): Boolean
}

data class GallerySectionBoundary(
	val sectionId: String,
	val firstPosition: Int,
	val lastPosition: Int,
	val firstMediaPosition: Int,
	val collapsed: Boolean,
	val isFirst: Boolean,
	val isLast: Boolean
) {
	val hasGapAbove get() = isFirst && (firstPosition > 0 || sectionId == GallerySectionBoundaries.EMPTY_SECTION)
}

object GallerySectionBoundaries {
	const val ALL_SECTION = "all"
	const val EMPTY_SECTION = "empty"
	const val UNATTACHED_SECTION = "unattached"

	fun build(items: List<GalleryItem>): List<GallerySectionBoundary?> {
		val result = MutableList<GallerySectionBoundary?>(items.size) { null }
		var position = 0
		while (position < items.size) {
			val first = position
			val item = items[first]
			if (item is GalleryItem.UnattachedMedia) {
				result[first] = GallerySectionBoundary(UNATTACHED_SECTION, first, first, first, false, true, true)
				position++
				continue
			}
			if (item !is GalleryItem.GroupHeader && item !is GalleryItem.Media && item !is GalleryItem.NoMedia) {
				position++
				continue
			}
			val header = item as? GalleryItem.GroupHeader
			val id = header?.let { "type:${it.type.name}" } ?: if (item is GalleryItem.NoMedia) EMPTY_SECTION else ALL_SECTION
			position++
			if (item !is GalleryItem.NoMedia && header?.collapsed != true) {
				while (position < items.size && items[position] is GalleryItem.Media) position++
			}
			val last = position - 1
			val firstMedia = if (header != null) first + 1 else first
			for (index in first..last) {
				result[index] = GallerySectionBoundary(id, first, last, firstMedia,
					header?.collapsed == true, index == first, index == last)
			}
		}
		return result.toList()
	}
}
