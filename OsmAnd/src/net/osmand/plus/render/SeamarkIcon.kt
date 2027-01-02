package net.osmand.plus.render

import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import net.osmand.plus.OsmandApplication
import net.osmand.render.RenderingRuleSearchRequest

class SeamarkIcon(private val app: OsmandApplication) {

	fun getDrawable(tags: Map<String, String>): Drawable? {
		if (tags[SEAMARK_TYPE_TAG].isNullOrEmpty()) {
			return null
		}
		val layers = getLayers(tags).mapNotNull {
			RenderingIcons.getDrawableIcon(app, it, true)?.constantState?.newDrawable(app.resources)?.mutate()
		}
		if (layers.isEmpty()) {
			return null
		}
		return LayerDrawable(layers.toTypedArray()).apply {
			for (i in layers.indices) {
				setLayerGravity(i, Gravity.CENTER)
			}
		}
	}

	private fun getLayers(tags: Map<String, String>): List<String> {
		val registry = app.rendererRegistry
		val storage = registry.currentSelectedRenderer
		val layers = storage?.let {
			RenderingRuleSearchRequest.initWithCustomProperties(it, ICON_ZOOM, null)
				.searchIconLayers(SEAMARK_TYPE_TAG, tags, ICON_ZOOM)
		}
		if (!layers.isNullOrEmpty()) {
			return layers
		}
		val nautical = registry.getRenderer(RendererRegistry.NAUTICAL_RENDER) ?: return emptyList()
		return RenderingRuleSearchRequest.initWithCustomProperties(nautical, ICON_ZOOM, null)
			.searchIconLayers(SEAMARK_TYPE_TAG, tags, ICON_ZOOM)
	}

	companion object {
		private const val SEAMARK_TYPE_TAG = "seamark:type"
		private const val ICON_ZOOM = 17
	}
}
