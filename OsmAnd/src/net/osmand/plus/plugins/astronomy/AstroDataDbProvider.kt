package net.osmand.plus.plugins.astronomy

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.core.database.getDoubleOrNull
import androidx.core.database.getStringOrNull
import io.github.cosinekitty.astronomy.Body
import net.osmand.IndexConstants
import net.osmand.PlatformUtil
import net.osmand.plus.OsmandApplication
import net.osmand.plus.plugins.astronomy.SkyObject.Type
import net.osmand.plus.plugins.astronomy.utils.AstroUtils.bodyColor
import net.osmand.util.Algorithms
import java.io.File

class AstroDataDbProvider : AstroDataProvider() {

	companion object {
		private val LOG = PlatformUtil.getLog(AstroDataDbProvider::class.java)

		private const val DATABASE_NAME = "stars.db"
		private const val DATABASE_NAME_EXTENDED = "stars-articles.stardb"
		private const val DATABASE_VERSION = 1

		// Table and Columns
		private const val TABLE_OBJECTS = "Objects"
		private const val COL_WIKIDATA = "wikidata"
		private const val COL_NAME = "name"
		private const val COL_TYPE = "type"
		private const val COL_RA = "ra"
		private const val COL_DEC = "dec"
		private const val COL_LINES = "lines"
		private const val COL_MAG = "mag"
		private const val COL_HIP = "hip"
		private const val COL_RADIUS = "radius"
		private const val COL_DISTANCE = "distance"
		private const val COL_MASS = "mass"
		private const val COL_CENTER_WID = "centerwid"

		private const val TABLE_NAMES = "Names"
		private const val COL_NAME_WID = "wikidata"
		private const val COL_NAME_NAME = "name"
		private const val COL_NAME_TYPE = "type"

		private const val TABLE_CATALOGS = "Catalogs"
		private const val COL_CATALOGS_WID = "catalogWid"
		private const val COL_CATALOGS_NAME = "catalogName"
		private const val COL_CATALOGS_DESCRIPTION = "catalogDescription"

		private const val TABLE_CATALOG_IDS = "CatalogIds"
		private const val COL_CATALOG_IDS_WID = "catalogWid"
		private const val COL_CATALOG_IDS_CATALOG_ID = "catalogId"
		private const val COL_CATALOG_IDS_WIKIDATA_ID = "wikidataid"

		private const val TABLE_WIKIPEDIA = "Wikipedia"
		private const val COL_WIKI_WIKIDATA = "wikidata"
		private const val COL_WIKI_LANG = "lang"
		private const val COL_WIKI_TITLE = "title"
		private const val COL_WIKI_EXTRACT = "extract"
		private const val COL_WIKI_THUMBNAIL_URL = "thumbnail_url"
		private const val COL_WIKI_SUMMARY_JSON = "summary_json"
		private const val COL_WIKI_MOBILE_HTML = "mobile_html"

		private fun getDatabaseFilePath(app: OsmandApplication): String {
			val astroDir = app.getAppPath(IndexConstants.ASTRO_DIR).absolutePath
			val embeddedDbPath = astroDir + File.separator + DATABASE_NAME
			val extendedDbPath = astroDir + File.separator + DATABASE_NAME_EXTENDED
			return if (File(extendedDbPath).exists()) extendedDbPath else embeddedDbPath
		}
	}

	private class DbHelper(app: OsmandApplication) : SQLiteOpenHelper(
			app, getDatabaseFilePath(app), null, DATABASE_VERSION) {

		override fun onCreate(db: SQLiteDatabase) {
		}

		override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
		}

		override fun getReadableDatabase(): SQLiteDatabase {
			val db = super.getReadableDatabase()
			val dbFile = File(db.path)
			if (!dbFile.exists()) {
				throw IllegalStateException("Database file does not exist: $dbFile")
			}
			return db
		}
	}

	override fun getSkyObjectsImpl(ctx: Context): List<SkyObject> {
		val objects = mutableListOf<SkyObject>()

		val dbHelper = DbHelper(ctx.applicationContext as OsmandApplication)
		try {
			val db = dbHelper.readableDatabase
			// Select all except constellations (which are lines)
			val cursor = db.query(
				TABLE_OBJECTS,
				null,
				"$COL_TYPE != ?",
				arrayOf("constellations"),
				null, null, null
			)

			cursor.use { c ->
				val idxWiki = c.getColumnIndex(COL_WIKIDATA)
				val idxName = c.getColumnIndex(COL_NAME)
				val idxType = c.getColumnIndex(COL_TYPE)
				val idxRa = c.getColumnIndex(COL_RA)
				val idxDec = c.getColumnIndex(COL_DEC)
				val idxMag = c.getColumnIndex(COL_MAG)
				val idxHip = c.getColumnIndex(COL_HIP)
				val idxRadius = c.getColumnIndex(COL_RADIUS)
				val idxDistance = c.getColumnIndex(COL_DISTANCE)
				val idxMass = c.getColumnIndex(COL_MASS)
				val idxCenterWId = c.getColumnIndex(COL_CENTER_WID)

				while (c.moveToNext()) {
					val typeStr = c.getString(idxType)
					var type = mapType(typeStr) ?: continue

					val originalName = c.getString(idxName)
					val name = originalName
					val wikidata = if (c.isNull(idxWiki)) "" else c.getString(idxWiki)
					val ra = if (c.isNull(idxRa)) 0.0 else c.getDouble(idxRa)
					val dec = if (c.isNull(idxDec)) 0.0 else c.getDouble(idxDec)
					val mag =
						if (c.isNull(idxMag)) 25f else c.getFloat(idxMag) // High mag if null (invisible)
					val hip = if (c.isNull(idxHip)) -1 else c.getInt(idxHip)
					val radius = c.getDoubleOrNull(idxRadius)
					val distance = c.getDoubleOrNull(idxDistance)
					val mass = c.getDoubleOrNull(idxMass)
					val centerWId = c.getStringOrNull(idxCenterWId)

					var body: Body? = null
					var color: Int

					if (typeStr == "solar_system") {
						body = getBody(wikidata)
						if (body != null) {
							type = when (body) {
								Body.Sun -> Type.SUN
								Body.Moon -> Type.MOON
								else -> Type.PLANET
							}
							color = bodyColor(body)
						} else {
							continue
						}
					} else {
						color = getTypeColor(type)
					}

					// ID Generation logic (matching AstroDataProvider for consistency where possible)
					val id = generateId(type, originalName)

					objects.add(
						SkyObject(
							id = id,
							hip = hip,
							wid = wikidata,
							type = type,
							body = body,
							name = name,
							ra = ra,
							dec = dec,
							magnitude = mag,
							color = color,
							radius = radius,
							distance = distance,
							mass = mass,
							centerWId = centerWId
						)
					)
				}
			}

			loadLocalizedNames(ctx, db, objects)
			loadCatalogs(ctx, db, objects)

			db.close()
		} catch (e: Exception) {
			LOG.error("Error reading initial sky objects from DB", e)
		}

		if (objects.isEmpty()) {
			getPlanets(objects, ctx)
		}
		return objects
	}

	override fun getCatalogsImpl(ctx: Context): List<Catalog> {
		val catalogs = mutableListOf<Catalog>()

		val dbHelper = DbHelper(ctx.applicationContext as OsmandApplication)
		try {
			val db = dbHelper.readableDatabase
			// Read catalogs
			val cursor = db.query(TABLE_CATALOGS, null, null, null, null, null, null)
			cursor.use { c ->
				val idxWId = c.getColumnIndex(COL_CATALOGS_WID)
				val idxName = c.getColumnIndex(COL_CATALOGS_NAME)
				// Databases generated before the column was added have no descriptions
				val idxDescription = c.getColumnIndex(COL_CATALOGS_DESCRIPTION)

				while (c.moveToNext()) {
					val wId = c.getString(idxWId)
					val name = c.getString(idxName)
					val description = if (idxDescription >= 0) c.getString(idxDescription) else null
					catalogs.add(Catalog(wId, name, "", description))
				}
			}

			db.close()
		} catch (e: Exception) {
			LOG.error("Error reading catalogs from DB", e)
		}

		return catalogs
	}

	override fun getConstellationsImpl(ctx: Context): List<Constellation> {
		val constellations = mutableListOf<Constellation>()
		val dbHelper = DbHelper(ctx.applicationContext as OsmandApplication)
		try {
			val db = dbHelper.readableDatabase
			val cursor = db.query(
				TABLE_OBJECTS,
				arrayOf(COL_NAME, COL_WIKIDATA, COL_LINES),
				"$COL_TYPE = ?",
				arrayOf("constellations"),
				null,
				null,
				null
			)

			cursor.use { c ->
				val idxName = c.getColumnIndex(COL_NAME)
				val idxWiki = c.getColumnIndex(COL_WIKIDATA)
				val idxLines = c.getColumnIndex(COL_LINES)

				while (c.moveToNext()) {
					val name = c.getString(idxName)
					val wid = if (c.isNull(idxWiki)) "" else c.getString(idxWiki)
					val linesJson = c.getString(idxLines)

					val lines = parseLines(linesJson)
					if (lines.isNotEmpty()) {
						constellations.add(Constellation(name, wid, lines))
					}
				}
			}

			loadLocalizedNames(ctx, db, constellations)
			loadCatalogs(ctx, db, constellations)

			db.close()
		} catch (e: Exception) {
			LOG.error("Error reading constellations from DB", e)
		}
		return constellations
	}

	override fun getAstroArticleImpl(ctx: Context, wikidataId: String, lang: String?): AstroArticle? {
		val dbHelper = DbHelper(ctx.applicationContext as OsmandApplication)
		try {
			val bestLang = if (lang == null) {
				val app = ctx.applicationContext as OsmandApplication
				app.settings.PREFERRED_LOCALE.get().takeIf { it.isNotEmpty() }
					?.substringBefore('-')
					?: ctx.resources.configuration.locales[0].language
			} else { lang }

			val db = dbHelper.readableDatabase
			if (!hasWikipediaTable(db)) {
				db.close()
				return null
			}

			val languagesCursor = db.query(
				TABLE_WIKIPEDIA, arrayOf(COL_WIKI_LANG), "$COL_WIKI_WIKIDATA = ?",arrayOf(wikidataId), null, null, null
			)

			val languages = mutableSetOf<String>()

			languagesCursor.use { c ->
				while(c.moveToNext()) {
					val l = c.getString(0)
					if (l != null) {
						languages.add(l)
					}
				}
			}

			val cursor = db.query(
				TABLE_WIKIPEDIA,
				null,
				"$COL_WIKI_WIKIDATA = ? AND ($COL_WIKI_LANG = ? OR $COL_WIKI_LANG = ?)",
				arrayOf(wikidataId, bestLang, "en"),
				null, null, null
			)

			var bestArticle: AstroArticle? = null
			var enArticle: AstroArticle? = null

			cursor.use { c ->
				val idxLang = c.getColumnIndex(COL_WIKI_LANG)
				val idxTitle = c.getColumnIndex(COL_WIKI_TITLE)
				val idxExtract = c.getColumnIndex(COL_WIKI_EXTRACT)
				val idxThumb = c.getColumnIndex(COL_WIKI_THUMBNAIL_URL)
				val idxSummary = c.getColumnIndex(COL_WIKI_SUMMARY_JSON)
				val idxMobile = c.getColumnIndex(COL_WIKI_MOBILE_HTML)

				while (c.moveToNext()) {
					val l = c.getString(idxLang)
					val title = if (idxTitle >= 0) c.getString(idxTitle) else ""
					val extract = if (idxExtract >= 0) c.getString(idxExtract) else ""
					val thumb = if (idxThumb >= 0) c.getStringOrNull(idxThumb) else null
					val summary = if (idxSummary >= 0) c.getStringOrNull(idxSummary) else null
					val mobile = if (idxMobile >= 0 && !c.isNull(idxMobile)) c.getBlob(idxMobile) else null

					val article = AstroArticle(wikidataId, l, title, extract, thumb, summary, mobile)
					if (l == bestLang) {
						bestArticle = article
					}
					if (l == "en") {
						enArticle = article
					}
				}
			}

			db.close()
			val result = (bestArticle ?: enArticle)?.copy(wikiContentLocales = languages.toSet())
			return result
		} catch (e: Exception) {
			LOG.error("Error reading Wikipedia article from DB", e)
		}
		return null
	}

	override fun getCatalogDescriptions(ctx: Context): Map<String, String> {
		val descriptions = mutableMapOf<String, String>()
		val app = ctx.applicationContext as OsmandApplication
		val lang = app.settings.PREFERRED_LOCALE.get().takeIf { it.isNotEmpty() }?.substringBefore('-')
			?: ctx.resources.configuration.locales[0].language
		try {
			DbHelper(app).readableDatabase.use { db ->
				if (hasWikipediaTable(db)) {
					// English first, so the preferred language replaces it, as in getAstroArticleImpl
					db.query(TABLE_WIKIPEDIA, arrayOf(COL_WIKI_WIKIDATA, COL_WIKI_EXTRACT),
						"$COL_WIKI_WIKIDATA IN (SELECT $COL_CATALOGS_WID FROM $TABLE_CATALOGS) AND $COL_WIKI_LANG IN (?, 'en')",
						arrayOf(lang), null, null, "$COL_WIKI_LANG = 'en' DESC"
					).use { c ->
						while (c.moveToNext()) {
							c.getStringOrNull(1)?.let { descriptions[c.getString(0)] = it }
						}
					}
				}
			}
		} catch (e: Exception) {
			LOG.error("Error reading catalog descriptions from DB", e)
		}
		return descriptions
	}

	// The bundled stars.db has no articles, only the extended database has this table
	private fun hasWikipediaTable(db: SQLiteDatabase): Boolean {
		return DatabaseUtils.queryNumEntries(db, "sqlite_master", "type = 'table' AND name = ?",
			arrayOf(TABLE_WIKIPEDIA)) > 0
	}

	private fun loadLocalizedNames(ctx: Context, db: SQLiteDatabase, objects: List<SkyObject>) {
		loadLocalizedNamesImpl(ctx, db, objects, { it.wid }, { obj, name -> obj.localizedName = name })
	}

	private fun <T> loadLocalizedNamesImpl(
		ctx: Context,
		db: SQLiteDatabase,
		items: List<T>,
		getWid: (T) -> String,
		setLocalizedName: (T, String) -> Unit
	) {
		val app = ctx.applicationContext as OsmandApplication
		val lang = app.settings.PREFERRED_LOCALE.get().takeIf { it.isNotEmpty() }?.substringBefore('-')
			?: ctx.resources.configuration.locales[0].language

		val langWiki = "${lang}wiki"
		val enWiki = "enwiki"
		val en = "en"
		val mul = "mul"
		val targets = listOf(lang, langWiki, en, enWiki, mul)

		try {
			val wikidataIds = items.mapNotNull { getWid(it).takeIf { wid -> wid.isNotEmpty() } }.distinct()
			if (wikidataIds.isEmpty()) return

			val namesMap = mutableMapOf<String, MutableMap<String, String>>() // wid -> {type -> name}

			wikidataIds.chunked(900).forEach { chunk ->
				val placeholders = chunk.joinToString(",") { "?" }
				val cursor = db.query(
					TABLE_NAMES,
					null,
					"$COL_NAME_WID IN ($placeholders)",
					chunk.toTypedArray(),
					null, null, null
				)

				cursor.use { c ->
					val idxWid = c.getColumnIndex(COL_NAME_WID)
					val idxName = c.getColumnIndex(COL_NAME_NAME)
					val idxType = c.getColumnIndex(COL_NAME_TYPE)

					while (c.moveToNext()) {
						val wid = c.getString(idxWid)
						val name = c.getString(idxName)
						val typeStr = c.getString(idxType)
						val types = typeStr.split(",").map { it.trim().trim('\"') }

						val map = namesMap.getOrPut(wid) { mutableMapOf() }
						types.forEach { t ->
							if (targets.contains(t)) {
								map[t] = name
							}
						}
					}
				}
			}

			items.forEach { item ->
				val wid = getWid(item)
				if (wid.isNotEmpty()) {
					val names = namesMap[wid]
					if (names != null) {
						val localizedName = names[lang] ?: names[langWiki] ?: names[en] ?: names[enWiki] ?: names[mul]
						if (localizedName != null) {
							setLocalizedName(item, localizedName)
						}
					}
				}
			}
		} catch (e: Exception) {
			LOG.error("Error loading localized names", e)
		}
	}

	private fun loadCatalogs(ctx: Context, db: SQLiteDatabase, objects: List<SkyObject>) {
		loadCatalogsImpl(ctx, db, objects, { it.wid }, { obj, catalogs -> obj.catalogs = catalogs })
	}

	private fun <T> loadCatalogsImpl(
		ctx: Context,
		db: SQLiteDatabase,
		items: List<T>,
		getWid: (T) -> String,
		setCatalogs: (T, List<Catalog>) -> Unit
	) {
		try {
			val wikidataIds = items.mapNotNull { getWid(it).takeIf { wid -> wid.isNotEmpty() } }.distinct()
			if (wikidataIds.isEmpty()) return

			val catalogsMap = mutableMapOf<String, Catalog>()
			val catalogs = getCatalogs(ctx)
			catalogs.forEach { catalogsMap[it.wid] = it }

			val allCatalogsMap = mutableMapOf<String, MutableList<Catalog>>()

			wikidataIds.chunked(900).forEach { chunk ->
				val placeholders = chunk.joinToString(",") { "?" }
				val cursor = db.query(
					TABLE_CATALOG_IDS,
					null,
					"$COL_CATALOG_IDS_WIKIDATA_ID IN ($placeholders)",
					chunk.toTypedArray(),
					null, null, null
				)
				cursor.use { c ->
					val idxWikiId = c.getColumnIndex(COL_CATALOG_IDS_WIKIDATA_ID)
					val idxCatalogId = c.getColumnIndex(COL_CATALOG_IDS_CATALOG_ID)
					val idxCatalogWikiId = c.getColumnIndex(COL_CATALOG_IDS_WID)

					while (c.moveToNext()) {
						val wikiId = c.getString(idxWikiId)
						val catalogId = c.getString(idxCatalogId)
						val catalogWikiId = c.getString(idxCatalogWikiId)

						val baseCatalog = catalogsMap[catalogWikiId]
						if (baseCatalog != null) {
							val catalogWithId = baseCatalog.copy(catalogId = catalogId)

							allCatalogsMap.getOrPut(wikiId) { ArrayList() }.add(catalogWithId)
						}
					}
				}
			}

			items.forEach { item ->
				val wid = getWid(item)
				if (wid.isNotEmpty()) {
					val catalogs = allCatalogsMap[wid] ?: emptyList()
					if (!Algorithms.isEmpty(catalogs)) {
						setCatalogs(item, catalogs)
					}
				}
			}
		} catch (e: Exception) {
			LOG.error("Error fetching catalogs", e)
		}
	}

	private fun getBody(wid: String): Body? {
		return when (wid) {
			"Q525" -> Body.Sun
			"Q405" -> Body.Moon
			"Q308" -> Body.Mercury
			"Q313" -> Body.Venus
			"Q111" -> Body.Mars
			"Q319" -> Body.Jupiter
			"Q193" -> Body.Saturn
			"Q324" -> Body.Uranus
			"Q332" -> Body.Neptune
			"Q339" -> Body.Pluto
			else -> null
		}
	}

	private fun mapType(typeStr: String): Type? {
		return when (typeStr) {
			"stars" -> Type.STAR
			"galaxies" -> Type.GALAXY
			"black_holes" -> Type.BLACK_HOLE
			"nebulae" -> Type.NEBULA
			"open_clusters" -> Type.OPEN_CLUSTER
			"globular_clusters" -> Type.GLOBULAR_CLUSTER
			"galaxy_clusters" -> Type.GALAXY_CLUSTER
			"constellations" -> Type.CONSTELLATION
			"solar_system" -> Type.PLANET
			else -> null
		}
	}
}