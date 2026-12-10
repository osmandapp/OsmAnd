package net.osmand.plus.wikipedia;

import static net.osmand.plus.wikipedia.WikiAlgorithms.WIKI_LINK;
import static org.junit.Assert.assertEquals;

import androidx.core.util.Pair;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class WikiAlgorithmsTest {

	@Test
	public void valueWithLanguageAndTitleOpensTheArticle() {
		assertParams("wikipedia", "uk:Kyiv", "Kyiv", "http://uk" + WIKI_LINK + "Kyiv");
	}

	@Test
	public void valueWithoutTitleOpensTheWikipediaOfItsLanguage() {
		assertParams("wikipedia", "en:", "en:", "http://en" + WIKI_LINK);
		assertParams("wikipedia", ":", ":", "http://en" + WIKI_LINK);
		assertEquals("http://de" + WIKI_LINK, WikiAlgorithms.getWikiUrl("de:"));
	}

	private void assertParams(String key, String value, String text, String url) {
		Pair<String, String> params = WikiAlgorithms.getWikiParams(key, value);
		assertEquals(text, params.first);
		assertEquals(url, params.second);
	}
}
