package net.osmand.test.junit

import android.os.Bundle
import android.os.Parcel
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.osm.edit.Entity
import net.osmand.osm.edit.Node
import net.osmand.osm.edit.OSMSettings.OSMTagKey
import net.osmand.plus.OsmandApplication
import net.osmand.plus.auto.CarTestUtils.onMain
import net.osmand.plus.auto.CarTestUtils.waitForAppInitialization
import net.osmand.plus.plugins.osmedit.data.EditPoiData
import net.osmand.plus.plugins.osmedit.dialogs.BasicInfoView
import net.osmand.plus.plugins.osmedit.dialogs.EditPoiController
import net.osmand.plus.plugins.osmedit.helpers.StreetCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.function.Consumer

@RunWith(AndroidJUnit4::class)
class EditPoiControllerTest {

	private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication
	private val street = OSMTagKey.ADDR_STREET.value
	private val number = OSMTagKey.ADDR_HOUSE_NUMBER.value
	private val removedNumber = Entity.REMOVE_TAG_PREFIX + number
	private val poi = Node(51.51484, -0.19566394, 1L)
	private val grove = StreetCandidate("Westbourne Grove", 13.5, "133-137")
	private val villas = StreetCandidate("Pembridge Villas", 22.5)
	private val view = Screen()
	private val requests = mutableListOf<Request>()

	@Before
	fun setUp() = waitForAppInitialization(app)

	@Test
	fun existingNumberSurvivesMatchingSuggestionThenStreetWithoutNumber() = onMain {
		poi.putTag(street, grove.name)
		poi.putTag(number, grove.houseNumber)
		val editor = editor()
		assertFalse(view.includeNumber)
		editor.search(grove, villas)
		assertFalse(requests.single().includeNumber)
		checkNotNull(view.select).accept(grove)
		assertFalse(editor.data.hasChanges())
		editor.search(villas)
		assertEquals(grove.houseNumber, editor.data.getTag(number))
		assertNull(editor.data.getTag(removedNumber))
		assertEquals(setOf(street), editor.data.changedTags)
	}

	@Test
	fun retypingTheSuggestedNumberProtectsItEvenWhenTheDigitsMatch() = onMain {
		val editor = editor()
		editor.search(grove)
		editor.onFieldChanged(number, "7")
		editor.onFieldChanged(number, checkNotNull(grove.houseNumber))
		editor.search(villas)
		assertFalse(requests.last().includeNumber)
		assertEquals(grove.houseNumber, view.tags[number])
		assertNull(editor.data.getTag(removedNumber))
	}

	@Test
	fun advancedEditProtectsNumberUntilExplicitlyCleared() = onMain {
		poi.putTag(number, "9")
		val editor = editor()
		editor.data.putTag(number, "7")
		editor.search(grove)
		assertEquals("7", view.tags[number])
		editor.data.removeTag(number)
		assertEquals(EditPoiData.REMOVE_TAG_VALUE, editor.data.getTag(removedNumber))
		assertTrue(view.includeNumber)
		editor.search(grove)
		assertTrue(requests.last().includeNumber)
		assertEquals(grove.houseNumber, view.tags[number])
		assertNull(editor.data.getTag(removedNumber))
	}

	@Test
	fun correctingStreetKeepsNumberButChoosingAnotherStreetUndoesAutoFillAfterRotation() = onMain {
		val editor = editor()
		editor.search(grove)
		editor.onFieldChanged(street, "Hill")
		assertEquals(grove.houseNumber, editor.data.getTag(number))
		editor.detachView(view)
		val rotated = Screen()
		editor.attachView(rotated)
		assertTrue(rotated.includeNumber)
		editor.search(villas)
		assertEquals(villas.name, rotated.tags[street])
		assertNull(rotated.tags[number])
		assertNull(editor.data.getTag(removedNumber))
		assertEquals(setOf(street), editor.data.changedTags)
	}

	@Test
	fun duplicateTapIsIgnoredAndOldResultCannotFinishANewerRequest() = onMain {
		val editor = editor()
		editor.onLookupRequested()
		editor.onLookupRequested()
		val first = requests.single()
		editor.onFieldChanged(street, "Hill")
		editor.onFieldChanged(number, "7")
		assertFalse(view.loading)
		editor.onLookupRequested()
		first.deliver(listOf(grove))
		assertTrue(view.loading)
		assertEquals("Hill", editor.data.getTag(street))
		assertEquals("7", editor.data.getTag(number))
		requests.last().deliver(listOf(villas))
		assertFalse(view.loading)
		assertEquals(villas.name, view.tags[street])
		assertEquals("7", view.tags[number])
	}

	@Test
	fun responseBetweenViewsIsDeliveredOnceToTheReplacement() = onMain {
		val editor = editor()
		editor.onLookupRequested()
		editor.detachView(view)
		requests.single().deliver(listOf(grove))
		assertFalse(editor.data.hasChanges())
		val replacement = Screen()
		editor.attachView(replacement)
		assertEquals(grove.houseNumber, replacement.tags[number])
		assertNull(view.tags[number])
		assertFalse(replacement.loading)
		assertEquals(1, requests.size)
	}

	@Test
	fun dismissedMenuCannotModifyTheDraftAfterReattachment() = onMain {
		val editor = editor()
		editor.search(grove, villas)
		val select = checkNotNull(view.select)
		editor.detachView(view)
		assertNull(view.select)
		editor.attachView(view)
		select.accept(grove)
		assertFalse(editor.data.hasChanges())
		assertNull(view.select)
	}

	@Test
	fun restoredSessionKeepsBaselineChangedTagsAndNumberOrigin() = onMain {
		val editor = editor()
		val id = editor.getProcessId()
		app.dialogManager.register(id, editor)
		try {
			editor.search(grove)
			val state = Bundle().also(editor::saveState)
			assertSame(editor, EditPoiController.obtain(app, poi, state))
			app.dialogManager.unregister(id)
			val restored = EditPoiController.obtain(app, poi, parcelCopy(state))
			assertNotSame(editor, restored)
			assertEquals(id, restored.getProcessId())
			assertTrue(restored.data.hasChanges())
			assertEquals(setOf(street, number), restored.data.changedTags)
			val replacement = Screen()
			restored.attachView(replacement)
			assertEquals(grove.name, replacement.tags[street])
			assertEquals(grove.houseNumber, replacement.tags[number])
			assertTrue(replacement.includeNumber)
		} finally {
			app.dialogManager.unregister(id)
		}
	}

	private fun parcelCopy(state: Bundle): Bundle {
		val parcel = Parcel.obtain()
		try {
			parcel.writeBundle(state)
			parcel.setDataPosition(0)
			return checkNotNull(parcel.readBundle(EditPoiController::class.java.classLoader))
		} finally {
			parcel.recycle()
		}
	}

	private data class Request(val includeNumber: Boolean, val deliver: (List<StreetCandidate>) -> Unit)

	private fun editor() = EditPoiController(app, poi) { entity, include, respond ->
		assertSame(poi, entity)
		requests.add(Request(include, respond))
	}.also { it.attachView(view) }

	private fun EditPoiController.search(vararg candidates: StreetCandidate) {
		onLookupRequested()
		requests.last().deliver(candidates.toList())
	}

	private class Screen : BasicInfoView {
		var tags = emptyMap<String, String>()
		var loading = false
		var includeNumber = false
		var select: Consumer<StreetCandidate>? = null

		override fun renderFields(tags: Map<String, String>) {
			this.tags = tags.toMap()
		}

		override fun renderLookup(loading: Boolean, includeHouseNumber: Boolean) {
			this.loading = loading
			includeNumber = includeHouseNumber
		}

		override fun showCandidates(candidates: List<StreetCandidate>, onSelected: Consumer<StreetCandidate>) {
			select = onSelected
		}

		override fun dismissCandidates() {
			select = null
		}
	}
}
