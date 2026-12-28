package net.osmand.render;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.osmand.binary.BinaryMapDataObject;
import net.osmand.binary.BinaryMapIndexReader.MapIndex;
import net.osmand.util.Algorithms;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class RenderingClassLegendTest {

	@Test
	public void everyLegendObjectIsDrawn() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		List<String> notDrawn = new ArrayList<>();
		int checked = 0;
		for (RenderingClass renderingClass : storage.getRenderingClasses().values()) {
			String legendObject = renderingClass.getLegendObject();
			if (!Algorithms.isEmpty(legendObject)) {
				checked++;
				if (!isDrawn(storage, legendObject)) {
					notDrawn.add(renderingClass.getName() + " " + legendObject);
				}
			}
		}
		assertFalse(checked == 0);
		assertEquals(new ArrayList<String>(), notDrawn);
	}

	@Test
	public void hikingNetworkClassHidesRouteInEveryColorMode() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		for (String mode : new String[] {"walkingRoutesOSMC", "walkingRoutesScopeOSMC"}) {
			for (String network : new String[] {"iwn", "nwn", "rwn", "lwn"}) {
				String route = "route_type=foot;route_activity_type=hiking;network=" + network;
				assertTrue(mode + network, isDrawn(storage, route, mode, null));
				assertTrue(mode + network, isDrawn(storage, route, mode, ".route.hiking.routes.unclassified"));
				assertFalse(mode + network, isDrawn(storage, route, mode, ".route.hiking.routes." + network));
				assertFalse(mode + network, isDrawn(storage, route, mode, ".route.hiking.routes"));
			}
			String route = "route_type=foot;route_activity_type=hiking";
			assertTrue(mode, isDrawn(storage, route, mode, null));
			assertFalse(mode, isDrawn(storage, route, mode, ".route.hiking.routes.unclassified"));
		}
	}

	@Test
	public void hikingNodesOfOldSettingDependOnColorMode() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		String node = "node_network_point=rwn;rwn_ref=16";
		assertFalse(isDrawn(storage, node, "walkingRoutesOSMC", null));
		assertTrue(isDrawn(storage, node, "walkingRoutesScopeOSMC", null));
		assertTrue(isDrawn(storage, node, "walkingRoutesOSMCNodes", null));
		assertFalse(isDrawn(storage, node, "walkingRoutesScopeOSMC", ".route.hiking.node_network_nodes"));
	}

	@Test
	public void hikingNodeNetworksAreIndependentOfColorMode() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		String node = "node_network_point=rwn;rwn_ref=16";
		String segment = "route_type=foot;route_activity_type=hiking;node_network=rwn";
		String route = "route_type=foot;route_activity_type=hiking;network=rwn";
		for (String mode : new String[] {"walkingRoutesOSMC", "walkingRoutesScopeOSMC"}) {
			assertTrue(mode, isDrawn(storage, node, mode, null, true));
			assertTrue(mode, isDrawn(storage, segment, mode, null, true));
			assertTrue(mode, isDrawn(storage, segment, mode, ".route.hiking.routes", true));
			assertTrue(mode, isDrawn(storage, route, mode, ".route.hiking.node_network_segments", true));
			assertFalse(mode, isDrawn(storage, node, mode, ".route.hiking.node_network_nodes", true));
		}
		assertFalse(isDrawn(storage, segment, "walkingRoutesOSMC", ".route.hiking.node_network_segments", true));
		assertFalse(isDrawn(storage, segment, "walkingRoutesOSMC", null));
	}

	@Test
	public void optionalClassesAreDisabledByDefault() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		for (String name : new String[] {".route.bicycle.node_network_nodes", ".route.bicycle.node_network_segments",
				".route.hiking.node_network_nodes", ".route.hiking.node_network_segments",
				".route.mtb.mtb_scale_imba", ".road.alpinehiking.cai"}) {
			assertFalse(name, storage.getRenderingClass(name).isEnabledByDefault());
		}
		for (int scale = 0; scale <= 4; scale++) {
			assertTrue(storage.getRenderingClass(".route.mtb.mtb_scale_imba." + scale).isEnabledByDefault());
		}
	}

	@Test
	public void mtbScaleClassHidesTrailIconButKeepsRoute() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		String route = "route_type=cycling;shield_stub_name=.;shield_fg=mtb;route_activity_type=mountain_biking";
		for (int scale = 0; scale <= 6; scale++) {
			String trail = "route_type_way=cycling;shield_stub_name=.;shield_fg=mtb;mtb:scale=" + scale;
			assertTrue(trail, isDrawn(storage, trail, "", null));
			assertTrue(trail, isDrawn(storage, trail, "", ".route.mtb.mtb_scale." + (scale + 1) % 7));
			assertFalse(trail, isDrawn(storage, trail, "", ".route.mtb.mtb_scale." + scale));
			assertFalse(trail, isDrawn(storage, trail, "", ".route.mtb.mtb_scale"));
		}
		assertTrue(isDrawn(storage, route, "", ".route.mtb.mtb_scale"));
		assertFalse(isDrawn(storage, route, "", ".route.mtb"));
	}

	@Test
	public void pisteDifficultyClassHidesIconAndColorButKeepsPiste() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		String[] grades = {"novice", "easy", "intermediate", "advanced", "expert", "freeride", "extreme"};
		String plain = "piste:type=downhill;piste:name=Simba";
		int plainColor = getLineColor(storage, plain, null);
		String root = ".route.piste.difficulty";
		for (int i = 0; i < grades.length; i++) {
			String other = root + "." + grades[(i + 1) % grades.length];
			String own = root + "." + grades[i];
			String difficulty = ";piste:difficulty=" + grades[i];
			String icon = "piste:type=downhill;shield_stub_name=.;shield_fg=skiing" + difficulty;
			String name = plain + difficulty;
			assertTrue(icon, isTextDrawn(storage, icon, null));
			assertTrue(icon, isTextDrawn(storage, icon, other));
			assertFalse(icon, isTextDrawn(storage, icon, own));
			assertFalse(icon, isTextDrawn(storage, icon, root));
			assertTrue(name, getLineColor(storage, name, null) != plainColor);
			assertTrue(name, getLineColor(storage, name, other) != plainColor);
			assertEquals(name, plainColor, getLineColor(storage, name, own));
			assertEquals(name, plainColor, getLineColor(storage, name, root));
			assertTrue(name, isTextDrawn(storage, name, own));
			assertTrue(name, isTextDrawn(storage, name, root));
		}
	}

	@Test
	public void skiRouteIsIndependentOfPisteDifficulty() {
		RenderingRulesStorage storage = RenderingRulesStorage.initWithStylesFromResources(
				"default.render.xml", "routes.addon.render.xml");
		String route = "route_type=winter_sport;ref=1;route_activity_type=skiing";
		assertTrue(isDrawn(storage, route, "", null));
		assertTrue(isDrawn(storage, route, "", ".route.piste.difficulty"));
		assertFalse(isDrawn(storage, route, "", ".route.piste"));
	}

	private int getLineColor(RenderingRulesStorage storage, String legendObject, String disabledClass) {
		RenderingRuleSearchRequest request = createRequest(storage, "", disabledClass, false);
		BinaryMapDataObject object = createObject(legendObject.split(";"));
		request.setInitialTagValueZoom("piste:type", "downhill", 16, object);
		request.setIntFilter(request.ALL.R_LAYER, 0);
		assertTrue(request.search(RenderingRulesStorage.LINE_RULES));
		return request.getIntPropertyValue(request.ALL.R_COLOR);
	}

	private boolean isDrawn(RenderingRulesStorage storage, String legendObject) {
		return isDrawn(storage, legendObject, "walkingRoutesOSMC", null, true);
	}

	private boolean isDrawn(RenderingRulesStorage storage, String legendObject, String hikingMode, String disabledClass) {
		return isDrawn(storage, legendObject, hikingMode, disabledClass, false);
	}

	private boolean isDrawn(RenderingRulesStorage storage, String legendObject, String hikingMode, String disabledClass,
			boolean hikingNodeNetworks) {
		return isDrawn(storage, legendObject, hikingMode, disabledClass, hikingNodeNetworks, false);
	}

	private boolean isTextDrawn(RenderingRulesStorage storage, String legendObject, String disabledClass) {
		return isDrawn(storage, legendObject, "", disabledClass, false, true);
	}

	private boolean isDrawn(RenderingRulesStorage storage, String legendObject, String hikingMode, String disabledClass,
			boolean hikingNodeNetworks, boolean textOnly) {
		String[] tags = legendObject.split(";");
		BinaryMapDataObject object = createObject(tags);
		RenderingRuleSearchRequest request = createRequest(storage, hikingMode, disabledClass, hikingNodeNetworks);

		String[] type = tags[0].split("=", 2);
		request.setInitialTagValueZoom(type[0], type[1], 16, object);
		request.setIntFilter(request.ALL.R_LAYER, 0);
		if (!textOnly && request.search(RenderingRulesStorage.LINE_RULES) && request.isSpecified(request.ALL.R_STROKE_WIDTH)
				&& (request.isSpecified(request.ALL.R_COLOR) || request.isSpecified(request.ALL.R_COLOR_3)
				|| request.isSpecified(request.ALL.R_COLOR_5))) {
			return true;
		}
		if (tags.length < 2) {
			return false;
		}
		String[] name = tags[1].split("=", 2);
		request.setInitialTagValueZoom(type[0], type[1], 14, object);
		request.setIntFilter(request.ALL.R_TEXT_LENGTH, name[1].length());
		request.setStringFilter(request.ALL.R_NAME_TAG, name[0]);
		return request.search(RenderingRulesStorage.TEXT_RULES)
				&& request.getFloatPropertyValue(request.ALL.R_TEXT_SIZE) > 0;
	}

	private BinaryMapDataObject createObject(String[] tags) {
		MapIndex mapIndex = new MapIndex();
		int[] additional = new int[tags.length - 1];
		for (int i = 0; i < tags.length; i++) {
			String[] tag = tags[i].split("=", 2);
			mapIndex.initMapEncodingRule(0, i + 1, tag[0], tag[1]);
			if (i > 0) {
				additional[i - 1] = i + 1;
			}
		}
		BinaryMapDataObject object = new BinaryMapDataObject(1, new int[] {0, 0, 100, 100}, null, 2, false,
				new int[] {1}, additional, 0, 0);
		object.setMapIndex(mapIndex);
		return object;
	}

	private RenderingRuleSearchRequest createRequest(RenderingRulesStorage storage, String hikingMode,
			String disabledClass, boolean hikingNodeNetworks) {
		RenderingRuleSearchRequest request = new RenderingRuleSearchRequest(storage);
		for (String name : new String[] {"alpineHiking", "showCycleRoutes", "showMtbRoutes", "showMtbScale",
				"showMtbScaleIMBATrails", "showDirtbikeTrails", "horseRoutes", "showRunningRoutes",
				"showFitnessTrails", "whiteWaterSports", "showSkiSlopes", "showCycleNodeNetworkRoutes"}) {
			request.setBooleanFilter(storage.PROPS.get(name), true);
		}
		request.setBooleanFilter(storage.PROPS.get("showHikingNodeNetworkRoutes"), hikingNodeNetworks);
		request.setBooleanFilter(storage.PROPS.get("legend"), false);
		request.setStringFilter(storage.PROPS.get("alpineHikingScaleScheme"), "caiScale");
		request.setStringFilter(storage.PROPS.get("hikingRoutesOSMC"), hikingMode);
		if (disabledClass != null) {
			request.setClassProperty(disabledClass, "false");
		}
		request.saveState();
		return request;
	}
}
