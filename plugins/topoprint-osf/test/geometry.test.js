'use strict';
// Layout and render-sizing tests, locked against the PrintParameters /
// PrintGeometry formulas of the deleted Android implementation.
const { test } = require('node:test');
const assert = require('node:assert');
const G = require('../extensions/topoprint/geometry.js');
const Utm = require('../extensions/topoprint/utm.js');

test('A4 portrait layout (absolute margins)', () => {
	const layout = G.printLayout('A4', 'PORTRAIT');
	assert.equal(layout.paperWidthMm, 210);
	assert.equal(layout.paperHeightMm, 297);
	assert.equal(layout.leftMarginMm, 17.5);
	assert.equal(layout.topMarginMm, 29);
	assert.equal(layout.bottomMarginMm, 58);
	assert.ok(Math.abs(layout.mapWidthMm - 175) < 1e-9);
	assert.ok(Math.abs(layout.mapHeightMm - 210) < 1e-9);
});

test('A4 landscape layout', () => {
	const layout = G.printLayout('A4', 'LANDSCAPE');
	assert.equal(layout.paperWidthMm, 297);
	assert.equal(layout.paperHeightMm, 210);
	assert.equal(layout.leftMarginMm, 22.5);
	assert.ok(Math.abs(layout.mapWidthMm - 252) < 1e-9);
	assert.ok(Math.abs(layout.mapHeightMm - 123) < 1e-9);
});

test('small sheets scale the A4 margin factors', () => {
	const layout = G.printLayout('A5', 'PORTRAIT');
	assert.equal(layout.paperWidthMm, 148);
	assert.equal(layout.paperHeightMm, 210);
	assert.ok(Math.abs(layout.leftMarginMm - 148 / 12) < 1e-9);
	assert.ok(Math.abs(layout.topMarginMm - 148 * 29 / 210) < 1e-9);
	assert.ok(Math.abs(layout.bottomMarginMm - 148 * 58 / 210) < 1e-9);
});

test('custom paper uses the short/long side ordering', () => {
	const layout = G.printLayout('CUSTOM', 'PORTRAIT', 400, 300);
	// Short side 300 < 210? No: 300 >= 210 -> absolute margins, portrait.
	assert.equal(layout.paperWidthMm, 300);
	assert.equal(layout.paperHeightMm, 400);
	assert.equal(layout.leftMarginMm, 17.5);
});

test('geometry: bbox, grid and convergence', () => {
	const centerUtm = Utm.fromLatLon(40.0665, 116.183);
	const geom = G.computeGeometry('A4', 'PORTRAIT', 25000, 40.0665, 116.183, -7.5);
	assert.equal(geom.centerUtm.zoneNumber, centerUtm.zoneNumber);
	assert.ok(Math.abs(geom.convergenceDeg - (-0.5259)) < 0.01, `convergence ${geom.convergenceDeg}`);
	assert.equal(geom.declinationDeg, -7.5);
	assert.ok(Math.abs(geom.kMm - 1000 / 25000) < 1e-9);
	assert.equal(geom.zoneLabel, '50T');
	assert.equal(geom.grid.step, G.gridStepMeters(25000));
	// 1.02 overscan of the 175 x 210 mm frame at 1:25000, truncated/ceiled
	// around the centre like the native pipeline.
	assert.equal(geom.bbox.right - geom.bbox.left, 4463);
	assert.equal(geom.bbox.top - geom.bbox.bottom, 5356);
});

test('grid step picks the smallest 1/2/5 unit reaching 3 cm', () => {
	assert.equal(G.gridStepMeters(5000), 200);   // 100 m -> 20 mm; 200 -> 40 mm
	assert.equal(G.gridStepMeters(25000), 1000); // 500 -> 20 mm; 1000 -> 40 mm
	assert.equal(G.gridStepMeters(100000), 5000);// 2000 -> 20 mm; 5000 -> 50 mm
});

test('render raster sizing (300 dpi reference)', () => {
	const geom = G.computeGeometry('A4', 'PORTRAIT', 25000, 40.0665, 116.183, -7.5);
	const size = G.renderPixelSize(geom, 300);
	// gmpp = 25.4 * 25000 / (1000 * 300) = 2.116666.. m/px
	const gmpp = 25.4 * 25000 / (1000 * 300);
	assert.ok(Math.abs(size.groundMetersPerPixel - gmpp) < 1e-9);
	// ceil(4463 / 2.116666..) = 2109, ceil(5356 / 2.116666..) = 2531
	assert.equal(size.widthPx, 2109);
	assert.equal(size.heightPx, 2531);
});

test('render dpi is capped at 600', () => {
	const geom = G.computeGeometry('A4', 'PORTRAIT', 25000, 40.0665, 116.183, -7.5);
	const size = G.renderPixelSize(geom, 1200);
	const gmpp = 25.4 * 25000 / (1000 * 600);
	assert.ok(Math.abs(size.groundMetersPerPixel - gmpp) < 1e-9);
});

test('lat/lon box around the centre uses the overscanned ground extent', () => {
	const box = G.latLonBox(40.0665, 116.183, 4462.5, 5355);
	assert.ok(Math.abs(box.north - (40.0665 + 5355 / 2 / 111320)) < 1e-9);
	const degLon = 4462.5 / 2 / (111320 * Math.cos(40.0665 * Math.PI / 180));
	assert.ok(Math.abs(box.east - (116.183 + degLon)) < 1e-9);
});
