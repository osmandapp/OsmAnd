package net.osmand.plus.auto.screens

import androidx.car.app.model.Row
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R

class ListPages {

	private var start = 0
	private var step = 1
	private var nextPageRange = ""

	var hasNext = false
		private set

	fun <T> getPage(items: List<T>, rowLimit: Int, lastPageExtraRows: Int = 0): List<T> {
		step = (rowLimit - 1).coerceAtLeast(1)
		if (start >= items.size) {
			start = if (items.isEmpty()) 0 else (items.size - 1) / step * step
		}
		hasNext = items.size - start > rowLimit - lastPageExtraRows
		if (hasNext) {
			val nextStart = start + step
			val rest = items.size - nextStart
			val nextSize = if (rest > rowLimit - lastPageExtraRows) step else rest
			nextPageRange = "${nextStart + 1}–${nextStart + nextSize} / ${items.size}"
		}
		return items.subList(start, if (hasNext) start + step else items.size)
	}

	fun createNextRow(app: OsmandApplication, onClick: Runnable): Row = Row.Builder()
		.setTitle(app.getString(R.string.shared_string_next))
		.addText(nextPageRange)
		.setBrowsable(true)
		.setOnClickListener { onClick.run() }
		.build()

	fun showNext() {
		if (hasNext) {
			start += step
		}
	}

	fun reset() {
		start = 0
		hasNext = false
	}

	companion object {
		const val LOADING_TIME_MS = 150L
	}
}
