package net.osmand.wiki;

import net.osmand.ResultMatcher;
import net.osmand.data.Amenity;

import java.util.function.BooleanSupplier;

/**
 * Picks the article with the given title out of a name search in a Wikipedia map.
 * The search is stopped as soon as the article has this title in the language of the link: reading
 * the remaining articles takes seconds. A title of another language is only used without such a match,
 * it can belong to a different article.
 */
public class WikiArticleTitleMatcher implements ResultMatcher<Amenity> {

	private final String title;
	private final String language;
	private final BooleanSupplier cancelled;

	private Amenity article;
	private Amenity otherLanguageArticle;

	public WikiArticleTitleMatcher(String title, String language, BooleanSupplier cancelled) {
		this.title = title;
		this.language = language;
		this.cancelled = cancelled;
	}

	@Override
	public boolean publish(Amenity amenity) {
		if (article == null) {
			if (hasTitleInLinkLanguage(amenity)) {
				article = amenity;
			} else if (otherLanguageArticle == null
					&& (title.equals(amenity.getName()) || amenity.getOtherNames(false).contains(title))) {
				otherLanguageArticle = amenity;
			}
		}
		return false;
	}

	private boolean hasTitleInLinkLanguage(Amenity amenity) {
		// Wikipedia maps store the English title as the default name. For other languages getName()
		// would fall back to that name, which can belong to a different article.
		return title.equals("en".equals(language)
				? amenity.getName(language) : amenity.getNamesMap(false).get(language));
	}

	@Override
	public boolean isCancelled() {
		return article != null || cancelled.getAsBoolean();
	}

	/**
	 * @return the article with the title, or null if none was published
	 */
	public Amenity getArticle() {
		return article != null ? article : otherLanguageArticle;
	}
}
