package net.osmand.plus.views.controls.maphudbuttons

import android.content.Context
import android.util.AttributeSet
import android.widget.ImageView
import android.widget.ImageView.ScaleType
import net.osmand.plus.R
import net.osmand.plus.quickaction.ButtonAppearanceParams
import net.osmand.plus.quickaction.ButtonAppearanceParams.Companion.OPAQUE_ALPHA
import net.osmand.plus.quickaction.ButtonAppearanceParams.Companion.ROUND_RADIUS_DP
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.views.layers.base.OsmandMapLayer
import net.osmand.plus.views.mapwidgets.configure.buttons.MapButtonState
import kotlin.math.roundToInt

class TrackMapSyncButton : MapButton {

	private var inSync = false
	private var toolbarButton = false

	constructor(context: Context) : super(context)

	constructor(context: Context, attrs: AttributeSet?) : super(context, attrs) {
		readAttributes(context, attrs)
	}

	constructor(context: Context, attrs: AttributeSet?, defStyleAttr: Int) : super(context, attrs, defStyleAttr) {
		readAttributes(context, attrs)
	}

	private fun readAttributes(context: Context, attrs: AttributeSet?) {
		val array = context.obtainStyledAttributes(attrs, R.styleable.TrackMapSyncButton)
		toolbarButton = array.getBoolean(R.styleable.TrackMapSyncButton_toolbarButton, false)
		array.recycle()
		if (toolbarButton) {
			shadowPadding = resources.getDimension(R.dimen.map_button_inset_shadow)
			val padding = shadowPadding.toInt()
			setPadding(padding, padding, padding, padding)
		}
	}

	override fun setupImageView(context: Context, attrs: AttributeSet?, defStyleAttr: Int, defStyleRes: Int): ImageView {
		return super.setupImageView(context, null, 0, 0)
	}

	override fun getButtonState(): MapButtonState? {
		return null
	}

	override fun getAppearanceParams(): ButtonAppearanceParams {
		if (toolbarButton) {
			val sizePx = resources.getDimensionPixelSize(R.dimen.route_info_toolbar_button_size) - 2 * shadowPadding.toInt()
			return ButtonAppearanceParams(ICON_NAME, AndroidUtils.pxToDpF(context, sizePx).roundToInt(), OPAQUE_ALPHA, ROUND_RADIUS_DP)
		}
		val params = app.mapButtonsHelper.zoomInButtonState.createAppearanceParams(nightMode)
		return ButtonAppearanceParams(ICON_NAME, params.size, params.opacity, params.cornerRadius)
	}

	fun setInSync(inSync: Boolean) {
		this.inSync = inSync
		isSelected = inSync
		update()
	}

	override fun update() {
		updateColors(nightMode)
		val params = getAppearanceParams()
		if (invalidated || appearanceParams != params) {
			appearanceParams = params
			invalidated = false
			updateContent()
		}
	}

	override fun updateColors(nightMode: Boolean) {
		val iconColor = if (inSync) {
			ColorUtilities.getColor(context, R.color.color_myloc_distance)
		} else {
			ColorUtilities.getMapButtonIconColor(context, nightMode)
		}
		setIconColor(iconColor)
		setBackgroundColors(
			ColorUtilities.getMapButtonBackgroundColor(context, nightMode),
			ColorUtilities.getMapButtonBackgroundPressedColor(context, nightMode)
		)
	}

	override fun updateIcon() {
		val iconId = R.drawable.ic_action_center_on_track
		val painted = if (iconColor != 0) uiUtilities.getPaintedIcon(iconId, iconColor) else uiUtilities.getIcon(iconId)
		if (painted != null) {
			OsmandMapLayer.setMapButtonIcon(imageView, AndroidUtils.getDrawableForDirection(app, painted), ScaleType.CENTER)
		}
	}

	override fun shouldShow(): Boolean {
		return true
	}

	companion object {
		private const val ICON_NAME = "ic_action_center_on_track"
	}
}
