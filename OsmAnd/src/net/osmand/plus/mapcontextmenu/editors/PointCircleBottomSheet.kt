package net.osmand.plus.mapcontextmenu.editors

import android.os.Bundle
import android.text.InputType
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.ColorInt
import androidx.annotation.StringRes
import androidx.core.view.isVisible
import androidx.fragment.app.FragmentManager
import com.google.android.material.chip.Chip
import com.google.android.material.color.MaterialColors
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialBottomSheetWithHeader
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.widgets.alert.TextInputDialog
import net.osmand.shared.gpx.enums.GpxLineStyleType
import net.osmand.shared.gpx.primitives.PointCircle
import kotlin.math.roundToLong

class PointCircleBottomSheet : BaseMaterialBottomSheetWithHeader() {

	private class Style(@param:StringRes val nameId: Int, val lineStyle: GpxLineStyleType, val filled: Boolean) {
		fun matches(circle: PointCircle) = circle.lineStyle == lineStyle && circle.filled == filled
	}

	private lateinit var circle: PointCircle
	private lateinit var radii: PointCircleRadius
	private lateinit var customChip: Chip
	private lateinit var stylesView: ViewGroup
	private val radiusChips = LinkedHashMap<Double, Chip>()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		circle = readCircle(savedInstanceState ?: requireArguments())
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		writeCircle(outState, circle)
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		super.onCreateView(inflater, container, savedInstanceState)
		mainView.findViewById<TextView>(R.id.title).setText(R.string.point_circle)
		val items = mainView.findViewById<ViewGroup>(R.id.itemsContainer)
		// the Material 3 views need the theme of the sheet, the common inflater has the theme of the app
		val materialInflater = LayoutInflater.from(ContextThemeWrapper(requireContext(), theme))
		val content = materialInflater.inflate(R.layout.point_circle_content, items, false)
		items.addView(content)

		radii = PointCircleRadius(app)
		radiusChips.clear()
		val grid = content.findViewById<GridLayout>(R.id.radius_grid)
		radiusChips[0.0] = addChip(materialInflater, grid, getString(R.string.shared_string_none)) { selectRadius(0.0) }
		for (preset in radii.presets) {
			radiusChips[preset.meters] = addChip(materialInflater, grid, radii.format(preset)) { selectRadius(preset.meters) }
		}
		customChip = addChip(materialInflater, grid, getString(R.string.shared_string_custom)) {
			updateView() // the tap has checked the chip, but the radius is not chosen yet
			showCustomRadiusDialog()
		}

		stylesView = content.findViewById(R.id.styles)
		for (style in STYLES) {
			val view = materialInflater.inflate(R.layout.point_circle_style, stylesView, false)
			view.findViewById<TextView>(R.id.style_name).setText(style.nameId)
			view.setOnClickListener { select(circle.copy(lineStyle = style.lineStyle, filled = style.filled)) }
			stylesView.addView(view)
		}
		updateView()
		return mainView
	}

	private fun addChip(inflater: LayoutInflater, grid: GridLayout, text: String, onClick: () -> Unit): Chip {
		val chip = inflater.inflate(R.layout.point_circle_chip, grid, false) as Chip
		(chip.layoutParams as GridLayout.LayoutParams).columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
		chip.text = text
		chip.setOnClickListener { onClick() }
		grid.addView(chip)
		return chip
	}

	private fun showCustomRadiusDialog() {
		val coefficient = radii.smallUnit.conversionCoefficient
		TextInputDialog(requireActivity(), nightMode, R.string.point_circle, radii.smallUnitNameId).apply {
			inputType = InputType.TYPE_CLASS_NUMBER
			initialText = if (circle.isVisible()) (circle.radius * coefficient).roundToLong().toString() else ""
			validator = { text ->
				val value = text.toDoubleOrNull() ?: 0.0
				if (value > 0 && value / coefficient <= MAX_RADIUS) null
				else getString(R.string.gradient_input_invalid_value_warn)
			}
		}.show { selectRadius(it.toDouble() / coefficient) }
	}

	private fun selectRadius(radius: Double) = select(circle.copy(radius = radius))

	private fun select(circle: PointCircle) {
		this.circle = circle
		updateView()
		val result = Bundle()
		writeCircle(result, circle)
		parentFragmentManager.setFragmentResult(requireArguments().getString(ARG_RESULT_KEY)!!, result)
	}

	private fun updateView() {
		val preset = radii.findPreset(circle.radius)
		val custom = circle.isVisible() && preset == null
		for ((radius, chip) in radiusChips) {
			check(chip, if (circle.isVisible()) preset?.meters == radius else radius == 0.0)
		}
		check(customChip, custom)
		customChip.text = if (custom) radii.format(circle.radius) else getString(R.string.shared_string_custom)

		stylesView.isVisible = circle.isVisible()
		val density = AndroidUtils.dpToPxF(app, 1f)
		val selectionColor = MaterialColors.getColor(stylesView, androidx.appcompat.R.attr.colorPrimary)
		STYLES.forEachIndexed { index, style ->
			val view = stylesView.getChildAt(index)
			val selected = style.matches(circle)
			view.isSelected = selected
			view.findViewById<ImageView>(R.id.style_icon).setImageDrawable(PointCircleDrawable(
				PointCircle(1.0, style.lineStyle, style.filled), requireArguments().getInt(ARG_COLOR), density,
				if (selected) selectionColor else null))
		}
	}

	private fun check(chip: Chip, checked: Boolean) {
		chip.isChecked = checked
		chip.chipStrokeWidth = AndroidUtils.dpToPxF(app, if (checked) 2f else 1f)
	}

	companion object {
		val TAG: String = PointCircleBottomSheet::class.java.simpleName

		private const val ARG_RESULT_KEY = "result_key"
		private const val ARG_COLOR = "color"
		private const val RADIUS_KEY = "circle_radius"
		private const val LINE_STYLE_KEY = "circle_line_style"
		private const val FILLED_KEY = "circle_filled"

		private const val MAX_RADIUS = 1_000_000.0

		private val STYLES = listOf(
			Style(R.string.point_circle_outline, GpxLineStyleType.SOLID, false),
			Style(R.string.gpx_line_style_dashed, GpxLineStyleType.DASHED, false),
			Style(R.string.point_circle_filled, GpxLineStyleType.SOLID, true))

		fun readCircle(bundle: Bundle): PointCircle = PointCircle(bundle.getDouble(RADIUS_KEY),
			GpxLineStyleType.getLineStyleType(bundle.getString(LINE_STYLE_KEY)), bundle.getBoolean(FILLED_KEY))

		private fun writeCircle(bundle: Bundle, circle: PointCircle) {
			bundle.putDouble(RADIUS_KEY, circle.radius)
			bundle.putString(LINE_STYLE_KEY, circle.lineStyle.typeName)
			bundle.putBoolean(FILLED_KEY, circle.filled)
		}

		fun showInstance(manager: FragmentManager, resultKey: String, circle: PointCircle, @ColorInt color: Int) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = PointCircleBottomSheet()
				fragment.arguments = Bundle().apply {
					putString(ARG_RESULT_KEY, resultKey)
					putInt(ARG_COLOR, color)
					writeCircle(this, circle)
				}
				fragment.show(manager, TAG)
			}
		}
	}
}
