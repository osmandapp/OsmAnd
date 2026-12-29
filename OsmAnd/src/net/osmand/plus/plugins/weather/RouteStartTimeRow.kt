package net.osmand.plus.plugins.weather

import android.graphics.drawable.InsetDrawable
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.View
import android.widget.TextView
import androidx.appcompat.content.res.AppCompatResources
import com.google.android.material.datepicker.CalendarConstraints
import com.google.android.material.datepicker.CompositeDateValidator
import com.google.android.material.datepicker.DateValidatorPointBackward
import com.google.android.material.datepicker.DateValidatorPointForward
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import net.osmand.plus.R
import net.osmand.plus.activities.MapActivity
import net.osmand.plus.helpers.AndroidUiHelper
import net.osmand.plus.utils.AndroidUtils
import net.osmand.plus.utils.ColorUtilities
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

class RouteStartTimeRow(
	private val activity: MapActivity,
	private val view: View,
	private val routeWeather: RouteWeather,
	private val nightMode: Boolean
) {

	private val zone = ZoneId.systemDefault()
	private val dateField: TextView = view.findViewById(R.id.start_date)
	private val timeField: TextView = view.findViewById(R.id.start_time)
	private val earlierButton: TextView = view.findViewById(R.id.start_earlier)
	private val laterButton: TextView = view.findViewById(R.id.start_later)

	init {
		setupPicker(dateField) { showDatePicker() }
		setupPicker(timeField) { showTimePicker() }
		val step = "${RouteWeather.DEPARTURE_STEP_MINUTES} ${activity.getString(R.string.shared_string_minute_lowercase)}"
		earlierButton.text = "\u2212$step"
		laterButton.text = "+$step"
		setupButton(earlierButton) { routeWeather.departEarlier() }
		setupButton(laterButton) { routeWeather.departLater() }
	}

	fun update() {
		AndroidUiHelper.updateVisibility(view, routeWeather.isUsed)
		if (routeWeather.isUsed) {
			val start = routeWeather.departureTime
			dateField.text = formatDay(start)
			timeField.text = formatTime(start)
			updateButton(earlierButton, routeWeather.canDepartEarlier())
			updateButton(laterButton, routeWeather.canDepartLater())
		}
	}

	fun formatPointTime(time: Long): String =
		if (toDate(time) == toDate(routeWeather.departureTime)) formatTime(time) else "${formatDay(time)} ${formatTime(time)}"

	private fun setupPicker(field: TextView, onClick: () -> Unit) {
		val icon = activity.app.uiUtilities.getIcon(R.drawable.ic_action_arrow_drop_down, ColorUtilities.getActiveIconColorId(nightMode))
		val size = AndroidUtils.dpToPx(activity, 18f)
		icon.setBounds(0, 0, size, size)
		field.setCompoundDrawablesRelative(null, null, icon, null)
		field.setOnClickListener { onClick() }
	}

	private fun setupButton(button: TextView, onClick: () -> Unit) {
		val background = if (nightMode) R.drawable.btn_border_dark else R.drawable.btn_border_light
		val inset = AndroidUtils.dpToPx(activity, 10f)
		button.background = InsetDrawable(AppCompatResources.getDrawable(activity, background), 0, inset, 0, inset)
		val padding = AndroidUtils.dpToPx(activity, 10f)
		button.setPadding(padding, 0, padding, 0)
		button.setOnClickListener { onClick() }
	}

	private fun updateButton(button: TextView, enabled: Boolean) {
		button.setTextColor(if (enabled) ColorUtilities.getActiveColor(activity, nightMode) else ColorUtilities.getDisabledTextColor(activity, nightMode))
		button.isEnabled = enabled
	}

	private fun showDatePicker() {
		val manager = activity.supportFragmentManager
		if (!AndroidUtils.isFragmentCanBeAdded(manager, DATE_PICKER_TAG, true)) {
			return
		}
		val firstDay = toUtcMidnight(LocalDate.now(zone))
		val lastDay = toUtcMidnight(toDate(routeWeather.getMaxDepartureTime()))
		val constraints = CalendarConstraints.Builder()
			.setStart(firstDay)
			.setEnd(lastDay)
			.setValidator(CompositeDateValidator.allOf(listOf(
				DateValidatorPointForward.from(firstDay), DateValidatorPointBackward.before(lastDay))))
			.build()
		val picker = MaterialDatePicker.Builder.datePicker()
			.setTheme(if (nightMode) R.style.ThemeOverlay_App_Material_DatePicker_Dark else R.style.ThemeOverlay_App_Material_DatePicker_Light)
			.setSelection(toUtcMidnight(toDate(routeWeather.departureTime)))
			.setCalendarConstraints(constraints)
			.build()
		picker.addOnPositiveButtonClickListener { selection ->
			val date = Instant.ofEpochMilli(selection).atZone(ZoneOffset.UTC).toLocalDate()
			setStart(date, Instant.ofEpochMilli(routeWeather.departureTime).atZone(zone).toLocalTime())
		}
		picker.show(manager, DATE_PICKER_TAG)
	}

	private fun showTimePicker() {
		val manager = activity.supportFragmentManager
		if (!AndroidUtils.isFragmentCanBeAdded(manager, TIME_PICKER_TAG, true)) {
			return
		}
		val start = Instant.ofEpochMilli(routeWeather.departureTime).atZone(zone)
		val picker = MaterialTimePicker.Builder()
			.setTheme(if (nightMode) R.style.ThemeOverlay_App_Material_TimePicker_Dark else R.style.ThemeOverlay_App_Material_TimePicker_Light)
			.setTimeFormat(if (DateFormat.is24HourFormat(activity)) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
			.setTitleText(R.string.shared_string_start_time)
			.setHour(start.hour)
			.setMinute(start.minute)
			.build()
		picker.addOnPositiveButtonClickListener {
			setStart(start.toLocalDate(), LocalTime.of(picker.hour, picker.minute))
		}
		picker.show(manager, TIME_PICKER_TAG)
	}

	private fun setStart(date: LocalDate, time: LocalTime) {
		routeWeather.setDepartureTime(date.atTime(time).atZone(zone).toInstant().toEpochMilli())
	}

	private fun formatDay(time: Long): String {
		val today = LocalDate.now(zone)
		return when (toDate(time)) {
			today -> activity.getString(R.string.today)
			today.plusDays(1) -> activity.getString(R.string.tomorrow)
			else -> DateUtils.formatDateTime(activity, time,
				DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_NO_YEAR)
		}
	}

	private fun formatTime(time: Long) = DateUtils.formatDateTime(activity, time, DateUtils.FORMAT_SHOW_TIME)

	private fun toDate(time: Long): LocalDate = Instant.ofEpochMilli(time).atZone(zone).toLocalDate()

	private fun toUtcMidnight(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

	companion object {
		private const val DATE_PICKER_TAG = "route_start_date_picker"
		private const val TIME_PICKER_TAG = "route_start_time_picker"
	}
}
