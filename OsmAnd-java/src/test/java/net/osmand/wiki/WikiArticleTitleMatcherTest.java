package net.osmand.wiki;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import net.osmand.data.Amenity;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicBoolean;

public class WikiArticleTitleMatcherTest {

	@Test
	public void stopsSearchAtFirstArticleWithTheTitle() {
		WikiArticleTitleMatcher matcher = new WikiArticleTitleMatcher("Kyiv", "en", () -> false);

		matcher.publish(article("Kyiv Metro"));
		assertFalse(matcher.isCancelled());
		assertNull(matcher.getArticle());

		Amenity kyiv = article("Kyiv");
		matcher.publish(kyiv);
		assertTrue(matcher.isCancelled());

		matcher.publish(article("Kyiv"));
		assertSame(kyiv, matcher.getArticle());
	}

	@Test
	public void findsArticleByTitleInAnotherLanguage() {
		WikiArticleTitleMatcher matcher = new WikiArticleTitleMatcher("Брама Заборовського", "uk", () -> false);
		Amenity gate = article("Ворота Заборовского");
		gate.setName("uk", "Брама Заборовського");

		matcher.publish(gate);

		assertSame(gate, matcher.getArticle());
	}

	@Test
	public void prefersTheTitleInTheLanguageOfTheLink() {
		WikiArticleTitleMatcher matcher = new WikiArticleTitleMatcher("Gift", "de", () -> false);
		Amenity present = article("Present");
		present.setName("nl", "Gift");
		Amenity poison = article("Poison");
		poison.setName("de", "Gift");

		matcher.publish(present);
		assertFalse(matcher.isCancelled());
		matcher.publish(poison);

		assertSame(poison, matcher.getArticle());
	}

	@Test
	public void defaultNameIsNoTitleInTheLanguageOfTheLink() {
		WikiArticleTitleMatcher matcher = new WikiArticleTitleMatcher("Gift", "de", () -> false);
		Amenity present = article("Gift");
		Amenity poison = article("Poison");
		poison.setName("de", "Gift");

		matcher.publish(present);
		assertFalse(matcher.isCancelled());
		assertSame(present, matcher.getArticle());
		matcher.publish(poison);

		assertSame(poison, matcher.getArticle());
	}

	@Test
	public void stopsSearchWhenCancelled() {
		AtomicBoolean cancelled = new AtomicBoolean();
		WikiArticleTitleMatcher matcher = new WikiArticleTitleMatcher("Kyiv", "en", cancelled::get);
		assertFalse(matcher.isCancelled());

		cancelled.set(true);

		assertTrue(matcher.isCancelled());
	}

	private static Amenity article(String name) {
		Amenity amenity = new Amenity();
		amenity.setName(name);
		return amenity;
	}
}
