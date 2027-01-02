package net.osmand.plus.mapfocus

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.StringRes
import com.google.android.material.bottomsheet.BottomSheetBehavior
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialModalBottomSheetDialogFragment
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection
import net.osmand.plus.utils.InsetsUtils
import net.osmand.plus.widgets.ui.SettingRow

abstract class BaseMapFocusBottomSheet : BaseMaterialModalBottomSheetDialogFragment() {

	protected lateinit var mainView: View
	protected lateinit var rows: LinearLayout
	protected lateinit var sheetInflater: LayoutInflater

	protected val manager: MapFocusManager
		get() = osmandApp.mapFocusManager

	@StringRes
	protected abstract fun getTitleRes(): Int

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		sheetInflater = inflater
		mainView = inflater.inflate(R.layout.bottom_sheet_map_focus, container, false)
		mainView.findViewById<TextView>(R.id.title).setText(getTitleRes())
		rows = mainView.findViewById(R.id.rows)
		return mainView
	}

	protected fun createRow(): SettingRow =
		SettingRow(sheetInflater.inflate(R.layout.item_ui_setting_row, rows, false))

	override fun shouldSkipCollapsed(): Boolean = true

	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun getScrollableView(): View? =
		if (::mainView.isInitialized) mainView.findViewById(R.id.scroll_view) else null

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = super.getInsetTargets()
		collection.removeType(InsetTarget.Type.ROOT_INSET)
		collection.add(InsetTarget.createCustomBuilder(R.id.buttons)
			.portraitSides(InsetsUtils.InsetSide.BOTTOM)
			.landscapeSides(InsetsUtils.InsetSide.BOTTOM)
			.applyPadding(true))
		return collection
	}
}
