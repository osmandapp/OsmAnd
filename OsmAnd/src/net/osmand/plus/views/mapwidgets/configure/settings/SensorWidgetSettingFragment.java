package net.osmand.plus.views.mapwidgets.configure.settings;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

import net.osmand.plus.R;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.externalsensors.DeviceType;
import net.osmand.plus.plugins.externalsensors.ExternalSensorsPlugin;
import net.osmand.plus.plugins.externalsensors.devices.AbstractDevice;
import net.osmand.plus.plugins.externalsensors.devices.sensors.SensorTextWidget;
import net.osmand.plus.plugins.externalsensors.devices.sensors.SensorWidgetDataFieldType;
import net.osmand.plus.plugins.externalsensors.dialogs.SelectExternalDeviceFragment;
import net.osmand.plus.plugins.externalsensors.power.BikePowerMode;
import net.osmand.plus.plugins.externalsensors.power.BikePowerWidget;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.bottomsheets.FtpBottomSheet;
import net.osmand.plus.settings.enums.ExternalDeviceShowMode;
import net.osmand.plus.settings.fragments.ApplyQueryType;
import net.osmand.plus.settings.fragments.BaseSettingsFragment;
import net.osmand.plus.settings.fragments.OnConfirmPreferenceChange;
import net.osmand.plus.settings.fragments.SettingsScreenType;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.widgets.alert.AlertDialogData;
import net.osmand.plus.widgets.alert.SelectionDialogItem;
import net.osmand.plus.widgets.alert.SingleSelectionDialogFragment;

import java.util.ArrayList;
import java.util.List;

public class SensorWidgetSettingFragment extends BaseSimpleWidgetInfoFragment implements SelectExternalDeviceFragment.SelectDeviceListener, OnConfirmPreferenceChange {

	private static final String SHOW_DATA_MODE = "show_data_mode";
	private static final String POWER_MODE = "power_mode";
	private static final String AVERAGE_INTERVAL = "average_interval";
	private static final String INTERVAL_REQUEST_KEY = "interval_request_key";
	private static final String SHOW_MODE_REQUEST_KEY = "show_mode_request_key";

	private SensorTextWidget sensorWidget;
	protected ExternalSensorsPlugin plugin;

	@Nullable
	private OsmandPreference<ExternalDeviceShowMode> showModePreference;

	private String sourceDeviceId;
	private int selectedShowMode;
	private int selectedPowerMode;
	private int selectedAverageInterval;
	private TextView showModeDescription;

	private AppCompatImageView deviceIcon;
	private AppCompatImageView showIcon;

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		plugin = PluginsHelper.getPlugin(ExternalSensorsPlugin.class);
	}

	@Override
	protected void initParams(@NonNull Bundle bundle) {
		super.initParams(bundle);
		if (widgetInfo == null) {
			widgetInfo = widgetRegistry.getWidgetInfoById(widgetId);
		}
		if (widgetInfo != null) {
			sensorWidget = ((SensorTextWidget) widgetInfo.widget);
			showModePreference = sensorWidget.getPreference();
			setupDataSource();
		} else {
			dismiss();
		}
		selectedShowMode = bundle.getInt(SHOW_DATA_MODE, showModePreference != null ?
				showModePreference.getModeValue(appMode).ordinal() : ExternalDeviceShowMode.SENSOR_DATA.ordinal());
		if (sensorWidget instanceof BikePowerWidget powerWidget) {
			selectedPowerMode = bundle.getInt(POWER_MODE, powerWidget.getPowerModePreference().getModeValue(appMode).ordinal());
			selectedAverageInterval = bundle.getInt(AVERAGE_INTERVAL, powerWidget.getAverageIntervalPreference().getModeValue(appMode));
		}
	}

	@Override
	public void selectNewDevice(@Nullable String deviceId, @NonNull SensorWidgetDataFieldType requestedWidgetDataFieldType) {
		sourceDeviceId = deviceId;
		updateSourceDeviceUI();
	}

	@Override
	protected void setupMainContent(@NonNull ViewGroup container) {
		inflate(R.layout.sensor_widget_settings_fragment, container);
		deviceIcon = view.findViewById(R.id.device_icon);
		showIcon = view.findViewById(R.id.show_icon);
		showModeDescription = container.findViewById(R.id.show);
		view.findViewById(R.id.widget_source_card).setOnClickListener((v) ->
				SelectExternalDeviceFragment.showInstance(requireActivity().getSupportFragmentManager(),
						this, sensorWidget.getFieldType(), getSourceDeviceId(), false));
		View showSourceButton = view.findViewById(R.id.widget_show_card);
		showSourceButton.setOnClickListener(v -> showShowModeDialog());
		AndroidUiHelper.updateVisibility(showSourceButton, true);
		view.findViewById(R.id.widget_interval_card).setOnClickListener(v -> showIntervalDialog());
		view.findViewById(R.id.widget_ftp_card).setOnClickListener(v -> openFtpSettings());
		updateSourceDeviceUI();
		updateShowModeDescription();
		SingleSelectionDialogFragment.setResultListener(this, SHOW_MODE_REQUEST_KEY, index -> {
			onShowModeSelected(index);
			updateShowModeDescription();
		});
		SingleSelectionDialogFragment.setResultListener(this, INTERVAL_REQUEST_KEY, index -> {
			selectedAverageInterval = BikePowerWidget.AVERAGE_INTERVALS.get(index);
			updateIntervalCard();
		});
	}

	@Override
	public void onResume() {
		super.onResume();
		updateFtpCard();
		updateShowModeDescription();
	}

	private void onShowModeSelected(int index) {
		if (sensorWidget instanceof BikePowerWidget) {
			boolean battery = index == BikePowerMode.values().length;
			selectedShowMode = (battery ? ExternalDeviceShowMode.BATTERY_LEVEL : ExternalDeviceShowMode.SENSOR_DATA).ordinal();
			if (!battery) {
				selectedPowerMode = index;
			}
		} else {
			selectedShowMode = index;
		}
	}

	private int getSelectedShowModeIndex() {
		if (sensorWidget instanceof BikePowerWidget) {
			return isBatterySelected() ? BikePowerMode.values().length : selectedPowerMode;
		}
		return selectedShowMode;
	}

	private boolean isBatterySelected() {
		return selectedShowMode == ExternalDeviceShowMode.BATTERY_LEVEL.ordinal();
	}

	@NonNull
	private SelectionDialogItem[] createShowModeItems() {
		List<SelectionDialogItem> items = new ArrayList<>();
		if (sensorWidget instanceof BikePowerWidget) {
			boolean ftpSet = settings.FUNCTIONAL_THRESHOLD_POWER.getModeValue(appMode) > 0;
			for (BikePowerMode mode : BikePowerMode.values()) {
				String description = mode.getNeedsFtp() && !ftpSet ? getString(R.string.bike_power_needs_ftp) : null;
				items.add(new SelectionDialogItem(getString(mode.getTitleId()), description));
			}
			items.add(new SelectionDialogItem(getString(R.string.battery_level), null));
		} else {
			for (ExternalDeviceShowMode mode : ExternalDeviceShowMode.values()) {
				items.add(new SelectionDialogItem(getString(mode.getTitleId()), null));
			}
		}
		return items.toArray(new SelectionDialogItem[0]);
	}

	private void showShowModeDialog() {
		AlertDialogData dialogData = new AlertDialogData(requireActivity(), nightMode)
				.setTitle(R.string.shared_string_mode)
				.setControlsColor(ColorUtilities.getActiveColor(app, nightMode));

		SingleSelectionDialogFragment.showInstance(this, SHOW_MODE_REQUEST_KEY, dialogData, createShowModeItems(), getSelectedShowModeIndex());
	}

	private void showIntervalDialog() {
		List<SelectionDialogItem> items = new ArrayList<>();
		for (int seconds : BikePowerWidget.AVERAGE_INTERVALS) {
			items.add(new SelectionDialogItem(BikePowerWidget.formatInterval(app, seconds), null));
		}
		AlertDialogData dialogData = new AlertDialogData(requireActivity(), nightMode)
				.setTitle(R.string.shared_string_interval)
				.setControlsColor(ColorUtilities.getActiveColor(app, nightMode));

		SingleSelectionDialogFragment.showInstance(this, INTERVAL_REQUEST_KEY, dialogData,
				items.toArray(new SelectionDialogItem[0]), BikePowerWidget.AVERAGE_INTERVALS.indexOf(selectedAverageInterval));
	}

	private void openFtpSettings() {
		applySettings();
		if (appMode.isDerivedRoutingFrom(ApplicationMode.BICYCLE)) {
			BaseSettingsFragment.showInstance(requireActivity(), SettingsScreenType.VEHICLE_PARAMETERS, appMode);
		} else {
			FtpBottomSheet.showInstance(getParentFragmentManager(), this, isUsedOnMap(), appMode);
		}
	}

	@Override
	public boolean onConfirmPreferenceChange(String prefId, Object newValue, ApplyQueryType applyQueryType) {
		if (settings.FUNCTIONAL_THRESHOLD_POWER.getId().equals(prefId) && newValue instanceof Integer ftp) {
			settings.FUNCTIONAL_THRESHOLD_POWER.setModeValue(appMode, ftp);
			updateFtpCard();
			return true;
		}
		return false;
	}

	private void updateFtpCard() {
		boolean visible = sensorWidget instanceof BikePowerWidget;
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.widget_ftp_card), visible);
		if (visible) {
			int ftp = settings.FUNCTIONAL_THRESHOLD_POWER.getModeValue(appMode);
			String value = ftp > 0
					? getString(R.string.ltr_or_rtl_combine_via_space, String.valueOf(ftp), getString(R.string.bike_power_unit))
					: getString(R.string.shared_string_none);
			((TextView) view.findViewById(R.id.ftp)).setText(value);
			((AppCompatImageView) view.findViewById(R.id.ftp_icon)).setImageDrawable(getContentIcon(R.drawable.ic_action_sensor_bicycle_power_outlined));
		}
	}

	private void updateIntervalCard() {
		boolean visible = sensorWidget instanceof BikePowerWidget && !isBatterySelected()
				&& selectedPowerMode == BikePowerMode.AVERAGE.ordinal();
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.widget_interval_card), visible);
		if (visible) {
			((TextView) view.findViewById(R.id.interval)).setText(BikePowerWidget.formatInterval(app, selectedAverageInterval));
			((AppCompatImageView) view.findViewById(R.id.interval_icon)).setImageDrawable(getContentIcon(R.drawable.ic_action_time_span));
		}
	}

	private void updateShowModeDescription() {
		int titleId = sensorWidget instanceof BikePowerWidget && !isBatterySelected()
				? BikePowerMode.values()[selectedPowerMode].getTitleId()
				: ExternalDeviceShowMode.values()[selectedShowMode].getTitleId();
		showModeDescription.setText(getString(titleId));
		SensorWidgetDataFieldType fieldType = sensorWidget.getFieldType();
		int iconId = selectedShowMode == ExternalDeviceShowMode.SENSOR_DATA.ordinal() ? fieldType.disconnectedIconId : fieldType.disconnectedBatteryIconId;
		showIcon.setImageDrawable(getContentIcon(iconId));
		updateIntervalCard();
	}

	@NonNull
	private String getSourceDeviceId() {
		return sourceDeviceId == null ? "" : sourceDeviceId;
	}

	private void setupDataSource() {
		if (sensorWidget != null) {
			sourceDeviceId = sensorWidget.getDeviceId(appMode);
		}
	}

	private void updateSourceDeviceUI() {
		AbstractDevice<?> sourceDevice = plugin.getDevice(sourceDeviceId);
		if (sourceDevice == null) {
			deviceIcon.setImageDrawable(getContentIcon(R.drawable.ic_action_sensor));
			AbstractDevice<?> connectedDevice = null;
			if (sensorWidget != null) {
				if (sensorWidget.getWidgetDevice() != null) {
					connectedDevice = sensorWidget.getWidgetDevice();
				} else {
					connectedDevice = plugin.getAnyDevice(sensorWidget.getFieldType());
				}
			}
			String prompt;
			if (connectedDevice != null) {
				prompt = String.format(getString(R.string.any_connected_with_device), connectedDevice.getName());
			} else {
				prompt = getString(R.string.any_connected);
			}
			((TextView) view.findViewById(R.id.device_name)).setText(prompt);
		} else {
			((TextView) view.findViewById(R.id.device_name)).setText(sourceDevice.getName());
			DeviceType deviceType = sourceDevice.getDeviceType();
			deviceIcon.setImageResource(nightMode ? deviceType.nightIconId : deviceType.dayIconId);
		}
	}

	@Override
	protected void applySettings() {
		super.applySettings();
		sensorWidget.setDeviceId(getSourceDeviceId());
		if (showModePreference != null) {
			showModePreference.setModeValue(appMode, ExternalDeviceShowMode.values()[selectedShowMode]);
		}
		if (sensorWidget instanceof BikePowerWidget powerWidget) {
			powerWidget.getPowerModePreference().setModeValue(appMode, BikePowerMode.values()[selectedPowerMode]);
			powerWidget.getAverageIntervalPreference().setModeValue(appMode, selectedAverageInterval);
		}
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(SHOW_DATA_MODE, selectedShowMode);
		outState.putInt(POWER_MODE, selectedPowerMode);
		outState.putInt(AVERAGE_INTERVAL, selectedAverageInterval);
	}

	@Override
	public String getAnalyticsScreen() {
		return "sensor_widget_setting";
	}
}