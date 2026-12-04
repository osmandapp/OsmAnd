package net.osmand.plus.card.color.palette.gradient.editor.section

import android.view.MenuItem
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.core.view.ViewCompat
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.card.color.palette.gradient.editor.data.EditorStaticUiData
import net.osmand.plus.card.color.palette.gradient.editor.data.EditorUiState

class ToolbarSection(
	rootView: View,
	staticUiData: EditorStaticUiData,
	app: OsmandApplication,
	nightMode: Boolean
): UiSection(app, nightMode) {

	private val undoItem: MenuItem

	lateinit var onBackClicked: () -> Unit
	lateinit var onUndoClicked: () -> Unit

	init {
		val toolbar = rootView.findViewById<Toolbar>(R.id.toolbar)
		ViewCompat.setElevation(rootView.findViewById(R.id.appbar), 5.0f)
		toolbar.title = staticUiData.toolbarTitle
		toolbar.subtitle = staticUiData.toolbarSubtitle

		toolbar.navigationIcon = getIcon(R.drawable.ic_action_close)
		toolbar.setNavigationOnClickListener { onBackClicked() }
		toolbar.setNavigationContentDescription(R.string.shared_string_close_the_dialog)

		undoItem = toolbar.menu.add(R.string.shared_string_undo)
		undoItem.icon = getIcon(R.drawable.ic_action_undo_dark)
		undoItem.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
		undoItem.setOnMenuItemClickListener {
			onUndoClicked()
			true
		}
	}

	override fun update(oldUiState: EditorUiState?, newUiState: EditorUiState) {
		val oldState = oldUiState?.toolbarState
		val newState = newUiState.toolbarState
		if (oldState?.showUndoButton != newState.showUndoButton) {
			undoItem.isVisible = newState.showUndoButton
		}
	}
}
