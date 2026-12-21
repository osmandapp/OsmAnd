package net.osmand.plus.auto

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.plugins.PluginsHelper
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.mapwidgets.WidgetType
import kotlin.math.min

class CarWidgetsPanel(private val app: OsmandApplication) {

	companion object {
		private const val PANEL_WIDTH_DP = 180f
		private const val MAX_WIDTH_RATIO = 0.25f
		private const val ROW_HEIGHT_DP = 52f
		private const val ICON_SIZE_DP = 28f
		private const val PADDING_DP = 10f
		private const val CORNER_RADIUS_DP = 8f
		private const val VALUE_TEXT_SIZE_DP = 26f
		private const val UNITS_TEXT_SIZE_DP = 14f
		private const val REFRESH_INTERVAL_MS = 3000L
	}

	private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
	private val unitsPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val panelRect = RectF()

	private var widgetIds: List<String>? = null
	private var widgets: List<CarWidget> = emptyList()
	private var icons: List<Drawable?> = emptyList()
	private var iconsNightMode = false

	private val handler = Handler(Looper.getMainLooper())
	private var refreshFrame: Runnable? = null
	@Volatile
	private var lastDrawTime = 0L
	private val refreshTask = object : Runnable {
		override fun run() {
			if (widgets.isNotEmpty() && SystemClock.uptimeMillis() - lastDrawTime >= REFRESH_INTERVAL_MS) {
				refreshFrame?.run()
			}
			handler.postDelayed(this, REFRESH_INTERVAL_MS)
		}
	}

	fun startRefresh(refreshFrame: Runnable) {
		this.refreshFrame = refreshFrame
		handler.removeCallbacks(refreshTask)
		handler.postDelayed(refreshTask, REFRESH_INTERVAL_MS)
	}

	fun stopRefresh() {
		handler.removeCallbacks(refreshTask)
		refreshFrame = null
	}

	fun draw(canvas: Canvas, visibleArea: Rect, top: Int, right: Int, density: Float, nightMode: Boolean) {
		lastDrawTime = SystemClock.uptimeMillis()
		updateWidgets(nightMode)
		val rowHeight = ROW_HEIGHT_DP * density
		val rows = min(widgets.size, ((visibleArea.bottom - top) / rowHeight).toInt())
		if (rows <= 0) {
			return
		}
		val width = min(PANEL_WIDTH_DP * density, visibleArea.width() * MAX_WIDTH_RATIO)
		panelRect.set(right - width, top.toFloat(), right.toFloat(), top + rows * rowHeight)

		backgroundPaint.color = ContextCompat.getColor(app,
			if (nightMode) R.color.widget_background_color_dark else R.color.widget_background_color_light)
		dividerPaint.color = ColorUtilities.getDividerColor(app, nightMode)
		dividerPaint.strokeWidth = density
		valuePaint.color = ColorUtilities.getPrimaryTextColor(app, nightMode)
		unitsPaint.color = ColorUtilities.getSecondaryTextColor(app, nightMode)

		val corner = CORNER_RADIUS_DP * density
		canvas.drawRoundRect(panelRect, corner, corner, backgroundPaint)
		canvas.save()
		canvas.clipRect(panelRect)
		for (i in 0 until rows) {
			val rowTop = panelRect.top + i * rowHeight
			if (i > 0) {
				canvas.drawLine(panelRect.left, rowTop, panelRect.right, rowTop, dividerPaint)
			}
			drawRow(canvas, widgets[i], icons[i], rowTop, rowHeight, density)
		}
		canvas.restore()
	}

	private fun drawRow(canvas: Canvas, widget: CarWidget, icon: Drawable?, top: Float, rowHeight: Float, density: Float) {
		val padding = PADDING_DP * density
		val iconSize = ICON_SIZE_DP * density
		var x = panelRect.left + padding
		if (icon != null) {
			val iconTop = (top + (rowHeight - iconSize) / 2).toInt()
			icon.setBounds(x.toInt(), iconTop, (x + iconSize).toInt(), (iconTop + iconSize).toInt())
			icon.draw(canvas)
			x += iconSize + padding
		}
		val value = widget.value
		val units = widget.units
		valuePaint.textSize = VALUE_TEXT_SIZE_DP * density
		unitsPaint.textSize = UNITS_TEXT_SIZE_DP * density
		var gap = padding / 2
		val width = valuePaint.measureText(value) +
				if (units.isNullOrEmpty()) 0f else gap + unitsPaint.measureText(units)
		val available = panelRect.right - padding - x
		if (width > available) {
			val scale = available / width
			valuePaint.textSize *= scale
			unitsPaint.textSize *= scale
			gap *= scale
		}
		val baseline = top + (rowHeight - valuePaint.ascent() - valuePaint.descent()) / 2
		canvas.drawText(value, x, baseline, valuePaint)
		if (!units.isNullOrEmpty()) {
			canvas.drawText(units, x + valuePaint.measureText(value) + gap, baseline, unitsPaint)
		}
	}

	private fun updateWidgets(nightMode: Boolean) {
		val ids = app.settings.AA_WIDGETS.stringsList
		if (ids != widgetIds) {
			widgetIds = ids
			widgets = ids.orEmpty()
				.mapNotNull { WidgetType.getById(it) }
				.filter { it.isPurchased(app) }
				.mapNotNull { PluginsHelper.createCarWidget(it) }
			icons = emptyList()
		}
		if (icons.size != widgets.size || iconsNightMode != nightMode) {
			iconsNightMode = nightMode
			icons = widgets.map { AppCompatResources.getDrawable(app, it.widgetType.getIconId(nightMode)) }
		}
	}
}
