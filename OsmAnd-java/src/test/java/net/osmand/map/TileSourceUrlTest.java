package net.osmand.map;

import net.osmand.map.TileSourceManager.TileSourceTemplate;

import org.junit.Assert;
import org.junit.Test;

public class TileSourceUrlTest {

	@Test
	public void testArcGisHexUrl() {
		String url = TileSourceTemplate.buildUrlToLoad("https://example.com/tiles/L{zz}/R{yhex}/C{xhex}.png",
				null, 3390, 666, 12, null);
		Assert.assertEquals("https://example.com/tiles/L12/R0000029a/C00000d3e.png", url);

		url = TileSourceTemplate.buildUrlToLoad("https://example.com/tiles/L{zz}/R{yhex}/C{xhex}.png",
				null, 5, 10, 4, null);
		Assert.assertEquals("https://example.com/tiles/L04/R0000000a/C00000005.png", url);
	}

	@Test
	public void testDecimalUrl() {
		String url = TileSourceTemplate.buildUrlToLoad(TileSourceTemplate.normalizeUrl("https://example.com/{z}/{x}/{y}.png"),
				null, 3390, 666, 12, null);
		Assert.assertEquals("https://example.com/12/3390/666.png", url);
	}
}
