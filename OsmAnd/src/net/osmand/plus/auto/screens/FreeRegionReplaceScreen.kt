package net.osmand.plus.auto.screens

import androidx.car.app.CarContext
import androidx.car.app.model.Action
import androidx.car.app.model.Header
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import net.osmand.map.WorldRegion
import net.osmand.plus.R
import net.osmand.plus.auto.CarMapDownloads
import net.osmand.plus.download.IndexItem
import net.osmand.plus.download.freeregion.ReplaceAnswer

/**
 * The free version asks to replace the free region before a map of another region, like the phone's
 * FreeRegionBottomSheet. Leaving an email for one more replace needs a keyboard, so the car offers only
 * the first replace; when the server wants more, it tells that the maps need Maps+.
 */
class FreeRegionReplaceScreen(
	carContext: CarContext,
	private val downloads: CarMapDownloads,
	private val freeRegion: WorldRegion,
	private val region: WorldRegion,
	private val items: List<IndexItem>
) : BaseAndroidAutoScreen(carContext) {

	private var loading = false
	private var replaceRefused = false

	override fun getTemplate(): Template {
		val header = Header.Builder()
			.setStartHeaderAction(Action.BACK)
		if (loading) {
			return MessageTemplate.Builder(app.getString(R.string.free_region_other_title, region.localeName))
				.setHeader(header.setTitle(app.getString(R.string.welmode_download_maps)).build())
				.setLoading(true)
				.build()
		}
		if (replaceRefused) {
			return MessageTemplate.Builder(app.getString(R.string.free_region_not_eligible_buy_descr,
				freeRegion.localeName, region.localeName))
				.setHeader(header.setTitle(app.getString(R.string.free_region_replace_used_title)).build())
				.addAction(Action.Builder()
					.setTitle(app.getString(R.string.shared_string_ok))
					.setOnClickListener { finish() }
					.build())
				.build()
		}
		return MessageTemplate.Builder(app.getString(R.string.free_region_other_descr, region.localeName))
			.setHeader(header.setTitle(app.getString(R.string.free_region_other_title, region.localeName)).build())
			.addAction(Action.Builder()
				.setTitle(app.getString(R.string.free_region_delete_and_download))
				.setOnClickListener { requestReplace() }
				.build())
			.addAction(Action.Builder()
				.setTitle(app.getString(R.string.shared_string_cancel))
				.setOnClickListener { finish() }
				.build())
			.build()
	}

	private fun requestReplace() {
		loading = true
		invalidate()
		app.downloadThread.freeVersionMapDownloads.requestReplace(freeRegion, region) { answer ->
			loading = false
			when (answer) {
				ReplaceAnswer.OK -> {
					finish()
					downloads.replaceFreeRegion(region, items)
				}
				ReplaceAnswer.REQUEST_EMAIL, ReplaceAnswer.NO -> {
					replaceRefused = true
					invalidate()
				}
				null -> {
					app.toastHelper.showCarToast(app.getString(R.string.no_inet_connection), false)
					invalidate()
				}
			}
		}
	}
}
