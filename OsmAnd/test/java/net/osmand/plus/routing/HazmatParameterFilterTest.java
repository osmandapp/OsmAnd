package net.osmand.plus.routing;

import static net.osmand.router.GeneralRouter.HAZMAT_CATEGORY;
import static net.osmand.router.GeneralRouter.HAZMAT_CATEGORY_USA_PREFIX;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import net.osmand.router.GeneralRouter.RoutingParameter;
import net.osmand.router.RoutingConfiguration;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class HazmatParameterFilterTest {

	private static final String US_GASES = HAZMAT_CATEGORY_USA_PREFIX + "2";
	private static final String US_LIQUIDS = HAZMAT_CATEGORY_USA_PREFIX + "3";
	private final Map<String, RoutingParameter> parameters = new HashMap<>(
			RoutingConfiguration.getDefault().getRouter("car").getParameters());
	private final Map<String, String> values = new HashMap<>();

	@Test
	public void disabledDoesNotActivateCategoryA() {
		HazmatParameterFilter filter = new HazmatParameterFilter(parameters, false, false);
		values.put("weight", "3.0");
		for (String zero : new String[] {"0", "0.0", "0.00"}) {
			values.put(HAZMAT_CATEGORY, zero);
			filter.applyTo(values);
			assertFalse(values.containsKey(HAZMAT_CATEGORY));
			assertEquals("3.0", values.get("weight"));
		}
	}

	@Test
	public void explicitCategoryAIsKept() {
		values.put(HAZMAT_CATEGORY, "0.0");
		new HazmatParameterFilter(parameters, false, true).applyTo(values);
		assertEquals("0.0", values.get(HAZMAT_CATEGORY));
	}

	@Test
	public void usRegionKeepsMultipleClassesAndIgnoresHiddenAdr() {
		values.put(HAZMAT_CATEGORY, "4.0");
		values.put(US_GASES, "true");
		values.put(US_LIQUIDS, "true");
		assertRegionDependencyMatchesFiltering(true);
		new HazmatParameterFilter(parameters, true, true).applyTo(values);
		assertFalse(values.containsKey(HAZMAT_CATEGORY));
		assertEquals("true", values.get(US_GASES));
		assertEquals("true", values.get(US_LIQUIDS));
	}

	@Test
	public void resettingAllUsClassesDoesNotReactivateSavedAdr() {
		values.put(HAZMAT_CATEGORY, "4.0");
		new HazmatParameterFilter(parameters, true, true).applyTo(values);
		assertFalse(values.containsKey(HAZMAT_CATEGORY));
	}

	@Test
	public void nonUsRegionIgnoresHiddenClassesAndKeepsRouteLinkCategory() {
		values.put(HAZMAT_CATEGORY, "4");
		values.put(US_GASES, "true");
		new HazmatParameterFilter(parameters, false, false).applyTo(values);
		assertEquals("4", values.get(HAZMAT_CATEGORY));
		assertFalse(values.containsKey(US_GASES));
	}

	@Test
	public void routerWithoutUsClassesStillUsesAdr() {
		parameters.keySet().removeIf(key -> key.startsWith(HAZMAT_CATEGORY_USA_PREFIX));
		values.put(HAZMAT_CATEGORY, "2.0");
		assertRegionDependencyMatchesFiltering(true);
		new HazmatParameterFilter(parameters, true, true).applyTo(values);
		assertEquals("2.0", values.get(HAZMAT_CATEGORY));
	}

	@Test
	public void regionDependencyMatchesEffectiveRestrictions() {
		values.put("weight", "3.0");
		assertRegionDependencyMatchesFiltering(false);

		values.put(HAZMAT_CATEGORY, "0.0");
		assertRegionDependencyMatchesFiltering(false);
		assertRegionDependencyMatchesFiltering(true);

		values.put(HAZMAT_CATEGORY, "4");
		assertRegionDependencyMatchesFiltering(false);

		values.remove(HAZMAT_CATEGORY);
		values.put(US_LIQUIDS, "true");
		assertRegionDependencyMatchesFiltering(false);
	}

	private void assertRegionDependencyMatchesFiltering(boolean adrEnabled) {
		HazmatParameterFilter adr = new HazmatParameterFilter(parameters, false, adrEnabled);
		HazmatParameterFilter us = new HazmatParameterFilter(parameters, true, adrEnabled);
		Map<String, String> adrValues = new HashMap<>(values);
		Map<String, String> usValues = new HashMap<>(values);
		adr.applyTo(adrValues);
		us.applyTo(usValues);

		boolean different = !adrValues.equals(usValues);
		assertEquals(different, adr.hasRegionDependentRestrictions(this::getHazmatValue));
		assertEquals(different, us.hasRegionDependentRestrictions(this::getHazmatValue));
	}

	private String getHazmatValue(RoutingParameter parameter) {
		String id = parameter.getId();
		assertTrue(id, HAZMAT_CATEGORY.equals(id) || id.startsWith(HAZMAT_CATEGORY_USA_PREFIX));
		return values.get(id);
	}
}
