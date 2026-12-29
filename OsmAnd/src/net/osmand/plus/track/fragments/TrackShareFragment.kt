package net.osmand.plus.track.fragments

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.allViews
import androidx.core.view.doOnLayout
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.FragmentManager
import androidx.gridlayout.widget.GridLayout
import com.github.mikephil.charting.charts.LineChart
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
import net.osmand.plus.views.controls.maphudbuttons.MapButton
import net.osmand.plus.widgets.dialogbutton.DialogButton
import net.osmand.plus.widgets.dialogbutton.DialogButtonType
import net.osmand.shared.gpx.GpxHelper
import net.osmand.util.Algorithms
import java.io.File
import java.util.Date

class TrackShareFragment : BaseFullScreenFragment() {

	var ratio: String? = RATIOS.first()
		private set
	var nameVisible = true
		private set
	var graphVisible = true
		private set
	val visibleBlocks = HashSet<Int>()
	val blocks by lazy { createBlocks() }
	val hasGraph get() = gpxItem?.chartTypes != null

	private lateinit var selected: SelectedGpxFile
	private var gpxItem: GpxDisplayItem? = null
	private var graph: ShareGraph? = null
	private var initialMap: RotatedTileBox? = null
	private val mapButtons = ArrayList<MapButton>()

	private val trackMenu get() = targetFragment as? TrackMenuFragment
	private val trackName get() = GpxHelper.getGpxTitle(Algorithms.getFileWithoutDirs(selected.gpxFile.path))
	private val isText get() = ratio == null && !(graphVisible && hasGraph)

	override fun getStatusBarColorId(): Int {
		AndroidUiHelper.setStatusBarContentColor(view, nightMode)
		return ColorUtilities.getListBgColorId(nightMode)
	}

	override fun getContentStatusBarNightMode() = nightMode

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
		updateNightMode()
		selected = trackMenu?.selectedGpxFile ?: return null
		if (savedInstanceState != null) {
			ratio = savedInstanceState.getString(RATIO_KEY)
			nameVisible = savedInstanceState.getBoolean(NAME_KEY)
			graphVisible = savedInstanceState.getBoolean(GRAPH_KEY)
			visibleBlocks.addAll(savedInstanceState.getIntegerArrayList(BLOCKS_KEY).orEmpty())
		} else {
			blocks.take(DEFAULT_BLOCKS_COUNT).mapTo(visibleBlocks) { it.imageResId }
		}

		val view = inflate(R.layout.fragment_track_share, container, false)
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
			isVisible = true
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

		gpxItem = GpxUiHelper.makeGpxDisplayItem(app, selected.gpxFile, TrackDetailsMenu.ChartPointLayer.GPX, selected.getTrackAnalysisToDisplay(app))?.also {
			GPXItemPagerAdapter.prepareGpxItemChartTypes(it, null, settings)
			it.locationOnMap = null
			val graphView = view.findViewById<View>(R.id.graph)
			(graphView.findViewById<View>(R.id.y_axis).parent as View).isVisible = false
			graphView.findViewById<View>(R.id.divider_bottom).isVisible = false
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
		view.findViewById<View>(R.id.content).doOnLayout { it.post { updateSize() } }
	}

	override fun onResume() {
		super.onResume()
		mapActivity?.mapLayers?.mapControlsLayer?.hideMapControls()
		app.mapViewTrackingUtilities.setMapLinkedToLocation(false)
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(RATIO_KEY, ratio)
		outState.putBoolean(NAME_KEY, nameVisible)
		outState.putBoolean(GRAPH_KEY, graphVisible)
		outState.putIntegerArrayList(BLOCKS_KEY, ArrayList(visibleBlocks))
	}

	override fun onDestroyView() {
		super.onDestroyView()
		app.mapViewTrackingUtilities.mapDisplayPositionManager.restoreMapRatio()
		mapActivity?.let { activity ->
			activity.mapLayers.contextMenuLayer.exitGpxDetailsMode()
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

	fun selectRatio(value: String?) {
		if ((value == null) != (ratio == null)) {
			graphVisible = value != null
		}
		ratio = value
		updateContent()
		updateSize()
	}

	fun toggleName() {
		nameVisible = !nameVisible
		updateContent()
	}

	fun toggleGraph() {
		graphVisible = !graphVisible
		updateContent()
	}

	fun toggleBlock(id: Int) {
		if (!visibleBlocks.remove(id)) {
			visibleBlocks.add(id)
		}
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
		view.findViewById<View>(R.id.map_window).isVisible = ratio != null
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
		val grid = view.findViewById<GridLayout>(R.id.statistics)
		grid.removeAllViews()
		blocks.filter { it.imageResId in visibleBlocks }.forEach {
			val block = inflate(R.layout.item_track_share_block, grid, false)
			block.findViewById<TextView>(R.id.value).text = it.value
			block.findViewById<TextView>(R.id.title).text = it.title
			block.findViewById<ImageView>(R.id.image).setImageDrawable(getContentIcon(it.imageResId))
			grid.addView(block)
		}
		view.findViewById<View>(R.id.graph).isVisible = graphVisible && hasGraph
	}

	private fun updateSize() {
		val content = view?.findViewById<View>(R.id.content) ?: return
		val window = content.findViewById<View>(R.id.map_window)
		var width = content.width
		ratio?.let {
			val (x, y) = it.split(":").map(String::toInt)
			width = minOf(width, (content.height * MAX_MAP_PART * x / y).toInt())
			window.updateLayoutParams { height = width * y / x }
		}
		content.findViewById<View>(R.id.picture).updateLayoutParams { this.width = width }
		if (ratio != null) {
			window.doOnLayout { it.post { fitTrack(it) } }
		}
	}

	private fun fitTrack(window: View) {
		val mapView = mapActivity?.mapView ?: return
		if (!isAdded) {
			return
		}
		val tileBox = mapView.rotatedTileBox
		val location = IntArray(2).also { window.getLocationInWindow(it) }
		app.mapViewTrackingUtilities.mapDisplayPositionManager.setCustomMapRatio(
			(location[0] + window.width / 2f) / tileBox.pixWidth, (location[1] + window.height / 2f) / tileBox.pixHeight)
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
		if (ratio == null) {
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
		val image = Bitmap.createBitmap(card.width, card.height + (map?.height ?: 0), Bitmap.Config.ARGB_8888)
		val canvas = Canvas(image)
		if (map != null) {
			val controls = view.findViewById<View>(R.id.map_hud_controls)
			canvas.drawBitmap(map, 0f, 0f, null)
			controls.isInvisible = true
			view.findViewById<View>(R.id.map_window).draw(canvas)
			controls.isInvisible = false
			canvas.translate(0f, map.height.toFloat())
		}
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
		private const val MAX_MAP_PART = 0.62f
		private const val RATIO_KEY = "ratio"
		private const val NAME_KEY = "name"
		private const val GRAPH_KEY = "graph"
		private const val BLOCKS_KEY = "blocks"

		val RATIOS = listOf("1:1", "16:9", null)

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
