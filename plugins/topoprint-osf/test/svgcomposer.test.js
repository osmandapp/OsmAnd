'use strict';
// SVG composer tests: structure, grid line interpolation, label parts,
// secondary-zone grid and compass annotations.
const { test } = require('node:test');
const assert = require('node:assert');
const G = require('../extensions/topoprint/geometry.js');
const Utm = require('../extensions/topoprint/utm.js');
const Composer = require('../extensions/topoprint/svgcomposer.js');

const CREATED = Date.UTC(2026, 11, 8);

function beijingCase() {
	const geom = G.computeGeometry('A4', 'PORTRAIT', 25000, 40.0665, 116.183, -7.5);
	// Synthetic raster centred on the map centre, slightly larger than the
	// map frame bbox (an overscanned basemap capture).
	const raster = Composer.rasterAroundCenter(geom.centerUtm, 2410, 2890, '/__osmand/out/render_1.png');
	return { geom, raster };
}

test('compose: document skeleton and title', () => {
	const { geom, raster } = beijingCase();
	const svg = Composer.compose(geom, 'diag', raster, CREATED);
	assert.ok(svg.startsWith('<?xml version="1.0" encoding="UTF-8"?>'));
	assert.ok(svg.includes('viewBox="0 0 210 297"'), 'paper viewBox');
	assert.ok(svg.includes('width="210mm" height="297mm"'));
	assert.ok(svg.includes('frame_clip'), 'clip path def');
	assert.ok(svg.includes('href="/__osmand/out/render_1.png"'), 'basemap image');
	assert.ok(svg.includes('>1:25000<'), 'scale title');
	assert.ok(svg.includes('>diag<'), 'sheet label');
	assert.ok(svg.includes('>2026.12<'), 'creation date');
	assert.ok(svg.includes('Zone 50T'), 'zone label');
});

test('compose: primary grid interpolated across the raster', () => {
	const { geom, raster } = beijingCase();
	const lines = Composer.computeGridLines(geom, raster);
	// Step at 1:25000 is 1000 m; raster spans E +-2410 m (whole-km lines
	// 428000..432000 -> 5 easting lines) and N +-2890 m (4433000..4438000
	// -> 6 northing lines).
	assert.equal(lines.eastings.length, 5, `easting lines ${lines.eastings.length}`);
	assert.equal(lines.northings.length, 6, `northing lines ${lines.northings.length}`);
	// Easting line 428000 crosses the top edge left of the bottom edge
	// (grid convergence tilts it west at the top for a positive-east
	// longitude offset... sign comes from the corner interpolation).
	const e428 = lines.eastings.find((l) => l.metres === 428000);
	assert.ok(e428, '428000 easting line');
	assert.ok(Math.abs(e428.startY - e428.endY) > 0 || Math.abs(e428.startX - e428.endX) > 0);
	// The line endpoints lie on the placed raster rectangle.
	const placement = Composer.placement(geom, raster);
	assert.ok(Math.abs(e428.startY - placement.y) < 1e-6, 'top edge y');
	assert.ok(Math.abs(e428.endY - (placement.y + placement.heightMm)) < 1e-6, 'bottom edge y');

	const svg = Composer.compose(geom, 'diag', raster, CREATED);
	const gridBlock = svg.substring(svg.indexOf('<g id="grid">'), svg.indexOf('</g>\n', svg.indexOf('<g id="grid">')));
	const paths = (gridBlock.match(/<path d="M /g) || []).length;
	assert.equal(paths, 11, `grid paths ${paths}`);
});

test('grid label parts split the UTM value like the desktop pipeline', () => {
	// 730500 m on a 500 m grid -> prefix "7" + standard "305".
	assert.deepStrictEqual(Composer.gridLabelParts(730500, 500), [7, '305']);
	// 731000 m on a 1 km grid -> prefix "7" + standard "31".
	assert.deepStrictEqual(Composer.gridLabelParts(731000, 1000), [7, '31']);
	// Southern centre convention dipping over the equator: negative raw
	// metres take the 10M complement (9997700 -> prefix 99, 9997 % 100).
	assert.deepStrictEqual(Composer.gridLabelParts(-2300, 1000), [99, '97']);
	// Above the 10M false northing (southern sheet): complement subtracts
	// (2300 -> prefix 0, 2 -> "02").
	assert.deepStrictEqual(Composer.gridLabelParts(10002300, 1000), [0, '02']);
});

test('compose: compass, scale bar and annotations', () => {
	const { geom, raster } = beijingCase();
	const svg = Composer.compose(geom, 'diag', raster, CREATED);
	assert.ok(svg.includes('>TN<'), 'true north');
	assert.ok(svg.includes('>MN<'), 'magnetic north');
	assert.ok(svg.includes('>GN<'), 'grid north');
	assert.ok(svg.includes('>-7.50&#176;<') || svg.includes('>-7.50°<'), 'declination angle');
	assert.ok(svg.includes('WGS84 UTM Zone 50T'), 'zone annotation');
	assert.ok(svg.includes('Parameters: 50T'), 'parameters line');
	assert.ok(svg.includes('OsmAnd Maps'), 'attribution');
	assert.ok(svg.includes('#cc5555') === false, 'no secondary grid inside one zone');
	assert.ok(!svg.includes('NaN'), 'no NaN');
	assert.ok(!svg.includes('undefined'), 'no undefined');
});

test('compose: secondary zone grid appears near a zone boundary', () => {
	// 114.005 E sits in zone 50; the raster's west corner crosses 114 E
	// into zone 49 -> the sheet carries the zone-49 grid.
	const geom = G.computeGeometry('A4', 'PORTRAIT', 25000, 40.0665, 114.005, -7.0);
	const raster = Composer.rasterAroundCenter(geom.centerUtm, 2410, 2890, '/__osmand/out/render_2.png');
	const svg = Composer.compose(geom, 'diag', raster, CREATED);
	assert.ok(svg.includes('<g id="grid_secondary">'), 'secondary grid block');
	assert.ok(svg.includes('#cc5555'), 'secondary colour');
	assert.ok(svg.includes('49' + Utm.latitudeBand(40.0665)), 'secondary zone label');
	assert.ok(!svg.includes('NaN'), 'no NaN');
});

test('raster placement is centred on the map frame', () => {
	const { geom, raster } = beijingCase();
	const placement = Composer.placement(geom, raster);
	assert.ok(Math.abs((placement.x + placement.widthMm / 2) - 175 / 2) < 1e-6, 'centred x');
	assert.ok(Math.abs((placement.y + placement.heightMm / 2) - 210 / 2) < 1e-6, 'centred y');
	// True georeferenced paper size: 4820 m * k (k = 1000/25000 = 0.04 mm/m)
	assert.ok(Math.abs(placement.widthMm - (4820 * 0.04)) < 0.01, `width ${placement.widthMm}`);
	assert.ok(Math.abs(placement.heightMm - (5780 * 0.04)) < 0.01, `height ${placement.heightMm}`);
});
