package net.osmand.shared.wiki

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WikiHelperTest {

	private val tags = mapOf(
		"wikipedia:fr" to "Probus_(empereur)",
		"wikipedia:de" to "Probus (Kaiser)",
		"wikipedia:en" to "Probus (emperor)"
	)

	@Test
	fun preferredLanguageWins() {
		assertEquals("de:Probus (Kaiser)", WikiHelper.getLocalizedWikipediaTitle(tags, listOf("de")))
		assertEquals("fr:Probus_(empereur)", WikiHelper.getLocalizedWikipediaTitle(tags, listOf("", "fr_CA")))
	}

	@Test
	fun englishThenFirstLanguage() {
		assertEquals("en:Probus (emperor)", WikiHelper.getLocalizedWikipediaTitle(tags, listOf("uk")))
		val noEnglish = mapOf("wikipedia:fr" to "B", "wikipedia:de" to "A")
		assertEquals("de:A", WikiHelper.getLocalizedWikipediaTitle(noEnglish, emptyList()))
	}

	@Test
	fun ignoresNonLanguageKeys() {
		assertNull(WikiHelper.getLocalizedWikipediaTitle(mapOf("wikipedia:list" to "de:Liste der Stolpersteine in Rostock"), emptyList()))
	}

	@Test
	fun keepsExistingPrefixAndUrl() {
		assertEquals("de:Deutscher Bundestag", WikiHelper.getLocalizedWikipediaTitle(mapOf("wikipedia:de" to "de:Deutscher Bundestag"), emptyList()))
		val url = mapOf("wikipedia:de" to "https://de.wikipedia.org/wiki/Basler_Fähren")
		assertEquals("de:Basler_Fähren", WikiHelper.extractWikiTagData(url).wikiTitle)
	}

	@Test
	fun directTagWins() {
		val data = WikiHelper.extractWikiTagData(tags + ("wikipedia" to "it:Probo"), listOf("de"))
		assertEquals("it:Probo", data.wikiTitle)
	}
}
