package net.osmand.plus.track.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import androidx.gridlayout.widget.GridLayout
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.card.MaterialCardView
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetDialogFragment
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities

class TrackShareOptionsBottomSheet : BaseMaterialBottomSheetDialogFragment() {

	private val target get() = targetFragment as? TrackShareFragment

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val view = inflater.inflate(R.layout.bottom_sheet_track_share, container, false)
		view.findViewById<View>(R.id.close_button).setOnClickListener { dismiss() }
		updateTiles(view, inflater)
		return view
	}

	override fun onStart() {
		super.onStart()
		(dialog as? BottomSheetDialog)?.behavior?.apply {
			skipCollapsed = true
			state = BottomSheetBehavior.STATE_EXPANDED
		}
		dialog?.window?.setDimAmount(0f)
	}

	private fun updateTiles(view: View, inflater: LayoutInflater) {
		val target = target ?: return
		val size = view.findViewById<GridLayout>(R.id.size_grid)
		val information = view.findViewById<GridLayout>(R.id.information_grid)
		val graph = view.findViewById<GridLayout>(R.id.graph_grid)
		listOf(size, information, graph).forEach { it.removeAllViews() }

		fun addTile(grid: GridLayout, iconId: Int, title: String, checked: Boolean, onClick: () -> Unit) {
			val tile = inflater.inflate(R.layout.item_track_share_tile, grid, false)
			val card = tile.findViewById<MaterialCardView>(R.id.card)
			card.isChecked = checked
			card.findViewById<TextView>(R.id.title).text = title
			card.findViewById<ImageView>(R.id.icon).setImageDrawable(uiUtilities.getIcon(iconId, ColorUtilities.getActiveIconColorId(nightMode)))
			card.setOnClickListener {
				onClick()
				updateTiles(view, inflater)
			}
			grid.addView(tile)
		}

		TrackShareFragment.RATIOS.forEach { ratio ->
			addTile(size, when (ratio) { null -> R.drawable.ic_action_read_text; "1:1" -> R.drawable.ic_action_ratio_square; else -> R.drawable.ic_action_ratio_wide },
				ratio ?: getString(R.string.shared_string_none), target.ratio == ratio) { target.selectRatio(ratio) }
		}
		addTile(information, R.drawable.ic_action_name_field, getString(R.string.shared_string_name), target.nameVisible) { target.toggleName() }
		target.blocks.forEach {
			addTile(information, it.imageResId, it.title, it.imageResId in target.visibleBlocks) { target.toggleBlock(it.imageResId) }
		}
		view.findViewById<View>(R.id.graph_title).isVisible = target.hasGraph
		if (target.hasGraph) {
			addTile(graph, R.drawable.ic_action_elevation_profile, getString(R.string.shared_string_graph), target.graphVisible) { target.toggleGraph() }
			addTile(graph, R.drawable.ic_action_settings_outlined, getString(R.string.graph_axis), false) {
				dismiss()
				target.openGraphAxis()
			}
		}
	}

	companion object {
		private val TAG: String = TrackShareOptionsBottomSheet::class.java.simpleName

		fun showInstance(manager: FragmentManager, target: TrackShareFragment) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = TrackShareOptionsBottomSheet()
				fragment.setTargetFragment(target, 0)
				fragment.show(manager, TAG)
			}
		}
	}
}
