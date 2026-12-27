package net.osmand.test.ui.poi;

import static android.Manifest.permission.ACCESS_FINE_LOCATION;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static net.osmand.test.common.EspressoUtils.onDialogView;
import static net.osmand.test.common.OsmAndDialogInteractions.skipAppStartDialogs;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.rule.ActivityTestRule;
import androidx.test.rule.GrantPermissionRule;

import net.osmand.data.LatLon;
import net.osmand.osm.edit.Node;
import net.osmand.osm.edit.OSMSettings.OSMTagKey;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.osmedit.OsmEditingPlugin;
import net.osmand.plus.plugins.osmedit.dialogs.EditPoiDialogFragment;
import net.osmand.plus.plugins.osmedit.fragments.BasicEditPoiFragment;
import net.osmand.test.common.AndroidTest;

import org.junit.Rule;
import org.junit.Test;

public class EditPoiOpeningHoursTest extends AndroidTest {

	private static final String OPENING_HOURS = OSMTagKey.OPENING_HOURS.getValue();
	private static final String TWO_RULES = "Mo-Fr 09:00-18:00; Sa 10:00-14:00";
	private static final String LAST_RULE = "Sa 10:00-14:00";

	@Rule
	public final ActivityTestRule<MapActivity> activityRule = new ActivityTestRule<>(MapActivity.class, true, false);

	@Rule
	public final GrantPermissionRule grantPermissionRule = GrantPermissionRule.grant(ACCESS_FINE_LOCATION);

	// Deleting the only time span of a rule removes the rule. Saving the days of the rule shown last
	// must then update that rule instead of crashing with an index past the end of the rules.
	@Test
	public void testDaysOfLastRuleSavedAfterRuleDeleted() throws Throwable {
		activityRule.launchActivity(null);
		skipAppStartDialogs(app);

		OsmEditingPlugin osmEditingPlugin = PluginsHelper.getPlugin(OsmEditingPlugin.class);
		assertNotNull(osmEditingPlugin);
		MapActivity mapActivity = activityRule.getActivity();
		assertNotNull(mapActivity);
		app.runInUIThread(() -> PluginsHelper.enablePlugin(mapActivity, app, osmEditingPlugin, true));

		LatLon latLon = app.getOsmandMap().getMapView().getCurrentRotatedTileBox().getCenterLatLon();
		Node node = new Node(latLon.getLatitude(), latLon.getLongitude(), -1);
		node.putTag(OPENING_HOURS, TWO_RULES);
		EditPoiDialogFragment.showInstance(mapActivity, node, true);
		onDialogView(withText(R.string.tab_title_basic)).check(matches(isDisplayed()));

		EditPoiDialogFragment editPoiFragment = (EditPoiDialogFragment) mapActivity
				.getSupportFragmentManager().findFragmentByTag(EditPoiDialogFragment.TAG);
		assertNotNull(editPoiFragment);
		RecyclerView list = getBasicFragment(editPoiFragment).requireView().findViewById(R.id.content_recycler_view);

		// Item 0 is the basic info, then one item per rule, then the "add opening hours" button.
		clickInItem(list, 1, R.id.deleteTimespanImageButton);
		clickInItem(list, list.getAdapter().getItemCount() - 2, R.id.daysTextView);
		onDialogView(allOf(withId(android.R.id.button1), withText(R.string.shared_string_save))).perform(click());

		assertEquals("One item per remaining rule", 3, list.getAdapter().getItemCount());
		assertEquals(LAST_RULE, editPoiFragment.getEditPoiData().getTagValues().get(OPENING_HOURS));
	}

	@NonNull
	private BasicEditPoiFragment getBasicFragment(@NonNull EditPoiDialogFragment editPoiFragment) {
		for (Fragment fragment : editPoiFragment.getChildFragmentManager().getFragments()) {
			if (fragment instanceof BasicEditPoiFragment basicFragment) {
				return basicFragment;
			}
		}
		throw new AssertionError("Basic tab is not shown");
	}

	private void clickInItem(@NonNull RecyclerView list, int position, int viewId) throws Throwable {
		// On a phone or in landscape the item can be below the visible part of the list, without a view holder.
		activityRule.runOnUiThread(() -> list.scrollToPosition(position));
		onDialogView(withId(R.id.tab_layout)).check(matches(isDisplayed()));
		activityRule.runOnUiThread(() -> {
			RecyclerView.ViewHolder holder = list.findViewHolderForAdapterPosition(position);
			assertNotNull("No list item at " + position, holder);
			holder.itemView.findViewById(viewId).performClick();
		});
	}
}
