package net.osmand.plus.auto.screens

import android.os.Handler
import android.os.Looper
import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.ItemList
import androidx.car.app.model.ListTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import net.osmand.plus.auto.CarMapDownloads

/** A screen with the state of map downloads: redraws the progress and tells when the lists change. */
abstract class BaseMapDownloadsScreen(
	carContext: CarContext,
	protected val downloads: CarMapDownloads
) : BaseAndroidAutoScreen(carContext) {

	protected val handler = Handler(Looper.getMainLooper())

	private val refresh = object : Runnable {
		private var lastState: String? = null

		override fun run() {
			val state = downloads.state
			if (state != lastState) {
				lastState = state
				onDownloadsChanged()
			} else if (app.downloadThread.isDownloading) {
				invalidate()
			}
			onRefresh()
			handler.postDelayed(this, REFRESH_INTERVAL_MS)
		}
	}

	init {
		lifecycle.addObserver(object : DefaultLifecycleObserver {
			override fun onStart(owner: LifecycleOwner) {
				val thread = app.downloadThread
				if (thread.shouldDownloadIndexes()) {
					thread.runReloadIndexFiles()
				}
				handler.post(refresh)
			}

			override fun onStop(owner: LifecycleOwner) {
				handler.removeCallbacks(refresh)
			}
		})
	}

	protected open fun onRefresh() {
	}

	protected open fun onDownloadsChanged() {
		invalidate()
	}

	protected fun createHeader(title: String): Header.Builder = Header.Builder()
		.setTitle(title)
		.setStartHeaderAction(Action.BACK)

	protected fun createListTemplate(title: String, rows: List<Row>, emptyMessage: String): Template {
		val builder = ListTemplate.Builder().setHeader(createHeader(title).build())
		if (pageLoading || downloads.isIndexesLoading) {
			return builder.setLoading(true).build()
		}
		val list = ItemList.Builder()
		rows.forEach { list.addItem(it) }
		if (rows.isEmpty()) {
			list.setNoItemsMessage(emptyMessage)
		}
		return builder.setSingleList(list.build()).build()
	}

	companion object {
		private const val REFRESH_INTERVAL_MS = 1000L
	}
}
