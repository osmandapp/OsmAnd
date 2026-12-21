package net.osmand.plus.auto

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.View.MeasureSpec
import net.osmand.plus.OsmandApplication
import net.osmand.plus.settings.backend.ApplicationMode
import net.osmand.plus.settings.enums.ScreenLayoutMode
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings
import net.osmand.plus.views.mapwidgets.MapWidgetInfo
import net.osmand.plus.views.mapwidgets.MapWidgetRegistry
import net.osmand.plus.views.mapwidgets.WidgetsInitializer
import net.osmand.plus.views.mapwidgets.WidgetsPanel
import net.osmand.plus.views.mapwidgets.appearance.ResolvedPanelAppearance
import net.osmand.plus.views.mapwidgets.widgets.MapWidget
import kotlin.math.min

/**
 * The right widgets panel of the Android Auto layout ([ScreenLayoutMode.CAR]), drawn over the map
 * of the car screen. The widgets are the phone widgets, created without a map activity: their
 * views are laid out at the phone width and scaled to the panel. Rows that do not fit are cut off.
 */
class CarWidgetsPanel(private val app: OsmandApplication) {

	companion object {
		private const val PANEL_WIDTH_DP = 180f
		private const val MAX_WIDTH_RATIO = 0.25f
		private const val WIDGET_WIDTH_DP = 140f
		private const val CORNER_RADIUS_DP = 8f
		private const val BORDER_WIDTH_DP = 1f
		private const val CHECK_SETTINGS_INTERVAL_MS = 1000L
		private const val REFRESH_INTERVAL_MS = 3000L
		private val PANELS = listOf(WidgetsPanel.RIGHT)
	}

	private val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
	private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
	private val panelRect = RectF()

	private var widgets: List<MapWidget> = emptyList()
	private var settingsKey: String? = null
	private var lastSettingsCheck = 0L
	private var appearance: ResolvedPanelAppearance? = null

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

	/**
	 * The car surface is redrawn only when the map changes: redraw it at least every few seconds,
	 * so the values do not freeze while the map stands still.
	 */
	fun startRefresh(refreshFrame: Runnable) {
		this.refreshFrame = refreshFrame
		handler.removeCallbacks(refreshTask)
		handler.postDelayed(refreshTask, REFRESH_INTERVAL_MS)
	}

	fun stopRefresh() {
		handler.removeCallbacks(refreshTask)
		refreshFrame = null
	}

	fun draw(canvas: Canvas, visibleArea: Rect, top: Int, right: Int, carDensity: Float, drawSettings: DrawSettings) {
		lastDrawTime = SystemClock.uptimeMillis()
		updateWidgets()
		if (widgets.isEmpty()) {
			return
		}
		val appearance = updateAppearance(drawSettings)
		val widgetWidth = (WIDGET_WIDTH_DP * app.resources.displayMetrics.density).toInt()
		val panelWidth = min(PANEL_WIDTH_DP * carDensity, visibleArea.width() * MAX_WIDTH_RATIO)
		val scale = panelWidth / widgetWidth
		val maxBottom = visibleArea.bottom.toFloat()

		val rows = ArrayList<View>()
		var bottom = top.toFloat()
		for (widget in widgets) {
			widget.updateInfo(drawSettings)
			val view = widget.view
			if (view.visibility != View.VISIBLE) {
				continue
			}
			view.measure(MeasureSpec.makeMeasureSpec(widgetWidth, MeasureSpec.EXACTLY),
				MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
			if (view.measuredHeight <= 0) {
				continue
			}
			val height = view.measuredHeight * scale
			if (bottom + height > maxBottom) {
				// rows that do not fit are cut off
				break
			}
			view.layout(0, 0, widgetWidth, view.measuredHeight)
			rows.add(view)
			bottom += height
		}
		if (rows.isEmpty()) {
			return
		}
		panelRect.set(right - panelWidth, top.toFloat(), right.toFloat(), bottom)
		drawBackground(canvas, appearance, carDensity)

		canvas.save()
		canvas.clipRect(panelRect)
		var rowTop = panelRect.top
		for ((index, view) in rows.withIndex()) {
			if (index > 0) {
				canvas.drawLine(panelRect.left, rowTop, panelRect.right, rowTop, dividerPaint)
			}
			canvas.save()
			canvas.translate(panelRect.left, rowTop)
			canvas.scale(scale, scale)
			view.draw(canvas)
			canvas.restore()
			rowTop += view.measuredHeight * scale
		}
		canvas.restore()
	}

	private fun drawBackground(canvas: Canvas, appearance: ResolvedPanelAppearance, carDensity: Float) {
		backgroundPaint.color = appearance.background.color
		borderPaint.color = appearance.panelBorderColor
		borderPaint.strokeWidth = BORDER_WIDTH_DP * carDensity
		dividerPaint.color = appearance.dividerColor
		dividerPaint.strokeWidth = BORDER_WIDTH_DP * carDensity
		val corner = CORNER_RADIUS_DP * carDensity
		canvas.drawRoundRect(panelRect, corner, corner, backgroundPaint)
		canvas.drawRoundRect(panelRect, corner, corner, borderPaint)
	}

	private fun updateAppearance(drawSettings: DrawSettings): ResolvedPanelAppearance {
		var appearance = this.appearance
		if (appearance == null || appearance.nightMode != drawSettings.isNightMode) {
			appearance = app.panelAppearanceSettingsManager.resolveCommitted(WidgetsPanel.RIGHT,
				ScreenLayoutMode.CAR, drawSettings.isNightMode, false, app.resources.displayMetrics.density)
			widgets.forEach { it.applyPanelAppearance(appearance) }
			this.appearance = appearance
		}
		return appearance
	}

	/**
	 * Recreates the widgets when the profile or the Android Auto layout of the Configure screen changes.
	 */
	private fun updateWidgets() {
		val now = SystemClock.uptimeMillis()
		if (settingsKey != null && now - lastSettingsCheck < CHECK_SETTINGS_INTERVAL_MS) {
			return
		}
		lastSettingsCheck = now
		val appMode = app.settings.applicationMode
		val key = getSettingsKey(appMode)
		if (key != settingsKey) {
			settingsKey = key
			widgets = createWidgets(appMode)
			appearance = null
		}
	}

	private fun createWidgets(appMode: ApplicationMode): List<MapWidget> {
		val registry = app.osmandMap.mapLayers.mapWidgetRegistry
		val widgetInfos = WidgetsInitializer.createCarControls(app, appMode)
		val filter = MapWidgetRegistry.ENABLED_MODE or MapWidgetRegistry.AVAILABLE_MODE or
				MapWidgetRegistry.MATCHING_PANELS_MODE
		return registry.getFilteredWidgets(widgetInfos, appMode, ScreenLayoutMode.CAR, filter, PANELS)
			.map(MapWidgetInfo::widget)
	}

	private fun getSettingsKey(appMode: ApplicationMode): String {
		val settings = app.settings
		val layoutMode = ScreenLayoutMode.CAR
		return listOf(
			appMode.stringKey,
			settings.getMapInfoControls(layoutMode).getModeValue(appMode),
			settings.getCustomWidgetsKeys(layoutMode).getModeValue(appMode),
			WidgetsPanel.RIGHT.getOrderPreference(settings, layoutMode).getModeValue(appMode)
		).joinToString("|")
	}
}
