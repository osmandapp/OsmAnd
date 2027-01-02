package net.osmand.plus.plugins.weather.widgets;

import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.IndexConstants;
import net.osmand.core.android.MapRendererView;
import net.osmand.core.jni.Metric;
import net.osmand.core.jni.PointI;
import net.osmand.core.jni.WeatherTileResourcesManager;
import net.osmand.core.jni.WeatherTileResourcesManager.IObtainValueAsyncCallback;
import net.osmand.core.jni.WeatherTileResourcesManager.ValueRequest;
import net.osmand.core.jni.ZoomLevel;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.OsmAndConstants;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.development.OsmandDevelopmentPlugin;
import net.osmand.plus.plugins.weather.WeatherBand;
import net.osmand.plus.plugins.weather.WeatherHelper;
import net.osmand.plus.plugins.weather.WeatherPlugin;
import net.osmand.plus.plugins.weather.WeatherUtils;
import net.osmand.plus.plugins.weather.dialogs.WeatherForecastFragment;
import net.osmand.plus.plugins.weather.enums.WeatherPeriod;
import net.osmand.plus.plugins.weather.enums.WeatherSource;
import net.osmand.plus.plugins.weather.units.WeatherUnit;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.views.layers.base.OsmandMapLayer;
import net.osmand.plus.views.mapwidgets.WidgetType;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.widgets.SimpleWidget;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import java.io.File;
import java.lang.ref.WeakReference;
import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class WeatherWidget extends SimpleWidget {

	public static final String TAG = WeatherWidget.class.getSimpleName();

	private static final long TRUNCATE_MINUTES = 60 * 60 * 1000;

	private static final int MAX_METERS_TO_PREVIOUS_FORECAST = 30 * 1000;
	private static final int HIDE_OLD_DATA_DELAY = 1000;
	// the core evaluates a weather tile per request, and a moving map updates widgets on every frame;
	// MapInfoLayer updates them every 500 ms while the map stands, so the final centre is still requested
	private static final long UPDATE_INTERVAL_MILLIS = 500;

	private final WeatherPlugin plugin = PluginsHelper.getPlugin(WeatherPlugin.class);
	private final WeatherHelper weatherHelper;
	private final IObtainValueAsyncCallback callback;
	private final WeatherBand weatherBand;
	private final short band;
	private final int hideOldDataMessageId;

	private PointI lastPotition31;
	private ZoomLevel lastZoom;
	private Long dateTime;
	private long lastDateTime;
	private long lastUpdateTime;

	private boolean lastObtainingFailed;
	private PointI lastDisplayedForecastPoint31;
	private long lastDisplayedForecastTime;
	private WeatherSource cachedWeatherSource;

	private final WeatherWidgetState widgetState;
	private final WeatherPeriodForecast periodForecast;
	private WeatherPeriod displayedPeriod = WeatherPeriod.NOW;
	private WeatherUnit displayedUnit;

	public WeatherWidget(@NonNull MapActivity mapActivity, @NonNull WidgetType widgetType,
			@Nullable String customId, @Nullable WidgetsPanel panel, short band) {
		super(mapActivity, widgetType, customId, panel);
		this.band = band;
		this.hideOldDataMessageId = OsmAndConstants.UI_HANDLER_WEATHER_WIDGET + band;
		this.weatherHelper = app.getWeatherHelper();
		this.weatherBand = weatherHelper.getWeatherBand(band);
		this.callback = new ValueCallback(this);
		this.callback.swigReleaseOwnership();
		this.widgetState = new WeatherWidgetState(app, customId, widgetType);
		String clientId = TAG + "_" + (customId != null ? customId : widgetType.id);
		this.periodForecast = new WeatherPeriodForecast(app, weatherBand, clientId, this::onPeriodForecastUpdated);
	}

	private static final class ValueCallback extends IObtainValueAsyncCallback {

		private final WeakReference<WeatherWidget> widgetRef;

		private ValueCallback(@NonNull WeatherWidget widget) {
			widgetRef = new WeakReference<>(widget);
		}

		@Override
		public void method(boolean succeeded, PointI point31, long requestedTime, double value, Metric metric) {
			WeatherWidget widget = widgetRef.get();
			if (widget != null) {
				widget.app.runInUIThread(() -> {
					WeatherWidget currentWidget = widgetRef.get();
					if (currentWidget != null) {
						currentWidget.onValueObtained(succeeded, point31, requestedTime, value);
					}
				});
			}
		}
	}

	@Override
	protected void setupView(@NonNull View view) {
		super.setupView(view);
		setIcons(widgetType);
		setText(NO_VALUE, null);
	}

	@Override
	protected View.OnClickListener getOnClickListener() {
		return v -> {
			if (PluginsHelper.isActive(OsmandDevelopmentPlugin.class)) {
				showForecastInfoToast();
			}
			openForecast();
		};
	}

	protected void openForecast() {
		boolean periodValueShown = getPeriod() != WeatherPeriod.NOW && displayedUnit != null;
		Long time = periodValueShown ? periodForecast.getRelevantTime() : null;
		Short layerBand = isBandAvailable() ? band : null;
		WeatherForecastFragment.showInstance(mapActivity.getSupportFragmentManager(), layerBand, time);
	}

	@NonNull
	@Override
	public WeatherWidgetState getWidgetState() {
		return widgetState;
	}

	@Override
	public void copySettingsFromMode(@NonNull ApplicationMode sourceAppMode, @NonNull ApplicationMode appMode, @Nullable String customId) {
		super.copySettingsFromMode(sourceAppMode, appMode, customId);
		widgetState.copyPrefsFromMode(sourceAppMode, appMode, customId);
	}

	@NonNull
	protected WeatherPeriod getPeriod() {
		return widgetType == WidgetType.WEATHER_CLOUDS_WIDGET ? WeatherPeriod.NOW : widgetState.getPeriodPref().get();
	}

	private boolean isBandAvailable() {
		return plugin == null || plugin.getWeatherSource() != WeatherSource.ECMWF
				|| widgetType != WidgetType.WEATHER_CLOUDS_WIDGET && widgetType != WidgetType.WEATHER_WIND_WIDGET;
	}

	private void onValueObtained(boolean success, @NonNull PointI requestedPoint31, long requestedTime, double value) {
		if (getPeriod() != WeatherPeriod.NOW) {
			return;
		}
		WeatherTileResourcesManager resourcesManager = weatherHelper.getWeatherResourcesManager();
		if (success && resourcesManager != null) {
			lastObtainingFailed = false;

			PointI point31 = getPoint31();
			if (point31 != null && getMetersBetweenPoints(point31, requestedPoint31) > MAX_METERS_TO_PREVIOUS_FORECAST) {
				return;
			}

			lastDisplayedForecastPoint31 = requestedPoint31;
			lastDisplayedForecastTime = requestedTime;

			double convertedValue = resourcesManager.getConvertedBandValue(band, value);
			String formattedValue = resourcesManager.getFormattedBandValue(band, convertedValue, true);
			updateContent(formattedValue);
		} else {
			lastObtainingFailed = true;
			updateContent(null);
		}
	}

	public void updateContent(@Nullable String formattedValue) {
		app.removeMessagesInUiThread(hideOldDataMessageId);
		if (!Algorithms.isEmpty(formattedValue)) {
			WeatherUnit bandUnit = weatherBand.getBandUnit();
			String unit = bandUnit != null ? bandUnit.getUnit(app) : null;
			if (!isBandAvailable() && "0".equals(formattedValue)) {
				setText(NO_VALUE, unit);
			} else {
				setText(formattedValue, unit);
			}
		} else {
			setText(NO_VALUE, null);
		}
		mapActivity.getMapLayers().getMapInfoLayer().updateSideWidgets();
	}

	public void setDateTime(@Nullable Date date) {
		this.dateTime = date != null ? date.getTime() : null;
	}

	@Nullable
	public PointI getPoint31() {
		MapRendererView mapRenderer = getMyApplication().getOsmandMap().getMapView().getMapRenderer();
		if (mapRenderer != null) {
			RotatedTileBox tileBox = app.getOsmandMap().getMapView().getRotatedTileBox();
			int centerPixelX = tileBox.getCenterPixelX();
			int centerPixelY = tileBox.getCenterPixelY();
			return NativeUtilities.get31FromElevatedPixel(mapRenderer, centerPixelX, centerPixelY);
		}
		return null;
	}

	@Nullable
	public ZoomLevel getZoom() {
		MapRendererView mapRenderer = getMyApplication().getOsmandMap().getMapView().getMapRenderer();
		return mapRenderer != null ? mapRenderer.getZoomLevel() : null;
	}

	public long getDateTime() {
		long time = dateTime != null ? dateTime : System.currentTimeMillis();
		return WeatherUtils.roundForecastTimeToHour(time);
	}

	private boolean shouldObtainValue(@Nullable PointI point31, @Nullable ZoomLevel zoom, long dateTime) {
		if (point31 == null || zoom == null || dateTime == 0) {
			return false;
		}
		if (lastPotition31 == null || lastZoom == null || lastDateTime == 0) {
			return true;
		}
		
		WeatherSource currentWeatherSource = plugin.getWeatherSource();
		boolean weatherSourceChanged = cachedWeatherSource != currentWeatherSource;
		
		return point31.getX() != lastPotition31.getX()
				|| point31.getY() != lastPotition31.getY()
				|| zoom.ordinal() != lastZoom.ordinal()
				|| dateTime != lastDateTime
				|| weatherSourceChanged;
	}

	@Override
	protected void updateSimpleWidgetInfo(@Nullable OsmandMapLayer.DrawSettings drawSettings) {
		WeatherPeriod period = getPeriod();
		if (displayedPeriod != period) {
			displayedPeriod = period;
			displayedUnit = null;
			lastPotition31 = null;
			app.removeMessagesInUiThread(hideOldDataMessageId);
			setText(NO_VALUE, null);
		}
		if (period != WeatherPeriod.NOW) {
			updatePeriodInfo(period);
			return;
		}
		PointI point31 = getPoint31();
		ZoomLevel zoom = getZoom();
		long dateTime = getDateTime();

		boolean scheduleDashShow = dateTime != lastDateTime;
		if (!scheduleDashShow && lastDisplayedForecastPoint31 != null && point31 != null) {
			double metersToPreviousForecastPoint = getMetersBetweenPoints(lastDisplayedForecastPoint31, point31);
			if (metersToPreviousForecastPoint > MAX_METERS_TO_PREVIOUS_FORECAST) {
				scheduleDashShow = true;
			}
		}
		if (scheduleDashShow) {
			if (!app.hasMessagesInUiThread(hideOldDataMessageId)) {
				app.runMessageInUiThread(hideOldDataMessageId, HIDE_OLD_DATA_DELAY, () -> {
					lastDisplayedForecastTime = 0;
					lastDisplayedForecastPoint31 = null;
					setText(NO_VALUE, null);
				});
			}
		}

		WeatherTileResourcesManager resourcesManager = weatherHelper.getWeatherResourcesManager();
		long time = System.currentTimeMillis();
		if (resourcesManager != null && time - lastUpdateTime > UPDATE_INTERVAL_MILLIS
				&& shouldObtainValue(point31, zoom, dateTime)) {
			lastUpdateTime = time;
			ValueRequest request = new ValueRequest();
			request.setClientId(TAG);
			request.setBand(band);
			request.setDateTime(dateTime);
			request.setLocalData(false);
			request.setPoint31(point31);
			request.setZoom(zoom);
			request.setAbortIfNotRecent(true);
			lastPotition31 = point31;
			lastZoom = zoom;
			lastDateTime = dateTime;
			cachedWeatherSource = plugin.getWeatherSource();
			resourcesManager.obtainValueAsync(request, callback.getBinding());
		}
	}

	private void updatePeriodInfo(@NonNull WeatherPeriod period) {
		PointI point31 = getPoint31();
		ZoomLevel zoom = getZoom();
		WeatherTileResourcesManager resourcesManager = weatherHelper.getWeatherResourcesManager();
		if (point31 == null || zoom == null || resourcesManager == null || plugin == null) {
			return;
		}
		WeatherSource source = plugin.getWeatherSource();
		if (isBandAvailable()) {
			periodForecast.update(resourcesManager, point31, zoom, period, source);
		}
		if (!isBandAvailable() || !periodForecast.isLoadedFor(point31, period, source)) {
			if (displayedUnit != null) {
				displayedUnit = null;
				setText(NO_VALUE, null);
			}
		} else if (displayedUnit != weatherBand.getBandUnit()) {
			showPeriodValue(resourcesManager);
		}
	}

	private void onPeriodForecastUpdated() {
		displayedUnit = null;
		WeatherPeriod period = getPeriod();
		if (period != WeatherPeriod.NOW) {
			setText(NO_VALUE, null);
			updatePeriodInfo(period);
			mapActivity.getMapLayers().getMapInfoLayer().updateSideWidgets();
		}
	}

	private void showPeriodValue(@NonNull WeatherTileResourcesManager resourcesManager) {
		displayedUnit = weatherBand.getBandUnit();
		String unit = displayedUnit != null ? displayedUnit.getUnit(app) : null;
		setText(periodForecast.getFormattedValue(resourcesManager), unit);
	}

	private void showForecastInfoToast() {
		WeatherTileResourcesManager weatherResourcesManager = weatherHelper.getWeatherResourcesManager();
		if (weatherResourcesManager == null) {
			return;
		}

		StringBuilder stringBuilder = new StringBuilder();

		if (lastDisplayedForecastTime != 0) {
			long forecastTime = lastDisplayedForecastTime / TRUNCATE_MINUTES * TRUNCATE_MINUTES;
			stringBuilder.append("For date: ")
					.append(formatDisplayTime(forecastTime));

			long lastDownload = getForecastDbLastDownload(lastDisplayedForecastTime);
			if (lastDownload != 0) {
				stringBuilder.append(". Downloaded: ")
						.append(formatDisplayTime(lastDownload));
			}
		}

		if (lastDateTime != 0) {
			if (stringBuilder.length() > 0) {
				stringBuilder.append(". ");
			}
			String tilesStatus = getTilesStatus(weatherResourcesManager, lastDateTime);
			stringBuilder.append("Status: ")
					.append(tilesStatus);
		}

		if (stringBuilder.length() > 0) {
			app.showToastMessage(stringBuilder.toString());
		}
	}

	private long getForecastDbLastDownload(long forecastSystemTime) {
		File weatherForecastDir = app.getAppPath(IndexConstants.WEATHER_FORECAST_DIR);
		String forecastDbFileName = formatForecastDbFileName(forecastSystemTime) + IndexConstants.TIFF_DB_EXT;
		File usedForecastDb = new File(weatherForecastDir, forecastDbFileName);

		return usedForecastDb.exists() && usedForecastDb.canRead()
				? usedForecastDb.lastModified()
				: 0;
	}

	private double getMetersBetweenPoints(@NonNull PointI a, @NonNull PointI b) {
		return MapUtils.measuredDist31(a.getX(), a.getY(), b.getX(), b.getY());
	}

	@NonNull
	private String getTilesStatus(@NonNull WeatherTileResourcesManager weatherResourcesManager, long lastDateTime) {
		if (weatherResourcesManager.isEvaluatingTiles(lastDateTime)) {
			return "processing tiles";
		} else if (weatherResourcesManager.isDownloadingTiles(lastDateTime)) {
			return "downloading tiles";
		} else if (lastObtainingFailed) {
			return "error";
		}

		return "ready";
	}

	@NonNull
	private static String formatForecastDbFileName(long forecastSystemTime) {
		DateFormat format = new SimpleDateFormat("yyyyMMdd_HH00", Locale.US);
		format.setTimeZone(TimeZone.getTimeZone("UTC"));
		return format.format(new Date(forecastSystemTime));
	}

	@NonNull
	private static String formatDisplayTime(long timeMs) {
		return new SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(new Date(timeMs));
	}
}
