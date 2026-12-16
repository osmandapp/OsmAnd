package net.osmand.plus.mapcontextmenu

import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.IndexConstants
import net.osmand.binary.BinaryMapDataObject
import net.osmand.data.PointDescription
import net.osmand.map.WorldRegion
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.download.local.LocalItem
import net.osmand.plus.download.local.LocalItemType
import net.osmand.plus.mapcontextmenu.controllers.MapDataMenuController
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.views.layers.DownloadedRegionsLayer.DownloadMapObject
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile

/** The region menu of a deactivated map shows its size in bytes, not in kilobytes since 4aeb2d159f4. */
@LargeTest
@RunWith(AndroidJUnit4::class)
class MapDataMenuControllerTest : AndroidTest() {

	companion object {
		// no download item has this name, so the menu stays on the local file
		private const val REGION = "map_data_menu_test"
		private const val SIZE_MB = 3
	}

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private lateinit var file: File

	@Before
	fun createDeactivatedMap() {
		file = File(app.getAppPath(IndexConstants.BACKUP_INDEX_DIR), "$REGION.obf")
		file.parentFile?.mkdirs()
		RandomAccessFile(file, "rw").use { it.setLength(SIZE_MB.toLong() shl 20) }
	}

	@After
	fun deleteDeactivatedMap() {
		file.delete()
	}

	@Test
	fun deactivatedMapShowsItsSize() {
		val mapObject = DownloadMapObject(BinaryMapDataObject(), WorldRegion(REGION, REGION), null,
			LocalItem(file, LocalItemType.MAP_DATA))
		scenarioRule.scenario.onActivity { activity ->
			val description = PointDescription(PointDescription.POINT_TYPE_WORLD_REGION, REGION)
			val controller = MapDataMenuController(activity, description, mapObject)
			controller.addPlainMenuItems(null, description, null)
			val sizeRow = controller.builder.plainMenuItems
				.first { it.textPrefix == activity.getString(R.string.shared_string_size) }

			assertEquals(AndroidUtils.formatSize(activity, file.length()) + " — "
					+ activity.getString(R.string.local_indexes_cat_backup), sizeRow.text)
			assertEquals(activity.getString(R.string.file_size_in_mb, SIZE_MB.toDouble()),
				controller.additionalInfoStr.toString())
		}
	}
}
