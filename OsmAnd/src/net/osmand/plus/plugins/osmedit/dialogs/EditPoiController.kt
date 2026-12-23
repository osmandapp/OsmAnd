package net.osmand.plus.plugins.osmedit.dialogs

import android.os.Bundle
import net.osmand.osm.edit.Entity
import net.osmand.plus.OsmandApplication
import net.osmand.plus.base.dialog.BaseDialogController
import net.osmand.plus.plugins.osmedit.data.EditPoiData
import net.osmand.plus.utils.AndroidUtils
import java.io.Serializable
import java.util.UUID

class EditPoiController private constructor(
	app: OsmandApplication,
	private val sessionId: String,
	entity: Entity,
	saved: Draft?
) : BaseDialogController(app) {

	val data = EditPoiData(entity, app)

	init {
		if (saved != null) {
			val category = saved.category?.let { app.poiTypes.getPoiCategoryByName(it) }
			data.restoreTags(saved.tags, saved.changedTags, category)
		}
	}

	override fun getProcessId(): String = sessionId

	fun saveState(outState: Bundle) {
		outState.putString(SESSION_ID, sessionId)
		outState.putSerializable(DRAFT, Draft(
			LinkedHashMap(data.tagValues), HashSet(data.changedTags), data.poiCategory?.keyName
		))
	}

	private data class Draft(
		val tags: Map<String, String>,
		val changedTags: Set<String>,
		val category: String?
	) : Serializable

	companion object {
		private const val SESSION_ID = "edit_poi_session"
		private const val DRAFT = "edit_poi_draft"

		@JvmStatic
		fun obtain(app: OsmandApplication, entity: Entity, state: Bundle?): EditPoiController {
			val id = state?.getString(SESSION_ID) ?: "edit_poi_${UUID.randomUUID()}"
			val manager = app.dialogManager
			val existing = manager.findController(id) as? EditPoiController
			if (existing != null) return existing

			// After process death the original entity still supplies the clean baseline.
			val draft = state?.let { AndroidUtils.getSerializable(it, DRAFT, Draft::class.java) }
			return EditPoiController(app, id, entity, draft).also { manager.register(id, it) }
		}
	}
}
