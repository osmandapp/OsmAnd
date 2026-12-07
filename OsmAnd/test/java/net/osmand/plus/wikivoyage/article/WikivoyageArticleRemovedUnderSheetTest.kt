package net.osmand.plus.wikivoyage.article

import android.view.View
import androidx.fragment.app.FragmentManager
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.wikipedia.WikiArticleShowImages
import net.osmand.plus.wikivoyage.WikivoyageShowPicturesDialogFragment
import net.osmand.plus.wikivoyage.data.TravelArticle.TravelArticleIdentifier
import net.osmand.test.common.AndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * After the app is restored, the map context menu closes itself and pops its back stack entry
 * inclusive, which also removes an article opened from it. The "Download images" sheet shown by
 * the article has no back stack entry, so it stays and reports the choice to the removed article.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
class WikivoyageArticleRemovedUnderSheetTest : AndroidTest() {

	@get:Rule
	val scenarioRule = ActivityScenarioRule(MapActivity::class.java)

	private var showImagesAsked = false
	private var showImages = WikiArticleShowImages.OFF

	@Before
	fun setUpSettings() {
		showImagesAsked = settings.WIKI_ARTICLE_SHOW_IMAGES_ASKED.get()
		showImages = settings.WIKI_ARTICLE_SHOW_IMAGES.get()
		settings.WIKI_ARTICLE_SHOW_IMAGES_ASKED.set(false)
		settings.WIKI_ARTICLE_SHOW_IMAGES.set(WikiArticleShowImages.OFF)
	}

	@Test
	fun downloadImagesChoiceAfterArticleRemoved() {
		scenarioRule.scenario.onActivity { activity ->
			val manager = activity.supportFragmentManager
			val articleId = TravelArticleIdentifier(null, 50.45, 30.52, null, "no-such-article", null)
			WikivoyageArticleDialogFragment.showInstance(manager, articleId, listOf("en"))
			manager.executePendingTransactions()
			val article = manager.findFragmentByTag(WikivoyageArticleDialogFragment.TAG)
			val sheet = manager.findFragmentByTag(WikivoyageShowPicturesDialogFragment.TAG)
			assertNotNull("Article not shown", article)
			assertNotNull("Download images sheet not shown", sheet)

			manager.popBackStackImmediate(WikivoyageArticleDialogFragment.TAG, FragmentManager.POP_BACK_STACK_INCLUSIVE)
			assertFalse("Article not removed", article!!.isAdded)

			sheet!!.requireView().findViewById<View>(R.id.button_no).performClick()
			manager.executePendingTransactions()
			assertEquals(WikiArticleShowImages.WIFI, settings.WIKI_ARTICLE_SHOW_IMAGES.get())
			assertNull("Sheet not closed", manager.findFragmentByTag(WikivoyageShowPicturesDialogFragment.TAG))
		}
	}

	@After
	fun restoreSettings() {
		settings.WIKI_ARTICLE_SHOW_IMAGES_ASKED.set(showImagesAsked)
		settings.WIKI_ARTICLE_SHOW_IMAGES.set(showImages)
	}
}
