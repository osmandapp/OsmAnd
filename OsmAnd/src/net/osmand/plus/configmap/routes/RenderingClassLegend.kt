package net.osmand.plus.configmap.routes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathEffect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import net.osmand.binary.BinaryMapDataObject
import net.osmand.binary.BinaryMapIndexReader.MapIndex
import net.osmand.plus.OsmandApplication
import net.osmand.plus.R
import net.osmand.plus.render.OsmandRenderer
import net.osmand.plus.render.RenderingIcons
import net.osmand.plus.render.TextDrawInfo
import net.osmand.plus.render.TextRenderer
import net.osmand.plus.settings.enums.ThemeUsageContext
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.render.RenderingClass
import net.osmand.render.RenderingRuleSearchRequest
import net.osmand.render.RenderingRuleStorageProperties
import net.osmand.render.RenderingRulesStorage

class RenderingClassLegend(private val app: OsmandApplication, private val uiNightMode: Boolean) {

	private val legendWidth = app.resources.getDimensionPixelSize(R.dimen.rendering_class_legend_width)
	private val renderer = object : OsmandRenderer(app) {
		override fun getDashEffect(rc: RenderingContext, cachedValues: FloatArray, st: Float): PathEffect =
			super.getDashEffect(rc, shortenGap(cachedValues), st)
	}
	private val textRenderer = TextRenderer(app)
	private val renderingContext = OsmandRenderer.RenderingContext(app).apply {
		setDensityValue(app.resources.displayMetrics.density)
	}
	private val request: RenderingRuleSearchRequest? = createRequest()

	fun createIcon(renderingClass: RenderingClass): Drawable? {
		val request = request ?: return null
		val tags = parseLegendObject(renderingClass.legendObject)
		if (tags.isEmpty()) {
			return null
		}
		val lineFound = searchLine(request, tags)
		if (lineFound && hasColor(request)) {
			return BitmapDrawable(app.resources, drawLine(request))
		}
		val text = searchText(request, tags)
		return when {
			text != null -> BitmapDrawable(app.resources, drawText(request, text))
			lineFound -> createNeutralIcon()
			else -> null
		}
	}

	private fun searchLine(request: RenderingRuleSearchRequest, tags: List<Pair<String, String>>): Boolean {
		val (tag, value) = tags.first()
		request.setInitialTagValueZoom(tag, value, LEGEND_ZOOM, createMapObject(tags))
		request.setIntFilter(request.ALL.R_LAYER, 0)
		setLegendFilter(request, true)
		return request.search(RenderingRulesStorage.LINE_RULES)
	}

	private fun setLegendFilter(request: RenderingRuleSearchRequest, legend: Boolean) {
		request.ALL.get(LEGEND_ATTR)?.let { request.setBooleanFilter(it, legend) }
	}

	private fun searchText(request: RenderingRuleSearchRequest, tags: List<Pair<String, String>>): String? {
		val (tag, value) = tags.first()
		val mapObject = createMapObject(tags)
		return tags.drop(1).firstOrNull { (nameTag, name) ->
			request.setInitialTagValueZoom(tag, value, LEGEND_TEXT_ZOOM, mapObject)
			setLegendFilter(request, false)
			request.setIntFilter(request.ALL.R_TEXT_LENGTH, name.length)
			request.setStringFilter(request.ALL.R_NAME_TAG, nameTag)
			request.search(RenderingRulesStorage.TEXT_RULES) && request.getFloatPropertyValue(request.ALL.R_TEXT_SIZE) > 0
		}?.second
	}

	fun createNeutralIcon(): Drawable = BitmapDrawable(app.resources, drawBadge { canvas, width, height ->
		val size = AndroidUtils.dpToPx(app, 18f)
		val left = (width - size) / 2
		val top = (height - size) / 2
		app.uiUtilities.getIcon(R.drawable.ic_action_map_routes, R.color.icon_color_default_light)?.apply {
			setBounds(left, top, left + size, top + size)
			draw(canvas)
		}
	})

	private fun createRequest(): RenderingRuleSearchRequest? {
		val storage = app.rendererRegistry.currentSelectedRenderer ?: return null
		val mapNightMode = app.daynightHelper.isNightMode(ThemeUsageContext.MAP)
		val request = app.resourceManager.renderer.getSearchRequestWithAppliedCustomRules(storage, mapNightMode)
		for (name in storage.renderingClasses.keys) {
			if (!name.contains(COLOR_CLASS)) {
				request.setClassProperty(name, "true")
			}
		}
		request.saveState()
		if (request.searchRenderingAttribute(RenderingRuleStorageProperties.A_DEFAULT_COLOR)) {
			renderingContext.defaultColor = ColorUtilities.removeAlpha(request.getIntPropertyValue(request.ALL.R_ATTR_COLOR_VALUE))
		}
		return request
	}

	private fun hasColor(request: RenderingRuleSearchRequest): Boolean = with(request.ALL) {
		listOf(R_COLOR__2, R_COLOR__1, R_COLOR_0, R_COLOR, R_COLOR_2, R_COLOR_3, R_COLOR_4, R_COLOR_5)
	}.any { request.isSpecified(it) }

	private fun parseLegendObject(legendObject: String?): List<Pair<String, String>> =
		legendObject.orEmpty().split(';')
			.filter { it.contains('=') }
			.map { it.substringBefore('=') to it.substringAfter('=') }

	private fun createMapObject(tags: List<Pair<String, String>>): BinaryMapDataObject {
		val mapIndex = MapIndex()
		tags.forEachIndexed { index, (tag, value) -> mapIndex.initMapEncodingRule(0, index + 1, tag, value) }
		val additionalTypes = IntArray(tags.size - 1) { it + 2 }
		return BinaryMapDataObject(1, intArrayOf(0, 0, 1, 1), null, 2, false, intArrayOf(1), additionalTypes, 0, 0)
			.apply { setMapIndex(mapIndex) }
	}

	private fun drawLine(request: RenderingRuleSearchRequest): Bitmap = drawBadge { canvas, width, height ->
		val line = Path()
		line.moveTo(getLineStart(request), height / 2f)
		line.lineTo(width.toFloat(), height / 2f)
		renderer.drawLineLayers(canvas, line, request, renderingContext)
	}

	private fun getLineStart(request: RenderingRuleSearchRequest): Float {
		val dash = with(request.ALL) { listOf(R_PATH_EFFECT, R_PATH_EFFECT_3) }
			.firstNotNullOfOrNull { request.getStringPropertyValue(it) }.orEmpty()
			.split('_').mapNotNull { it.toFloatOrNull() }
		val sparse = dash.size == 2 && renderingContext.getDensityValue(dash.sum()) > legendWidth / LEGEND_DASH_COUNT
		return if (sparse) (legendWidth / LEGEND_DASH_COUNT - renderingContext.getDensityValue(dash[0])) / 2 else 0f
	}

	private fun shortenGap(dashes: FloatArray): FloatArray {
		if (dashes.size != 4) {
			return dashes
		}
		val dash = renderingContext.getDensityValue(dashes[0]) + dashes[1]
		val gap = renderingContext.getDensityValue(dashes[2]) + dashes[3]
		val period = legendWidth / LEGEND_DASH_COUNT
		return if (dash < period && dash + gap > period) floatArrayOf(0f, dash, 0f, period - dash) else dashes
	}

	private fun drawText(request: RenderingRuleSearchRequest, name: String): Bitmap = drawBadge { canvas, width, height ->
		val text = TextDrawInfo(name)
		text.fillProperties(renderingContext, request, width / 2f, 0f)
		textRenderer.updateTextPaint(text, renderingContext)
		val paint = textRenderer.paintText
		text.centerY = height / 2f - (paint.ascent() + paint.descent()) / 2
		RenderingIcons.getDrawableIcon(app, text.shieldRes, true)?.let { shield ->
			val scale = minOf(1f, height.toFloat() / shield.intrinsicHeight)
			canvas.scale(scale, scale, width / 2f, height / 2f)
			val left = (width - shield.intrinsicWidth) / 2
			val top = (height - shield.intrinsicHeight) / 2
			shield.setBounds(left, top, left + shield.intrinsicWidth, top + shield.intrinsicHeight)
			shield.draw(canvas)
		}
		textRenderer.drawWrappedText(canvas, text, paint.textSize)
	}

	private fun drawBadge(drawContent: (Canvas, Int, Int) -> Unit): Bitmap {
		val width = legendWidth
		val height = app.resources.getDimensionPixelSize(R.dimen.standard_icon_size)
		val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)

		val stroke = AndroidUtils.dpToPxF(app, 1f)
		val radius = AndroidUtils.dpToPxF(app, 4f)
		val bounds = RectF(stroke / 2, stroke / 2, width - stroke / 2, height - stroke / 2)
		val paint = Paint(Paint.ANTI_ALIAS_FLAG)
		paint.color = renderingContext.defaultColor
		canvas.drawRoundRect(bounds, radius, radius, paint)

		canvas.save()
		canvas.clipPath(Path().apply { addRoundRect(bounds, radius, radius, Path.Direction.CW) })
		drawContent(canvas, width, height)
		canvas.restore()

		paint.style = Paint.Style.STROKE
		paint.strokeWidth = stroke
		paint.color = ColorUtilities.getDividerColor(app, uiNightMode)
		canvas.drawRoundRect(bounds, radius, radius, paint)
		return bitmap
	}

	companion object {
		private const val LEGEND_ZOOM = 16
		private const val LEGEND_DASH_COUNT = 3f
		private const val LEGEND_ATTR = "legend"
		private const val LEGEND_TEXT_ZOOM = 14
		private const val COLOR_CLASS = ".color"
	}
}
