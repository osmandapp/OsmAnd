package net.osmand.render;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import net.osmand.binary.BinaryMapDataObject;
import net.osmand.binary.BinaryMapIndexReader.MapIndex;

import org.junit.Before;
import org.junit.Test;

public class AlpineHikingClassTest {

	private static final int ZOOM = 16;

	private RenderingRulesStorage storage;

	@Before
	public void setUp() {
		storage = RenderingRulesStorage.initWithStylesFromResources("default.render.xml");
	}

	@Test
	public void everySacGradeHasItsOwnColor() {
		assertEquals("#b300", color("sacScale", null, "sac_scale=hiking"));
		assertEquals("#33ff", color("sacScale", null, "sac_scale=mountain_hiking"));
		assertEquals("#e60000", color("sacScale", null, "sac_scale=demanding_mountain_hiking"));
		assertEquals("#a00000", color("sacScale", null, "sac_scale=alpine_hiking"));
		assertEquals("#9400d3", color("sacScale", null, "sac_scale=demanding_alpine_hiking"));
		assertEquals("#ff8c00", color("sacScale", null, "sac_scale=difficult_alpine_hiking"));
	}

	@Test
	public void caiGradeWinsOverSacAndSacFillsTheGaps() {
		assertEquals("#e60000", color("caiScale", null, "cai_scale=ee", "sac_scale=alpine_hiking"));
		assertEquals("#a00000", color("caiScale", null, "sac_scale=alpine_hiking"));
		assertEquals("#a00000", color("sacScale", null, "cai_scale=ee", "sac_scale=alpine_hiking"));
		assertEquals("#ff8c00", color("caiScale", null, "cai_scale=eea:pd"));
	}

	@Test
	public void switchedOffGradeIsDrawnAsOrdinaryPath() {
		String ordinary = color("sacScale", null);
		assertEquals(ordinary, color("sacScale", ".road.alpinehiking.sac.t2", "sac_scale=mountain_hiking"));
		assertNotEquals(ordinary, color("sacScale", ".road.alpinehiking.sac.t2", "sac_scale=hiking"));
	}

	@Test
	public void visibilityIsShownByDashesAndKeepsTheGradeColor() {
		String[] sac = {"sac_scale=mountain_hiking", "trail_visibility=bad"};
		assertEquals("5_3", dashes("sacScale", null, sac));
		assertEquals("#33ff", color("sacScale", null, sac));
		assertEquals("", dashes("sacScale", ".road.alpinehiking.visibility", sac));
		assertEquals("", dashes("sacScale", ".road.alpinehiking.visibility.bad", sac));
		assertEquals("5_3", dashes("sacScale", ".road.alpinehiking.visibility.no", sac));
		assertEquals("2_9", dashes("sacScale", null, "trail_visibility=bad"));
		assertEquals("2_9", dashes("sacScale", ".road.alpinehiking.sac", sac));
	}

	@Test
	public void pathsDoNotChangeWhenClassificationIsOff() {
		assertEquals(color(null, null), color(null, null, "sac_scale=alpine_hiking"));
		assertEquals("2_9", dashes(null, null, "sac_scale=alpine_hiking", "trail_visibility=bad"));
	}

	private String color(String scheme, String disabledClass, String... tags) {
		RenderingRuleSearchRequest request = search(scheme, disabledClass, tags);
		return RenderingRulesStorage.colorToString(request.getIntPropertyValue(request.ALL.R_COLOR_5));
	}

	private String dashes(String scheme, String disabledClass, String... tags) {
		RenderingRuleSearchRequest request = search(scheme, disabledClass, tags);
		return request.getStringPropertyValue(request.ALL.R_PATH_EFFECT_5);
	}

	private RenderingRuleSearchRequest search(String scheme, String disabledClass, String... tags) {
		MapIndex mapIndex = new MapIndex();
		mapIndex.initMapEncodingRule(0, 1, "highway", "path");
		int[] additional = new int[tags.length];
		for (int i = 0; i < tags.length; i++) {
			String[] tag = tags[i].split("=");
			additional[i] = i + 2;
			mapIndex.initMapEncodingRule(0, additional[i], tag[0], tag[1]);
		}
		BinaryMapDataObject path = new BinaryMapDataObject(1, new int[] {0, 0, 100, 100}, null, 2, false,
				new int[] {1}, additional, 0, 0);
		path.setMapIndex(mapIndex);

		RenderingRuleSearchRequest request = new RenderingRuleSearchRequest(storage);
		request.setBooleanFilter(storage.PROPS.get("alpineHiking"), scheme != null);
		request.setStringFilter(storage.PROPS.get("alpineHikingScaleScheme"), scheme != null ? scheme : "");
		request.saveState();
		request.setClassProperty(".road.alpinehiking.cai", String.valueOf("caiScale".equals(scheme)));
		if (disabledClass != null) {
			request.setClassProperty(disabledClass, "false");
		}
		request.setInitialTagValueZoom("highway", "path", ZOOM, path);
		request.setIntFilter(request.ALL.R_LAYER, 0);
		request.search(RenderingRulesStorage.LINE_RULES);
		return request;
	}
}
