package net.osmand.plus.track.fragments

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.allViews
import androidx.core.view.doOnLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePaddingRelative
import androidx.core.widget.NestedScrollView
import androidx.fragment.app.FragmentManager
import androidx.gridlayout.widget.GridLayout
import com.github.mikephil.charting.charts.LineChart
import com.google.android.material.card.MaterialCardView
import net.osmand.data.RotatedTileBox
import net.osmand.plus.R
import net.osmand.plus.base.BaseFullScreenFragment
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.mapcontextmenu.other.TrackDetailsMenu
import net.osmand.plus.myplaces.tracks.dialogs.GPXItemPagerAdapter
import net.osmand.plus.track.GpxBlockStatisticsBuilder
import net.osmand.plus.track.helpers.GpxDisplayItem
import net.osmand.plus.track.helpers.GpxUiHelper
import net.osmand.plus.track.helpers.SelectedGpxFile
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection
import net.osmand.plus.utils.InsetsUtils.InsetSide
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.views.layers.base.OsmandMapLayer.CustomMapObjects
import net.osmand.plus.widgets.dialogbutton.DialogButton
import net.osmand.plus.widgets.dialogbutton.DialogButtonType
import net.osmand.shared.gpx.GpxHelper
import net.osmand.util.Algorithms
import java.io.File
import java.util.Date

class TrackShareFragment : BaseFullScreenFragment() {

	private val layoutPref by lazy { settings.registerStringPreference("track_share_layout", RATIOS.first()).makeGlobal() }
	private val namePref by lazy { settings.registerBooleanPreference("track_share_name", true).makeGlobal() }
	private val graphPref by lazy { settings.registerBooleanPreference("track_share_graph", true).makeGlobal() }
	private val blocksPref by lazy { settings.registerStringPreference("track_share_blocks", null).makeGlobal() }

	val imageLayouts get() = if (wide) WIDE_LAYOUTS else RATIOS
	val imageLayout: String?
		get() {
			val saved = layoutPref.get()
			return if (saved.isEmpty()) null else saved.takeIf { it in imageLayouts } ?: imageLayouts.first()
		}
	val nameVisible: Boolean get() = namePref.get()
	val graphVisible: Boolean get() = graphPref.get()
	val visibleBlocks = HashSet<Int>()
	val blocks by lazy { createBlocks() }
	val hasGraph get() = gpxItem?.chartTypes != null

	private var wide = false
	private var fittedLayout: String? = null
	private lateinit var selected: SelectedGpxFile
	private var gpxItem: GpxDisplayItem? = null
	private var graph: ShareGraph? = null
	private var initialMap: RotatedTileBox? = null
	private var initialTracks: CustomMapObjects<SelectedGpxFile>? = null
	private val mapButtons = ArrayList<MapButton>()

	private val trackMenu get() = targetFragment as? TrackMenuFragment
	private val trackName get() = GpxHelper.getGpxTitle(Algorithms.getFileWithoutDirs(selected.gpxFile.path))
	private val graphShown get() = graphVisible && hasGraph
	private val isText get() = imageLayout == null && !graphShown
	private val sideCard get() = imageLayout == HORIZONTAL && graphShown

	override fun getStatusBarColorId(): Int {
		AndroidUiHelper.setStatusBarContentColor(view, nightMode)
		return ColorUtilities.getListBgColorId(nightMode)
	}

	override fun getContentStatusBarNightMode() = nightMode

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = super.getInsetTargets()
		if (wide) {
			collection.removeType(InsetTarget.Type.LANDSCAPE_SIDES)
			collection.replace(InsetTarget.createBottomContainer(R.id.bottom_buttons_container).landscapeSides(InsetSide.BOTTOM))
		}
		return collection
	}

	override fun onApplyInsets(insets: WindowInsetsCompat) {
		super.onApplyInsets(insets)
		val sides = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
		val rtl = AndroidUtils.isLayoutRtl(app)
		view?.findViewById<View>(R.id.start_space)?.updateLayoutParams { width = if (rtl) sides.right else sides.left }
		view?.findViewById<View>(R.id.options_panel)?.apply {
			val end = if (rtl) sides.left else sides.right
			updatePaddingRelative(end = end)
			updateLayoutParams { width = dpToPx(OPTIONS_WIDTH_DP) + end }
		}
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		updateNightMode()
		selected = trackMenu?.selectedGpxFile ?: return null
		val savedBlocks = blocksPref.get()
		if (savedBlocks != null) {
			BLOCKS.keys.filterIndexedTo(visibleBlocks) { index, _ -> index.toString() in savedBlocks.split(",") }
		} else {
			visibleBlocks.addAll(BLOCKS.keys.take(DEFAULT_BLOCKS_COUNT))
			blocks.take(DEFAULT_BLOCKS_COUNT).mapTo(visibleBlocks) { it.imageResId }
		}

		val view = inflate(R.layout.fragment_track_share, container, false)
		wide = view.findViewById<View>(R.id.size_grid) != null
		AndroidUtils.addStatusBarPadding21v(requireMapActivity(), view)
		view.findViewById<View>(R.id.toolbar).setBackgroundColor(ColorUtilities.getListBgColor(app, nightMode))
		view.findViewById<TextView>(R.id.toolbar_title).apply {
			setText(R.string.shared_string_share)
			setTextColor(ColorUtilities.getPrimaryTextColor(app, nightMode))
		}
		view.findViewById<ImageButton>(R.id.close_button).apply {
			setImageDrawable(getContentIcon(R.drawable.ic_action_close))
			setOnClickListener { activity?.onBackPressedDispatcher?.onBackPressed() }
		}
		view.findViewById<ImageButton>(R.id.action_button).apply {
			isVisible = !wide
			setImageDrawable(getContentIcon(R.drawable.ic_action_settings_outlined))
			contentDescription = getString(R.string.shared_string_options)
			setOnClickListener { TrackShareOptionsBottomSheet.showInstance(parentFragmentManager, this@TrackShareFragment) }
		}
		setupButton(view, R.id.share_gpx_button, DialogButtonType.SECONDARY, R.string.share_as_gpx) {
			GpxUiHelper.saveAndShareGpxWithAppearance(app, requireActivity(), selected.gpxFile)
		}
		return view
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		val activity = mapActivity ?: return
		initialMap = activity.mapView.rotatedTileBox
		listOf(R.id.map_zoom_in_button, R.id.map_zoom_out_button, R.id.map_my_location_button).mapTo(mapButtons) { view.findViewById(it) }
		activity.mapLayers.mapControlsLayer.addCustomizedDefaultMapButtons(mapButtons)
		activity.mapLayers.contextMenuLayer.enterGpxDetailsMode()
		activity.mapLayers.locationLayer.setMarkerHidden(true)
		initialTracks = activity.mapLayers.gpxLayer.customObjectsDelegate
		activity.mapLayers.gpxLayer.customObjectsDelegate = CustomMapObjects<SelectedGpxFile>().apply {
			setCustomMapObjects(arrayListOf(selected))
		}

		gpxItem = GpxUiHelper.makeGpxDisplayItem(app, selected.gpxFile, TrackDetailsMenu.ChartPointLayer.GPX, selected.getTrackAnalysisToDisplay(app))?.also {
			GPXItemPagerAdapter.prepareGpxItemChartTypes(it, null, settings)
			it.locationOnMap = null
			val graphView = view.findViewById<View>(R.id.graph)
			(graphView.findViewById<View>(R.id.y_axis).parent as View).isVisible = false
			graphView.findViewById<View>(R.id.divider_bottom).isVisible = false
			graphView.findViewById<View>(R.id.top_bar_layout)?.isVisible = false
			graphView.findViewById<View>(R.id.main_view).apply {
				background = null
				setPadding(0, 0, 0, 0)
			}
			graph = ShareGraph(graphView).apply {
				mapActivity = activity
				setGpxItem(it)
				setSelectedGpxFile(selected)
				update()
			}
		}
		updateContent()
		view.findViewById<View>(R.id.content).addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
			if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
				v.post { updateSize() }
			}
		}
	}

	override fun onResume() {
		super.onResume()
		mapActivity?.mapLayers?.mapControlsLayer?.hideMapControls()
		app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
	}

	override fun onDestroyView() {
		super.onDestroyView()
		app.mapViewTrackingUtilities.mapDisplayPositionManager.restoreMapRatio()
		mapActivity?.let { activity ->
			activity.mapLayers.contextMenuLayer.exitGpxDetailsMode()
			activity.mapLayers.locationLayer.setMarkerHidden(false)
			activity.mapLayers.gpxLayer.customObjectsDelegate = initialTracks
			activity.mapLayers.gpxLayer.setTrackChartPoints(null)
			activity.mapLayers.mapControlsLayer.removeCustomMapButtons(mapButtons)
			activity.mapLayers.mapControlsLayer.showMapControlsIfHidden()
			initialMap?.let {
				activity.mapView.animatedDraggingThread.startMoving(it.latitude, it.longitude, it.zoom, it.zoomFloatPart.toFloat())
			}
		}
		mapButtons.clear()
		trackMenu?.show()
	}

	private fun setupButton(view: View, id: Int, type: DialogButtonType, titleId: Int, onClick: (View) -> Unit) {
		view.findViewById<DialogButton>(id).apply {
			setButtonType(type)
			setTitleId(titleId)
			setOnClickListener(onClick)
		}
	}

	fun selectImageLayout(value: String?) {
		if ((value == null) != (imageLayout == null)) {
			graphPref.set(value != null)
		}
		layoutPref.set(value ?: "")
		updateContent()
	}

	fun toggleName() {
		namePref.set(!nameVisible)
		updateContent()
	}

	fun toggleGraph() {
		graphPref.set(!graphVisible)
		updateContent()
	}

	fun toggleBlock(id: Int) {
		if (!visibleBlocks.remove(id)) {
			visibleBlocks.add(id)
		}
		blocksPref.set(BLOCKS.keys.withIndex().filter { it.value in visibleBlocks }.joinToString(",") { it.index.toString() })
		updateContent()
	}

	fun openGraphAxis() {
		view?.findViewById<View>(R.id.y_axis)?.performClick()
	}

	private fun createBlocks(): List<GpxBlockStatisticsBuilder.StatBlock> {
		val analysis = selected.getTrackSummaryAnalysisToDisplay(app) ?: return emptyList()
		val builder = GpxBlockStatisticsBuilder(app, selected, nightMode)
		builder.initItems(analysis)
		builder.prepareDataStartTime(Date(analysis.startTime))
		builder.prepareDataEndTime(Date(analysis.endTime))
		return builder.statBlocks.filter { it.imageResId in BLOCKS }.sortedBy { BLOCKS.keys.indexOf(it.imageResId) }
	}

	private fun updateContent() {
		val view = view ?: return
		view.findViewById<View>(R.id.map_window).isVisible = imageLayout != null
		view.findViewById<View>(R.id.card).isVisible = !isText
		view.findViewById<TextView>(R.id.text).apply {
			isVisible = isText
			text = getOverviewText()
		}
		setupButton(view, R.id.share_button, DialogButtonType.PRIMARY, if (isText) R.string.share_as_text else R.string.share_as_image) {
			if (isText) share(null) else shareImage()
		}
		view.findViewById<TextView>(R.id.name).apply {
			text = trackName
			isVisible = nameVisible
		}
		view.findViewById<View>(R.id.graph).isVisible = graphShown
		if (wide) {
			updateOptions(view) { openGraphAxis() }
		}
		updateSize()
	}

	fun updateOptions(view: View, onAxisClick: () -> Unit) {
		val theme = if (nightMode) R.style.OsmandMaterialDarkTheme else R.style.OsmandMaterialLightTheme
		val inflater = LayoutInflater.from(ContextThemeWrapper(requireContext(), theme))
		val size = view.findViewById<GridLayout>(R.id.size_grid)
		val information = view.findViewById<GridLayout>(R.id.information_grid)
		val graph = view.findViewById<GridLayout>(R.id.graph_grid)
		listOf(size, information, graph).forEach { it.removeAllViews() }

		fun addTile(grid: GridLayout, iconId: Int, title: String, checked: Boolean, onClick: () -> Unit) {
			val tile = inflater.inflate(R.layout.item_track_share_tile, grid, false)
			val card = tile.findViewById<MaterialCardView>(R.id.card)
			card.isChecked = checked
			card.findViewById<TextView>(R.id.title).apply {
				text = title
				isSingleLine = true
				ellipsize = TextUtils.TruncateAt.END
			}
			card.findViewById<ImageView>(R.id.icon).setImageDrawable(uiUtilities.getIcon(iconId, ColorUtilities.getActiveIconColorId(nightMode)))
			card.setOnClickListener {
				onClick()
				updateOptions(view, onAxisClick)
			}
			grid.addView(tile)
		}

		imageLayouts.forEach { layout ->
			val (iconId, title) = when (layout) {
				"1:1" -> R.drawable.ic_action_ratio_square to layout
				"16:9" -> R.drawable.ic_action_ratio_wide to layout
				HORIZONTAL -> R.drawable.ic_action_ratio_wide to getString(R.string.image_layout_horizontal)
				VERTICAL -> R.drawable.ic_action_ratio_tall to getString(R.string.image_layout_vertical)
				else -> R.drawable.ic_action_read_text to getString(R.string.shared_string_none)
			}
			addTile(size, iconId, title, imageLayout == layout) { selectImageLayout(layout) }
		}
		addTile(information, R.drawable.ic_action_name_field, getString(R.string.shared_string_name), nameVisible) { toggleName() }
		blocks.forEach {
			addTile(information, it.imageResId, it.title, it.imageResId in visibleBlocks) { toggleBlock(it.imageResId) }
		}
		view.findViewById<View>(R.id.graph_title).isVisible = hasGraph
		if (hasGraph) {
			addTile(graph, R.drawable.ic_action_elevation_profile, getString(R.string.shared_string_graph), graphVisible) { toggleGraph() }
			addTile(graph, R.drawable.ic_action_settings_outlined, getString(R.string.graph_axis), false, onAxisClick)
		}
	}

	private fun updateStatistics(grid: GridLayout, columns: Int) {
		grid.removeAllViews()
		grid.columnCount = columns
		blocks.filter { it.imageResId in visibleBlocks }.forEach {
			val block = inflate(R.layout.item_track_share_block, grid, false)
			block.findViewById<TextView>(R.id.value).text = it.value
			block.findViewById<TextView>(R.id.title).text = it.title
			block.findViewById<ImageView>(R.id.image).setImageDrawable(getContentIcon(it.imageResId))
			grid.addView(block)
		}
	}

	private fun updateSize() {
		val content = view?.findViewById<View>(R.id.content)?.takeIf { it.width > 0 } ?: return
		val window = content.findViewById<View>(R.id.map_window)
		val layout = imageLayout
		val sideCard = sideCard
		val flat = layout == HORIZONTAL && !sideCard
		val maxWidth = content.width
		val maxHeight = content.height
		val sideCardWidth = maxOf(maxWidth * SIDE_CARD_PART, minOf(dpToPx(MIN_SIDE_CARD_WIDTH_DP).toFloat(), maxWidth / 2f)).toInt()

		var cardWidth = maxWidth
		var mapWidth = 0
		var mapHeight = 0
		when {
			layout == null -> if (wide) cardWidth = minOf(maxWidth, dpToPx(MAX_CARD_WIDTH_DP))
			sideCard -> {
				cardWidth = minOf(sideCardWidth, dpToPx(MAX_CARD_WIDTH_DP))
				mapWidth = minOf(maxHeight, maxWidth - cardWidth)
				mapHeight = mapWidth
			}
			!flat -> {
				val (x, y) = if (wide) listOf(1, 1) else layout.split(":").map(String::toInt)
				mapWidth = minOf(maxWidth, (maxHeight * (if (wide) MAX_WIDE_MAP_PART else MAX_MAP_PART) * x / y).toInt())
				mapHeight = mapWidth * y / x
				cardWidth = mapWidth
			}
		}
		val card = content.findViewById<View>(R.id.card)
		if (wide) {
			card.findViewById<View>(R.id.graph).updateLayoutParams {
				height = minOf((cardWidth * GRAPH_ASPECT).toInt(), dpToPx(MAX_GRAPH_HEIGHT_DP))
			}
		}
		updateStatistics(card.findViewById(R.id.statistics), when {
			flat && cardWidth >= dpToPx(MIN_ROW_WIDTH_DP) -> 6
			sideCard || cardWidth < dpToPx(MIN_THREE_COLUMNS_WIDTH_DP) -> 2
			else -> 3
		})
		card.measure(View.MeasureSpec.makeMeasureSpec(cardWidth, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED)
		if (sideCard) {
			mapHeight = card.measuredHeight.coerceIn(mapHeight, maxHeight)
		} else if (flat) {
			mapHeight = minOf(maxHeight - card.measuredHeight, maxWidth * 9 / 16)
			mapWidth = minOf(maxWidth, mapHeight * 2)
			cardWidth = mapWidth
		}
		val centered = sideCard || flat
		content.findViewById<View>(R.id.top_space).isVisible = centered
		content.findViewById<View>(R.id.bottom_space).isVisible = centered
		content.findViewById<View>(R.id.row).updateLayoutParams<LinearLayout.LayoutParams> {
			height = if (sideCard) mapHeight else if (flat) mapHeight + card.measuredHeight else 0
			weight = if (centered) 0f else 1f
		}
		content.findViewById<LinearLayout>(R.id.picture).apply {
			orientation = if (sideCard) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
			updateLayoutParams { width = if (sideCard) mapWidth + cardWidth else cardWidth }
		}
		content.findViewById<NestedScrollView>(R.id.card_scroll).apply {
			isFillViewport = sideCard
			updateLayoutParams {
				width = if (sideCard) 0 else ViewGroup.LayoutParams.MATCH_PARENT
				height = if (sideCard) ViewGroup.LayoutParams.MATCH_PARENT else 0
			}
		}
		if (layout != null) {
			window.updateLayoutParams {
				width = mapWidth
				height = mapHeight
			}
			window.doOnLayout { it.post { fitTrack(it, "$layout $flat") } }
		}
	}

	private fun fitTrack(window: View, layout: String) {
		val mapView = mapActivity?.mapView ?: return
		if (!isAdded) {
			return
		}
		val tileBox = mapView.rotatedTileBox
		val location = IntArray(2).also { window.getLocationInWindow(it) }
		app.mapViewTrackingUtilities.mapDisplayPositionManager.setCustomMapRatio(
			(location[0] + window.width / 2f) / tileBox.pixWidth, (location[1] + window.height / 2f) / tileBox.pixHeight)
		if (fittedLayout == layout) {
			mapView.refreshMap()
			return
		}
		fittedLayout = layout
		val rect = selected.gpxFile.getRect()
		mapView.fitRectToMapCenter(rect.left, rect.right, rect.top, rect.bottom, window.width, window.height)
	}

	private fun getOverviewText(): String {
		val lines = blocks.filter { it.imageResId in visibleBlocks }.map {
			"${BLOCKS[it.imageResId]} " + getString(R.string.ltr_or_rtl_combine_via_colon, it.title, it.value)
		}
		return ((if (nameVisible) listOf("\uD83D\uDDFA\uFE0F $trackName") else emptyList()) + lines).joinToString("\n")
	}

	private fun shareImage() {
		val window = view?.findViewById<View>(R.id.map_window) ?: return
		if (imageLayout == null) {
			shareImage(null)
			return
		}
		val surface = activity?.window?.decorView?.allViews?.firstOrNull { it is SurfaceView && it.isShown } as? SurfaceView ?: return
		val start = IntArray(2).also { window.getLocationInWindow(it) }
		val origin = IntArray(2).also { surface.getLocationInWindow(it) }
		val area = Rect(0, 0, window.width, window.height).apply { offset(start[0] - origin[0], start[1] - origin[1]) }
		val map = Bitmap.createBitmap(window.width, window.height, Bitmap.Config.ARGB_8888)
		PixelCopy.request(surface, area, map, { result ->
			if (result == PixelCopy.SUCCESS && isAdded) {
				shareImage(map)
			}
		}, Handler(Looper.getMainLooper()))
	}

	private fun shareImage(map: Bitmap?) {
		val view = view ?: return
		val card = view.findViewById<View>(R.id.card)
		val cardX = if (sideCard) map?.width ?: 0 else 0
		val cardY = if (sideCard) 0 else map?.height ?: 0
		val image = Bitmap.createBitmap(cardX + card.width, maxOf(cardY + card.height, map?.height ?: 0), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(image)
		canvas.drawColor(ColorUtilities.getListBgColor(app, nightMode))
		if (map != null) {
			val controls = view.findViewById<View>(R.id.map_hud_controls)
			canvas.drawBitmap(map, 0f, 0f, null)
			controls.isInvisible = true
			view.findViewById<View>(R.id.map_window).draw(canvas)
			controls.isInvisible = false
		}
		canvas.translate(cardX.toFloat(), cardY.toFloat())
		card.draw(canvas)
		val file = File(File(app.cacheDir, "share").apply { mkdirs() }, "$trackName.jpg")
		file.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 92, it) }
		share(file)
	}

	private fun share(image: File?) {
		val intent = Intent(Intent.ACTION_SEND)
			.setType(if (image != null) "image/jpeg" else "text/plain")
			.putExtra(Intent.EXTRA_TEXT, getOverviewText())
		image?.let {
			intent.putExtra(Intent.EXTRA_STREAM, AndroidUtils.getUriForFile(app, it))
			intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
		}
		AndroidUtils.startActivityIfSafe(requireActivity(), intent, Intent.createChooser(intent, getString(R.string.shared_string_share)))
	}

	private class ShareGraph(private val graphView: View) : TrackDetailsMenu() {

		override fun update() = updateInfo(graphView, false)

		override fun shouldShowXAxisPoints() = false

		override fun refreshChart(chart: LineChart, fitTrackOnMap: Boolean, forceFit: Boolean, recalculateXAxis: Boolean) =
			super.refreshChart(chart, false, forceFit, recalculateXAxis)
	}

	companion object {
		private val TAG: String = TrackShareFragment::class.java.simpleName
		private const val DEFAULT_BLOCKS_COUNT = 6
		private const val OPTIONS_WIDTH_DP = 340f
		private const val MAX_MAP_PART = 0.62f
		private const val MAX_WIDE_MAP_PART = 0.58f
		private const val SIDE_CARD_PART = 0.4f
		private const val MIN_SIDE_CARD_WIDTH_DP = 280f
		private const val MAX_CARD_WIDTH_DP = 400f
		private const val MIN_THREE_COLUMNS_WIDTH_DP = 340f
		private const val MIN_ROW_WIDTH_DP = 780f
		private const val GRAPH_ASPECT = 0.42f
		private const val MAX_GRAPH_HEIGHT_DP = 160f
		private const val HORIZONTAL = "horizontal"
		private const val VERTICAL = "vertical"

		private val RATIOS = listOf("1:1", "16:9", null)
		private val WIDE_LAYOUTS = listOf(HORIZONTAL, VERTICAL, null)

		private val BLOCKS = linkedMapOf(
			R.drawable.ic_action_track_16 to "\uD83D\uDCCF",
			R.drawable.ic_action_time_span_16 to "\u23F1\uFE0F",
			R.drawable.ic_action_speed_16 to "\u26A1",
			R.drawable.ic_action_altitude_ascent_16 to "\u2197\uFE0F",
			R.drawable.ic_action_altitude_descent_16 to "\u2198\uFE0F",
			R.drawable.ic_action_time_start_16 to "\uD83D\uDCC5",
			R.drawable.ic_action_time_moving_16 to "\uD83D\uDC5F",
			R.drawable.ic_action_max_speed_16 to "\uD83D\uDE80",
			R.drawable.ic_action_altitude_range_16 to "\u26F0\uFE0F",
			R.drawable.ic_action_time_end_16 to "\uD83C\uDFC1")

		@JvmStatic
		fun showInstance(manager: FragmentManager, target: TrackMenuFragment) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				val fragment = TrackShareFragment()
				fragment.setTargetFragment(target, 0)
				manager.beginTransaction()
					.add(R.id.fragmentContainer, fragment, TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss()
			}
		}
	}
}
