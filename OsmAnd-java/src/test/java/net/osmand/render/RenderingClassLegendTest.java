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

	private boolean isDrawn(RenderingRulesStorage storage, String legendObject) {
		return isDrawn(storage, legendObject, "walkingRoutesOSMC", null, true);
	}

	private boolean isDrawn(RenderingRulesStorage storage, String legendObject, String hikingMode, String disabledClass) {
		return isDrawn(storage, legendObject, hikingMode, disabledClass, false);
	}

	private boolean isDrawn(RenderingRulesStorage storage, String legendObject, String hikingMode, String disabledClass,
			boolean hikingNodeNetworks) {
		String[] tags = legendObject.split(";");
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

		RenderingRuleSearchRequest request = new RenderingRuleSearchRequest(storage);
		for (String name : new String[] {"alpineHiking", "showCycleRoutes", "showMtbRoutes", "showMtbScale",
				"showMtbScaleIMBATrails", "showDirtbikeTrails", "horseRoutes", "showRunningRoutes",
				"showFitnessTrails", "whiteWaterSports", "showCycleNodeNetworkRoutes"}) {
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

		String[] type = tags[0].split("=", 2);
		request.setInitialTagValueZoom(type[0], type[1], 16, object);
		request.setIntFilter(request.ALL.R_LAYER, 0);
		if (request.search(RenderingRulesStorage.LINE_RULES) && request.isSpecified(request.ALL.R_STROKE_WIDTH)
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
}
