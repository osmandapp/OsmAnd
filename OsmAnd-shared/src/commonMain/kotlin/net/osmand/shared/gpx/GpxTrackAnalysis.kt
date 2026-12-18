package net.osmand.shared.gpx

import net.osmand.shared.data.KLatLon
import net.osmand.shared.gpx.GpxUtilities.POINT_ELEVATION
import net.osmand.shared.gpx.GpxUtilities.POINT_SPEED
import net.osmand.shared.gpx.primitives.TrkSegment
import net.osmand.shared.gpx.primitives.WptPt
import net.osmand.shared.routing.RouteColorize.ColorizationType
import net.osmand.shared.util.KAlgorithms
import net.osmand.shared.util.KMapUtils

class GpxTrackAnalysis {

	companion object {
		const val ANALYSIS_VERSION = 1

		fun prepareInformation(fileTimeStamp: Long,
		                       joinSegments: Boolean,
		                       pointsAnalyzer: TrackPointsAnalyser,
		                       segment: TrkSegment): GpxTrackAnalysis {
			val analysis = GpxTrackAnalysis()
			analysis.joinSegments = joinSegments
			return analysis.prepareInformation(fileTimeStamp, pointsAnalyzer, SplitSegment(segment))
		}
	}

	var name: String? = null
	var totalDistanceWithoutGaps = 0f
	var timeSpanWithoutGaps: Long = 0
	var timeMovingWithoutGaps: Long = 0
	var totalDistanceMovingWithoutGaps = 0f

	private val parameters = mutableMapOf<GpxParameter, Any?>()

	var minHdop = Float.NaN
	var maxHdop = Float.NaN

	var metricEnd = 0.0
	var secondaryMetricEnd = 0.0

	var locationStart: WptPt? = null
	var locationEnd: WptPt? = null

	var left = 0.0
	var right = 0.0
	var top = 0.0
	var bottom = 0.0

	var segmentSlopeType: TrkSegment.SegmentSlopeType? = null
	var slopeCount: Int? = null
	var slopeValue: Double? = null

	var pointAttributes = mutableListOf<PointAttributes>()
	var availableAttributes = mutableSetOf<String>()

	/** Values recorded with the points under tags the app has no code for, numeric or discrete. */
	var pointValueTags = PointValueTags()
		private set

	// The per point list is only needed to render a track (charts, colorize, gps filter)
	// Reindexing stores just the db columns, so it turns collecting off to keep the
	// retained size of the analysis independent of the track points count
	var collectPointData = true

	var maxDistanceBetweenPoints = 0.0F

	var hasSpeedInTrack = false
	var hasElevationMetricsInGpx = false

	var lastUphill: ElevationDiffsCalculator.SlopeInfo? = null
	var lastDownhill: ElevationDiffsCalculator.SlopeInfo? = null

	private var _diffElevationUp: Double = 0.0
	private var _diffElevationDown: Double = 0.0

	fun getGpxParameter(parameter: GpxParameter): Any? {
		return parameters[parameter] ?: parameter.defaultValue
	}

	fun setGpxParameter(parameter: GpxParameter, value: Any?) {
		parameters[parameter] = value
	}

	fun setGpxParameters(parameters: Map<GpxParameter, Any?>) {
		this.parameters.putAll(parameters)
	}

	var startTime: Long
		get() = getGpxParameter(GpxParameter.START_TIME) as Long
		set(value) = setGpxParameter(GpxParameter.START_TIME, value)

	var endTime: Long
		get() = getGpxParameter(GpxParameter.END_TIME) as Long
		set(value) = setGpxParameter(GpxParameter.END_TIME, value)

	var timeSpan: Long
		get() = getGpxParameter(GpxParameter.TIME_SPAN) as Long
		set(value) = setGpxParameter(GpxParameter.TIME_SPAN, value)

	var expectedRouteDuration: Long
		get() = getGpxParameter(GpxParameter.EXPECTED_DURATION) as Long
		set(value) = setGpxParameter(GpxParameter.EXPECTED_DURATION, value)

	var timeMoving: Long
		get() = getGpxParameter(GpxParameter.TIME_MOVING) as Long
		set(value) = setGpxParameter(GpxParameter.TIME_MOVING, value)

	var maxElevation: Double
		get() = getGpxParameter(GpxParameter.MAX_ELEVATION) as Double
		set(value) = setGpxParameter(GpxParameter.MAX_ELEVATION, value)

	var diffElevationUp: Double
		get() = getGpxParameter(GpxParameter.DIFF_ELEVATION_UP) as Double
		set(value) = setGpxParameter(GpxParameter.DIFF_ELEVATION_UP, value)

	var diffElevationDown: Double
		get() = getGpxParameter(GpxParameter.DIFF_ELEVATION_DOWN) as Double
		set(value) = setGpxParameter(GpxParameter.DIFF_ELEVATION_DOWN, value)

	var minElevation: Double
		get() = getGpxParameter(GpxParameter.MIN_ELEVATION) as Double
		set(value) = setGpxParameter(GpxParameter.MIN_ELEVATION, value)

	var avgElevation: Double
		get() = getGpxParameter(GpxParameter.AVG_ELEVATION) as Double
		set(value) = setGpxParameter(GpxParameter.AVG_ELEVATION, value)

	var avgSpeed: Float
		get() = (getGpxParameter(GpxParameter.AVG_SPEED) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_SPEED, value.toDouble())

	var minSpeed: Float
		get() = (getGpxParameter(GpxParameter.MIN_SPEED) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MIN_SPEED, value.toDouble())

	var maxSpeed: Float
		get() = (getGpxParameter(GpxParameter.MAX_SPEED) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_SPEED, value.toDouble())

	var maxSensorHr: Int
		get() = getGpxParameter(GpxParameter.MAX_SENSOR_HEART_RATE) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_SENSOR_HEART_RATE, value)

	var minSensorHr: Int
		get() = getGpxParameter(GpxParameter.MIN_SENSOR_HEART_RATE) as Int
		set(value) = setGpxParameter(GpxParameter.MIN_SENSOR_HEART_RATE, value)

	var points: Int
		get() = getGpxParameter(GpxParameter.POINTS) as Int
		set(value) = setGpxParameter(GpxParameter.POINTS, value)

	var wptPoints: Int
		get() = getGpxParameter(GpxParameter.WPT_POINTS) as Int
		set(value) = setGpxParameter(GpxParameter.WPT_POINTS, value)

	var maxSensorTemperature: Int
		get() = getGpxParameter(GpxParameter.MAX_SENSOR_TEMPERATURE) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_SENSOR_TEMPERATURE, value)

	var maxSensorPower: Int
		get() = getGpxParameter(GpxParameter.MAX_SENSOR_POWER) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_SENSOR_POWER, value)

	var totalTracks: Int
		get() = getGpxParameter(GpxParameter.TOTAL_TRACKS) as Int
		set(value) = setGpxParameter(GpxParameter.TOTAL_TRACKS, value)

	var maxSensorSpeed: Float
		get() = (getGpxParameter(GpxParameter.MAX_SENSOR_SPEED) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_SENSOR_SPEED, value.toDouble())

	var maxSensorCadence: Float
		get() = (getGpxParameter(GpxParameter.MAX_SENSOR_CADENCE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_SENSOR_CADENCE, value.toDouble())

	var avgSensorSpeed: Float
		get() = (getGpxParameter(GpxParameter.AVG_SENSOR_SPEED) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_SENSOR_SPEED, value.toDouble())

	var avgSensorCadence: Float
		get() = (getGpxParameter(GpxParameter.AVG_SENSOR_CADENCE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_SENSOR_CADENCE, value.toDouble())

	var avgSensorHr: Float
		get() = (getGpxParameter(GpxParameter.AVG_SENSOR_HEART_RATE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_SENSOR_HEART_RATE, value.toDouble())

	var avgSensorPower: Float
		get() = (getGpxParameter(GpxParameter.AVG_SENSOR_POWER) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_SENSOR_POWER, value.toDouble())

	var avgSensorTemperature: Float
		get() = (getGpxParameter(GpxParameter.AVG_SENSOR_TEMPERATURE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_SENSOR_TEMPERATURE, value.toDouble())

	var totalDistanceMoving: Float
		get() = (getGpxParameter(GpxParameter.TOTAL_DISTANCE_MOVING) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.TOTAL_DISTANCE_MOVING, value.toDouble())

	var totalDistance: Float
		get() = (getGpxParameter(GpxParameter.TOTAL_DISTANCE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.TOTAL_DISTANCE, value.toDouble())

	var joinSegments: Boolean
		get() = (getGpxParameter(GpxParameter.JOIN_SEGMENTS) as Boolean)
		set(value) = (setGpxParameter(GpxParameter.JOIN_SEGMENTS, value))

	var avgObdEngineLoad: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_ENGINE_LOAD) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_ENGINE_LOAD, value.toDouble())

	var maxObdEngineLoad: Float
		get() = (getGpxParameter(GpxParameter.MAX_OBD_ENGINE_LOAD) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_ENGINE_LOAD, value.toDouble())

	var avgObdThrottlePosition: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_THROTTLE_POSITION) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_THROTTLE_POSITION, value.toDouble())

	var maxObdThrottlePosition: Float
		get() = (getGpxParameter(GpxParameter.MAX_OBD_THROTTLE_POSITION) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_THROTTLE_POSITION, value.toDouble())

	var avgObdEngineOilTemperature: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_ENGINE_OIL_TEMPERATURE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_ENGINE_OIL_TEMPERATURE, value.toDouble())

	var maxObdEngineOilTemperature: Int
		get() = getGpxParameter(GpxParameter.MAX_OBD_ENGINE_OIL_TEMPERATURE) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_ENGINE_OIL_TEMPERATURE, value)

	var avgObdFuelPressure: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_FUEL_PRESSURE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_FUEL_PRESSURE, value.toDouble())

	var maxObdFuelPressure: Int
		get() = getGpxParameter(GpxParameter.MAX_OBD_FUEL_PRESSURE) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_FUEL_PRESSURE, value)

	var avgObdBatteryVoltage: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_BATTERY_VOLTAGE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_BATTERY_VOLTAGE, value.toDouble())

	var maxObdBatteryVoltage: Float
		get() = (getGpxParameter(GpxParameter.MAX_OBD_BATTERY_VOLTAGE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_BATTERY_VOLTAGE, value.toDouble())

	var avgObdAmbientAirTemperature: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_AMBIENT_AIR_TEMPERATURE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_AMBIENT_AIR_TEMPERATURE, value.toDouble())

	var maxObdAmbientAirTemperature: Int
		get() = getGpxParameter(GpxParameter.MAX_OBD_AMBIENT_AIR_TEMPERATURE) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_AMBIENT_AIR_TEMPERATURE, value)

	var avgObdEngineRpm: Int
		get() = getGpxParameter(GpxParameter.AVG_OBD_ENGINE_RPM) as Int
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_ENGINE_RPM, value)

	var maxObdEngineRpm: Int
		get() = getGpxParameter(GpxParameter.MAX_OBD_ENGINE_RPM) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_ENGINE_RPM, value)

	var avgObdEngineRuntime: Long
		get() = getGpxParameter(GpxParameter.AVG_OBD_ENGINE_RUNTIME) as Long
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_ENGINE_RUNTIME, value)

	var maxObdEngineRuntime: Long
		get() = getGpxParameter(GpxParameter.MAX_OBD_ENGINE_RUNTIME) as Long
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_ENGINE_RUNTIME, value)

	var avgObdVehicleSpeed: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_VEHICLE_SPEED) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_VEHICLE_SPEED, value.toDouble())

	var maxObdVehicleSpeed: Int
		get() = getGpxParameter(GpxParameter.MAX_OBD_VEHICLE_SPEED) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_VEHICLE_SPEED, value)

	var avgObdAirIntakeTemperature: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_AIR_INTAKE_TEMPERATURE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_AIR_INTAKE_TEMPERATURE, value.toDouble())

	var maxObdAirIntakeTemperature: Int
		get() = getGpxParameter(GpxParameter.MAX_OBD_AIR_INTAKE_TEMPERATURE) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_AIR_INTAKE_TEMPERATURE, value)

	var avgObdEngineCoolantTemperature: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_ENGINE_COOLANT_TEMPERATURE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_ENGINE_COOLANT_TEMPERATURE, value.toDouble())

	var maxObdEngineCoolantTemperature: Int
		get() = getGpxParameter(GpxParameter.MAX_OBD_ENGINE_COOLANT_TEMPERATURE) as Int
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_ENGINE_COOLANT_TEMPERATURE, value)

	var avgObdFuelConsumptionRate: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_FUEL_CONSUMPTION_RATE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_FUEL_CONSUMPTION_RATE, value.toDouble())

	var maxObdFuelConsumptionRate: Float
		get() = (getGpxParameter(GpxParameter.MAX_OBD_FUEL_CONSUMPTION_RATE) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_FUEL_CONSUMPTION_RATE, value.toDouble())

	var avgObdFuelLevel: Float
		get() = (getGpxParameter(GpxParameter.AVG_OBD_FUEL_LEVEL) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.AVG_OBD_FUEL_LEVEL, value.toDouble())

	var maxObdFuelLevel: Float
		get() = (getGpxParameter(GpxParameter.MAX_OBD_FUEL_LEVEL) as Double).toFloat()
		set(value) = setGpxParameter(GpxParameter.MAX_OBD_FUEL_LEVEL, value.toDouble())


	fun isTimeSpecified(): Boolean {
		val startTime = startTime
		val endTime = endTime
		return startTime != Long.MAX_VALUE && startTime != 0L && endTime != Long.MIN_VALUE && endTime != 0L
	}

	fun isTimeMoving(): Boolean {
		return timeMoving != 0L
	}

	fun isElevationSpecified(): Boolean {
		return maxElevation != -100.0
	}

	fun hasSpeedInTrack(): Boolean {
		return hasSpeedInTrack
	}

	fun isBoundsCalculated(): Boolean {
		return left != 0.0 && right != 0.0 && top != 0.0 && bottom != 0.0
	}

	fun isSpeedSpecified(): Boolean {
		return avgSpeed > 0
	}

	fun isHdopSpecified(): Boolean {
		return minHdop > 0
	}

	fun isColorizationTypeAvailable(colorizationType: ColorizationType): Boolean {
		return when (colorizationType) {
			ColorizationType.SPEED -> isSpeedSpecified()
			ColorizationType.ELEVATION, ColorizationType.SLOPE -> isElevationSpecified()
			else -> true
		}
	}

	fun setLatLonStart(latitude: Double, longitude: Double) {
		setGpxParameter(GpxParameter.START_LAT, latitude)
		setGpxParameter(GpxParameter.START_LON, longitude)
	}

	fun getLatLonStart(): KLatLon? {
		val lat = getGpxParameter(GpxParameter.START_LAT)
		val lon = getGpxParameter(GpxParameter.START_LON)
		return if (lat != null && lon != null) KLatLon(lat as Double, lon as Double) else null
	}

	fun getLatStart(): Any? {
		return getGpxParameter(GpxParameter.START_LAT)
	}

	fun getLonStart(): Any? {
		return getGpxParameter(GpxParameter.START_LON)
	}

	fun hasSpeedData(): Boolean {
		return hasData(POINT_SPEED)
	}

	fun hasElevationData(): Boolean {
		return hasData(POINT_ELEVATION)
	}

	fun hasElevationMetrics(): Boolean {
		return hasElevationMetricsInGpx || hasElevationData() || isElevationSpecified()
	}

	/**
	 * Whether the track can be colored by the point value [tag]. A summary read from the database has no
	 * point attributes: then the value is taken as present, the track falls back to gray where it is not.
	 */
	fun isPointValueAvailable(tag: String): Boolean = availableAttributes.isEmpty() || hasData(tag)

	fun hasData(tag: String): Boolean {
		if (tag == PointAttributes.SENSOR_TAG_TEMPERATURE) {
			return availableAttributes.any { it == PointAttributes.SENSOR_TAG_TEMPERATURE_W || it == PointAttributes.SENSOR_TAG_TEMPERATURE_A }
		}
		return availableAttributes.contains(tag)
	}

	fun setHasData(tag: String, hasData: Boolean) {
		if (hasData) {
			availableAttributes.add(tag)
		} else {
			availableAttributes.remove(tag)
		}
	}

	var wptCategoryNames: String?
		get() = getGpxParameter(GpxParameter.WPT_CATEGORY_NAMES) as String?
		set(value) = setGpxParameter(GpxParameter.WPT_CATEGORY_NAMES, value)

	fun setWptCategoryNames(wptCategoryNames: Set<String>?) {
		setGpxParameter(GpxParameter.WPT_CATEGORY_NAMES,
			wptCategoryNames?.let { KAlgorithms.encodeCollection(it) })
	}

	fun getWptCategoryNamesSet(): Set<String>? {
		return wptCategoryNames?.let { KAlgorithms.decodeStringSet(it) }
	}

	fun prepareInformation(
		fileTimeStamp: Long,
		pointsAnalyser: TrackPointsAnalyser?,
		vararg splitSegments: SplitSegment
	): GpxTrackAnalysis {
		var startTimeOfSingleSegment: Long = 0
		var endTimeOfSingleSegment: Long = 0

		var distanceOfSingleSegment = 0f
		var distanceMovingOfSingleSegment = 0f
		var timeMovingOfSingleSegment: Long = 0

		var totalElevation = 0f
		var elevationPoints = 0
		var speedCount = 0
		var timeDiffMillis: Long = 0
		var timeDiff = 0.0
		var totalSpeedSum = 0.0

		var sensorSpeedCount = 0
		var totalSensorSpeedSum = 0.0
		var sensorHrCount = 0
		var totalSensorHrSum = 0.0
		var sensorPowerCount = 0
		var totalSensorPowerSum = 0.0
		var sensorTemperatureCount = 0
		var totalSensorTemperatureSum = 0.0
		var sensorCadenceCount = 0
		var totalSensorCadenceSum = 0.0

		var _totalDistance = 0f
		var _startTime = Long.MAX_VALUE
		var _endTime = Long.MIN_VALUE
		var _expectedRouteDuration = 0L
		var _points = 0
		var _timeMoving = 0L
		var _totalDistanceMoving = 0f
		var _minSpeed = Float.MAX_VALUE
		var _maxSpeed = 0f
		var _minElevation = 99999.0
		var _maxElevation = -100.0
		var _maxSensorSpeed = 0f
		var _maxSensorCadence = 0f
		var _minSensorHr = 0
		var _maxSensorHr = 0
		var _maxSensorTemperature = 0
		var _maxSensorPower = 0
		var _maxObdEngineLoad = maxObdEngineLoad
		var _maxObdThrottlePosition = maxObdThrottlePosition
		var _maxObdEngineRpm = maxObdEngineRpm
		var _maxObdEngineRuntime = maxObdEngineRuntime
		var _maxObdFuelPressure = maxObdFuelPressure
		var _maxObdBatteryVoltage = maxObdBatteryVoltage
		var _maxObdVehicleSpeed = maxObdVehicleSpeed
		var _maxObdFuelConsumptionRate = maxObdFuelConsumptionRate
		var _maxObdFuelLevel = maxObdFuelLevel
		var _maxObdAirIntakeTemperature = maxObdAirIntakeTemperature
		var _maxObdEngineCoolantTemperature = maxObdEngineCoolantTemperature
		var _maxObdEngineOilTemperature = maxObdEngineOilTemperature
		var _maxObdAmbientAirTemperature = maxObdAmbientAirTemperature

		var obdEngineLoadCount = 0
		var totalObdEngineLoad = 0.0
		var obdThrottleCount = 0
		var totalObdThrottle = 0.0
		var obdRpmCount = 0
		var totalObdRpm = 0.0
		var obdRuntimeCount = 0
		var totalObdRuntime = 0L
		var obdFuelPressureCount = 0
		var totalObdFuelPressure = 0.0
		var obdBatteryVoltageCount = 0
		var totalObdBatteryVoltage = 0.0
		var obdVehicleSpeedCount = 0
		var totalObdVehicleSpeed = 0.0
		var obdFuelConsumptionCount = 0
		var totalObdFuelConsumption = 0.0
		var obdFuelLevelCount = 0
		var totalObdFuelLevel = 0.0
		var obdTempIntakeCount = 0
		var totalObdTempIntake = 0.0
		var obdTempCoolantCount = 0
		var totalObdTempCoolant = 0.0
		var obdTempOilCount = 0
		var totalObdTempOil = 0.0
		var obdTempAmbientCount = 0
		var totalObdTempAmbient = 0.0

		_diffElevationUp = 0.0
		_diffElevationDown = 0.0

		var estimatedPointCount = 0
		for (segment in splitSegments) {
			estimatedPointCount += segment.getNumberOfPoints()
		}

		pointAttributes = if (collectPointData) ArrayList(estimatedPointCount) else mutableListOf()
		availableAttributes = mutableSetOf()
		pointValueTags = PointValueTags()

		for (s in splitSegments) {
			val numberOfPoints = s.getNumberOfPoints()
			val isWholeSegment = s.startPointInd == 0 && s.startCoeff == 0.0
					&& s.endPointInd == s.segment.points.size - 2 && s.endCoeff == 1.0
			var segmentDistance = 0f
			val segmentAttributes = ArrayList<PointAttributes>(numberOfPoints)
			metricEnd += s.metricEnd
			secondaryMetricEnd += s.secondaryMetricEnd
			_points += numberOfPoints
			_expectedRouteDuration += getExpectedRouteSegmentDuration(s)

			for (j in 0 until numberOfPoints) {
				val point = s[j]
				if (j == 0 && locationStart == null) {
					locationStart = point
					setLatLonStart(point.lat, point.lon)
				}
				if (j == numberOfPoints - 1) {
					locationEnd = point
				}

				val time = point.time
				if (time != 0L) {
					if (s.metricEnd == 0.0) {
						if (s.segment.generalSegment) {
							if (point.firstPoint) {
								startTimeOfSingleSegment = time
							} else if (point.lastPoint) {
								endTimeOfSingleSegment = time
							}
							if (startTimeOfSingleSegment != 0L && endTimeOfSingleSegment != 0L) {
								timeSpanWithoutGaps += endTimeOfSingleSegment - startTimeOfSingleSegment
								startTimeOfSingleSegment = 0
								endTimeOfSingleSegment = 0
							}
						}
					}
					_startTime = minOf(_startTime, time)
					_endTime = maxOf(_endTime, time)
				}
				updateBounds(point)

				var speed = point.speed
				if (speed > 0) {
					hasSpeedInTrack = true
				}
				updateHdop(point)

				val hasPartialStart = j == 1 && s.startCoeff > 0
				val hasExactSubsegmentStart = j == 0 && s.startPointInd > 0 && s.startCoeff == 0.0
				var distance = point.attributes?.distance ?: -1f
				if (hasPartialStart) {
					distance = -1f
				}
				if (j > 0) {
					val prev = s[j - 1]
					if (distance < 0f) {
						distance = KMapUtils.getEllipsoidDistance(prev.lat, prev.lon, point.lat, point.lon).toFloat()
					}
					if (distance > maxDistanceBetweenPoints) {
						maxDistanceBetweenPoints = distance
					}
					_totalDistance += distance
					segmentDistance += distance
					val isSyntheticEnd = j == numberOfPoints - 1 && s.endCoeff != 1.0
					if (isWholeSegment || isSyntheticEnd) {
						point.distance = segmentDistance.toDouble()
					}

					timeDiffMillis = maxOf(0, point.time - prev.time)
					timeDiff = timeDiffMillis.toDouble() / 1000

					if (!hasSpeedInTrack && speed == 0f && timeDiff > 0) {
						speed = (distance / timeDiff).toFloat()
					}

					val timeSpecified = point.time != 0L && prev.time != 0L
					if (speed > 0 && timeSpecified && distance > timeDiffMillis / 10000f) {
						_timeMoving += timeDiffMillis
						_totalDistanceMoving += distance
						if (s.segment.generalSegment && !point.firstPoint) {
							timeMovingOfSingleSegment += timeDiffMillis
							distanceMovingOfSingleSegment += distance
						}
					}
				} else {
					distance = 0f
					timeDiffMillis = 0
					timeDiff = 0.0
				}

				_minSpeed = minOf(speed, _minSpeed)
				if (speed > 0 && !speed.isInfinite()) {
					totalSpeedSum += speed
					_maxSpeed = maxOf(speed, _maxSpeed)
					speedCount++
				}
				val isNaN = point.ele.isNaN()
				val elevation = if (isNaN) Float.NaN else point.ele.toFloat()
				if (!isNaN) {
					totalElevation += point.ele.toFloat()
					elevationPoints++
					_minElevation = minOf(point.ele, _minElevation)
					_maxElevation = maxOf(point.ele, _maxElevation)
				}

				var firstPoint = false
				var lastPoint = false
				if (s.segment.generalSegment) {
					distanceOfSingleSegment += distance
					if (point.firstPoint) {
						firstPoint = j > 0;
						distanceOfSingleSegment = 0f
						timeMovingOfSingleSegment = 0
						distanceMovingOfSingleSegment = 0f
					}
					if (point.lastPoint || j == numberOfPoints - 1) {
						lastPoint = j < numberOfPoints - 1;
						totalDistanceWithoutGaps += distanceOfSingleSegment
						timeMovingWithoutGaps += timeMovingOfSingleSegment
						totalDistanceMovingWithoutGaps += distanceMovingOfSingleSegment
					}
				}

				val hasExactPartialEnd = !isWholeSegment
						&& j == numberOfPoints - 1 && s.endCoeff == 1.0
				val needsDetachedAttributes = hasPartialStart || hasExactSubsegmentStart || hasExactPartialEnd

				// Reuse existing PointAttributes to avoid per-point allocation. Source points at
				// partial interval boundaries have interval-specific values, so detach their attributes.
				// Whole segment endpoints stay attached to populate the per-point cache.
				val attributes = if (needsDetachedAttributes) {
					point.attributes?.copy() ?: PointAttributes(0f, 0f, false, false)
				} else {
					point.attributes ?: run {
						val a = PointAttributes(0f, 0f, false, false)
						point.attributes = a
						a
					}
				}

				// Update fields
				attributes.distance = distance
				attributes.timeDiff = timeDiff.toFloat()
				attributes.firstPoint = firstPoint
				attributes.lastPoint = lastPoint
				attributes.speed = speed
				attributes.elevation = elevation

				addWptAttribute(point, attributes, pointsAnalyser)
				segmentAttributes.add(attributes)
				if (attributes.sensorSpeed > 0 && !attributes.sensorSpeed.isInfinite()) {
					_maxSensorSpeed = maxOf(attributes.sensorSpeed, _maxSensorSpeed)
					sensorSpeedCount++
					totalSensorSpeedSum += attributes.sensorSpeed
				}

				if (attributes.bikeCadence > 0) {
					_maxSensorCadence = maxOf(attributes.bikeCadence, _maxSensorCadence)
					sensorCadenceCount++
					totalSensorCadenceSum += attributes.bikeCadence
				}

				if (attributes.heartRate > 0) {
					val hr = attributes.heartRate.toInt()
					_maxSensorHr = maxOf(hr, _maxSensorHr)
					_minSensorHr = if (_minSensorHr == 0) hr else minOf(hr, _minSensorHr)
					sensorHrCount++
					totalSensorHrSum += attributes.heartRate
				}

				val temperature = attributes.getTemperature()
				if (temperature > 0) {
					_maxSensorTemperature = maxOf(temperature.toInt(), _maxSensorTemperature)
					sensorTemperatureCount++
					totalSensorTemperatureSum += temperature
				}

				if (attributes.bikePower > 0) {
					_maxSensorPower = maxOf(attributes.bikePower.toInt(), _maxSensorPower)
					sensorPowerCount++
					totalSensorPowerSum += attributes.bikePower
				}

				val engineLoad = attributes.engineLoad
				if (!engineLoad.isNaN()) {
					_maxObdEngineLoad = maxOf(_maxObdEngineLoad, engineLoad)
					totalObdEngineLoad += engineLoad
					obdEngineLoadCount++
				}

				val throttlePosition = attributes.throttlePosition
				if (!throttlePosition.isNaN()) {
					_maxObdThrottlePosition = maxOf(_maxObdThrottlePosition, throttlePosition)
					totalObdThrottle += throttlePosition
					obdThrottleCount++
				}

				val rpmSpeed = attributes.rpmSpeed
				if (!rpmSpeed.isNaN()) {
					val rpm = rpmSpeed.toInt()
					_maxObdEngineRpm = maxOf(_maxObdEngineRpm, rpm)
					totalObdRpm += rpm
					obdRpmCount++
				}

				val runtimeEngine = attributes.runtimeEngine
				if (!runtimeEngine.isNaN()) {
					val runtime = runtimeEngine.toLong()
					_maxObdEngineRuntime = maxOf(_maxObdEngineRuntime, runtime)
					totalObdRuntime += runtime
					obdRuntimeCount++
				}

				val fuelPressure = attributes.fuelPressure
				if (!fuelPressure.isNaN()) {
					val fuelP = fuelPressure.toInt()
					_maxObdFuelPressure = maxOf(_maxObdFuelPressure, fuelP)
					totalObdFuelPressure += fuelP
					obdFuelPressureCount++
				}

				val batteryVoltage = attributes.batteryVoltage
				if (!batteryVoltage.isNaN()) {
					_maxObdBatteryVoltage = maxOf(_maxObdBatteryVoltage, batteryVoltage)
					totalObdBatteryVoltage += batteryVoltage
					obdBatteryVoltageCount++
				}

				val vehicleSpeed = attributes.vehicleSpeed
				if (!vehicleSpeed.isNaN()) {
					val _speed = vehicleSpeed.toInt()
					_maxObdVehicleSpeed = maxOf(_maxObdVehicleSpeed, _speed)
					totalObdVehicleSpeed += _speed
					obdVehicleSpeedCount++
				}

				val fuelConsumption = attributes.fuelConsumption
				if (!fuelConsumption.isNaN()) {
					_maxObdFuelConsumptionRate = maxOf(_maxObdFuelConsumptionRate, fuelConsumption)
					totalObdFuelConsumption += fuelConsumption
					obdFuelConsumptionCount++
				}

				val fuelRemaining = attributes.fuelRemaining
				if (!fuelRemaining.isNaN()) {
					_maxObdFuelLevel = maxOf(_maxObdFuelLevel, fuelRemaining)
					totalObdFuelLevel += fuelRemaining
					obdFuelLevelCount++
				}

				val intakeTemp = attributes.intakeTemp
				if (intakeTemp.isFinite()) {
					val temp = intakeTemp.toInt()
					_maxObdAirIntakeTemperature = maxOf(_maxObdAirIntakeTemperature, temp)
					totalObdTempIntake += temp
					obdTempIntakeCount++
				}

				val coolantTemp = attributes.coolantTemp
				if (coolantTemp.isFinite()) {
					val temp = coolantTemp.toInt()
					_maxObdEngineCoolantTemperature = maxOf(_maxObdEngineCoolantTemperature, temp)
					totalObdTempCoolant += temp
					obdTempCoolantCount++
				}

				val engineOilTemp = attributes.engineOilTemp
				if (engineOilTemp.isFinite()) {
					val temp = engineOilTemp.toInt()
					_maxObdEngineOilTemperature = maxOf(_maxObdEngineOilTemperature, temp)
					totalObdTempOil += temp
					obdTempOilCount++
				}

				val ambientTemp = attributes.ambientTemp
				if (ambientTemp.isFinite()) {
					val temp = ambientTemp.toInt()
					_maxObdAmbientAirTemperature = maxOf(_maxObdAmbientAirTemperature, temp)
					totalObdTempAmbient += temp
					obdTempAmbientCount++
				}

			}
			processElevationDiff(s, segmentAttributes)
		}

		if (!joinSegments && totalDistanceWithoutGaps > 0) {
			totalDistance = totalDistanceWithoutGaps
		} else {
			totalDistance = _totalDistance
		}
		points = _points
		expectedRouteDuration = _expectedRouteDuration
		startTime = _startTime
		endTime = _endTime
		timeMoving = _timeMoving
		totalDistanceMoving = _totalDistanceMoving
		minSpeed = _minSpeed
		maxSpeed = _maxSpeed
		minElevation = _minElevation
		maxElevation = _maxElevation
		maxSensorSpeed = _maxSensorSpeed
		maxSensorCadence = _maxSensorCadence
		minSensorHr = _minSensorHr
		maxSensorHr = _maxSensorHr
		maxSensorTemperature = _maxSensorTemperature
		maxSensorPower = _maxSensorPower
		maxObdEngineLoad = _maxObdEngineLoad
		maxObdThrottlePosition = _maxObdThrottlePosition
		maxObdEngineRpm = _maxObdEngineRpm
		maxObdEngineRuntime = _maxObdEngineRuntime
		maxObdFuelPressure = _maxObdFuelPressure
		maxObdBatteryVoltage = _maxObdBatteryVoltage
		maxObdVehicleSpeed = _maxObdVehicleSpeed
		maxObdFuelConsumptionRate = _maxObdFuelConsumptionRate
		maxObdFuelLevel = _maxObdFuelLevel
		maxObdAirIntakeTemperature = _maxObdAirIntakeTemperature
		maxObdEngineCoolantTemperature = _maxObdEngineCoolantTemperature
		maxObdEngineOilTemperature = _maxObdEngineOilTemperature
		maxObdAmbientAirTemperature = _maxObdAmbientAirTemperature
		diffElevationUp = _diffElevationUp
		diffElevationDown = _diffElevationDown

		checkUnspecifiedValues(fileTimeStamp)
		processAverageValues(totalElevation, elevationPoints, totalSpeedSum, speedCount)

		avgSensorSpeed = processAverageValue(totalSensorSpeedSum, sensorSpeedCount)
		avgSensorCadence = processAverageValue(totalSensorCadenceSum, sensorCadenceCount)
		avgSensorHr = processAverageValue(totalSensorHrSum, sensorHrCount)
		avgSensorPower = processAverageValue(totalSensorPowerSum, sensorPowerCount)
		avgSensorTemperature =
			processAverageValue(totalSensorTemperatureSum, sensorTemperatureCount)

		avgObdEngineLoad = processAverageValue(totalObdEngineLoad, obdEngineLoadCount)
		avgObdThrottlePosition = processAverageValue(totalObdThrottle, obdThrottleCount)
		avgObdEngineRpm = processAverageInt(totalObdRpm, obdRpmCount)
		avgObdEngineRuntime = processAverageLong(totalObdRuntime, obdRuntimeCount)
		avgObdFuelPressure = processAverageValue(totalObdFuelPressure, obdFuelPressureCount)
		avgObdBatteryVoltage = processAverageValue(totalObdBatteryVoltage, obdBatteryVoltageCount)
		avgObdVehicleSpeed = processAverageValue(totalObdVehicleSpeed, obdVehicleSpeedCount)
		avgObdFuelConsumptionRate = processAverageValue(totalObdFuelConsumption, obdFuelConsumptionCount)
		avgObdFuelLevel = processAverageValue(totalObdFuelLevel, obdFuelLevelCount)
		avgObdAirIntakeTemperature = processAverageValue(totalObdTempIntake, obdTempIntakeCount)
		avgObdEngineCoolantTemperature = processAverageValue(totalObdTempCoolant, obdTempCoolantCount)
		avgObdEngineOilTemperature = processAverageValue(totalObdTempOil, obdTempOilCount)
		avgObdAmbientAirTemperature = processAverageValue(totalObdTempAmbient, obdTempAmbientCount)

		return this
	}

	private fun addWptAttribute(
		point: WptPt, attributes: PointAttributes, pointsAnalyser: TrackPointsAnalyser?
	) {
		if (!hasSpeedData() && attributes.speed > 0) {
			setHasData(POINT_SPEED, true)
		}
		if (!hasElevationData() && !attributes.elevation.isNaN()) {
			setHasData(POINT_ELEVATION, true)
		}
		pointsAnalyser?.onAnalysePoint(this, point, attributes)
		pointValueTags.onPoint(this, point, attributes)
		if (collectPointData) {
			pointAttributes.add(attributes)
		}
	}

	private fun updateBounds(point: WptPt) {
		if (left == 0.0 && right == 0.0) {
			left = point.getLongitude()
			right = point.getLongitude()
			top = point.getLatitude()
			bottom = point.getLatitude()
		} else {
			left = minOf(left, point.getLongitude())
			right = maxOf(right, point.getLongitude())
			top = maxOf(top, point.getLatitude())
			bottom = minOf(bottom, point.getLatitude())
		}
	}

	private fun updateHdop(point: WptPt) {
		val hdop = point.hdop
		if (hdop > 0) {
			if (minHdop.isNaN() || hdop < minHdop) {
				minHdop = hdop
			}
			if (maxHdop.isNaN() || hdop > maxHdop) {
				maxHdop = hdop
			}
		}
	}

	private fun checkUnspecifiedValues(fileTimeStamp: Long) {
		if (totalDistance < 0) {
			availableAttributes.clear()
		}
		if (!isTimeSpecified()) {
			startTime = fileTimeStamp
			endTime = fileTimeStamp
		}
		if (timeSpan == 0L) {
			timeSpan = endTime - startTime
		}
	}

	fun getDurationInMs(): Long {
		return if (timeSpan > 0) timeSpan else expectedRouteDuration
	}

	fun getDurationInSeconds(): Int {
		return (getDurationInMs() / 1000f + 0.5f).toInt()
	}

	private fun getExpectedRouteSegmentDuration(segment: SplitSegment): Long {
		val routeSegments = segment.segment.routeSegments
		var result: Long = 0
		for (routeSegment in routeSegments) {
			result += (1000 * KAlgorithms.parseFloatSilently(
				routeSegment.segmentTime, 0.0f
			)).toLong()
		}
		return result
	}

	private fun processAverageValues(
		totalElevation: Float, elevationPoints: Int, totalSpeedSum: Double, speedCount: Int
	) {
		if (elevationPoints > 0) {
			avgElevation = totalElevation.toDouble() / elevationPoints
		}
		avgSpeed = if (speedCount > 0) {
			if (timeMoving > 0) {
				totalDistanceMoving / timeMoving * 1000f
			} else {
				(totalSpeedSum / speedCount).toFloat()
			}
		} else {
			-1f
		}
	}

	private fun processAverageLong(totalSum: Long, valuesCount: Int): Long {
		return if (valuesCount > 0) totalSum / valuesCount else 0L
	}

	private fun processAverageValue(totalSum: Number, valuesCount: Int): Float {
		return if (valuesCount > 0) (totalSum.toDouble() / valuesCount).toFloat() else -1f
	}

	private fun processAverageInt(totalSum: Number, valuesCount: Int): Int {
		return if (valuesCount > 0) (totalSum.toDouble() / valuesCount).toInt() else 0
	}

	private fun processElevationDiff(
		segment: SplitSegment,
		segmentAttributes: List<PointAttributes>
	) {
		val approximator = getElevationApproximator(segment)
		approximator.approximate()
		val distances = approximator.getDistances()
		val elevations = approximator.getElevations()
		val indexes = approximator.getSurvivedIndexes()
		if (distances != null && elevations != null && indexes != null) {
			val elevationDiffsCalc = getElevationDiffsCalculator(distances, elevations, indexes)
			elevationDiffsCalc.calculateElevationDiffs()
			_diffElevationUp += elevationDiffsCalc.getDiffElevationUp()
			_diffElevationDown += elevationDiffsCalc.getDiffElevationDown()

			val segLastUp = elevationDiffsCalc.getLastUphill()
			val segLastDown = elevationDiffsCalc.getLastDownhill()

			if (segLastUp != null) {
				val upDist = calculateTotalDistanceForSlope(segLastUp, indexes, distances)
				val upMaxSpeed = calculateMaxSpeedForSlope(segLastUp, segment, segmentAttributes)
				val upMovingTime = calculateMovingTimeForSlope(segLastUp, segment, segmentAttributes)
				this.lastUphill = segLastUp.copy(distance = upDist, maxSpeed = upMaxSpeed, movingTime = upMovingTime)
			}
			if (segLastDown != null) {
				val downDist = calculateTotalDistanceForSlope(segLastDown, indexes, distances)
				val downMaxSpeed = calculateMaxSpeedForSlope(segLastDown, segment, segmentAttributes)
				val downMovingTime = calculateMovingTimeForSlope(segLastDown, segment, segmentAttributes)
				this.lastDownhill = segLastDown.copy(distance = downDist, maxSpeed = downMaxSpeed, movingTime = downMovingTime)
			}
		}
	}

	private fun calculateTotalDistanceForSlope(
		slope: ElevationDiffsCalculator.SlopeInfo?,
		indexes: IntArray,
		distances: DoubleArray
	): Double {
		if (slope == null) return 0.0
		val startIdxPos = indexes.indexOf(slope.startPointIndex)
		val endIdxPos = indexes.indexOf(slope.endPointIndex)
		if (startIdxPos == -1 || endIdxPos == -1 || endIdxPos <= startIdxPos) return 0.0

		var total = 0.0
		for (i in (startIdxPos + 1)..endIdxPos) {
			total += distances[i]
		}
		return total
	}

	private fun calculateMaxSpeedForSlope(
		slope: ElevationDiffsCalculator.SlopeInfo?,
		segment: SplitSegment,
		segmentAttributes: List<PointAttributes>
	): Float {
		if (slope == null) return 0.0f
		val startIdx = slope.startPointIndex
		val endIdx = slope.endPointIndex
		if (startIdx > endIdx) return 0.0f
		var maxSpeed = 0.0f
		for (i in startIdx..endIdx) {
			val pt = segment[i]
			val attributes = segmentAttributes[i]
			val speed = if (!attributes.speed.isNaN()) attributes.speed else pt.speed

			if (speed > maxSpeed) {
				maxSpeed = speed
			}
		}
		return maxSpeed
	}
 
    private fun calculateMovingTimeForSlope(
        slope: ElevationDiffsCalculator.SlopeInfo?,
        segment: SplitSegment,
        segmentAttributes: List<PointAttributes>
    ): Long {
        if (slope == null) return 0L
        val startIdx = slope.startPointIndex
        val endIdx = slope.endPointIndex
        if (startIdx >= endIdx) return 0L
        var movingTime = 0L
        for (i in (startIdx + 1)..endIdx) {
            val prev = segment[i - 1]
            val pt = segment[i]
            val timeSpecified = pt.time != 0L && prev.time != 0L
            if (!timeSpecified) continue
            val timeDiffMillis = maxOf(0L, pt.time - prev.time)
            val timeDiffSec = (timeDiffMillis / 1000).toInt()
            if (timeDiffSec <= 0) continue

            val attributes = segmentAttributes[i]
            var distance = attributes.distance
            if (distance < 0f) {
                distance = KMapUtils.getEllipsoidDistance(prev.lat, prev.lon, pt.lat, pt.lon).toFloat()
            }
            var speed = if (!attributes.speed.isNaN()) attributes.speed else pt.speed
            if (speed == 0.0f) {
                speed = distance / timeDiffSec.toFloat()
            }
            if (speed > 0f && distance > timeDiffMillis / 10000f) {
                movingTime += timeDiffMillis
            }
        }
        return movingTime
    }

	private fun getElevationApproximator(segment: SplitSegment): ElevationApproximator {
		return object : ElevationApproximator() {
			override fun getPointLatitude(index: Int): Double {
				return segment[index].lat
			}

			override fun getPointLongitude(index: Int): Double {
				return segment[index].lon
			}

			override fun getPointElevation(index: Int): Double {
				return segment[index].ele
			}

			override fun getPointsCount(): Int {
				return segment.getNumberOfPoints()
			}
		}
	}

	private fun getElevationDiffsCalculator(
		distances: DoubleArray, elevations: DoubleArray, indexes: IntArray
	): ElevationDiffsCalculator {
		return object : ElevationDiffsCalculator() {
			override fun getPointDistance(index: Int): Double {
				return distances[index]
			}

			override fun getPointIndex(index: Int): Int {
				return indexes[index]
			}

			override fun getPointElevation(index: Int): Double {
				return elevations[index]
			}

			override fun getPointsCount(): Int {
				return distances.size
			}
		}
	}

	fun hasAnyObdMetric(): Boolean {
		val obdParameters = GpxParameter.getObdParameters()

		return obdParameters.any { param ->
			when (val value = getGpxParameter(param)) {
				is Number -> value.toDouble() > 0
				else -> false
			}
		}
	}

	fun interface TrackPointsAnalyser {
		/**
		 * The supplied attribute may be detached from `point.attributes` for interval-specific
		 * boundary calculations. Implementations should read and update the supplied attribute.
		 */
		fun onAnalysePoint(analysis: GpxTrackAnalysis, point: WptPt, attribute: PointAttributes)
	}
}
