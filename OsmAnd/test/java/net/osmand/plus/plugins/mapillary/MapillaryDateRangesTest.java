package net.osmand.plus.plugins.mapillary;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import androidx.annotation.NonNull;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.settings.backend.preferences.CommonPreference;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Filters saved before the split dates were added contain only the From/To dates.
 * They have to keep filtering after an update or after importing an older profile.
 */
@RunWith(AndroidJUnit4.class)
public class MapillaryDateRangesTest {

	private static final long BEFORE = 1000L;
	private static final long FROM = 2000L;
	private static final long INSIDE = 3000L;
	private static final long SPLIT = 4000L;
	private static final long TO = 5000L;
	private static final long AFTER = 6000L;

	private final Map<CommonPreference<Long>, Long> savedDates = new LinkedHashMap<>();
	private final Map<CommonPreference<Boolean>, Boolean> savedFlags = new LinkedHashMap<>();

	private MapillaryPlugin plugin;
	private boolean wasEnabled;

	@Before
	public void setUp() {
		plugin = PluginsHelper.requirePlugin(MapillaryPlugin.class);
		// Preferences of a disabled plugin always return their defaults.
		wasEnabled = plugin.isEnabled();
		plugin.setEnabled(true);
		for (CommonPreference<Long> date : List.of(
				plugin.MAPILLARY_FILTER_FROM_DATE, plugin.MAPILLARY_FILTER_TO_DATE,
				plugin.MAPILLARY_FILTER_MAIN_SPLIT_FROM_DATE, plugin.MAPILLARY_FILTER_MAIN_SPLIT_TO_DATE,
				plugin.MAPILLARY_FILTER_FIRST_SPLIT_FROM_DATE, plugin.MAPILLARY_FILTER_FIRST_SPLIT_TO_DATE,
				plugin.MAPILLARY_FILTER_SECOND_SPLIT_FROM_DATE, plugin.MAPILLARY_FILTER_SECOND_SPLIT_TO_DATE)) {
			savedDates.put(date, date.get());
			date.set(0L);
		}
		for (CommonPreference<Boolean> flag : List.of(plugin.USE_MAPILLARY_FILTER, plugin.MAPILLARY_FILTER_PANO,
				plugin.MAPILLARY_FILTER_SPLIT_FIRST, plugin.MAPILLARY_FILTER_SPLIT_SECOND)) {
			savedFlags.put(flag, flag.get());
			flag.set(false);
		}
	}

	@After
	public void tearDown() {
		savedDates.forEach(CommonPreference::set);
		savedFlags.forEach(CommonPreference::set);
		plugin.setEnabled(wasEnabled);
	}

	private int rangeOf(long capturedAt) {
		return new MapillaryDateRanges(plugin).getRangeIndex(image(capturedAt));
	}

	@NonNull
	private static Map<String, Object> image(long capturedAt) {
		Map<String, Object> data = new HashMap<>();
		data.put(MapillaryImage.CAPTURED_AT_KEY, capturedAt);
		data.put(MapillaryImage.IS_PANORAMIC_KEY, false);
		return data;
	}

	@Test
	public void filterSavedBeforeSplitsStillApplies() {
		plugin.USE_MAPILLARY_FILTER.set(true);
		plugin.MAPILLARY_FILTER_FROM_DATE.set(FROM);
		plugin.MAPILLARY_FILTER_TO_DATE.set(TO);

		assertEquals(MapillaryDateRanges.HIDDEN, rangeOf(BEFORE));
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(FROM));
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(TO));
		assertEquals(MapillaryDateRanges.HIDDEN, rangeOf(AFTER));
	}

	@Test
	public void oneSidedFilterSavedBeforeSplitsStillApplies() {
		plugin.USE_MAPILLARY_FILTER.set(true);
		plugin.MAPILLARY_FILTER_FROM_DATE.set(FROM);
		assertEquals(MapillaryDateRanges.HIDDEN, rangeOf(BEFORE));
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(AFTER));

		plugin.MAPILLARY_FILTER_FROM_DATE.set(0L);
		plugin.MAPILLARY_FILTER_TO_DATE.set(TO);
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(BEFORE));
		assertEquals(MapillaryDateRanges.HIDDEN, rangeOf(AFTER));
	}

	@Test
	public void savedDatesAreIgnoredWhileFilterIsOff() {
		plugin.MAPILLARY_FILTER_FROM_DATE.set(FROM);
		plugin.MAPILLARY_FILTER_TO_DATE.set(TO);

		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(BEFORE));
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(AFTER));
	}

	@Test
	public void showsEverythingWithoutDates() {
		plugin.USE_MAPILLARY_FILTER.set(true);
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(BEFORE));
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(AFTER));
	}

	@Test
	public void splitRangesTakePrecedenceOverFromTo() {
		plugin.USE_MAPILLARY_FILTER.set(true);
		plugin.MAPILLARY_FILTER_FROM_DATE.set(FROM);
		plugin.MAPILLARY_FILTER_TO_DATE.set(TO);
		plugin.MAPILLARY_FILTER_SPLIT_FIRST.set(true);
		plugin.MAPILLARY_FILTER_FIRST_SPLIT_FROM_DATE.set(FROM);
		plugin.MAPILLARY_FILTER_FIRST_SPLIT_TO_DATE.set(SPLIT);
		plugin.MAPILLARY_FILTER_MAIN_SPLIT_FROM_DATE.set(SPLIT + 1);
		plugin.MAPILLARY_FILTER_MAIN_SPLIT_TO_DATE.set(TO);

		assertEquals(MapillaryDateRanges.HIDDEN, rangeOf(BEFORE));
		assertEquals(MapillaryDateRanges.FIRST_SPLIT, rangeOf(INSIDE));
		assertEquals(MapillaryDateRanges.FIRST_SPLIT, rangeOf(SPLIT));
		assertEquals(MapillaryDateRanges.MAIN_RANGE, rangeOf(TO));
		assertEquals(MapillaryDateRanges.HIDDEN, rangeOf(AFTER));
	}

	@Test
	public void keyChangesWithSavedDates() {
		plugin.USE_MAPILLARY_FILTER.set(true);
		long withoutDates = new MapillaryDateRanges(plugin).getKey();
		plugin.MAPILLARY_FILTER_FROM_DATE.set(FROM);
		assertNotEquals(withoutDates, new MapillaryDateRanges(plugin).getKey());
	}
}
