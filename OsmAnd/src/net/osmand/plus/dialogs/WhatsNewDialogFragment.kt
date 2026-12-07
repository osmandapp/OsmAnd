package net.osmand.plus.dialogs

import android.content.DialogInterface
import android.content.res.Configuration
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import net.osmand.aidlapi.OsmAndCustomizationConstants.FRAGMENT_WHATS_NEW_ID
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.Version
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.download.ui.OutdatedMapsWarning
import net.osmand.plus.settings.datastorage.SharedStorageWarningFragment
import net.osmand.plus.settings.datastorage.StorageMigrationFragment
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.dialogbutton.DialogButton
import net.osmand.util.Algorithms
import java.text.BreakIterator
import java.util.Locale

/**
 * "What's new" after an update: the release notes of the version as a list of features,
 * each with a short title and a description, and a button to the release article.
 */
class WhatsNewDialogFragment : BaseMaterialBottomSheetWithHeader() {

	private var readMoreOpened = false

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<TextView>(R.id.title).text =
			getString(R.string.whats_new) + " " + Version.getAppVersion(osmandApp)

		// the dialog inflater carries the Material 3 theme the ui components need
		val content = inflater.inflate(R.layout.whats_new_bottom_sheet_content,
			mainView.findViewById(R.id.itemsContainer), true)
		val notesContainer = content.findViewById<LinearLayout>(R.id.release_notes)
		for (item in getReleaseNoteItems()) {
			val itemView = inflater.inflate(R.layout.whats_new_item, notesContainer, false)
			itemView.findViewById<TextView>(R.id.icon).apply {
				text = item.icon
				isVisible = !item.icon.isNullOrEmpty()
			}
			itemView.findViewById<TextView>(R.id.title).text = item.title
			itemView.findViewById<TextView>(R.id.description).apply {
				text = item.description
				isVisible = !item.description.isNullOrEmpty()
			}
			notesContainer.addView(itemView)
		}
		content.findViewById<DialogButton>(R.id.read_more_button).setOnClickListener {
			readMoreOpened = true
			activity?.let { AndroidUtils.openUrl(it, R.string.docs_latest_version, nightMode) }
			dismiss()
		}
		return mainView
	}

	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun shouldSkipCollapsed(): Boolean = true

	override fun onDismiss(dialog: DialogInterface) {
		super.onDismiss(dialog)
		if (activity?.isChangingConfigurations == true || readMoreOpened) {
			return
		}
		showNextStartupWarning()
	}

	private fun showNextStartupWarning() {
		val mapActivity = mapActivity ?: return
		if (!StorageMigrationFragment.isSharedStorageMigrationShowing(mapActivity.fragmentsHelper)
			&& SharedStorageWarningFragment.dialogShowRequired(osmandApp)) {
			SharedStorageWarningFragment.showInstance(mapActivity.supportFragmentManager, true)
		} else {
			OutdatedMapsWarning(osmandApp).showAfterUpgrade(mapActivity)
		}
	}

	private fun getReleaseNoteItems(): List<ReleaseNote> {
		val id = getReleaseNotesId(osmandApp) ?: return emptyList()
		val items = parseReleaseNotes(osmandApp.getString(id))
		if (items.any { it.icon == null }) {
			// a translation may lack the emoji: take them from the same bullets of the default text
			val config = Configuration(osmandApp.resources.configuration).apply { setLocale(Locale.ROOT) }
			val defaultItems = parseReleaseNotes(osmandApp.createConfigurationContext(config).getString(id))
			if (defaultItems.size == items.size) {
				return items.mapIndexed { i, item -> item.copy(icon = item.icon ?: defaultItems[i].icon) }
			}
		}
		return items
	}

	private fun parseReleaseNotes(notes: String): List<ReleaseNote> {
		val locale = resources.configuration.locales[0]
		return notes.split('•').map { it.trim() }.filter { it.isNotEmpty() }.map { bullet ->
			val icon = getLeadingEmoji(bullet)
			val line = if (icon != null) bullet.substring(icon.length).trim() else bullet
			// "Title: description"; a line without a title is split at its first clause
			for (separators in TITLE_SEPARATORS) {
				val match = line.findAnyOf(separators) ?: continue
				val title = line.substring(0, match.first).trim()
				val description = line.substring(match.first + match.second.length).trim()
				if (title.isNotEmpty() && title.length <= MAX_TITLE_LENGTH && description.isNotEmpty()) {
					return@map ReleaseNote(icon, title, description.replaceFirstChar { it.titlecase(locale) })
				}
			}
			ReleaseNote(icon, line, null)
		}
	}

	private fun getLeadingEmoji(text: String): String? {
		val iterator = BreakIterator.getCharacterInstance()
		iterator.setText(text)
		val end = iterator.next()
		if (end <= 0 || Character.getType(text.codePointAt(0)) != Character.OTHER_SYMBOL.toInt()) {
			return null
		}
		return text.substring(0, end)
	}

	private data class ReleaseNote(val icon: String?, val title: String, val description: String?)

	companion object {
		@JvmField
		val TAG: String = WhatsNewDialogFragment::class.java.simpleName

		private const val MAX_TITLE_LENGTH = 40
		private val TITLE_SEPARATORS = listOf(
			listOf(":", "：", " — "),
			listOf(";", "；", "؛", "。"),
			listOf(",", "，", "、", "،")
		)

		private var notShown = true

		@JvmStatic
		fun wasNotShown(): Boolean = notShown

		@JvmStatic
		fun shouldShowDialog(app: OsmandApplication): Boolean {
			if (!app.appCustomization.isFeatureEnabled(FRAGMENT_WHATS_NEW_ID)) {
				return false
			}
			if (!app.appInitializer.checkAppVersionChanged() || !notShown) {
				return false
			}
			// nothing to tell about: no release notes for this version, or the same notes were already shown
			val releaseNotes = getReleaseNotes(app)
			return releaseNotes != null
					&& !Algorithms.stringsEqual(getNotesKey(releaseNotes), app.settings.LAST_SHOWN_RELEASE_NOTES.get())
		}

		@JvmStatic
		fun showInstance(fragmentManager: FragmentManager, app: OsmandApplication): Boolean {
			if (AndroidUtils.isFragmentCanBeAdded(fragmentManager, TAG)) {
				notShown = false
				getReleaseNotes(app)?.let { app.settings.LAST_SHOWN_RELEASE_NOTES.set(getNotesKey(it)) }
				WhatsNewDialogFragment().show(fragmentManager, TAG)
				return true
			}
			return false
		}

		private fun getReleaseNotes(app: OsmandApplication): String? {
			return getReleaseNotesId(app)?.let { app.getString(it) }
		}

		private fun getReleaseNotesId(app: OsmandApplication): Int? {
			val version = Version.getAppVersion(app)
			if (version.length < 3) {
				return null
			}
			return try {
				R.string::class.java.getField("release_" + version[0] + "_" + version[2]).getInt(null)
			} catch (e: Exception) {
				null // no release notes for this version
			}
		}

		private fun getNotesKey(releaseNotes: String): String = releaseNotes.hashCode().toString()
	}
}
