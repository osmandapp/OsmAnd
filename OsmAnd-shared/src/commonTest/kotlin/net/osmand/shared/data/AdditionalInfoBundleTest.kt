package net.osmand.shared.data

import net.osmand.shared.data.AmenityTagEntriesBuilder.ValueLabel
import net.osmand.shared.data.AmenityTagEntriesBuilder.getValueLabel
import net.osmand.shared.data.AmenityTagEntry.CollapsableEntryType
import net.osmand.shared.osm.MapPoiTypes
import net.osmand.shared.osm.PoiType
import net.osmand.shared.routing.testEnvironment
import net.osmand.shared.routing.testPlatformName
import okio.FileSystem
import okio.Path.Companion.toPath
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class AdditionalInfoBundleTest {

	private var poiTypes: MapPoiTypes? = null

	@BeforeTest
	fun loadPoiTypes() {
		val path = poiTypesFile()
		if (path == null) {
			// Kotlin/Native runs from a simulator: it needs OSMAND_TEST_RESOURCES to find the file
			if (testPlatformName().startsWith("jvm")) {
				fail("poi_types.xml not found in ${directories()}")
			}
			println("AdditionalInfoBundleTest: poi_types.xml not found in ${directories()}, POI checks skipped")
			return
		}
		poiTypes = MapPoiTypes(path).also {
			it.init()
			MapPoiTypes.setDefault(it)
		}
	}

	@Test
	fun visibleTagsReflectFilteringRules() {
		val bundle = bundle(
			"type" to "sustenance", "subtype" to "cafe", "addr_street" to "Independence Ave", "name" to "Test Cafe",
			"ref" to "42", "note" to "Changed in 2020", "cuisine" to "italian"
		) ?: return

		val visibleTags = bundle.getVisibleTags(false, emptyList())
		assertNull(find(visibleTags, "name"), "name is rendered separately, never as a tag row")
		assertNull(find(visibleTags, "addr_street"), "hidden poi_additional must not be shown")
		assertNull(find(visibleTags, "note"), "note is OSM-editing-only")
		assertEquals("42", find(visibleTags, "ref")?.value)
		val cuisine = find(visibleTags, "cuisine")!!
		assertEquals(CollapsableEntryType.NONE, cuisine.collapsableEntryType)
		assertEquals("italian", cuisine.value)

		assertEquals("Changed in 2020", find(bundle.getVisibleTags(true, emptyList()), "note")?.value)
	}

	@Test
	fun valueLabelsFollowTheGroup() {
		val types = poiTypes ?: return
		fun label(name: String) = getValueLabel(types.getAnyPoiAdditionalTypeByKey(name) as PoiType)
		assertEquals(ValueLabel.NAME_OVER_VALUE, label("takeaway_yes"))
		assertEquals(ValueLabel.NAME_OVER_VALUE, label("smoking_no"))
		assertEquals(ValueLabel.NAME, label("boat_kayak_rental_yes"))
		assertEquals(ValueLabel.WHOLE, label("payment_pikepass_designated"))
	}

	@Test
	fun skippedKeysAreNotShown() {
		val bundle = bundle(
			"type" to "sustenance", "subtype" to "fast_food", "route_id" to "1", "wikidata" to "Q1", "image" to "x",
			"wikipedia" to "w", "content" to "c", "short_description" to "s", "osmand_socket_cee_blue_yes" to "yes",
			"color" to "#fff", "icon" to "x", "address" to "a", "level" to "0", "ref" to "7",
			"mapillary" to "123", "panoramax" to "d1c09d84-8704-4b9a-bcee-39a871552802;e5865b58-3a25-4546-8d74-93b412948c18"
		) ?: return
		bundle.setCustomHiddenExtensions(listOf("level"))

		assertEquals(listOf("ref"), bundle.getVisibleTags(false, emptyList()).map { it.key })
	}

	@Test
	fun collapsableCuisineGroupKeepsRecordOrderAndSuppressesPlainCuisine() {
		val bundle = bundle(
			"type" to "sustenance", "subtype" to "cafe", "cuisine" to "mexican",
			"collapsable_cuisine" to "cuisine_mexican;cuisine_italian"
		) ?: return

		val cuisineEntries = bundle.getVisibleTags(false, emptyList()).filter { it.key == "cuisine" }
		assertEquals(1, cuisineEntries.size, "only the collapsable group must remain")
		val group = cuisineEntries[0]
		assertEquals(CollapsableEntryType.POI_TYPE_GROUP, group.collapsableEntryType)
		assertEquals(listOf("cuisine_mexican", "cuisine_italian"), group.collapsablePoiTypes?.map { it.getKeyName() })
	}

	@Test
	fun storedCollapsableGroupBecomesPoiAdditionalGroup() {
		val bundle = bundle(
			"type" to "sustenance", "subtype" to "fast_food",
			"collapsable_payment_type" to "payment_cash_yes;payment_visa_yes"
		) ?: return

		val group = single(bundle.getVisibleTags(false, emptyList()))
		assertEquals("payment_type", group.key)
		assertEquals(CollapsableEntryType.POI_TYPE_GROUP, group.collapsableEntryType)
		assertEquals(listOf("payment_cash_yes", "payment_visa_yes"), group.collapsablePoiTypes?.map { it.getKeyName() })
		assertTrue(group.poiAdditional)
		assertEquals("sustenance", group.collapsableCategory?.getKeyName())
	}

	@Test
	fun typesOfAnotherCategoryBecomeCategoryGroup() {
		val bundle = bundle(
			"type" to "osmwiki", "subtype" to "wiki_place", "attraction" to "attraction",
			"orthodox_church" to "orthodox_church"
		) ?: return

		val group = single(bundle.getVisibleTags(false, emptyList()))
		assertEquals("tourism", group.key)
		assertEquals(CollapsableEntryType.POI_TYPE_GROUP, group.collapsableEntryType)
		assertEquals(listOf("attraction", "orthodox_church"), group.collapsablePoiTypes?.map { it.getKeyName() })
		assertEquals(false, group.poiAdditional)
		assertEquals(40, group.order)
	}

	@Test
	fun socketTagsBecomeSocketGroup() {
		val rows = bundle(
			"type" to "transportation", "subtype" to "charging_station", "socket:chademo" to "2",
			"socket:chademo:output" to "50 kW", "socket:chademo:voltage" to "500", "socket:type2" to "4",
			"socket:type2:output" to "22 kW", "socket:type2:voltage" to "400 V", "socket:type2:current" to "32",
			"socket:type2_combo" to "1", "socket:type2_combo:output" to "150", "socket:schuko" to "no",
			"capacity" to "6"
		)?.getVisibleTags(false, emptyList()) ?: return

		assertEquals(listOf("capacity", "socket"), rows.map { it.key })
		val group = find(rows, "socket")!!
		assertEquals(CollapsableEntryType.POI_TYPE_GROUP, group.collapsableEntryType)
		assertTrue(group.poiAdditional)
		assertEquals("transportation", group.collapsableCategory?.getKeyName())
		assertEquals(
			listOf("osmand_socket_type2_yes", "osmand_socket_type2_combo_yes", "osmand_socket_chademo_yes"),
			group.collapsablePoiTypes?.map { it.getKeyName() }
		)
		// a bare number is shown with the unit the OSM wiki implies: kW, V, A
		assertEquals("4 × 22 kW · 400 V · 32 A", group.getCollapsableEntryValue("osmand_socket_type2_yes"))
		assertEquals("1 × 150 kW", group.getCollapsableEntryValue("osmand_socket_type2_combo_yes"))
		assertEquals("2 × 50 kW · 500 V", group.getCollapsableEntryValue("osmand_socket_chademo_yes"))
	}

	@Test
	fun socketKeysOfMapDataAndStoredPointJoinOneGroup() {
		val rows = bundle(
			"type" to "transportation", "subtype" to "charging_station", "socket_type2" to "yes",
			"osm_tag_socket_type2_output" to "22 kW", "socket_type2_cable" to "1"
		)?.getVisibleTags(false, emptyList()) ?: return

		assertEquals(listOf("socket"), rows.map { it.key })
		val group = find(rows, "socket")!!
		assertEquals(
			listOf("osmand_socket_type2_yes", "osmand_socket_type2_cable_yes"),
			group.collapsablePoiTypes?.map { it.getKeyName() }
		)
		assertEquals("22 kW", group.getCollapsableEntryValue("osmand_socket_type2_yes"))
		assertEquals("1", group.getCollapsableEntryValue("osmand_socket_type2_cable_yes"))
	}

	@Test
	fun socketValuesThatAreNotOneNumber() {
		val rows = bundle(
			"type" to "transportation", "subtype" to "charging_station", "socket:type2" to " 4",
			"socket:type2:output" to "22;11", "socket:type2:current" to "3x32", "socket:chademo" to "No",
			"socket:type2_cable:output" to "43"
		)?.getVisibleTags(false, emptyList()) ?: return

		val group = find(rows, "socket")!!
		assertEquals(
			listOf("osmand_socket_type2_yes", "osmand_socket_type2_cable_yes"),
			group.collapsablePoiTypes?.map { it.getKeyName() }
		)
		assertEquals("4 × 22 kW; 11 kW · 3x32 A", group.getCollapsableEntryValue("osmand_socket_type2_yes"))
		assertEquals("43 kW", group.getCollapsableEntryValue("osmand_socket_type2_cable_yes"))
	}

	@Test
	fun localizedTagTakesPreferredLanguageAsHeader() {
		val tags = arrayOf(
			"type" to "sustenance", "subtype" to "fast_food", "brand" to "McD", "brand:en" to "McD en",
			"brand:uk" to "McD uk"
		)
		val en = single(bundle(*tags)?.getVisibleTags(false, listOf("en")) ?: return)
		assertEquals("brand:en", en.key)
		assertEquals("McD en", en.value)
		assertEquals(CollapsableEntryType.PLAIN, en.collapsableEntryType)
		assertEquals(listOf("brand:uk=McD uk", "brand=McD"), en.collapsableEntries?.map { "${it.key}=${it.value}" })

		val noPreferred = single(bundle(*tags)!!.getVisibleTags(false, listOf("de")))
		assertEquals("brand:en", noPreferred.key, "without the preferred language the first variant is the header")
	}

	@Test
	fun unknownKeyGetsGenericRowOnlyWhenAllowed() {
		val tags = arrayOf("type" to "sustenance", "subtype" to "fast_food", "my_note" to "note", "gpxx:city" to "Town")
		assertEquals(emptyList(), bundle(*tags)?.getVisibleTags(false, emptyList())?.map { it.key } ?: return)

		val rows = bundle(*tags)!!.getVisibleTags(false, emptyList(), setOf("my_note", "gpxx:city"))
		assertEquals(listOf("my_note", "gpxx:city"), rows.map { it.key })
		assertTrue(rows.all { it.order == 90 })
	}

	@Test
	fun storedNamespacedKeysMatchingPoiFiltersKeepTheirValues() {
		val types = poiTypes ?: return
		val custom = mapOf(
			"vendor:route_id" to "1234",
			"vendor:content" to "abc",
			"vendor:wikipedia" to "en:Richmond, Virginia",
			"vendor:short_description" to "Trail note",
			"vendor:wiki_lang" to "uk",
			"routeplanner:country" to "Ukraine"
		)
		val stored = custom + mapOf(
			"subtype" to MapPoiTypes.ROUTE_ARTICLE,
			"description" to "Article description",
			"short_description" to "Article summary",
			"wiki_lang" to "en",
			"wiki_lang:en" to "yes",
			"route_id" to "1",
			"content" to "article",
			"wikipedia" to "en:City",
			"wikipedia:en" to "en:Richmond",
			"route:ref" to "A1",
			"route_ref:de_lijn" to "1;2",
			"operator:route_id" to "2",
			"climbing:routes" to "12",
			"osm_tag_vendor:content_id" to "OSM",
			"osmand:route_id" to "service",
			"hidden" to "true"
		)
		val bundle = AdditionalInfoBundle(types, stored)

		assertEquals(emptyList(), bundle.getVisibleTags(false, emptyList()))
		val rows = bundle.getVisibleTags(false, emptyList(), AdditionalInfoBundle.getGenericRowKeys(stored))
		assertEquals(custom, rows.associate { it.key to it.value })
		assertTrue(rows.none { it.isDescription })
	}

	@Test
	fun colonKeyResolvesThroughUnderscoreKey() {
		val feeKey = "internet_access:fee"
		val bundle = bundle(
			"type" to "sustenance", "subtype" to "fast_food",
			feeKey to "no", "internet_access:ssid" to "CafeWiFi"
		) ?: return

		val fee = bundle.resolvePoiType(bundle.getCategory(), feeKey, bundle.get(feeKey))
		assertEquals("internet_access_fee_no", fee.additionalType?.getKeyName())

		val row = single(bundle.getVisibleTags(false, emptyList()))
		assertEquals("internet_access_ssid", row.resolvedType?.additionalType?.getKeyName())
	}

	@Test
	fun prefixedKeysOfAStoredPointAreRead() {
		val bundle = bundle(
			"amenity_opening_hours" to "Mo 9-5", "osm_tag_ref" to "7", "amenity_name" to "X", "amenity_type" to "sustenance"
		) ?: return
		assertEquals("user_defined_other", bundle.getCategory()?.getKeyName())
		assertEquals(listOf("opening_hours", "ref"), bundle.getVisibleTags(false, emptyList()).map { it.key })
	}

	@Test
	fun descriptionRowIsMarked() {
		val rows = bundle("type" to "sustenance", "subtype" to "fast_food", "description" to "Text", "ref" to "7")
			?.getVisibleTags(false, emptyList()) ?: return
		assertTrue(find(rows, "description")!!.isDescription)
		assertEquals(false, find(rows, "ref")!!.isDescription)
	}

	@Test
	fun entriesSortByOrder() {
		val rows = bundle(
			"type" to "sustenance", "subtype" to "cafe", "wiki_link" to "http://example.com", "ref" to "42",
			"from" to "9:00", "to" to "18:00"
		)?.getVisibleTags(false, emptyList()) ?: return
		AmenityTagEntriesBuilder.sortInfoEntries(rows)
		assertEquals(listOf("ref", "to", "from", "wiki_link"), rows.map { it.key })
	}

	@Test
	fun preferredDescriptionMovesFirst() {
		val rows = mutableListOf(
			AmenityTagEntry.Builder("description").setValue("d").build(),
			AmenityTagEntry.Builder("description:de").setValue("de").build()
		)
		AmenityTagEntriesBuilder.sortDescriptionEntries(rows, "de")
		assertEquals(listOf("description:de", "description"), rows.map { it.key })
	}

	@Test
	fun genericRowKeysSkipOsmAndFields() {
		val stored = mapOf(
			"my_note" to "1", "displaymode" to "S", "test:country" to "US", "gpxx:city" to "T",
			"hidden" to "true", "visited_date" to "d", "creation_date" to "d", "pickup_date" to "d",
			"calendar_event" to "true", "offset" to "1", "pinned" to "true", "width" to "2", "ele" to "1",
			"speed" to "1", "trkpt_idx" to "1", "point_type" to "p", "color" to "c", "icon" to "i",
			"background" to "b", "address" to "a", "amenity_origin" to "o", "origin" to "o", "osm_url" to "u",
			"osmand:activity" to "a", "gpxtpx:hr" to "1", "amenity_type" to "t", "osm_tag_ref" to "1",
			"itinerary_id" to "markers:1", "gpx" to "track.gpx", "favourites_group" to "Home"
		)
		assertEquals(
			setOf("my_note", "displaymode", "test:country", "gpxx:city"),
			AdditionalInfoBundle.getGenericRowKeys(stored)
		)
	}

	private fun bundle(vararg tags: Pair<String, String>): AdditionalInfoBundle? =
		poiTypes?.let { AdditionalInfoBundle(it, linkedMapOf(*tags)) }

	private fun find(entries: List<AmenityTagEntry>, key: String): AmenityTagEntry? = entries.firstOrNull { it.key == key }

	private fun single(entries: List<AmenityTagEntry>): AmenityTagEntry {
		assertEquals(1, entries.size, entries.map { it.key }.toString())
		return entries[0]
	}

	private fun directories(): List<String> =
		listOfNotNull(testEnvironment("OSMAND_TEST_RESOURCES")) + listOf("../OsmAnd-java/src/test/resources", "OsmAnd-java/src/test/resources")

	private fun poiTypesFile(): String? = directories()
		.map { "$it/poi_types.xml".toPath() }
		.firstOrNull { FileSystem.SYSTEM.exists(it) }
		?.toString()
}
