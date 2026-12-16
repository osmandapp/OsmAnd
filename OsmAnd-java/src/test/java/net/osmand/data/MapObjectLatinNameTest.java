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
}
