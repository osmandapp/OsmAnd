'use strict';
// Scale-bar division tests, locked against the ScaleBarGenerator formulas.
const { test } = require('node:test');
const assert = require('node:assert');
const Sb = require('../extensions/topoprint/scalebar.js');

const A4_PORTRAIT = { paperWidthMm: 210, mapWidthMm: 175, bottomMarginMm: 58 };

function metricBar(scale, geo = A4_PORTRAIT) {
	return Sb.metricBarSvg(scale, geo.paperWidthMm, geo.mapWidthMm, geo.bottomMarginMm);
}

function imperialBar(scale, geo = A4_PORTRAIT) {
	return Sb.imperialBarSvg(scale, geo.paperWidthMm, geo.mapWidthMm, geo.bottomMarginMm);
}

function rects(svg) {
	return (svg.match(/<rect /g) || []).length;
}

test('metric bar at 1:25000 on A4: 1 km unit, 100 m fine steps', () => {
	// halfGround = 105 mm * 25000 / 1000 = 2625 m >= 2000 -> km mode.
	// unitMm = 40; minBar = 175/3 = 58.33 -> needUnits = 2;
	// maxBar = paperWidth/2 = 105 -> pageCapUnits = int(105/40) - 1 = 1;
	// mainUnits = 1; barWidth = 80 mm. Fine steps: 100 m = 4 mm x10.
	const svg = metricBar(25000);
	assert.ok(svg.includes('km'), 'km caption');
	assert.ok(svg.includes('0.5'), 'half label');
	assert.equal(rects(svg), 10 + 1, '10 fine segments + 1 main unit');
});

test('metric bar at 1:5000 on A4: 100 m unit, 10 m fine', () => {
	// halfGround = 525 m < 2000 -> plain-metres mode; unitMm = 20;
	// needUnits = ceil(58.33/20) = 3; pageCap = int(105/20)-1 = 4;
	// mainUnits = 3 (< 5, all labelled).
	const svg = metricBar(5000);
	assert.ok(svg.includes('m<'), 'metres caption');
	assert.ok(svg.includes('100'), 'unit label');
	assert.equal(rects(svg), 10 + 3);
});

test('metric fine step multiplied by 5 when under 2 mm at 1:100000', () => {
	// km mode: fine 100 m -> 1 mm < 2 mm -> 500 m (5 mm). The first fine
	// segment (the extension) is one 5 mm rect instead of ten 1 mm ones.
	const svg = metricBar(100000);
	const firstFine = /<rect x="0" y="[\d.-]+" width="([\d.-]+)"/.exec(svg);
	assert.ok(firstFine, 'first segment rect');
	assert.ok(Math.abs(parseFloat(firstFine[1]) - 5.0) < 1e-6, `fine width ${firstFine && firstFine[1]}`);
});

test('imperial bar at 1:25000 prefers miles (USGS 7.5-quad rule)', () => {
	// scaleDenominator >= 24000: the 1000-ft rung is skipped, the mile
	// rung wins -> miles mode with 0.1-mile fine steps.
	const svg = imperialBar(25000);
	assert.ok(svg.includes('mi<'), 'miles caption');
	assert.ok(svg.includes('0.5'), 'half-mile label');
});

test('imperial bar at 1:5000 keeps the 1000-ft rung', () => {
	// ladder includes 1000 ft: 1000 ft * 1000 / 5000 = 60.96 mm paper;
	// ceil(58.33/60.96) = 1 <= 5 -> the 1000-ft rung would match first?
	// No: the ladder is scanned in order, 100 ft = 6.096 mm ->
	// ceil(58.33/6.096) = 10 > 5; next is 1000 ft -> 1 <= 5 -> 1000 ft unit.
	const svg = imperialBar(5000);
	assert.ok(svg.includes('ft<'), 'feet caption');
});

test('number trimming helpers', () => {
	assert.equal(Sb.trimNumber(1.0), '1');
	assert.equal(Sb.trimNumber(2.5), '2.5');
	assert.equal(Sb.trimNumber2(0.25), '0.25');
	assert.equal(Sb.trimNumber2(0.5), '0.5');
});

test('formatting helpers', () => {
	assert.equal(Sb.fmt(0), '0');
	assert.equal(Sb.fmt(-0.00001), '0');
	assert.equal(Sb.fmt(17.5), '17.5');
	assert.equal(Sb.fmt2(-7.5045), '-7.50');
	assert.ok(Sb.text('x', 0, 0, 10, 'start').includes('text-anchor="start"'));
});
