package net.osmand;

import org.junit.Assert;
import org.junit.Test;

public class LocationConvertTest {

	@Test
	public void testRoundingCarriesIntoNextField() {
		Assert.assertEquals("11° 00.000′ N",
				LocationConvert.convertLatitude(10 + 59.9996 / 60, LocationConvert.FORMAT_MINUTES, true));
		Assert.assertEquals("11° 0′ 00.0″ E",
				LocationConvert.convertLongitude(10 + 59 / 60.0 + 59.96 / 3600, LocationConvert.FORMAT_SECONDS, true));
		Assert.assertEquals("-11:0.00000",
				LocationConvert.convert(-(10 + 59.999999 / 60), LocationConvert.FORMAT_MINUTES));
		Assert.assertEquals("11:0:0.00000",
				LocationConvert.convert(10 + 59 / 60.0 + 59.999999 / 3600, LocationConvert.FORMAT_SECONDS));
	}

	@Test
	public void testExactValues() {
		Assert.assertEquals("10° 7′ 00.0″ E",
				LocationConvert.convertLongitude(10 + 7 / 60.0, LocationConvert.FORMAT_SECONDS, true));
		Assert.assertEquals("48° 51.500′ S",
				LocationConvert.convertLatitude(-(48 + 51.5 / 60), LocationConvert.FORMAT_MINUTES, true));
		Assert.assertEquals("12:30:15.50000",
				LocationConvert.convert(12 + 30 / 60.0 + 15.5 / 3600, LocationConvert.FORMAT_SECONDS));
	}
}
