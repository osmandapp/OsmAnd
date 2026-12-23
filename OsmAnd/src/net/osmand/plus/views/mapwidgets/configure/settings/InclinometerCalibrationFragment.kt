package net.osmand.plus.views.mapwidgets.configure.settings

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentManager
import com.google.android.material.button.MaterialButton
import net.osmand.plus.R
import net.osmand.plus.base.BaseMaterialFragment
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.InsetTarget
import net.osmand.plus.utils.InsetTargetsCollection
import net.osmand.plus.views.mapwidgets.WidgetType
import net.osmand.plus.views.mapwidgets.configure.settings.InclinometerWidgetInfoFragment.formatOffset
import net.osmand.plus.views.mapwidgets.utils.InclinometerSensor
import net.osmand.plus.views.mapwidgets.utils.InclinometerSensor.InclinometerListener
import net.osmand.plus.views.mapwidgets.widgets.InclinometerWidget
import net.osmand.plus.widgets.ui.GroupFooterView
import kotlin.math.abs

/**
 * Calibration screen of the inclinometer widgets: a live bubble level and
 * the Calibrate / Reset buttons. The calibration is shared by all inclinometer widgets.
 */
class InclinometerCalibrationFragment : BaseMaterialFragment(), InclinometerListener {

	companion object {
		val TAG: String = InclinometerCalibrationFragment::class.java.simpleName
		const val CALIBRATION_CHANGED_KEY = "inclinometer_calibration_changed"

		@JvmStatic
		fun showInstance(manager: FragmentManager) {
			if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
				manager.beginTransaction()
					.add(R.id.fragmentContainer, InclinometerCalibrationFragment(), TAG)
					.addToBackStack(null)
					.commitAllowingStateLoss()
			}
		}
	}

	private lateinit var sensor: InclinometerSensor

	private lateinit var levelView: InclinometerLevelView
	private lateinit var pitchValue: TextView
	private lateinit var rollValue: TextView
	private lateinit var calibrateButton: MaterialButton
	private lateinit var resetButton: MaterialButton

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		sensor = osmandApp.inclinometerSensor
	}

	override fun isUsedOnMap(): Boolean = true

	override fun getStatusBarColorId(): Int =
		if (nightMode) R.color.surface_dark else R.color.surface_light

	override fun getInsetTargets(): InsetTargetsCollection {
		val collection = InsetTargetsCollection()
		collection.add(InsetTarget.createRootInset())
		collection.add(InsetTarget.createHorizontalLandscape(R.id.toolbar, R.id.columns))
		collection.add(InsetTarget.createScrollable(R.id.scroll_view))
		return collection
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val view = inflater.inflate(R.layout.fragment_inclinometer_calibration, container, false)
		setupToolbar(view, R.string.inclinometer_calibration)

		levelView = view.findViewById(R.id.level_view)
		levelView.setColors(
			AndroidUtils.getColorFromAttr(view.context, R.attr.colorOutline),
			AndroidUtils.getColorFromAttr(view.context, R.attr.colorPrimary),
			ContextCompat.getColor(view.context, R.color.inclinometer_level_safe),
			ContextCompat.getColor(view.context, R.color.inclinometer_level_warning)
		)
		pitchValue = view.findViewById(R.id.pitch_value)
		rollValue = view.findViewById(R.id.roll_value)
		if (!sensor.isSensorAvailable) {
			view.findViewById<GroupFooterView>(R.id.calibration_description)
				.setText(R.string.inclinometer_sensor_unavailable)
		}

		calibrateButton = view.findViewById(R.id.calibrate_button)
		calibrateButton.isEnabled = sensor.isSensorAvailable
		calibrateButton.setOnClickListener {
			if (sensor.calibrate()) {
				osmandApp.showShortToastMessage(R.string.inclinometer_calibration_saved)
			} else {
				osmandApp.showShortToastMessage(R.string.inclinometer_sensor_unavailable)
			}
			onCalibrationChanged()
		}
		resetButton = view.findViewById(R.id.reset_calibration_button)
		resetButton.setOnClickListener {
			sensor.resetCalibration()
			onCalibrationChanged()
		}
		updateButtons()
		updateValues()
		return view
	}

	override fun onResume() {
		super.onResume()
		if (sensor.isSensorAvailable) {
			sensor.requestUpdates(this)
		}
	}

	override fun onPause() {
		super.onPause()
		sensor.removeListener(this)
	}

	override fun onInclinationChanged(pitchDegrees: Float, rollDegrees: Float) {
		updateValues()
	}

	override fun isInclinometerActive(): Boolean = isResumed

	private fun updateValues() {
		val pitch = if (sensor.hasValue()) sensor.pitch else 0f
		val roll = if (sensor.hasValue()) sensor.roll else 0f
		levelView.setInclination(pitch, roll)
		pitchValue.text = formatTilt(WidgetType.INCLINOMETER_PITCH, pitch)
		rollValue.text = formatTilt(WidgetType.INCLINOMETER_ROLL, roll)
	}

	private fun formatTilt(widgetType: WidgetType, degrees: Float): String {
		val value = formatOffset(abs(degrees))
		val arrow = InclinometerWidget.getDirectionArrow(widgetType, degrees)
		return if (arrow != null) "$value $arrow" else value
	}

	private fun onCalibrationChanged() {
		updateButtons()
		parentFragmentManager.setFragmentResult(CALIBRATION_CHANGED_KEY, Bundle.EMPTY)
	}

	private fun updateButtons() {
		val calibrated = sensor.isCalibrated
		calibrateButton.setText(if (calibrated) R.string.inclinometer_recalibrate else R.string.inclinometer_calibrate)
		AndroidUiHelper.updateVisibility(resetButton, calibrated)
	}
}
