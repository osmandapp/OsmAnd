package net.osmand.plus.plugins.weather

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import net.osmand.core.jni.TileSqliteDatabase
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.download.local.ClearableItem
import net.osmand.plus.download.local.LocalItem
import net.osmand.plus.download.local.LocalItemType
import net.osmand.plus.plugins.weather.enums.WeatherSource
import java.io.File

class WeatherCacheItem private constructor(
	val source: WeatherSource,
	val databases: List<File>
) : LocalItem(databases.first(), LocalItemType.CACHE), ClearableItem {

	init {
		size = databases.sumOf { it.length() }
		lastModified = databases.maxOf { it.lastModified() }
	}

	override fun getName(context: Context, includeParent: Boolean): CharSequence {
		return context.getString(R.string.ltr_or_rtl_combine_via_space,
			context.getString(R.string.shared_string_weather), context.getString(source.titleId))
	}

	override fun getFiles(): List<File> = databases

	override fun getDeleteWarning(context: Context): String {
		return context.getString(R.string.delete_weather_cache_warning, context.getString(source.titleId))
	}

	override fun clear(app: OsmandApplication): Boolean {
		val weather = app.weatherHelper
		val selected = source.settingValue == weather.weatherSettings.weatherSource.get()
		if (selected) {
			weather.offlineForecastHelper.stopForecastDownloads()
		}
		// The raster database may have been created since Local storage was opened.
		val files = file.parentFile?.listFiles() ?: return false
		var success = true
		for (database in files) {
			if (database.isFile && sourceFor(database.name) == source) {
				val cleared = if (weather.weatherResourcesManager == null) {
					SQLiteDatabase.deleteDatabase(database)
				} else {
					clearTiles(database)
				}
				if (!cleared) success = false
			}
		}
		if (selected && success) {
			weather.offlineForecastHelper.onCacheCleared()
		}
		return success
	}

	// Core keeps both sources open. Clear only this database without changing the active source.
	private fun clearTiles(file: File): Boolean {
		// Keep the fixed weather zoom range even when the tiles table becomes empty.
		val db = TileSqliteDatabase(file.absolutePath, false)
		try {
			if (!db.open(true) || !db.removeTilesData()) {
				return false
			}
			// The tiles are gone: a VACUUM that core's own connection blocks only keeps the file size.
			db.compact()
			return true
		} finally {
			db.close(false)
		}
	}

	companion object {
		private val legacyRaster = Regex("weather_cache_[0-9]+[.]db")

		@JvmStatic
		fun collect(files: Array<File>): List<WeatherCacheItem> {
			return files.filter { it.isFile }
				.groupBy { sourceFor(it.name) }
				.mapNotNull { (source, databases) ->
					source?.let { WeatherCacheItem(it, databases.sortedBy { file -> file.name }) }
				}
		}

		private fun sourceFor(name: String): WeatherSource? {
			val source = WeatherSource.entries.find { name.startsWith(it.settingValue + "_") }
			val suffix = if (source == null) name else name.substringAfter('_')
			return when {
				suffix == "weather_tiffs.db" || suffix == "weather_raster.db" || legacyRaster.matches(suffix) ->
					source ?: WeatherSource.getDefaultSource()
				else -> null
			}
		}
	}
}
