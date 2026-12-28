package net.osmand.plus.plugins.externalsensors.devices.sensors;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.externalsensors.ExternalSensorsPlugin;
import net.osmand.plus.plugins.externalsensors.devices.AbstractDevice;
import net.osmand.plus.plugins.externalsensors.devices.DeviceConnectionResult;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.backend.preferences.CommonPreference;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.settings.enums.ExternalDeviceShowMode;
import net.osmand.plus.utils.FormattedValue;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.widgets.SimpleWidget;
import net.osmand.plus.views.mapwidgets.widgetstates.ExternalSensorWidgetState;
import net.osmand.util.Algorithms;

import java.util.List;

public class SensorTextWidget extends SimpleWidget {

	protected static final String NOT_ACTUAL_VALUE = "0";

	private final ExternalSensorsPlugin plugin;
	private final SensorWidgetDataFieldType fieldType;
	private final CommonPreference<String> deviceIdPref;
	private final ExternalSensorWidgetState widgetState;

	private AbstractSensor sensor;
	private String externalDeviceId;

	private Number cachedNumber;
	private boolean forceUpdate;

	public SensorTextWidget(@NonNull MapActivity mapActivity, @NonNull ApplicationMode appMode,
	                        @NonNull SensorWidgetDataFieldType fieldType, @Nullable String customId,
	                        @Nullable WidgetsPanel widgetsPanel) {
		super(mapActivity, fieldType.getWidgetType(), customId, widgetsPanel);
		this.fieldType = fieldType;
		plugin = PluginsHelper.getPlugin(ExternalSensorsPlugin.class);
		deviceIdPref = registerSensorDevicePref(customId);
		externalDeviceId = getDeviceId(appMode);
		this.widgetState = new ExternalSensorWidgetState(app, customId, fieldType);
		applyDeviceId();
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		updateInfo(null);
		setImageDrawable(getIconId());
		updateWidgetName();
	}

	@Override
	public void setImageDrawable(@NonNull ImageView imageView, @Nullable Drawable drawable, int visibility) {
		if (isDeviceConnected()) {
			super.setImageDrawable(imageView, drawable, visibility);
		} else {
			if (shouldShowIcon()) {
				if (isShowSensorData()) {
					imageView.setImageDrawable(drawable);
				} else {
					imageView.setImageDrawable(app.getUIUtilities().getThemedIcon(fieldType.disconnectedBatteryIconId));
				}
				imageView.setVisibility(View.VISIBLE);
			} else {
				imageView.setVisibility(View.GONE);
			}
		}
	}

	private boolean isDeviceConnected() {
		AbstractDevice<?> currentDevice = null;
		if (sensor != null) {
			currentDevice = this.sensor.getDevice();
		}
		return currentDevice != null && currentDevice.isConnected();
	}

	private void applyDeviceId() {
		AbstractDevice<?> currentDevice = getSelectedDevice();
		if (currentDevice == null) {
			currentDevice = plugin.getAnyDevice(fieldType);
		}
		setSensor(getSensor(currentDevice));
	}

	// The settings show a forgotten device as "Any connected", so the widget treats it the same way
	@Nullable
	private AbstractDevice<?> getSelectedDevice() {
		if (externalDeviceId == null || plugin.isAnyConnectedDeviceId(externalDeviceId)) {
			return null;
		}
		return plugin.getPairedDeviceById(externalDeviceId);
	}

	private void updateAnyConnectedDevice() {
		if (getSelectedDevice() != null) {
			return;
		}
		AbstractDevice<?> currentDevice = getWidgetDevice();
		if (currentDevice != null && currentDevice.isConnected()) {
			return;
		}
		AbstractDevice<?> anyDevice = plugin.getAnyDevice(fieldType);
		if (anyDevice != null && anyDevice != currentDevice && (currentDevice == null || anyDevice.isConnected())) {
			AbstractSensor newSensor = getSensor(anyDevice);
			if (newSensor != null) {
				setSensor(newSensor);
				forceUpdate = true;
			}
		}
	}

	public SensorTextWidget(@NonNull MapActivity mapActivity, @NonNull ApplicationMode appMode,
	                        @NonNull SensorWidgetDataFieldType fieldType) {
		this(mapActivity, appMode, fieldType, null, null);
	}

	@Nullable
	private AbstractSensor getSensor(@Nullable AbstractDevice<?> device) {
		if (device != null) {
			for (AbstractSensor sensor :
					device.getSensors()) {
				if (sensor.getSupportedWidgetDataFieldTypes().contains(fieldType)) {
					return sensor;
				}
			}
		}
		return null;
	}

	@Override
	protected View.OnClickListener getOnClickListener() {
		return v -> {
			forceUpdate = true;
			widgetState.changeToNextState();
			updateInfo(null);
			setImageDrawable(getIconId());
			updateWidgetName();
			if (this.sensor != null && this.sensor.device.isDisconnected()) {
				plugin.connectDevice(mapActivity, this.sensor.device);
			}
		};
	}

	@Nullable
	protected String getAdditionalWidgetName() {
		if (widgetState != null) {
			return getPreference().get() == ExternalDeviceShowMode.SENSOR_DATA ? null : getString(R.string.battery);
		}
		return null;
	}

	@NonNull
	public OsmandPreference<ExternalDeviceShowMode> getPreference() {
		return widgetState.getShowModePreference();
	}

	public void setSensor(@Nullable AbstractSensor sensor) {
		if (this.sensor != null) {
			this.sensor.device.removeListener(deviceListener);
		}
		this.sensor = sensor;
		if (sensor != null) {
			sensor.device.addListener(deviceListener);
		}
	}

	@Override
	public void destroyWidget() {
		setSensor(null);
	}

	@Nullable
	public AbstractDevice<?> getWidgetDevice() {
		return sensor == null ? null : sensor.device;
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable DrawSettings drawSettings) {
		updateAnyConnectedDevice();
		updateDeviceValue();
		setImageDrawable(getIconId());
		forceUpdate = false;
	}

	protected void updateDeviceValue() {
		if (isDeviceConnected() && (sensor != null && !Algorithms.isEmpty(sensor.getLastSensorDataList()))) {
			if (isShowSensorData()) {
				List<SensorData> dataList = sensor.getLastSensorDataList();
				SensorWidgetDataField field = null;
				for (SensorData data : dataList) {
					if (data != null) {
						field = data.getWidgetField(fieldType);
						if (field != null) {
							break;
						}
					}
				}
				if (field != null) {
					Number correctValue = sensor.hasActualData() ? field.getNumberValue() : 0;
					if (isUpdateNeeded() || !Algorithms.objectEquals(cachedNumber, correctValue)) {
						cachedNumber = correctValue;
						FormattedValue formattedValue = field.getFormattedValue(app);
						if (formattedValue != null) {
							if (sensor.hasActualData()) {
								setText(formattedValue.value, formattedValue.unit);
							} else {
								setText(NOT_ACTUAL_VALUE, formattedValue.unit);
							}
						} else {
							setText(NO_VALUE, null);
						}
					}
				} else {
					setText(NO_VALUE, null);
				}
			} else {
				AbstractDevice<?> device = sensor.getDevice();
				if (device.hasBatteryLevel()) {
					setText(String.valueOf(device.getBatteryLevel()), "%");
				} else {
					setText(app.getString(R.string.n_a), null);
				}
			}
		} else {
			setText(NO_VALUE, null);
		}
	}

	protected boolean hasActualSensorData() {
		return isDeviceConnected() && sensor.hasActualData();
	}

	@Override
	public boolean isUpdateNeeded() {
		return forceUpdate || super.isUpdateNeeded();
	}

	@Override
	public boolean isMetricSystemDepended() {
		return true;
	}

	private final AbstractDevice.DeviceListener deviceListener = new AbstractDevice.DeviceListener() {
		@Override
		public void onDeviceConnect(@NonNull AbstractDevice<?> device, @NonNull DeviceConnectionResult result, @Nullable String error) {
			app.runInUIThread(() -> updateInfo(null));
		}

		@Override
		public void onDeviceDisconnect(@NonNull AbstractDevice<?> device) {
		}

		@Override
		public void onSensorData(@NonNull AbstractSensor sensor, @NonNull SensorData data) {
			app.runInUIThread(() -> updateInfo(null));
		}

		@Override
		public void onDeviceConnecting(@NonNull AbstractDevice<?> device) {
		}

		@Override
		public void onActualStateChanged() {
			app.runInUIThread(() -> {
				forceUpdate = true;
				updateInfo(null);
			});
		}
	};

	@NonNull
	private CommonPreference<String> registerSensorDevicePref(@Nullable String customId) {
		String prefId = Algorithms.isEmpty(customId) ? fieldType.name() : fieldType.name() + customId;
		return settings.registerStringPreference(prefId, plugin.getAnyConnectedDeviceId())
				.makeProfile()
				.cache();
	}

	@Nullable
	public String getDeviceId(@NonNull ApplicationMode appMode) {
		return deviceIdPref.getModeValue(appMode);
	}

	public void setDeviceId(@NonNull String deviceId) {
		saveDeviceId(deviceId);
		applyDeviceId();
	}

	private void saveDeviceId(@NonNull String deviceId) {
		ApplicationMode appMode = app.getSettings().getApplicationMode();
		deviceIdPref.setModeValue(appMode, deviceId);
		externalDeviceId = deviceId;
	}

	@Override
	public void copySettings(@NonNull ApplicationMode appMode, @Nullable String customId) {
		copySettingsFromMode(appMode, appMode, customId);
		widgetState.copyPrefs(appMode, customId);
	}

	@Override
	public void copySettingsFromMode(@NonNull ApplicationMode sourceAppMode, @NonNull ApplicationMode appMode, @Nullable String customId) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId);
		registerSensorDevicePref(customId).setModeValue(appMode, deviceIdPref.getModeValue(sourceAppMode));
		widgetState.copyPrefsFromMode(sourceAppMode, appMode, customId);
	}

	public SensorWidgetDataFieldType getFieldType() {
		return fieldType;
	}

	protected boolean isShowSensorData() {
		return getPreference().get() == ExternalDeviceShowMode.SENSOR_DATA;
	}

	@DrawableRes
	@Override
	public int getIconId(boolean nightMode) {
		AbstractDevice<?> currentDevice = null;
		if (sensor != null) {
			currentDevice = this.sensor.getDevice();
		}
		boolean isConnected = sensor != null && currentDevice.isConnected();
		if (isConnected) {
			if (isShowSensorData()) {
				return nightMode ? fieldType.nightIconId : fieldType.dayIconId;
			} else {
				return nightMode ? fieldType.nightBatteryIconId : fieldType.dayBatteryIconId;
			}
		} else {
			if (isShowSensorData()) {
				return nightMode ? fieldType.nightDisconnectedIconId : fieldType.dayDisconnectedIconId;
			} else {
				return fieldType.disconnectedBatteryIconId;
			}
		}
	}

	@DrawableRes
	@Override
	public int getMapIconId(boolean nightMode) {
		return isShowSensorData() ? nightMode ? fieldType.nightIconId : fieldType.dayIconId : nightMode ? fieldType.nightBatteryIconId : fieldType.dayBatteryIconId;
	}
}