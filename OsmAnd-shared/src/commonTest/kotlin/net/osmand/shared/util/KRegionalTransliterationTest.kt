package net.osmand.shared.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KRegionalTransliterationTest {

	private fun check(region: String, vararg pairs: Pair<String, String>) {
		for ((name, latin) in pairs) {
			assertEquals(latin, KTransliterationHelper.transliterateByRegion(name, region), name)
		}
	}

	@Test
	fun bulgarian() {
		check("Bulgaria_europe",
			"Поща 1271" to "Poshta 1271",
			"ДГ Щастливо детство" to "DG Shtastlivo detstvo",
			"ЩАСТЛИВО" to "SHTASTLIVO",
			"София" to "Sofia",
			"Търново" to "Tarnovo",
			"Хасково" to "Haskovo",
			"Юрий Гагарин" to "Yuriy Gagarin",
			"Цар Борис III" to "Tsar Boris III")
	}

	@Test
	fun ukrainian() {
		check("Ukraine_kyiv_europe",
			"Згорани" to "Zghorany",
			"Єнакієве" to "Yenakiieve",
			"Короп'є" to "Koropie",
			"Мар’їне" to "Marine",
			"Їжакевич" to "Yizhakevych",
			"Київ" to "Kyiv",
			"Стрий" to "Stryi",
			"Біла Церква" to "Bila Tserkva",
			"Вінниця" to "Vinnytsia",
			"Гоща" to "Hoshcha",
			"Ужгород" to "Uzhhorod",
			"Юрій" to "Yurii",
			"Яготин" to "Yahotyn")
	}

	@Test
	fun belarusian() {
		check("Belarus_minsk_europe",
			"Мінск" to "Minsk",
			"Гродна" to "Hrodna",
			"Магілёў" to "Mahilioŭ",
			"Віцебск" to "Viciebsk",
			"Гомель" to "Homieĺ",
			"Брэст" to "Brest",
			"Шчучын" to "Ščučyn",
			"Іўе" to "Iŭje",
			"Нясвіж" to "Niasviž",
			"Ваўкавыск" to "Vaŭkavysk",
			"Наваполацк" to "Navapolack")
	}

	@Test
	fun serbian() {
		check("Serbia_europe",
			"Београд" to "Beograd",
			"Ниш" to "Niš",
			"Љубовија" to "Ljubovija",
			"ЉИГ" to "LJIG",
			"Ћуприја" to "Ćuprija",
			"Шабац" to "Šabac",
			"Ђурђевдан" to "Đurđevdan",
			"Џеп" to "Džep")
	}

	@Test
	fun macedonian() {
		check("Macedonia_europe",
			"Скопје" to "Skopje",
			"Охрид" to "Ohrid",
			"Ѓорче Петров" to "Gjorche Petrov",
			"Кичево" to "Kichevo",
			"Ѕвезда" to "Dzvezda",
			"Ќерамидница" to "Kjeramidnica")
	}

	@Test
	fun region() {
		check("Bulgaria_europe_2.obf", "Поща" to "Poshta")
		check("/maps/Bulgaria_europe_25_12_01.obf.gz", "Поща" to "Poshta")
		check("Bulgaria", "Поща" to "Poshta")
		assertNull(KTransliterationHelper.transliterateByRegion("Поща", "Russia_moscow_europe"))
		assertNull(KTransliterationHelper.transliterateByRegion("Поща", "Bulgarian_europe"))
		assertNull(KTransliterationHelper.transliterateByRegion("Поща", null))
		assertEquals("Poshcha", KTransliterationHelper.transliterate("Поща", "World_basemap"))
	}

	@Test
	fun otherScriptsAsBefore() {
		// letters a country table does not have go through the default romanisation
		check("Bulgaria_europe", "Улица Ленина / Lenin St." to "Ulitsa Lenina / Lenin St.")
		check("Serbia_europe", "Kafana Ниш" to "Kafana Niš")
		assertEquals(toLatin("ы"), KTransliterationHelper.transliterateByRegion("ы", "Bulgaria_europe"))
	}
}
