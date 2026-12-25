package net.osmand.plus.routepreparationmenu.data.parameters;

import static net.osmand.aidlapi.OsmAndCustomizationConstants.NAVIGATION_OPTIONS_ID;

import net.osmand.plus.R;

/** Public transport operators to avoid (OsmAnd#27090). */
public class AvoidPTOperatorsRoutingParameter extends LocalRoutingParameter {

	public static final String KEY = NAVIGATION_OPTIONS_ID + "avoid_pt_operators_routing";

	public AvoidPTOperatorsRoutingParameter() {
		super(null);
	}

	public String getKey() {
		return KEY;
	}

	@Override
	public int getActiveIconId() {
		return R.drawable.ic_action_bus_dark;
	}

	@Override
	public int getDisabledIconId() {
		return R.drawable.ic_action_bus_dark;
	}
}
