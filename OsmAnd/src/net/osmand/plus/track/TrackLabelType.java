package net.osmand.plus.track;

import static net.osmand.shared.gpx.PointAttributes.SENSOR_TAG_BIKE_POWER;
import static net.osmand.shared.gpx.PointAttributes.SENSOR_TAG_CADENCE;
import static net.osmand.shared.gpx.PointAttributes.SENSOR_TAG_HEART_RATE;
import static net.osmand.shared.gpx.PointAttributes.SENSOR_TAG_SPEED;
import static net.osmand.shared.gpx.PointAttributes.SENSOR_TAG_TEMPERATURE;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import net.osmand.plus.R;
import net.osmand.shared.obd.OBDCommand;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.List;

/**
 * A value that can be shown in the bubble above a split label (OsmAnd#24997).
 * Main values come from the split piece and its label point; sensor and vehicle values are averages
 * of the recorded point attributes over the piece.
 */
public enum TrackLabelType {

	ALTITUDE("altitude", R.string.altitude, R.drawable.ic_action_altitude_max, Group.MAIN, null),
	DURATION("duration", R.string.duration, R.drawable.ic_action_time_span, Group.MAIN, null),
	DISTANCE("distance", R.string.distance, R.drawable.ic_action_distance, Group.MAIN, null),
	SLOPE("slope", R.string.shared_string_slope, R.drawable.ic_action_slope, Group.MAIN, null),
	SPEED("speed", R.string.shared_string_speed, R.drawable.ic_action_speed_average, Group.MAIN, null),
	TIME_OF_DAY("time_of_day", R.string.time_of_day, R.drawable.ic_action_clock, Group.MAIN, null),
	ELEVATION_GAIN_LOSS("elevation_gain_loss", R.string.track_labels_elevation_gain_loss, R.drawable.ic_action_altitude_ascent, Group.MAIN, null),
	LENGTH("length", R.string.shared_string_length, R.drawable.ic_action_distance, Group.MAIN, null),

	BICYCLE_POWER("bicycle_power", R.string.map_widget_ant_bicycle_power, R.drawable.ic_action_sensor_bicycle_power_outlined, Group.SENSORS, SENSOR_TAG_BIKE_POWER),
	SPEED_SENSOR("speed_sensor", R.string.map_widget_ant_bicycle_speed, R.drawable.ic_action_sensor_speed_outlined, Group.SENSORS, SENSOR_TAG_SPEED),
	BICYCLE_CADENCE("bicycle_cadence", R.string.map_widget_ant_bicycle_cadence, R.drawable.ic_action_sensor_cadence_outlined, Group.SENSORS, SENSOR_TAG_CADENCE),
	HEART_RATE("heart_rate", R.string.map_widget_ant_heart_rate, R.drawable.ic_action_sensor_heart_rate_outlined, Group.SENSORS, SENSOR_TAG_HEART_RATE),
	TEMPERATURE("temperature", R.string.shared_string_temperature, R.drawable.ic_action_sensor_temperature_outlined, Group.SENSORS, SENSOR_TAG_TEMPERATURE),

	AMBIENT_TEMPERATURE("vm_atemp", R.string.obd_ambient_air_temp, R.drawable.ic_action_obd_temperature_outside, Group.VEHICLE, OBDCommand.OBD_AMBIENT_AIR_TEMPERATURE_COMMAND.getGpxTag()),
	COOLANT_TEMPERATURE("vm_ctemp", R.string.obd_engine_coolant_temp, R.drawable.ic_action_obd_temperature_coolant, Group.VEHICLE, OBDCommand.OBD_ENGINE_COOLANT_TEMP_COMMAND.getGpxTag()),
	ENGINE_OIL_TEMPERATURE("vm_eotemp", R.string.obd_engine_oil_temperature, R.drawable.ic_action_obd_temperature_engine_oil, Group.VEHICLE, OBDCommand.OBD_ENGINE_OIL_TEMPERATURE_COMMAND.getGpxTag()),
	INTAKE_TEMPERATURE("vm_itemp", R.string.obd_air_intake_temp, R.drawable.ic_action_obd_temperature_intake, Group.VEHICLE, OBDCommand.OBD_AIR_INTAKE_TEMP_COMMAND.getGpxTag()),
	FUEL_CONSUMPTION("vm_fcons", R.string.obd_fuel_consumption, R.drawable.ic_action_obd_fuel_consumption, Group.VEHICLE, OBDCommand.OBD_FUEL_CONSUMPTION_RATE_COMMAND.getGpxTag()),
	ENGINE_SPEED("vm_espeed", R.string.obd_widget_engine_speed, R.drawable.ic_action_obd_engine_speed, Group.VEHICLE, OBDCommand.OBD_RPM_COMMAND.getGpxTag()),
	FUEL_PRESSURE("vm_fpress", R.string.obd_fuel_pressure, R.drawable.ic_action_obd_fuel_pressure, Group.VEHICLE, OBDCommand.OBD_FUEL_PRESSURE_COMMAND.getGpxTag()),
	REMAINING_FUEL("vm_fuel", R.string.remaining_fuel, R.drawable.ic_action_obd_fuel_remaining, Group.VEHICLE, OBDCommand.OBD_FUEL_LEVEL_COMMAND.getGpxTag()),
	ENGINE_LOAD("vm_eload", R.string.obd_calculated_engine_load, R.drawable.ic_action_obd_engine_speed, Group.VEHICLE, OBDCommand.OBD_CALCULATED_ENGINE_LOAD_COMMAND.getGpxTag()),
	ENGINE_RUNTIME("vm_runtime", R.string.obd_engine_runtime, R.drawable.ic_action_car_running_time, Group.VEHICLE, OBDCommand.OBD_ENGINE_RUNTIME_COMMAND.getGpxTag()),
	BATTERY_VOLTAGE("vm_bvol", R.string.obd_battery_voltage, R.drawable.ic_action_obd_battery_voltage, Group.VEHICLE, OBDCommand.OBD_BATTERY_VOLTAGE_COMMAND.getGpxTag()),
	VEHICLE_SPEED("vm_vspeed", R.string.obd_widget_vehicle_speed, R.drawable.ic_action_obd_speed, Group.VEHICLE, OBDCommand.OBD_SPEED_COMMAND.getGpxTag()),
	THROTTLE_POSITION("vm_tpos", R.string.obd_throttle_position, R.drawable.ic_action_obd_throttle_position, Group.VEHICLE, OBDCommand.OBD_THROTTLE_POSITION_COMMAND.getGpxTag());

	public static final int MAX_LABELS = 4;

	public enum Group {
		MAIN, SENSORS, VEHICLE
	}

	public final String id;
	@StringRes
	public final int titleId;
	@DrawableRes
	public final int iconId;
	public final Group group;
	@Nullable
	public final String pointTag;

	TrackLabelType(@NonNull String id, @StringRes int titleId, @DrawableRes int iconId,
	               @NonNull Group group, @Nullable String pointTag) {
		this.id = id;
		this.titleId = titleId;
		this.iconId = iconId;
		this.group = group;
		this.pointTag = pointTag;
	}

	/**
	 * False for values the split label itself already shows (the distance mark, the time mark,
	 * the slope of an uphill), and for the part length outside Uphill / Downhill.
	 */
	/** A data type that the coloured label already shows is not offered for the bubble. */
	public boolean isAvailableFor(@NonNull GpxSplitType splitType, @NonNull TrackMainLabel mainLabel) {
		if (mainLabel.shows(this)) {
			return false;
		}
		return this != LENGTH || splitType == GpxSplitType.UPHILL_DOWNHILL;
	}

	@Nullable
	public static TrackLabelType getById(@Nullable String id) {
		for (TrackLabelType type : values()) {
			if (type.id.equals(id)) {
				return type;
			}
		}
		return null;
	}

	@NonNull
	public static List<TrackLabelType> parse(@Nullable String labels) {
		List<TrackLabelType> types = new ArrayList<>();
		if (!Algorithms.isEmpty(labels)) {
			for (String id : labels.split(",")) {
				TrackLabelType type = getById(id.trim());
				if (type != null && !types.contains(type) && types.size() < MAX_LABELS) {
					types.add(type);
				}
			}
		}
		return types;
	}

	@Nullable
	public static String format(@NonNull List<TrackLabelType> types) {
		if (types.isEmpty()) {
			return null;
		}
		StringBuilder builder = new StringBuilder();
		for (TrackLabelType type : types) {
			if (builder.length() > 0) {
				builder.append(',');
			}
			builder.append(type.id);
		}
		return builder.toString();
	}
}
