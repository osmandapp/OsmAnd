package net.osmand.plus.plugins.osmedit.dialogs

import android.os.Bundle
import net.osmand.osm.edit.Entity
import net.osmand.osm.edit.OSMSettings.OSMTagKey
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.base.dialog.BaseDialogController
import net.osmand.plus.plugins.osmedit.data.EditPoiData
import net.osmand.plus.plugins.osmedit.helpers.AddressLookup
import net.osmand.plus.plugins.osmedit.helpers.PoiAddressLookup
import net.osmand.plus.plugins.osmedit.helpers.PoiAddressLookup.Companion.MAX_AUTO_FILL_DISTANCE_METERS
import net.osmand.plus.plugins.osmedit.helpers.StreetCandidate
import net.osmand.plus.utils.AndroidUtils
import java.io.Serializable
import java.util.UUID
import java.util.function.Consumer

interface BasicInfoView {
	fun renderFields(tags: Map<String, String>)
	fun renderLookup(loading: Boolean, includeHouseNumber: Boolean)
	fun showCandidates(candidates: List<StreetCandidate>, onSelected: Consumer<StreetCandidate>)
	fun dismissCandidates()
}

interface BasicInfoListener {
	fun onFieldChanged(tag: String, value: String)
	fun onLookupRequested()
}

class EditPoiController internal constructor(
	app: OsmandApplication,
	entity: Entity,
	private val sessionId: String = newSessionId(),
	private val addressLookup: AddressLookup = PoiAddressLookup(app)
) : BaseDialogController(app), BasicInfoListener {

	val data = EditPoiData(entity, app)
	private var view: BasicInfoView? = null
	private var autoNumberStreet: String? = null
	private val includeHouseNumber get() = autoNumberStreet != null || data.getTag(HOUSE_NUMBER).isNullOrEmpty()

	// Reference identity distinguishes a stale callback even if the user retyped the same text.
	private class Request {
		var result: List<StreetCandidate>? = null
	}

	private var request: Request? = null
	private var applyingAddress = false

	init {
		// Advanced edits use the same model, including renaming and deleting tags.
		data.addListener { tag ->
			if (!applyingAddress && (tag == STREET || tag == HOUSE_NUMBER)) {
				if (tag == HOUSE_NUMBER) autoNumberStreet = null
				cancelLookup()
			}
		}
	}

	override fun getProcessId(): String = sessionId

	fun attachView(view: BasicInfoView) {
		this.view = view
		view.renderFields(data.tagValues)
		val current = request
		if (current?.result != null) {
			deliver(current)
		} else {
			view.renderLookup(current != null, includeHouseNumber)
		}
	}

	fun detachView(view: BasicInfoView) {
		if (this.view !== view) return
		this.view = null
		view.dismissCandidates()
		// A menu belongs to its anchor. An unfinished lookup belongs to the session.
		if (request?.result != null) request = null
	}

	override fun onFieldChanged(tag: String, value: String) {
		if (value.isEmpty()) data.removeTag(tag) else data.putTag(tag, value)
	}

	override fun onLookupRequested() {
		val screen = view ?: return
		val previous = request
		if (previous != null && previous.result == null) return
		val current = Request()
		request = current
		screen.renderLookup(true, includeHouseNumber)
		addressLookup.lookup(data.entity, includeHouseNumber) { candidates ->
			if (request === current) {
				current.result = candidates
				deliver(current)
			}
		}
	}

	fun cancelLookup() {
		request = null
		view?.dismissCandidates()
		view?.renderLookup(false, includeHouseNumber)
	}

	private fun deliver(current: Request) {
		val screen = view ?: return
		val candidates = current.result ?: return
		screen.renderLookup(false, includeHouseNumber)
		val single = candidates.singleOrNull()
		when {
			candidates.isEmpty() -> {
				request = null
				app.showShortToastMessage(R.string.street_name_not_found_nearby)
			}
			// A distant street is only a guess: show its distance and let the user confirm it.
			single != null && single.distanceMeters <= MAX_AUTO_FILL_DISTANCE_METERS -> applyAddress(single)
			else -> screen.showCandidates(candidates) { candidate ->
				if (request === current && view === screen) applyAddress(candidate)
			}
		}
	}

	private fun applyAddress(candidate: StreetCandidate) {
		request = null
		applyingAddress = true
		try {
			data.putTag(STREET, candidate.name)
			if (includeHouseNumber) {
				val number = candidate.houseNumber
				if (number != null) {
					data.putTag(HOUSE_NUMBER, number)
					autoNumberStreet = candidate.name
				} else if (autoNumberStreet != null && autoNumberStreet != candidate.name) {
					// Keep a previous suggestion on retry, but never carry it to another street.
					data.removeTag(HOUSE_NUMBER)
					autoNumberStreet = null
				}
			}
		} finally {
			applyingAddress = false
		}
		view?.renderFields(data.tagValues)
		view?.renderLookup(false, includeHouseNumber)
	}

	fun saveState(outState: Bundle) {
		outState.putString(SESSION_ID, sessionId)
		outState.putSerializable(DRAFT, Draft(
			LinkedHashMap(data.tagValues), HashSet(data.changedTags), data.poiCategory?.keyName, autoNumberStreet
		))
	}

	private fun restore(saved: Draft) {
		val category = saved.category?.let { app.poiTypes.getPoiCategoryByName(it) }
		data.restoreTags(saved.tags, saved.changedTags, category)
		autoNumberStreet = saved.autoNumberStreet
	}

	private data class Draft(
		val tags: Map<String, String>,
		val changedTags: Set<String>,
		val category: String?,
		val autoNumberStreet: String?
	) : Serializable

	companion object {
		private val STREET = OSMTagKey.ADDR_STREET.value
		private val HOUSE_NUMBER = OSMTagKey.ADDR_HOUSE_NUMBER.value
		private const val SESSION_ID = "edit_poi_session"
		private const val DRAFT = "edit_poi_draft"

		private fun newSessionId() = "edit_poi_${UUID.randomUUID()}"

		@JvmStatic
		fun obtain(app: OsmandApplication, entity: Entity, state: Bundle?): EditPoiController {
			val id = state?.getString(SESSION_ID) ?: newSessionId()
			val manager = app.dialogManager
			val existing = manager.findController(id) as? EditPoiController
			if (existing != null) return existing

			// After process death the original entity still supplies the clean baseline.
			val draft = state?.let { AndroidUtils.getSerializable(it, DRAFT, Draft::class.java) }
			return EditPoiController(app, entity, id).also {
				if (draft != null) it.restore(draft)
				manager.register(id, it)
			}
		}
	}
}
