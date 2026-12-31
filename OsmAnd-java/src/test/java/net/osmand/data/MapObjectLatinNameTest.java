package net.osmand.data;

import static org.junit.Assert.assertEquals;

import net.osmand.util.TransliterationHelper;

import org.junit.Test;

public class MapObjectLatinNameTest {

	private static Amenity street(String name, String enName) {
		Amenity a = new Amenity();
		a.setName(name);
		a.setEnName(enName);
		a.setName("fr", "Rue Kawaramachi");
		return a;
	}

	@Test
	public void latinNameUsesNameEnBeforeTransliteration() {
		Amenity a = street("河原町通", "Kawaramachi Street");
		assertEquals("Kawaramachi Street", a.getName("de", true));
	}

	@Test
	public void latinNameUsesNameEnWithoutOtherLanguages() {
		Amenity a = new Amenity();
		a.setName("横大路車庫前");
		a.setEnName("Yokooji Shako-mae");
		assertEquals("Yokooji Shako-mae", a.getName("de", true));
	}

	@Test
	public void languageNameWins() {
		Amenity a = street("河原町通", "Kawaramachi Street");
		a.setName("de", "Kawaramachi-Straße");
		assertEquals("Kawaramachi-Straße", a.getName("de", true));
	}

	@Test
	public void transliteratesWhenNoNameEn() {
		Amenity a = street("河原町通", null);
		assertEquals(TransliterationHelper.transliterate("河原町通"), a.getName("de", true));
	}

	@Test
	public void nativeNameWithoutTransliteration() {
		Amenity a = street("河原町通", "Kawaramachi Street");
		assertEquals("河原町通", a.getName("de", false));
	}

	private static Amenity hMart() {
		Amenity a = new Amenity();
		a.setName("H Mart");
		a.setEnName("H Mart");
		a.setName("ko", "한아름");
		a.setName("zh-hans", "韩亚龙");
		a.setName("zh-hant", "韓亞龍");
		return a;
	}

	@Test
	public void chineseFallsBackToSimplifiedThenTraditional() {
		assertEquals("韩亚龙", hMart().getName("zh", true));
		Amenity a = new Amenity();
		a.setName("X");
		a.setName("zh-hant", "韓亞龍");
		assertEquals("韓亞龍", a.getName("zh", false));
	}

	@Test
	public void chineseVariantsFallBackToChineseOnly() {
		Amenity a = new Amenity();
		a.setName("Tokyo");
		a.setEnName("Tokyo");
		a.setName("zh", "东京");
		assertEquals("东京", a.getName("zh-hans", true));
		assertEquals("东京", a.getName("zh-hant", true));
		Amenity hantOnly = new Amenity();
		hantOnly.setName("X");
		hantOnly.setEnName("X en");
		hantOnly.setName("zh-hant", "韓亞龍");
		assertEquals("X en", hantOnly.getName("zh-hans", true));
		assertEquals("韓亞龍", hMart().getName("zh-hant", true));
	}
}
