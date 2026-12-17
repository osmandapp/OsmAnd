package net.osmand.shared.util

/**
 * Official romanisation of the countries whose Cyrillic does not read the Russian way: Bulgarian
 * "Поща" is "Poshta", not "Poshcha". The country comes from the map the name was read from - the
 * name of its OBF section, e.g. "Bulgaria_europe", or the map file name.
 *
 * Letters a country table does not have, and text of other scripts, go through [toLatin] as before.
 */
internal object KRegionalTransliteration {

	fun transliterate(text: String, region: String?): String? = rulesFor(region)?.apply(text)

	private fun rulesFor(region: String?): Rules? {
		if (region.isNullOrEmpty()) {
			return null
		}
		val start = region.lastIndexOf('/') + 1
		for ((country, rules) in COUNTRIES) {
			if (region.startsWith(country, start, ignoreCase = true)) {
				val end = start + country.length
				if (end == region.length || region[end] == '_' || region[end] == '.') {
					return rules
				}
			}
		}
		return null
	}

	private class Rules(
		letters: Map<Char, String>,
		private val context: (text: String, i: Int, lower: Char) -> String? = { _, _, _ -> null }
	) {
		// latin of the Cyrillic block U+0400..U+04FF by code, faster than a map of boxed chars
		private val table = arrayOfNulls<String>(CYRILLIC_SIZE)

		init {
			for ((letter, latin) in letters) {
				require(letter.code - CYRILLIC_START in 0 until CYRILLIC_SIZE) { "not Cyrillic: $letter" }
				table[letter.code - CYRILLIC_START] = latin
			}
		}

		fun apply(text: String): String {
			val out = StringBuilder(text.length + 8)
			var unknownFrom = -1
			for (i in text.indices) {
				val c = text[i]
				val lower = c.lowercaseChar()
				val code = lower.code - CYRILLIC_START
				val latin = context(text, i, lower) ?: if (code in 0 until CYRILLIC_SIZE) table[code] else null
				if (latin == null && c.code < 128 && unknownFrom < 0) {
					out.append(c) // ASCII stays as it is, as in toLatin
					continue
				}
				if (latin == null) {
					if (unknownFrom < 0) {
						unknownFrom = i
					}
					continue
				}
				if (unknownFrom >= 0) {
					out.append(toLatin(text.substring(unknownFrom, i)))
					unknownFrom = -1
				}
				out.append(if (c == lower) latin else upperCase(latin, text, i))
			}
			if (unknownFrom >= 0) {
				out.append(toLatin(text.substring(unknownFrom)))
			}
			return out.toString()
		}
	}

	private const val CYRILLIC_START = 0x400
	private const val CYRILLIC_SIZE = 0x100

	private val COUNTRIES: List<Pair<String, Rules>> = listOf(
		"bulgaria" to bulgarian(),
		"ukraine" to ukrainian(),
		"belarus" to belarusian(),
		"serbia" to serbian(),
		"macedonia" to macedonian()
	)

	/** Transliteration Act of Bulgaria, 2009. */
	private fun bulgarian() = Rules(
		letters("а a б b в v г g д d е e ж zh з z и i й y к k л l м m н n о o п p р r с s т t " +
				"у u ф f х h ц ts ч ch ш sh щ sht ъ a ь y ю yu я ya")
	) { text, i, lower ->
		// -ия at the end of a word is -ia: България is Bulgaria, София is Sofia
		if (lower == 'я' && i > 0 && text[i - 1].lowercaseChar() == 'и' && isWordEnd(text, i)) "a" else null
	}

	/** Cabinet of Ministers of Ukraine resolution 55, 2010. */
	private fun ukrainian() = Rules(
		letters("а a б b в v г h ґ g д d е e є ie ж zh з z и y і i ї i й i к k л l м m н n о o " +
				"п p р r с s т t у u ф f х kh ц ts ч ch ш sh щ shch ь - ю iu я ia")
	) { text, i, lower ->
		when {
			isApostrophe(lower) -> if (isBetweenLetters(text, i)) "" else null
			lower == 'г' && i > 0 && text[i - 1].lowercaseChar() == 'з' -> "gh"
			isWordStart(text, i) -> when (lower) {
				'є' -> "ye"
				'ї' -> "yi"
				'й' -> "y"
				'ю' -> "yu"
				'я' -> "ya"
				else -> null
			}
			else -> null
		}
	}

	/** National system of Belarus (instruction of 2000, revised 2007 and 2023). */
	private fun belarusian() = Rules(
		letters("а a б b в v г h ґ g д d е ie ё io ж ž з z і i й j к k л l м m н n о o п p р r " +
				"с s т t у u ў ŭ ф f х ch ц c ч č ш š ы y ь - э e ю iu я ia")
	) { text, i, lower ->
		when {
			isApostrophe(lower) -> if (isBetweenLetters(text, i)) "" else null
			lower in "еёюя" && (isWordStart(text, i) || text[i - 1].lowercaseChar() in "аеёіоуыэюяўь'’ʼ") ->
				"j" + BELARUSIAN_IOTATED.getValue(lower)
			i + 1 < text.length && text[i + 1].lowercaseChar() == 'ь' -> BELARUSIAN_SOFT[lower]
			else -> null
		}
	}

	private val BELARUSIAN_IOTATED = mapOf('е' to "e", 'ё' to "o", 'ю' to "u", 'я' to "a")
	private val BELARUSIAN_SOFT = mapOf('з' to "ź", 'л' to "ĺ", 'н' to "ń", 'с' to "ś", 'ц' to "ć")

	/** The Serbian Latin alphabet. */
	private fun serbian() = Rules(
		letters("а a б b в v г g д d ђ đ е e ж ž з z и i ј j к k л l љ lj м m н n њ nj о o п p " +
				"р r с s т t ћ ć у u ф f х h ц c ч č џ dž ш š")
	)

	/** Government of North Macedonia romanisation, 2008. */
	private fun macedonian() = Rules(
		letters("а a б b в v г g д d ѓ gj е e ж zh з z ѕ dz и i ј j к k л l љ lj м m н n њ nj " +
				"о o п p р r с s т t ќ kj у u ф f х h ц c ч ch џ dzh ш sh")
	)

	/** Pairs "letter latin ...", where "-" means the letter is dropped. */
	private fun letters(pairs: String): Map<Char, String> {
		val items = pairs.split(' ')
		val map = HashMap<Char, String>(items.size)
		var k = 0
		while (k + 1 < items.size) {
			map[items[k][0]] = if (items[k + 1] == "-") "" else items[k + 1]
			k += 2
		}
		return map
	}

	private fun isApostrophe(c: Char) = c == '\'' || c == '’' || c == 'ʼ'

	private fun isWordPart(c: Char) = c.isLetter() || isApostrophe(c)

	private fun isWordStart(text: String, i: Int) = i == 0 || !isWordPart(text[i - 1])

	private fun isWordEnd(text: String, i: Int) = i + 1 == text.length || !isWordPart(text[i + 1])

	private fun isBetweenLetters(text: String, i: Int) =
		i > 0 && i + 1 < text.length && text[i - 1].isLetter() && text[i + 1].isLetter()

	/** "Щ" is "Sht" in "Щастливо" and "SHT" in "ЩАСТЛИВО". */
	private fun upperCase(latin: String, text: String, i: Int): String {
		if (latin.length <= 1) {
			return latin.uppercase()
		}
		val next = text.getOrNull(i + 1)
		val prev = text.getOrNull(i - 1)
		val allCaps = if (next != null && next.isLetter()) next.isUpperCase() else prev != null && prev.isUpperCase()
		return if (allCaps) latin.uppercase() else latin[0].uppercase() + latin.substring(1)
	}
}
