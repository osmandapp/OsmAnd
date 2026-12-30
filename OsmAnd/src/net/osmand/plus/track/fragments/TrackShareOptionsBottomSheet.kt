package net.osmand.plus.track.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.FragmentManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetDialogFragment
import net.osmand.plus.utils.AndroidUtils

class TrackShareOptionsBottomSheet : BaseMaterialBottomSheetDialogFragment() {

	private val target get() = targetFragment as? TrackShareFragment

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val view = inflater.inflate(R.layout.bottom_sheet_track_share, container, false)
		view.findViewById<View>(R.id.close_button).setOnClickListener { dismiss() }
		updateOptions(view)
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

	private fun updateOptions(view: View) {
		target?.updateOptions(view) {
			dismiss()
			target?.openGraphAxis()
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
