'use strict';

const { test } = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const Utm = require('../extensions/topoprint/utm.js');
const G = require('../extensions/topoprint/geometry.js');
const Composer = require('../extensions/topoprint/svgcomposer.js');
const SheetExport = require('../extensions/topoprint/sheetexport.js');

const APP_SOURCE = fs.readFileSync(
	path.join(__dirname, '../extensions/topoprint/app.js'), 'utf8');

function deferred() {
	let resolve, reject;
	const promise = new Promise((res, rej) => { resolve = res; reject = rej; });
	return { promise, resolve, reject };
}

function flush() {
	return new Promise(resolve => setImmediate(resolve));
}

function fakeElement() {
	const classes = new Set();
	return {
		style: { setProperty() {} },
		classList: {
			add(name) { classes.add(name); },
			remove(name) { classes.delete(name); },
			toggle(name, force) {
				if (force === undefined) force = !classes.has(name);
				if (force) classes.add(name); else classes.delete(name);
				return force;
			},
			contains(name) { return classes.has(name); }
		},
		listeners: {},
		addEventListener(type, listener) {
			(this.listeners[type] = this.listeners[type] || []).push(listener);
		},
		appendChild() {},
		insertBefore() {},
		querySelector() { return fakeElement(); },
		click() {
			(this.listeners.click || []).forEach(listener => listener.call(this, { target: this }));
		},
		textContent: '',
		value: '',
		checked: false,
		disabled: false,
		innerHTML: '',
		scrollWidth: 0,
		offsetHeight: 0
	};
}

function launchApp() {
	const elements = new Map();
	const document = {
		documentElement: { style: { setProperty() {} } },
		body: fakeElement(),
		getElementById(id) {
			if (!elements.has(id)) elements.set(id, fakeElement());
			return elements.get(id);
		},
		querySelector() { return fakeElement(); },
		createElement() { return fakeElement(); }
	};
	const renders = [];
	const rasters = [];
	const views = [];
	const closeCalls = [];
	const mapListeners = {};
	const osmand = {
		storage: {
			get: () => Promise.resolve(null),
			set: () => Promise.resolve(true)
		},
		getTheme: () => Promise.resolve(null),
		getMap: () => Promise.resolve({
			lat: 40.0665, lon: 116.183, zoom: 13, width: 1000, height: 800
		}),
		declination: () => Promise.resolve(-7.5),
		setOverlay: () => Promise.resolve(true),
		setPanel: () => Promise.resolve(true),
		renderMap: () => {
			const request = deferred();
			renders.push(request);
			return request.promise;
		},
		rasterize: () => {
			const request = deferred();
			rasters.push(request);
			return request.promise;
		},
		viewImage: args => { views.push(args); return Promise.resolve(true); },
		saveFile: () => Promise.resolve({ cancelled: true }),
		share: () => Promise.resolve(true),
		close: () => { closeCalls.push(true); return Promise.resolve(true); },
		toast: () => {},
		on: (event, listener) => { mapListeners[event] = listener; }
	};
	const sandbox = {
		console: { log() {}, error() {} },
		document,
		Promise,
		setTimeout: () => 1,
		clearTimeout() {},
		scrollTo() {}
	};
	sandbox.window = sandbox;
	sandbox.TopoPrintUtm = Utm;
	sandbox.TopoPrintGeometry = G;
	sandbox.TopoPrintSvgComposer = Composer;
	sandbox.TopoPrintSheetExport = SheetExport;
	sandbox.osmand = osmand;
	vm.runInNewContext(APP_SOURCE, sandbox, { filename: 'app.js' });
	return {
		elements,
		renders,
		rasters,
		views,
		closeCalls,
		fire(id) { elements.get(id).click(); }
	};
}

function renderResult() {
	const box = G.latLonBox(40.0665, 116.183, 4375, 5250);
	return {
		corners: [
			{ lat: box.north, lon: box.west },
			{ lat: box.north, lon: box.east },
			{ lat: box.south, lon: box.east },
			{ lat: box.south, lon: box.west }
		],
		url: '/__osmand/out/render_1.png',
		width: 800,
		height: 700,
		ms: 100
	};
}

test('settings Back closes the panel through the bridge', async () => {
	const app = launchApp();
	await flush();
	await flush();

	assert.ok(app.elements.has('btn-close'), 'settings exposes clickable Back');
	app.fire('btn-close');
	assert.equal(app.closeCalls.length, 1);
});

test('CJK title is preserved in the composed sheet filename', async () => {
	const app = launchApp();
	await flush();
	await flush();
	const label = app.elements.get('in-label');
	label.value = '富士山';
	label.listeners.change[0]();
	app.fire('btn-generate');
	await flush();
	await flush();
	app.renders[0].resolve(renderResult());
	await flush();
	await flush();

	assert.equal(app.elements.get('result-title').textContent, '富士山_A4_25K_portrait');
});

test('starting a new generation invalidates pending actions on the old sheet', async () => {
	const app = launchApp();
	await flush();
	await flush();

	app.fire('btn-generate');
	await flush();
	await flush();
	assert.equal(app.renders.length, 1);
	app.renders[0].resolve(renderResult());
	await flush();
	await flush();

	app.fire('btn-view');
	await flush();
	assert.equal(app.rasters.length, 1, 'view started rasterizing sheet A');
	app.fire('btn-back');
	await flush();
	app.fire('btn-generate');
	await flush();
	await flush();
	assert.equal(app.renders.length, 2, 'sheet B render is in flight');

	app.rasters[0].resolve({ path: '/cache/a.png', width: 1055, height: 1266 });
	await flush();
	await flush();

	assert.deepEqual(app.views, [], 'old A view must not open while B is generating');
	assert.equal(app.elements.get('progress').classList.contains('hidden'), false,
		'old A progress completion must not hide B progress');
});
