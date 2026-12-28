'use strict';

const { test } = require('node:test');
const assert = require('node:assert');
const SheetExport = require('../extensions/topoprint/sheetexport.js');

function deferred() {
	let resolve, reject;
	const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
	return { promise, resolve, reject };
}

function makeSheet(name) {
	return { fileName: name, raster: deferred() };
}

function makeHarness() {
	let current = null;
	const calls = {
		rasterize: [],
		save: [],
		share: [],
		view: [],
		progress: [],
		errors: []
	};
	const coordinator = SheetExport.create({
		isCurrent: sheet => sheet === current,
		rasterize: sheet => {
			calls.rasterize.push(sheet);
			return sheet.raster.promise;
		},
		saveFile: (sheet, png) => {
			calls.save.push({ sheet, png });
			return Promise.resolve({ cancelled: false });
		},
		share: (sheet, png) => {
			calls.share.push({ sheet, png });
			return Promise.resolve(true);
		},
		viewImage: (sheet, png) => {
			calls.view.push({ sheet, png });
			return Promise.resolve(true);
		},
		setProgress: (text, fraction) => calls.progress.push({ text, fraction }),
		onError: (action, error) => calls.errors.push({ action, error })
	});
	return {
		coordinator,
		calls,
		setCurrent: sheet => { current = sheet; }
	};
}

test('stale A completion cannot populate B or finish save, share and view', async () => {
	const h = makeHarness();
	const a = makeSheet('sheet_a');
	const b = makeSheet('sheet_b');
	h.setCurrent(a);
	const pending = [
		h.coordinator.save(a),
		h.coordinator.share(a),
		h.coordinator.view(a)
	];
	assert.deepEqual(h.calls.rasterize, [a], 'all actions share A rasterization');

	h.setCurrent(b);
	a.raster.resolve({ path: '/cache/a.png' });
	await Promise.all(pending);

	assert.equal(a.png, undefined, 'stale result is not cached for another action');
	assert.equal(b.png, undefined, 'stale result never reaches B');
	assert.deepEqual(h.calls.save, []);
	assert.deepEqual(h.calls.share, []);
	assert.deepEqual(h.calls.view, []);
	assert.deepEqual(h.calls.errors, [], 'stale cancellation is not a user-facing error');
	assert.notEqual(h.calls.progress.at(-1).text, '', 'A cannot clear B progress');

	const saveB = h.coordinator.save(b);
	b.raster.resolve({ path: '/cache/b.png' });
	await saveB;
	assert.equal(b.png.path, '/cache/b.png');
	assert.deepEqual(h.calls.save, [{ sheet: b, png: b.png }]);
});

test('ensurePng caches the in-flight promise and completed result per sheet', async () => {
	const h = makeHarness();
	const a = makeSheet('sheet_a');
	h.setCurrent(a);

	const first = h.coordinator.ensurePng(a);
	const second = h.coordinator.ensurePng(a);
	assert.strictEqual(first, second);
	assert.deepEqual(h.calls.rasterize, [a]);

	a.raster.resolve({ path: '/cache/a.png' });
	assert.deepEqual(await first, { path: '/cache/a.png' });
	assert.deepEqual(await h.coordinator.ensurePng(a), { path: '/cache/a.png' });
	assert.deepEqual(h.calls.rasterize, [a]);
});

test('view uses the captured current sheet PNG', async () => {
	const h = makeHarness();
	const a = makeSheet('sheet_a');
	a.png = { path: '/cache/current.png' };
	h.setCurrent(a);

	await h.coordinator.view(a);
	assert.deepEqual(h.calls.view, [{ sheet: a, png: a.png }]);
	assert.deepEqual(h.calls.rasterize, [], 'completed PNG needs no new rasterization');
});

test('outputTimestamp includes local date and time to seconds', () => {
	const date = new Date(2026, 11, 17, 18, 23, 45, 67);
	assert.equal(SheetExport.outputTimestamp(date), '20261217_182345');
	assert.match(SheetExport.outputTimestamp(), /^\d{8}_\d{6}$/);
});

test('outputTimestamp works without ES2017 padStart', () => {
	const date = new Date(2026, 0, 2, 3, 4, 5);
	const original = String.prototype.padStart;
	String.prototype.padStart = undefined;
	try {
		assert.equal(SheetExport.outputTimestamp(date), '20260102_030405');
	} finally {
		String.prototype.padStart = original;
	}
});

test('safeFileLabel preserves CJK titles and removes only unsafe filename characters', () => {
	assert.equal(SheetExport.safeFileLabel('富士山'), '富士山');
	assert.equal(SheetExport.safeFileLabel('富士山 / 五合目: 2026'), '富士山_五合目_2026');
	assert.equal(SheetExport.safeFileLabel(' .. '), 'map');
	assert.equal(SheetExport.safeFileLabel('', 'sheet'), 'sheet');
});
