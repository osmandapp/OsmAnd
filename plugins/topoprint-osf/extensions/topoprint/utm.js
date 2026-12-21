'use strict';
/**
 * UTM math for the TopoPrint web extension — a faithful JS port of the
 * deleted Android plugin's UtmMath/UtmQuadrilateral, which wrapped OsmAnd's
 * built-in openmap UTMPoint (the classic USGS Snyder transverse-Mercator
 * series, WGS84) plus the grid-convergence formulas.
 *
 * All sheet-wide conversions must share the centre's zone AND hemisphere so
 * northings stay continuous across zone boundaries and the equator.
 *
 * Exposed as window.TopoPrintUtm in the WebView; module.exports for Node tests.
 */
(function (root) {
	// WGS84.
	var A = 6378137.0; // semi-major axis, meters
	var F = 1 / 298.257223563; // flattening
	var ECC_SQUARED = 2 * F - F * F; // first eccentricity squared
	var ECC_PRIME_SQUARED = ECC_SQUARED / (1 - ECC_SQUARED);
	var K0 = 0.9996;
	var FALSE_EASTING = 500000.0;
	var FALSE_NORTHING = 10000000.0;
	var BANDS = 'CDEFGHJKLMNPQRSTUVWX';

	function toRad(deg) { return deg * Math.PI / 180.0; }
	function toDeg(rad) { return rad * 180.0 / Math.PI; }

	/** UTM zone with the Norway (32V) and Svalbard special cases. */
	function zoneNumber(latitude, longitude) {
		var zone = Math.floor((longitude + 180.0) / 6.0) + 1;
		if (latitude >= 56.0 && latitude < 64.0 && longitude >= 3.0 && longitude < 12.0) {
			zone = 32;
		} else if (latitude >= 72.0 && latitude < 84.0) {
			if (longitude >= 0.0 && longitude < 9.0) zone = 31;
			else if (longitude >= 9.0 && longitude < 21.0) zone = 33;
			else if (longitude >= 21.0 && longitude < 33.0) zone = 35;
			else if (longitude >= 33.0 && longitude < 42.0) zone = 37;
		}
		return zone;
	}

	function centralMeridian(zone) {
		return (zone - 1) * 6.0 - 180.0 + 3.0;
	}

	/** Standard UTM latitude-band letter (C-X, no I/O), e.g. 'T' for Beijing. */
	function latitudeBand(latitude) {
		var index = Math.floor((latitude + 80.0) / 8.0);
		if (index < 0) index = 0;
		if (index > BANDS.length - 1) index = BANDS.length - 1;
		return BANDS.charAt(index);
	}

	/** Hemisphere convention for a centre latitude (lat >= 0 -> 'N'). */
	function isNorthern(latitude) {
		return latitude >= 0.0;
	}

	/**
	 * lat/lon -> UTM. Without explicit zone/hemisphere the natural zone (with
	 * the Norway/Svalbard exceptions) and the point's own hemisphere are used;
	 * sheet-wide geometry must pass both explicitly from the centre.
	 */
	function fromLatLon(latitude, longitude, forcedZone, forcedNorthern) {
		var zone = forcedZone || zoneNumber(latitude, longitude);
		var northern = forcedNorthern !== undefined ? forcedNorthern : latitude >= 0.0;
		var lat = toRad(latitude);
		var lon = toRad(longitude);
		var lonOrigin = toRad(centralMeridian(zone));

		var sinLat = Math.sin(lat);
		var cosLat = Math.cos(lat);
		var tanLat = Math.tan(lat);
		var n = A / Math.sqrt(1 - ECC_SQUARED * sinLat * sinLat);
		var t = tanLat * tanLat;
		var c = ECC_PRIME_SQUARED * cosLat * cosLat;
		var a2 = cosLat * (longitude - centralMeridian(zone));

		a2 = cosLat * (lon - lonOrigin);
		var m = A * ((1 - ECC_SQUARED / 4 - 3 * ECC_SQUARED * ECC_SQUARED / 64
				- 5 * ECC_SQUARED * ECC_SQUARED * ECC_SQUARED / 256) * lat
			- (3 * ECC_SQUARED / 8 + 3 * ECC_SQUARED * ECC_SQUARED / 32
				+ 45 * ECC_SQUARED * ECC_SQUARED * ECC_SQUARED / 1024) * Math.sin(2 * lat)
			+ (15 * ECC_SQUARED * ECC_SQUARED / 256
				+ 45 * ECC_SQUARED * ECC_SQUARED * ECC_SQUARED / 1024) * Math.sin(4 * lat)
			- (35 * ECC_SQUARED * ECC_SQUARED * ECC_SQUARED / 3072) * Math.sin(6 * lat));

		var easting = K0 * n * (a2
			+ (1 - t + c) * a2 * a2 * a2 / 6
			+ (5 - 18 * t + t * t + 72 * c - 58 * ECC_PRIME_SQUARED) * a2 * a2 * a2 * a2 * a2 / 120)
			+ FALSE_EASTING;
		var northing = K0 * (m + n * tanLat * (a2 * a2 / 2
			+ (5 - t + 9 * c + 4 * c * c) * a2 * a2 * a2 * a2 / 24
			+ (61 - 58 * t + t * t + 600 * c - 330 * ECC_PRIME_SQUARED)
				* a2 * a2 * a2 * a2 * a2 * a2 / 720));
		if (!northern) {
			northing += FALSE_NORTHING;
		}
		return makeCoordinate(zone, easting, northing, northern);
	}

	function makeCoordinate(zone, easting, northing, northern) {
		return {
			zoneNumber: zone,
			zoneLetter: northern ? 'N' : 'S',
			easting: easting,
			northing: northing,
			isNorthern: northern,
			centralMeridianDegrees: centralMeridian(zone),
			zone: String(zone) + (northern ? 'N' : 'S')
		};
	}

	/** UTM -> lat/lon (degrees) within the coordinate's zone/hemisphere. */
	function toLatLon(coordinate) {
		var x = coordinate.easting - FALSE_EASTING;
		var y = coordinate.northing;
		var northern = coordinate.zoneLetter === 'N';
		if (!northern) {
			y -= FALSE_NORTHING;
		}
		var m = y / K0;
		var mu = m / (A * (1 - ECC_SQUARED / 4 - 3 * ECC_SQUARED * ECC_SQUARED / 64
			- 5 * ECC_SQUARED * ECC_SQUARED * ECC_SQUARED / 256));
		var e1 = (1 - Math.sqrt(1 - ECC_SQUARED)) / (1 + Math.sqrt(1 - ECC_SQUARED));
		var phi1 = mu
			+ (3 * e1 / 2 - 27 * e1 * e1 * e1 / 32) * Math.sin(2 * mu)
			+ (21 * e1 * e1 / 16 - 55 * e1 * e1 * e1 * e1 / 32) * Math.sin(4 * mu)
			+ (151 * e1 * e1 * e1 / 96) * Math.sin(6 * mu)
			+ (1097 * e1 * e1 * e1 * e1 / 512) * Math.sin(8 * mu);
		var sinPhi1 = Math.sin(phi1);
		var cosPhi1 = Math.cos(phi1);
		var n1 = A / Math.sqrt(1 - ECC_SQUARED * sinPhi1 * sinPhi1);
		var r1 = A * (1 - ECC_SQUARED) / Math.pow(1 - ECC_SQUARED * sinPhi1 * sinPhi1, 1.5);
		var c1 = ECC_PRIME_SQUARED * cosPhi1 * cosPhi1;
		var t1 = Math.tan(phi1) * Math.tan(phi1);
		var d = x / (n1 * K0);
		var lat = phi1 - (n1 * Math.tan(phi1) / r1) * (d * d / 2
			- (5 + 3 * t1 + 10 * c1 - 4 * c1 * c1 - 9 * ECC_PRIME_SQUARED) * d * d * d * d / 24
			+ (61 + 90 * t1 + 298 * c1 + 45 * t1 * t1 - 252 * ECC_PRIME_SQUARED - 3 * c1 * c1)
				* d * d * d * d * d * d / 720);
		var lon = toRad(centralMeridian(coordinate.zoneNumber)) + (d
			- (1 + 2 * t1 + c1) * d * d * d / 6
			+ (5 - 2 * c1 + 28 * t1 - 3 * c1 * c1 + 8 * ECC_PRIME_SQUARED + 24 * t1 * t1)
				* d * d * d * d * d / 120) / cosPhi1;
		return { lat: toDeg(lat), lon: toDeg(lon) };
	}

	/**
	 * UTM grid convergence (analytic): the angle between grid north and true
	 * north, positive to the east.
	 */
	function gridConvergenceDegrees(latitude, longitude, zone) {
		var deltaLon = toRad(longitude - centralMeridian(zone));
		return toDeg(Math.atan(Math.tan(deltaLon) * Math.sin(toRad(latitude))));
	}

	/** Initial true bearing from one {lat,lon} to another, degrees (atan2(E,N)). */
	function bearingDegrees(from, to) {
		var phi1 = toRad(from.lat);
		var phi2 = toRad(to.lat);
		var deltaLambda = toRad(to.lon - from.lon);
		var y = Math.sin(deltaLambda) * Math.cos(phi2);
		var x = Math.cos(phi1) * Math.sin(phi2)
			- Math.sin(phi1) * Math.cos(phi2) * Math.cos(deltaLambda);
		return toDeg(Math.atan2(y, x));
	}

	/**
	 * Grid convergence computed numerically exactly like the desktop
	 * pipeline's TopoMap.__init__: the true bearing from the bbox centre to
	 * its grid-north (top-centre) point — consistent with the UTM math at
	 * high latitudes where the analytic approximation drifts.
	 */
	function gridConvergenceFromBBox(bbox) {
		var center = bboxCenter(bbox);
		var centerLatLon = toLatLon(center);
		var topCenter = toLatLon(makeCoordinate(bbox.zoneNumber, center.easting, bbox.top, center.isNorthern));
		return bearingDegrees(centerLatLon, topCenter);
	}

	/**
	 * Ground extent of the printed map frame: map area millimetres * 1.02
	 * overscan in meters, truncated to whole meters around the centre (same
	 * integer semantics as the Kotlin/Python pipeline).
	 */
	function mapFrameBoundingBox(coordinate, mapWidthMm, mapHeightMm, scaleDenominator) {
		// Overscan only has to absorb the calibration drift (a few pixels of
		// zoom-rounding), not 10%: at A3/600dpi every extra percent of raster
		// area costs megabytes of read-back buffer. 2% is ample.
		var widthMeters = mapWidthMm * 1.02 * scaleDenominator / 1000.0;
		var heightMeters = mapHeightMm * 1.02 * scaleDenominator / 1000.0;
		var left = coordinate.easting - Math.trunc(widthMeters / 2.0);
		var bottom = coordinate.northing - Math.trunc(heightMeters / 2.0);
		return {
			zoneNumber: coordinate.zoneNumber,
			zoneLetter: coordinate.zoneLetter,
			left: Math.trunc(left),
			top: Math.ceil(bottom + heightMeters),
			right: Math.ceil(left + widthMeters),
			bottom: Math.trunc(bottom)
		};
	}

	/** Extends the rectangle outwards to whole kilometre lines. */
	function bboxToKilometreGrid(bbox) {
		function ceilDiv(value, divisor) { return -Math.floor(-value / divisor); }
		return {
			zoneNumber: bbox.zoneNumber,
			zoneLetter: bbox.zoneLetter,
			left: Math.floor(bbox.left / 1000) * 1000,
			top: ceilDiv(bbox.top, 1000) * 1000,
			right: ceilDiv(bbox.right, 1000) * 1000,
			bottom: Math.floor(bbox.bottom / 1000) * 1000
		};
	}

	function bboxCenter(bbox) {
		return makeCoordinate(bbox.zoneNumber, (bbox.left + bbox.right) / 2.0,
			(bbox.top + bbox.bottom) / 2.0, bbox.zoneLetter === 'N');
	}

	/**
	 * A quadrilateral of four UTM coordinates sharing one zone/hemisphere
	 * convention. corners: [{lat,lon}] in tl, tr, br, bl order.
	 */
	function quadrilateralFromLatLons(zone, northern, topLeft, topRight, bottomRight, bottomLeft) {
		var quad = {
			zoneNumber: zone,
			isNorthern: northern,
			topLeft: fromLatLon(topLeft.lat, topLeft.lon, zone, northern),
			topRight: fromLatLon(topRight.lat, topRight.lon, zone, northern),
			bottomRight: fromLatLon(bottomRight.lat, bottomRight.lon, zone, northern),
			bottomLeft: fromLatLon(bottomLeft.lat, bottomLeft.lon, zone, northern)
		};
		quad.eastingMin = Math.min(quad.topLeft.easting, quad.topRight.easting,
			quad.bottomRight.easting, quad.bottomLeft.easting);
		quad.eastingMax = Math.max(quad.topLeft.easting, quad.topRight.easting,
			quad.bottomRight.easting, quad.bottomLeft.easting);
		quad.northingMin = Math.min(quad.topLeft.northing, quad.topRight.northing,
			quad.bottomRight.northing, quad.bottomLeft.northing);
		quad.northingMax = Math.max(quad.topLeft.northing, quad.topRight.northing,
			quad.bottomRight.northing, quad.bottomLeft.northing);
		// Coverage averaged over opposite edges (smooths the UTM rotation).
		quad.averagedWidthMeters = ((quad.topRight.easting + quad.bottomRight.easting)
			- (quad.topLeft.easting + quad.bottomLeft.easting)) / 2.0;
		quad.averagedHeightMeters = ((quad.topLeft.northing + quad.topRight.northing)
			- (quad.bottomLeft.northing + quad.bottomRight.northing)) / 2.0;
		return quad;
	}

	var api = {
		fromLatLon: fromLatLon,
		toLatLon: toLatLon,
		zoneNumber: zoneNumber,
		centralMeridian: centralMeridian,
		latitudeBand: latitudeBand,
		isNorthern: isNorthern,
		gridConvergenceDegrees: gridConvergenceDegrees,
		gridConvergenceFromBBox: gridConvergenceFromBBox,
		bearingDegrees: bearingDegrees,
		mapFrameBoundingBox: mapFrameBoundingBox,
		bboxToKilometreGrid: bboxToKilometreGrid,
		bboxCenter: bboxCenter,
		quadrilateralFromLatLons: quadrilateralFromLatLons
	};

	if (typeof module !== 'undefined' && module.exports) {
		module.exports = api;
	}
	root.TopoPrintUtm = api;
})(typeof window !== 'undefined' ? window : globalThis);
