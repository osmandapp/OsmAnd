package net.osmand.plus.routepreparationmenu.cards;

import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.routing.TransportRoutingHelper;
import net.osmand.plus.routing.TransportRoutingHelper.DepartureTimeMode;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.widgets.popup.PopUpMenu;
import net.osmand.plus.widgets.popup.PopUpMenuDisplayData;
import net.osmand.plus.widgets.popup.PopUpMenuItem;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

public class PublicTransportDepartureTimeCard extends MapBaseCard {

	private static final String DATE_PICKER_TAG = "pt_departure_date_picker";
	private static final String TIME_PICKER_TAG = "pt_departure_time_picker";
	private static final String DEPARTURE_DAY_KEY = "pt_departure_day";

	public PublicTransportDepartureTimeCard(@NonNull MapActivity mapActivity) {
		super(mapActivity);
	}

	@Override
	public int getCardLayoutId() {
		return R.layout.route_pt_departure_time_card;
	}

	@Override
	protected void updateContent() {
		TransportRoutingHelper helper = app.getTransportRoutingHelper();
		((ImageView) view.findViewById(R.id.icon)).setImageDrawable(getActiveIcon(R.drawable.ic_action_time));
		((ImageView) view.findViewById(R.id.drop_down)).setImageDrawable(getContentIcon(R.drawable.ic_action_arrow_drop_down));
		((TextView) view.findViewById(R.id.title)).setText(R.string.pt_departure_time);
		((TextView) view.findViewById(R.id.value)).setText(getValueText(helper));
		View button = view.findViewById(R.id.button);
		AndroidUtils.setBackground(app, button, nightMode, R.drawable.ripple_light, R.drawable.ripple_dark);
		button.setOnClickListener(this::showMenu);
		restorePickers();
	}

	@NonNull
	private String getValueText(@NonNull TransportRoutingHelper helper) {
		switch (helper.getDepartureTimeMode()) {
			case NOW:
				return app.getString(R.string.pt_departure_now);
			case AT_TIME:
				return formatTime(helper.getDepartureTime());
			default:
				return app.getString(R.string.pt_departure_any_time);
		}
	}

	@NonNull
	private String formatTime(long time) {
		int flags = DateUtils.FORMAT_SHOW_TIME;
		if (!DateUtils.isToday(time)) {
			flags |= DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_WEEKDAY
					| DateUtils.FORMAT_ABBREV_WEEKDAY | DateUtils.FORMAT_ABBREV_MONTH;
		}
		return DateUtils.formatDateTime(app, time, flags);
	}

	private void showMenu(@NonNull View anchor) {
		TransportRoutingHelper helper = app.getTransportRoutingHelper();
		List<PopUpMenuItem> items = new ArrayList<>();
		items.add(new PopUpMenuItem.Builder(app)
				.setTitle(app.getString(R.string.pt_departure_any_time))
				.setSupportingText(app.getString(R.string.pt_departure_any_time_descr))
				.setIcon(getContentIcon(R.drawable.ic_action_time_span))
				.setOnClickListener(item -> helper.setDepartureTime(DepartureTimeMode.ANY_TIME, 0))
				.create());
		items.add(new PopUpMenuItem.Builder(app)
				.setTitle(app.getString(R.string.pt_departure_now))
				.setSupportingText(app.getString(R.string.pt_departure_now_descr))
				.setIcon(getContentIcon(R.drawable.ic_action_time))
				.setOnClickListener(item -> helper.setDepartureTime(DepartureTimeMode.NOW, 0))
				.create());
		items.add(new PopUpMenuItem.Builder(app)
				.setTitle(app.getString(R.string.pt_departure_choose_time))
				.setIcon(getContentIcon(R.drawable.ic_action_date_start))
				.setOnClickListener(item -> showDatePicker())
				.create());
		PopUpMenuDisplayData displayData = new PopUpMenuDisplayData();
		displayData.anchorView = anchor;
		displayData.menuItems = items;
		displayData.nightMode = nightMode;
		PopUpMenu.show(displayData);
	}

	private LocalDateTime getInitialDateTime() {
		TransportRoutingHelper helper = app.getTransportRoutingHelper();
		long time = helper.getDepartureTimeMode() == DepartureTimeMode.AT_TIME
				? helper.getDepartureTime() : System.currentTimeMillis();
		return LocalDateTime.ofInstant(Instant.ofEpochMilli(time), ZoneId.systemDefault());
	}

	private void showDatePicker() {
		FragmentManager manager = mapActivity.getSupportFragmentManager();
		if (!AndroidUtils.isFragmentCanBeAdded(manager, DATE_PICKER_TAG, true)) {
			return;
		}
		/* the picker works with midnight UTC of the selected day */
		LocalDate day = getInitialDateTime().toLocalDate();
		MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
				.setTheme(nightMode
						? R.style.ThemeOverlay_App_Material_DatePicker_Dark
						: R.style.ThemeOverlay_App_Material_DatePicker_Light)
				.setSelection(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
				.build();
		setDateListener(picker);
		picker.show(manager, DATE_PICKER_TAG);
	}

	private void showTimePicker(@NonNull LocalDate day) {
		FragmentManager manager = mapActivity.getSupportFragmentManager();
		if (!AndroidUtils.isFragmentCanBeAdded(manager, TIME_PICKER_TAG, true)) {
			return;
		}
		LocalTime initial = getInitialDateTime().toLocalTime();
		MaterialTimePicker picker = new MaterialTimePicker.Builder()
				.setTheme(nightMode ? R.style.App_Material_TimePicker_Dark : R.style.App_Material_TimePicker_Light)
				.setTimeFormat(DateFormat.is24HourFormat(app) ? TimeFormat.CLOCK_24H : TimeFormat.CLOCK_12H)
				.setHour(initial.getHour())
				.setMinute(initial.getMinute())
				.setTitleText(R.string.pt_departure_time)
				.build();
		picker.requireArguments().putLong(DEPARTURE_DAY_KEY, day.toEpochDay());
		setTimeListener(picker);
		picker.show(manager, TIME_PICKER_TAG);
	}

	// after a screen rotation the open picker is recreated without its listeners
	@SuppressWarnings("unchecked")
	private void restorePickers() {
		FragmentManager manager = mapActivity.getSupportFragmentManager();
		if (manager.findFragmentByTag(DATE_PICKER_TAG) instanceof MaterialDatePicker<?> picker) {
			setDateListener((MaterialDatePicker<Long>) picker);
		}
		if (manager.findFragmentByTag(TIME_PICKER_TAG) instanceof MaterialTimePicker picker) {
			setTimeListener(picker);
		}
	}

	// the card is created many times while a picker is open, so the previous listener is replaced
	private void setDateListener(@NonNull MaterialDatePicker<Long> picker) {
		picker.clearOnPositiveButtonClickListeners();
		picker.addOnPositiveButtonClickListener(selection ->
				showTimePicker(Instant.ofEpochMilli(selection).atZone(ZoneOffset.UTC).toLocalDate()));
	}

	private void setTimeListener(@NonNull MaterialTimePicker picker) {
		picker.clearOnPositiveButtonClickListeners();
		picker.addOnPositiveButtonClickListener(v -> {
			LocalDate day = LocalDate.ofEpochDay(picker.requireArguments().getLong(DEPARTURE_DAY_KEY));
			LocalDateTime dateTime = day.atTime(picker.getHour(), picker.getMinute());
			long time = dateTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
			app.getTransportRoutingHelper().setDepartureTime(DepartureTimeMode.AT_TIME, time);
		});
	}
}
