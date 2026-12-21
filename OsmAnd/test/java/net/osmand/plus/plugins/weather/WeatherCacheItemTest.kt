package net.osmand.plus.plugins.weather

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.osmand.IndexConstants.OBF_RASTER_CACHE_FILE
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.download.local.BaseLocalItem
import net.osmand.plus.download.local.LocalItem
import net.osmand.plus.download.local.LocalItemType
import net.osmand.plus.download.local.LocalItemUtils
import net.osmand.plus.download.local.LocalOperationHelper
import net.osmand.plus.download.local.OperationType
import net.osmand.plus.plugins.weather.enums.WeatherSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class WeatherCacheItemTest {

	private val context = InstrumentationRegistry.getInstrumentation().targetContext
	@get:Rule val folder = TemporaryFolder(context.cacheDir)

	@Test
	fun combinesForecastAndRasterDatabasesBySource() {
		val raster = folder.newFile("gfs_weather_raster.db").apply { writeBytes(ByteArray(10)) }
		val forecast = folder.newFile("gfs_weather_tiffs.db").apply { writeBytes(ByteArray(20)) }
		val legacy = folder.newFile("gfs_weather_cache_9216.db").apply { writeBytes(ByteArray(5)) }
		assertTrue(raster.setLastModified(forecast.lastModified() - 60_000))
		assertTrue(legacy.setLastModified(forecast.lastModified() - 60_000))
		val ecmwf = folder.newFile("ecmwf_weather_tiffs.db").apply { writeBytes(ByteArray(7)) }

		val items = WeatherCacheItem.collect(arrayOf(raster, ecmwf, forecast, legacy))

		assertEquals(2, items.size)
		val gfs = items.single { it.source == WeatherSource.GFS }
		assertEquals(setOf(raster, forecast, legacy), gfs.databases.toSet())
		assertEquals(context.getString(R.string.ltr_or_rtl_combine_via_space,
			context.getString(R.string.shared_string_weather), context.getString(WeatherSource.GFS.titleId)),
			gfs.getName(context))
		assertEquals(35L, gfs.size)
		assertEquals(forecast.lastModified(), gfs.lastModified)
		val other = items.single { it.source == WeatherSource.ECMWF }
		assertEquals(listOf(ecmwf), other.databases)
		assertEquals(7L, other.size)
	}

	@Test
	fun ignoresSidecarsPartialDownloadsAndUnrecognizedFiles() {
		val files = arrayOf(
			folder.newFile("gfs_weather_tiffs.db-wal"),
			folder.newFile("ecmwf_weather_raster.db-shm"),
			folder.newFile("20261113_0300_4_8_10.tiff.gz"),
			folder.newFile("gfs_weather_cache_other.db"),
			folder.newFile("other_weather_tiffs.db"),
			folder.newFolder("gfs_weather_raster.db")
		)
		assertTrue(WeatherCacheItem.collect(files).isEmpty())
	}

	@Test
	fun terrainAndMapCachesUseLocalizedNames() {
		val entries = mapOf(
			"hillshade_cache.sqlite" to R.string.shared_string_hillshade,
			"heightmap_cache.sqlite" to R.string.relief_3d,
			"height_cache.sqlite" to R.string.altitude,
			"slope_cache.sqlite" to R.string.shared_string_slope,
			OBF_RASTER_CACHE_FILE to R.string.shared_string_map
		)
		for ((name, title) in entries) {
			val item = LocalItem(folder.newFile(name), LocalItemType.CACHE)
			assertEquals(context.getString(title), item.getName(context))
		}
	}

	@Test
	fun deletingOneSourceIncludesLateRasterAndPreservesTheOtherSource() {
		val app = context.applicationContext as OsmandApplication
		val selected = app.weatherHelper.weatherSettings.weatherSource.get()
		val other = WeatherSource.entries.single { it.settingValue != selected }.settingValue
		val preserved = createDatabase("${selected}_weather_tiffs.db")
		val forecast = createDatabase("${other}_weather_tiffs.db")
		val target = WeatherCacheItem.collect(arrayOf(preserved, forecast)).single { it.source.settingValue == other }
		val raster = createDatabase("${other}_weather_raster.db")

		assertTrue(LocalOperationHelper(app).execute(target, OperationType.DELETE_OPERATION))
		assertEquals(selected, app.weatherHelper.weatherSettings.weatherSource.get())
		assertEquals(0, tileCount(forecast))
		assertEquals(0, tileCount(raster))
		assertEquals(1, tileCount(preserved))
	}

	private fun createDatabase(name: String): File {
		val file = folder.newFile(name)
		SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
			db.execSQL("CREATE TABLE tiles (x INTEGER, y INTEGER, z INTEGER, s INTEGER, image BLOB)")
			db.execSQL("INSERT INTO tiles VALUES (1, 2, 3, 4, NULL)")
		}
		return file
	}

	private fun tileCount(file: File): Int {
		if (!file.exists()) return 0
		return SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
			db.rawQuery("SELECT * FROM tiles", null).use { it.count }
		}
	}

	@Test
	fun warnsOnlyForSelectedWeatherSources() {
		val gfs = WeatherCacheItem.collect(arrayOf(folder.newFile("gfs_weather_tiffs.db"))).single()
		val ecmwf = WeatherCacheItem.collect(arrayOf(folder.newFile("ecmwf_weather_raster.db"))).single()
		val terrain = LocalItem(folder.newFile("slope_cache.sqlite"), LocalItemType.CACHE)
		val message = context.getString(R.string.delete_cache)
		fun confirmation(vararg items: BaseLocalItem) =
			LocalItemUtils.appendDeleteWarnings(context, message, items.toList())

		val gfsWarning = context.getString(R.string.delete_weather_cache_warning, context.getString(WeatherSource.GFS.titleId))
		val ecmwfWarning = context.getString(R.string.delete_weather_cache_warning, context.getString(WeatherSource.ECMWF.titleId))
		assertEquals(message, confirmation(terrain))
		assertEquals(message + "\n\n" + gfsWarning, confirmation(gfs))
		assertEquals(message + "\n\n" + gfsWarning + "\n" + ecmwfWarning, confirmation(terrain, gfs, ecmwf))
	}
}
