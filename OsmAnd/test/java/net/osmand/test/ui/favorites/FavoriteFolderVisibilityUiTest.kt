package net.osmand.test.ui.favorites

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.contrib.RecyclerViewActions
import androidx.test.espresso.matcher.ViewMatchers.hasDescendant
import androidx.test.espresso.matcher.ViewMatchers.isChecked
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import net.osmand.data.FavouritePoint
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.myplaces.MyPlacesActivity
import net.osmand.plus.myplaces.favorites.FavoriteFolderFormatter
import net.osmand.plus.myplaces.favorites.FavouritesHelper
import net.osmand.plus.myplaces.favorites.add.AddFavoriteOptions
import net.osmand.test.common.AndroidTest
import net.osmand.test.common.EspressoUtils.onDialogView
import net.osmand.test.common.EspressoUtils.waitForView
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.CoreMatchers.containsString
import org.hamcrest.CoreMatchers.not
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.TypeSafeMatcher
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@LargeTest
@RunWith(AndroidJUnit4::class)
class FavoriteFolderVisibilityUiTest : AndroidTest() {

	private lateinit var helper: FavouritesHelper
	private var showFavoritesBefore = true
	private val token = UUID.randomUUID().toString().take(6)
	private val root = "0ui26433-$token"
	private val nameA = "A-$token"
	private val nameB = "B-$token"
	private val nameD = "D-$token"

	private val folderA get() = "$root/$nameA"
	private val folderB get() = "$folderA/$nameB"
	private val folderD get() = "$folderA/$nameD"

	@Before
	fun prepareFavorites() {
		helper = app.favoritesHelper
		showFavoritesBefore = settings.SHOW_FAVORITES.get()
		settings.SHOW_FAVORITES.set(true)
		addPoint("a", folderA)
		addPoint("b", folderB)
		addPoint("d", folderD)
		helper.saveCurrentPointsIntoFile(false)
	}

	@After
	fun removeFavorites() {
		if (!::helper.isInitialized) {
			return
		}
		try {
			for (group in helper.favoriteGroups.toList()) {
				if (group.name == root || group.name.startsWith("$root/")) {
					for (point in group.points.toList()) {
						helper.deleteFavourite(point, false, false)
					}
					helper.deleteGroup(group, false)
				}
			}
			helper.saveCurrentPointsIntoFile(false)
		} finally {
			settings.SHOW_FAVORITES.set(showFavoritesBefore)
		}
	}

	@Test
	@Throws(Throwable::class)
	fun hidingFolderHidesSubfoldersAndShowingSubfolderShowsTheFolder() {
		val hidden = app.getString(R.string.shared_string_hidden)

		ActivityScenario.launch<MyPlacesActivity>(favoritesTabIntent()).use {
			openFolder(root)
			assertRowDescription(nameA, not(containsString(hidden)))

			openFolderMenu(nameA)
			onDialogView(withId(R.id.compound_button)).check(matches(isChecked()))
			onDialogView(withText(R.string.shared_string_show_on_map)).perform(click())

			assertRowDescription(nameA, containsString(hidden))
			assertFalse(helper.isFolderVisible(folderA))
			assertFalse(helper.isFavouriteVisible(findPoint("b")))
			assertFalse(helper.isFavouriteVisible(findPoint("d")))

			openFolder(nameA)
			assertRowDescription(nameB, containsString(hidden))
			assertRowDescription(nameD, containsString(hidden))

			openFolderMenu(nameB)
			onDialogView(withId(R.id.compound_button)).check(matches(not(isChecked())))
			onDialogView(withText(R.string.shared_string_show_on_map)).perform(click())

			val breadcrumb = FavoriteFolderFormatter.getBreadcrumb(app, folderA)
			waitForView(allOf(
				withText(app.getString(R.string.favorite_parent_folder_shown, breadcrumb)),
				isDisplayed()
			))
			assertTrue(helper.isFolderVisible(folderA))
			assertTrue(helper.isFavouriteVisible(findPoint("b")))
			assertTrue(helper.isFavouriteVisible(findPoint("d")))
			assertRowDescription(nameB, not(containsString(hidden)))
			assertRowDescription(nameD, not(containsString(hidden)))
			Espresso.pressBack()
			assertRowDescription(nameA, not(containsString(hidden)))
		}
	}

	private fun favoritesTabIntent(): Intent {
		val params = Bundle()
		params.putInt(MyPlacesActivity.TAB_ID, MyPlacesActivity.FAV_TAB)
		return Intent(app, MyPlacesActivity::class.java)
			.putExtra(MapActivity.INTENT_PARAMS, params)
	}

	private fun rowContentOf(title: String): Matcher<View> {
		return allOf(
			withId(R.id.container),
			hasDescendant(allOf(withId(R.id.title), withText(title)))
		)
	}

	private fun rowOf(title: String): Matcher<View> {
		return allOf(rowContentOf(title), isDisplayed())
	}

	private fun topmostList(): Matcher<View> {
		return object : TypeSafeMatcher<View>() {
			override fun describeTo(description: Description) {
				description.appendText("list of the topmost favorites screen")
			}

			override fun matchesSafely(view: View): Boolean {
				val container = view.rootView.findViewById<ViewGroup>(R.id.fragmentContainer)
				if (container == null || container.childCount == 0) {
					return true
				}
				var parent = view.parent
				while (parent != null) {
					if (parent === container) {
						return true
					}
					parent = parent.parent
				}
				return false
			}
		}
	}

	@Throws(Throwable::class)
	private fun scrollToRow(title: String) {
		val list = allOf(withId(R.id.recycler_view), isDisplayed(), topmostList())
		waitForView(list).perform(RecyclerViewActions.scrollTo<RecyclerView.ViewHolder>(rowContentOf(title)))
		waitForView(rowOf(title))
	}

	@Throws(Throwable::class)
	private fun openFolder(title: String) {
		scrollToRow(title)
		onView(rowOf(title)).perform(click())
	}

	@Throws(Throwable::class)
	private fun openFolderMenu(title: String) {
		scrollToRow(title)
		onView(allOf(withId(R.id.menu_button), isDescendantOfA(rowOf(title)))).perform(click())
		waitForView(withText(R.string.shared_string_show_on_map))
		onDialogView(withText(R.string.shared_string_show_on_map)).check(matches(isDisplayed()))
	}

	@Throws(Throwable::class)
	private fun assertRowDescription(title: String, textMatcher: Matcher<String>) {
		scrollToRow(title)
		waitForView(
			allOf(
				withId(R.id.description),
				isDescendantOfA(rowOf(title)),
				withText(textMatcher)
			)
		)
	}

	private fun addPoint(suffix: String, category: String) {
		val point = FavouritePoint(50.0, 30.0, "$root-$suffix", category)
		point.altitude = 10.0
		helper.addFavourite(point, AddFavoriteOptions().setSortAndSave(false).setLookupAddress(false))
	}

	private fun findPoint(suffix: String): FavouritePoint {
		val name = "$root-$suffix"
		return helper.favouritePoints.firstOrNull { it.name == name }
			?: throw AssertionError("Point $name not found")
	}
}
