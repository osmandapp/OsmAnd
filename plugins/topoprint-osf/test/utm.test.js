'use strict';
// Parity tests against the reference values of the deleted Android
// TopoPrintMathTest (desktop-pipeline references: utm + WMMHR2025).
// Tolerances: UTM ~2.5 m (float LatLonPoint slack in the Java original);
// convergence 0.001 deg.
const { test } = require('node:test');
const assert = require('node:assert');
const Utm = require('../extensions/topoprint/utm.js');

const UTM_METERS_DELTA = 2.5;
const LATLON_DEGREES_DELTA = 0.00005;
const CONVERGENCE_DEGREES_DELTA = 0.001;

test('lat/lon -> UTM (reference vectors)', () => {
	const beijing = Utm.fromLatLon(40.0665, 116.183);
	assert.equal(beijing.zoneNumber, 50);
	assert.equal(beijing.zoneLetter, 'N');
	assert.ok(Math.abs(beijing.easting - 430328.41) < UTM_METERS_DELTA, 'beijing easting');
	assert.ok(Math.abs(beijing.northing - 4435457.86) < UTM_METERS_DELTA, 'beijing northing');

	const newYork = Utm.fromLatLon(40.7128, -74.006);
	assert.equal(newYork.zoneNumber, 18);
	assert.equal(newYork.zoneLetter, 'N');
	assert.ok(Math.abs(newYork.easting - 583959.37) < UTM_METERS_DELTA, 'ny easting');
	assert.ok(Math.abs(newYork.northing - 4507351.00) < UTM_METERS_DELTA, 'ny northing');

	const sydney = Utm.fromLatLon(-33.8688, 151.2093);
	assert.equal(sydney.zoneNumber, 56);
	assert.equal(sydney.zoneLetter, 'S');
	assert.ok(Math.abs(sydney.easting - 334368.63) < UTM_METERS_DELTA, 'sydney easting');
	assert.ok(Math.abs(sydney.northing - 6250948.35) < UTM_METERS_DELTA, 'sydney northing');
});

test('latitude bands', () => {
	assert.equal(Utm.latitudeBand(40.0665), 'T');
	assert.equal(Utm.latitudeBand(60.39), 'V');
	assert.equal(Utm.latitudeBand(78.22), 'X');
	assert.equal(Utm.latitudeBand(-33.8688), 'H');
});

test('Norway and Svalbard special zones', () => {
	const bergen = Utm.fromLatLon(60.39, 5.32);
	assert.equal(bergen.zoneNumber, 32);
	assert.equal(bergen.zoneLetter, 'N');
	assert.ok(Math.abs(bergen.easting - 297230.22) < UTM_METERS_DELTA, 'bergen easting');
	assert.ok(Math.abs(bergen.northing - 6700510.18) < UTM_METERS_DELTA, 'bergen northing');

	const svalbard = Utm.fromLatLon(78.22, 15.63);
	assert.equal(svalbard.zoneNumber, 33);
	assert.equal(svalbard.zoneLetter, 'N');
	assert.ok(Math.abs(svalbard.easting - 514357.74) < UTM_METERS_DELTA, 'svalbard easting');
	assert.ok(Math.abs(svalbard.northing - 8682999.17) < UTM_METERS_DELTA, 'svalbard northing');
});

test('UTM -> lat/lon round trip', () => {
	const cases = [
		[40.0665, 116.183, 430328.41, 4435457.86],
		[0.5, 120.0, 166034.10, 55341.39],
		[-33.8688, 151.2093, 334368.63, 6250948.35]
	];
	for (const [lat, lon, easting, northing] of cases) {
		const coordinate = Utm.fromLatLon(lat, lon);
		const back = Utm.toLatLon(coordinate);
		assert.ok(Math.abs(lat - back.lat) < LATLON_DEGREES_DELTA, `lat round trip ${lat}`);
		assert.ok(Math.abs(lon - back.lon) < LATLON_DEGREES_DELTA, `lon round trip ${lon}`);
		assert.ok(Math.abs(easting - coordinate.easting) < UTM_METERS_DELTA);
		assert.ok(Math.abs(northing - coordinate.northing) < UTM_METERS_DELTA);
	}
});

test('grid convergence (analytic reference)', () => {
	assert.ok(Math.abs(Utm.gridConvergenceDegrees(40.0665, 116.183, 50) - (-0.5259)) < CONVERGENCE_DEGREES_DELTA);
	assert.ok(Math.abs(Utm.gridConvergenceDegrees(-33.8688, 151.2093, 56) - 0.9982) < CONVERGENCE_DEGREES_DELTA);
	assert.ok(Math.abs(Utm.gridConvergenceDegrees(60.39, 5.32, 32) - (-3.2005)) < CONVERGENCE_DEGREES_DELTA);
	assert.ok(Math.abs(Utm.gridConvergenceDegrees(78.22, 15.63, 33) - 0.6167) < CONVERGENCE_DEGREES_DELTA);
	assert.ok(Math.abs(Utm.gridConvergenceDegrees(40.0, 117.0, 50)) < 1e-9, 'central meridian');
});

test('numeric convergence from bbox matches the analytic one', () => {
	const center = Utm.fromLatLon(40.0665, 116.183);
	const bbox = Utm.mapFrameBoundingBox(center, 175, 210, 25000);
	const numeric = Utm.gridConvergenceFromBBox(bbox);
	assert.ok(Math.abs(numeric - (-0.5259)) < 0.01, `numeric convergence ${numeric}`);
});

test('forced zone/hemisphere keeps northings continuous across the equator', () => {
	// A centre-hemisphere sheet dipping below the equator: the southern
	// point keeps a northing continuous with the northern one (no 10M jump).
	const north = Utm.fromLatLon(0.02, 120.0, 51, true);
	const south = Utm.fromLatLon(-0.02, 120.0, 51, true);
	assert.equal(north.zoneLetter, 'N');
	assert.equal(south.zoneLetter, 'N');
	assert.ok(Math.abs(north.northing - south.northing) < 10000, 'continuous northings');
	// And the natural conversion below the equator carries the 10M offset.
	const natural = Utm.fromLatLon(-0.02, 120.0);
	assert.equal(natural.zoneLetter, 'S');
	assert.ok(natural.northing > 9000000, 'southern false northing');
});

test('map frame bbox (locked 1.02 overscan formula)', () => {
	const center = Utm.fromLatLon(40.0665, 116.183);
	const bbox = Utm.mapFrameBoundingBox(center, 175, 210, 25000);
	assert.equal(bbox.zoneNumber, 50);
	assert.equal(bbox.zoneLetter, 'N');
	// widthMeters = 175 * 1.02 * 25000 / 1000 = 4462.5
	// left = E - trunc(2231.25) = 430328.41 - 2231 -> 428097
	assert.equal(bbox.left, 428097);
	// bottom = N - trunc(2677.5) = 4435457.86 - 2677 -> 4432780
	assert.equal(bbox.bottom, 4432780);
	// right = ceil(left' + 4462.5) = ceil(432559.91) -> 432560
	assert.equal(bbox.right, 432560);
	// top = ceil(bottom' + 5355) = ceil(4438135.86) -> 4438136
	assert.equal(bbox.top, 4438136);
});

test('kilometre grid alignment', () => {
	const grid = Utm.bboxToKilometreGrid({ zoneNumber: 50, zoneLetter: 'N', left: 428097, top: 4438136, right: 432560, bottom: 4432780 });
	assert.equal(grid.left, 428000);
	assert.equal(grid.bottom, 4432000);
	assert.equal(grid.right, 433000);
	assert.equal(grid.top, 4439000);
});

test('quadrilateral averaged coverage', () => {
	const mk = (e, n) => ({ zoneNumber: 50, zoneLetter: 'N', easting: e, northing: n });
	const quad = Utm.quadrilateralFromLatLons(50, true,
		{ lat: 40.1, lon: 116.1 }, { lat: 40.1, lon: 116.3 },
		{ lat: 39.9, lon: 116.3 }, { lat: 39.9, lon: 116.1 });
	assert.ok(quad.eastingMin < quad.eastingMax);
	assert.ok(quad.northingMin < quad.northingMax);
	const w = quad.averagedWidthMeters, h = quad.averagedHeightMeters;
	// ~0.2 deg of longitude at 40N ~ 17 km; ~0.2 deg of latitude ~ 22 km.
	assert.ok(w > 15000 && w < 19000, `width ${w}`);
	assert.ok(h > 21000 && h < 24000, `height ${h}`);
});
