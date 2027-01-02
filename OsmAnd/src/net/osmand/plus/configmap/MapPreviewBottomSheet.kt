package net.osmand.plus.configmap

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.DialogInterface
import android.graphics.Rect
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnPreDraw
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.radiobutton.MaterialRadioButton
import com.google.android.material.textfield.TextInputEditText
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.helpers.MapDisplayPositionManager.IMapDisplayPositionProvider
import net.osmand.plus.settings.enums.MapPosition
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.NativeUtilities
import net.osmand.plus.utils.UiUtilities
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.widgets.ui.SegmentedList
import kotlin.math.abs

abstract class MapPreviewBottomSheet : BaseMaterialBottomSheetWithHeader(), IMapDisplayPositionProvider {

	private lateinit var rowsInflater: LayoutInflater
	private val groups = ArrayList<LinearLayout>()
	private val mapButtons = ArrayList<MapButton>()
	private var expanded = false

	override fun isUsedOnMap(): Boolean = true

	override fun getLayoutId(): Int = R.layout.bottom_sheet_map_preview

	protected abstract fun getTitle(): String

	protected abstract fun createRows()

	protected open fun getSelectedRow(): View? = null

	protected open fun isMapDraggable(): Boolean = mapActivity?.dashboard?.isVisible == true

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		expanded = savedInstanceState?.getBoolean(EXPANDED_KEY) ?: false
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putBoolean(EXPANDED_KEY, expanded)
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	): View {
		super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<MaterialCardView>(R.id.bottomSheetCard).setCardBackgroundColor(
			ColorUtilities.getColor(requireContext(), if (nightMode) R.color.surface_dark else R.color.surface_light))
		mainView.findViewById<TextView>(R.id.title).text = getTitle()
		rowsInflater = inflater
		groups.clear()
		startGroup()
		createRows()
		updateGroups()
		return mainView
	}

	protected fun startGroup() {
		val group = LinearLayout(rowsInflater.context).apply { orientation = LinearLayout.VERTICAL }
		val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
		if (groups.isNotEmpty()) {
			params.topMargin = resources.getDimensionPixelSize(R.dimen.ui_group_gap)
		}
		mainView.findViewById<ViewGroup>(R.id.itemsContainer).addView(group, params)
		groups.add(group)
	}

	protected fun updateGroups() = groups.forEach { SegmentedList.apply(it) }

	protected fun addRow(layoutId: Int): View {
		val group = groups.last()
		val row = rowsInflater.inflate(layoutId, group, false)
		group.addView(row)
		return row
	}

	protected fun addFilterField(onFilterChanged: (String) -> Unit) {
		val container = mainView.findViewById<ViewGroup>(R.id.itemsContainer)
		val layout = rowsInflater.inflate(R.layout.bottom_sheet_filter_field, container, false)
		container.addView(layout, 0)
		val field = layout.findViewById<TextInputEditText>(R.id.filter_edit)
		field.setOnFocusChangeListener { _, focused ->
			if (focused) {
				expandSheet()
			}
		}
		field.doAfterTextChanged { onFilterChanged(it?.toString().orEmpty().trim()) }
	}

	protected open fun onMapControlsAdded(controls: View) {
	}

	protected fun setupResetButton(onClick: () -> Unit): View =
		mainView.findViewById<View>(R.id.resetBtn).apply {
			isVisible = true
			setOnClickListener { onClick() }
		}

	protected fun addApplyButton(onClick: () -> Unit): MaterialButton {
		val content = mainView.findViewById<ViewGroup>(R.id.bottomSheetContent)
		val button = rowsInflater.inflate(R.layout.bottom_sheet_apply_button, content, false) as MaterialButton
		button.setOnClickListener { onClick() }
		content.addView(button)
		return button
	}

	protected fun addRadioRow(title: String, onClick: () -> Unit): View {
		val row = addRow(R.layout.item_ui_radio_row)
		row.findViewById<TextView>(R.id.title).text = title
		row.findViewById<View>(R.id.row_card).setOnClickListener { onClick() }
		return row
	}

	protected fun bindRadioRow(row: View, checked: Boolean, subtitle: String? = null) {
		row.findViewById<MaterialRadioButton>(R.id.radio).isChecked = checked
		row.findViewById<TextView>(R.id.subtitle).apply {
			text = subtitle
			isVisible = !subtitle.isNullOrEmpty()
		}
		ViewCompat.setStateDescription(row.findViewById(R.id.row_card),
			getString(if (checked) R.string.shared_string_selected else R.string.shared_string_not_selected))
	}

	override fun onStart() {
		super.onStart()
		dialog?.window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
		dialog?.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
		if (isMapDraggable()) {
			updateMapPosition(true)
		}
	}

	override fun onStop() {
		super.onStop()
		updateMapPosition(false)
	}

	override fun onDestroyView() {
		mapActivity?.mapLayers?.mapControlsLayer?.removeCustomMapButtons(mapButtons)
		mapButtons.clear()
		super.onDestroyView()
	}

	override fun getMapDisplayPosition(): MapPosition? =
		if (AndroidUiHelper.isOrientationPortrait(requireActivity())) MapPosition.MIDDLE_TOP else null

	private fun updateMapPosition(register: Boolean) {
		val trackingUtilities = osmandApp.mapViewTrackingUtilities
		val manager = trackingUtilities.mapDisplayPositionManager
		val previousRatio = manager.mapRatio
		manager.updateMapPositionProviders(this, register)
		manager.updateMapDisplayPosition()
		val ratio = manager.mapRatio
		val mapView = mapActivity?.mapView ?: return
		if (ratio == previousRatio) {
			return
		}
		if (trackingUtilities.isMapLinkedToLocation) {
			mapView.refreshMap()
		} else {
			val tileBox = mapView.rotatedTileBox
			val center = NativeUtilities.getLatLonFromElevatedPixel(mapView.mapRenderer, tileBox,
				tileBox.pixWidth * ratio.x, tileBox.pixHeight * ratio.y)
			mapView.setLatLon(center.latitude, center.longitude)
		}
	}

	private fun addMapButtons(bottomSheet: View) {
		val activity = mapActivity ?: return
		val coordinator = bottomSheet.parent as? CoordinatorLayout ?: return
		if (mapButtons.isNotEmpty()) {
			return
		}
		val panel = UiUtilities.getInflater(activity, nightMode).inflate(R.layout.map_preview_buttons, coordinator, false)
		panel.layoutParams = CoordinatorLayout.LayoutParams(
			ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
			anchorId = bottomSheet.id
			anchorGravity = Gravity.TOP or Gravity.END
			gravity = Gravity.TOP or Gravity.START
		}
		coordinator.addView(panel)
		mapButtons.add(panel.findViewById(R.id.map_my_location_button))
		mapButtons.add(panel.findViewById(R.id.map_zoom_in_button))
		mapButtons.add(panel.findViewById(R.id.map_zoom_out_button))
		activity.mapLayers.mapControlsLayer.addCustomizedDefaultMapButtons(mapButtons)
		mapButtons.forEach { it.update() }
		onMapControlsAdded(panel)
		coordinator.viewTreeObserver.addOnPreDrawListener {
			val fits = bottomSheet.top + bottomSheet.translationY >= panel.height + getTopInset()
			panel.visibility = if (fits) View.VISIBLE else View.INVISIBLE
			true
		}
	}

	override fun onResume() {
		super.onResume()
		val activity = mapActivity ?: return
		activity.dashboard.setCoveredByPreview(true)
		if (isMapDraggable()) {
			dialog?.findViewById<View>(com.google.android.material.R.id.touch_outside)
				?.setOnTouchListener(MapDragListener(activity))
		}
	}

	override fun onDismiss(dialog: DialogInterface) {
		super.onDismiss(dialog)
		val activity = mapActivity ?: return
		if (!activity.isChangingConfigurations) {
			val dashboard = activity.dashboard
			dashboard.setCoveredByPreview(false)
			if (dashboard.isVisible) {
				dashboard.refreshContent(false)
			}
		}
	}

	override fun initialBottomSheetState(): Int = BottomSheetBehavior.STATE_EXPANDED

	override fun shouldSkipCollapsed(): Boolean = true

	override fun onBottomSheetReady(
		bottomSheet: FrameLayout,
		behavior: BottomSheetBehavior<FrameLayout>
	) {
		super.onBottomSheetReady(bottomSheet, behavior)
		setSheetHeight(bottomSheet, behavior, if (expanded) getExpandedHeight(bottomSheet) else getCollapsedHeight())
		setupHeaderDrag(bottomSheet, behavior)
		if (isMapDraggable()) {
			addMapButtons(bottomSheet)
		}
		mainView.doOnPreDraw { scrollToSelectedRow() }
	}

	protected fun expandSheet() {
		val behavior = bottomSheetBehavior ?: return
		val bottomSheet = mainView.parent as? FrameLayout ?: return
		if (!expanded) {
			expanded = true
			animateSheetHeight(bottomSheet, behavior, getExpandedHeight(bottomSheet))
		}
	}

	private fun getCollapsedHeight(): Int {
		val share = if (AndroidUiHelper.isOrientationPortrait(requireActivity())) 0.5f else 0.75f
		return (resources.displayMetrics.heightPixels * share).toInt()
	}

	private fun getExpandedHeight(bottomSheet: View): Int {
		val parentHeight = (bottomSheet.parent as View).height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
		return parentHeight - getTopInset()
	}

	private fun getTopInset(): Int = activity?.let { ViewCompat.getRootWindowInsets(it.window.decorView) }
		?.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())?.top ?: 0

	private fun setSheetHeight(bottomSheet: View, behavior: BottomSheetBehavior<FrameLayout>, height: Int) {
		behavior.maxHeight = height
		bottomSheet.requestLayout()
	}

	private fun animateSheetHeight(bottomSheet: View, behavior: BottomSheetBehavior<FrameLayout>, height: Int) {
		ValueAnimator.ofInt(bottomSheet.height, height).apply {
			duration = resources.getInteger(android.R.integer.config_shortAnimTime).toLong()
			addUpdateListener { setSheetHeight(bottomSheet, behavior, it.animatedValue as Int) }
			start()
		}
	}

	@SuppressLint("ClickableViewAccessibility")
	private fun setupHeaderDrag(bottomSheet: View, behavior: BottomSheetBehavior<FrameLayout>) {
		val touchSlop = ViewConfiguration.get(requireContext()).scaledTouchSlop
		var startY = 0f
		var startHeight = 0
		var dragging = false
		mainView.findViewById<View>(R.id.sheetHeader).setOnTouchListener { header, event ->
			val offset = startY - event.rawY
			val minHeight = minOf(startHeight, getCollapsedHeight())
			when (event.actionMasked) {
				MotionEvent.ACTION_DOWN -> {
					header.parent.requestDisallowInterceptTouchEvent(true)
					startY = event.rawY
					startHeight = bottomSheet.height
					dragging = false
				}
				MotionEvent.ACTION_MOVE -> {
					dragging = dragging || abs(offset) > touchSlop
					if (dragging) {
						val height = startHeight + offset
						bottomSheet.translationY = maxOf(0f, minHeight - height)
						setSheetHeight(bottomSheet, behavior,
							height.toInt().coerceIn(minHeight, maxOf(minHeight, getExpandedHeight(bottomSheet))))
					}
				}
				MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (dragging) {
					if (bottomSheet.translationY > minHeight * DISMISS_SHARE && event.actionMasked == MotionEvent.ACTION_UP) {
						dismiss()
					} else {
						bottomSheet.animate().translationY(0f).start()
						if (abs(offset) > touchSlop * 2) {
							expanded = offset > 0
						}
						animateSheetHeight(bottomSheet, behavior,
							if (expanded) getExpandedHeight(bottomSheet) else getCollapsedHeight())
					}
				}
			}
			true
		}
	}

	private fun scrollToSelectedRow() {
		val row = getSelectedRow() ?: return
		val scrollView = getScrollableView() as? ViewGroup ?: return
		val bounds = Rect(0, 0, row.width, row.height)
		scrollView.offsetDescendantRectToMyCoords(row, bounds)
		if (bounds.bottom > scrollView.height) {
			scrollView.scrollTo(0, bounds.centerY() - scrollView.height / 2)
		}
	}

	companion object {
		private const val EXPANDED_KEY = "expanded"
		private const val DISMISS_SHARE = 0.25f
	}
}
