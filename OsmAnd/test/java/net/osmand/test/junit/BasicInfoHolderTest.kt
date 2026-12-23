package net.osmand.test.junit

import android.view.View
import android.widget.EditText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.osm.edit.OSMSettings.OSMTagKey
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.auto.CarTestUtils.onMain
import net.osmand.plus.plugins.osmedit.dialogs.BasicInfoListener
import net.osmand.plus.plugins.osmedit.fragments.holders.BasicInfoHolder
import net.osmand.plus.utils.UiUtilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BasicInfoHolderTest {

	private val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as OsmandApplication

	@Test
	fun rebindingAndRenderingDoNotReportManualChanges() = onMain {
		val holder = createHolder()
		val number = OSMTagKey.ADDR_HOUSE_NUMBER.value
		val field = holder.itemView.findViewById<EditText>(R.id.houseNumberEditText)
		val edits = mutableListOf<Pair<String, String>>()
		val listener = object : BasicInfoListener {
			override fun onFieldChanged(tag: String, value: String) {
				edits.add(tag to value)
			}

			override fun onLookupRequested() = Unit
		}

		holder.bindView(mapOf(number to "12"), emptyArray(), listener)
		holder.bindView(mapOf(number to "13"), emptyArray(), listener)
		holder.renderFields(mapOf(number to "14"))
		assertEquals("14", field.text.toString())
		assertTrue(edits.isEmpty())

		field.setText("7")
		holder.unbind()
		field.setText("8")
		assertEquals(listOf(number to "7"), edits)
	}

	@Test
	fun progressAndButtonDescriptionFollowTheLookupMode() = onMain {
		val holder = createHolder()
		val button = holder.itemView.findViewById<View>(R.id.streetFromMapButton)
		val progress = holder.itemView.findViewById<View>(R.id.streetFromMapProgress)
		holder.renderLookup(loading = false, includeHouseNumber = true)
		assertEquals(app.getString(R.string.street_name_and_number_from_map), button.contentDescription)
		holder.renderLookup(loading = true, includeHouseNumber = true)
		assertFalse(button.isEnabled)
		assertEquals(View.VISIBLE, progress.visibility)
		assertEquals(app.getString(R.string.searching_address), button.contentDescription)
		holder.renderLookup(loading = false, includeHouseNumber = false)
		assertTrue(button.isEnabled)
		assertEquals(View.GONE, progress.visibility)
		assertEquals(app.getString(R.string.street_name_from_map), button.contentDescription)
	}

	private fun createHolder(): BasicInfoHolder {
		val layout = UiUtilities.getInflater(app, false).inflate(R.layout.edit_poi_basic_info_item, null)
		return BasicInfoHolder(layout, app, false)
	}
}
