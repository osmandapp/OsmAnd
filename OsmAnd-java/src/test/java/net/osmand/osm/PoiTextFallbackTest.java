package net.osmand.osm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import net.osmand.data.Amenity;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A tag with both enumerated values and a text type (cuisine) keeps the raw value as text
 * only when some part of it has no own poi_additional.
 */
public class PoiTextFallbackTest {

	private Amenity parseRestaurant(String cuisine) {
		MapPoiTypes poiTypes = new MapPoiTypes("src/test/resources/poi_types.xml");
		poiTypes.init();
		Map<String, String> tags = new LinkedHashMap<>();
		tags.put("amenity", "restaurant");
		tags.put("cuisine", cuisine);
		Amenity amenity = poiTypes.parseAmenity("amenity", "restaurant", false, tags);
		assertNotNull(amenity);
		return amenity;
	}

	@Test
	public void allKnownValuesHaveNoTextDuplicate() {
		Amenity amenity = parseRestaurant("pizza;burger");
		assertEquals("pizza", amenity.getAdditionalInfo("cuisine_pizza"));
		assertEquals("burger", amenity.getAdditionalInfo("cuisine_burger"));
		assertNull(amenity.getAdditionalInfo("cuisine"));
	}

	@Test
	public void unknownValueKeepsText() {
		Amenity amenity = parseRestaurant("pizza;not_a_cuisine");
		assertEquals("pizza", amenity.getAdditionalInfo("cuisine_pizza"));
		assertEquals("pizza;not_a_cuisine", amenity.getAdditionalInfo("cuisine"));

		assertEquals("not_a_cuisine", parseRestaurant("not_a_cuisine").getAdditionalInfo("cuisine"));
	}
}
