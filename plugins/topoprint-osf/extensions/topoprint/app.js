'use strict';
/**
 * TopoPrint web extension — UI flow on the osmand.* bridge:
 * settings -> live map frame preview (setOverlay) -> renderMap (terrain GL
 * backend with raycast georef corners) -> SVG sheet composition ->
 * print / save / share.
 *
 * Pure HTML/JS, no frameworks, no network: everything ships in this .osf.
 */
(function () {
	var Utm = window.TopoPrintUtm;
	var G = window.TopoPrintGeometry;
	var Composer = window.TopoPrintSvgComposer;
	var SheetExport = window.TopoPrintSheetExport;
	var osmand = window.osmand || null; // injected as /__osmand/api.js by the app
	var $ = function (id) { return document.getElementById(id); };

	// ------------------------------------------------------------- settings
	var SETTINGS_KEY = 'settings';
	var settings = {
		paper: 'A4',
		orientation: 'PORTRAIT',
		scaleDenominator: 25000,
		dpi: 300,
		projection: 'spherical',
		symbolsScale: 1, // map symbol/label size multiplier
		customWidthMm: 400,
		customHeightMm: 600,
		label: 'map',
		trackTitle: true // keep the title at the map's UTM position
	};

	function loadSettings() {
		if (!osmand) return Promise.resolve();
		return osmand.storage.get(SETTINGS_KEY).then(function (raw) {
			if (raw) {
				try {
					var saved = JSON.parse(raw);
					for (var key in settings) {
						if (saved[key] !== undefined) settings[key] = saved[key];
					}
				} catch (e) { /* keep defaults */ }
			}
		}).catch(function () { /* fresh install */ });
	}

	var saveTimer = null;
	function persistSettings() {
		if (!osmand) return;
		clearTimeout(saveTimer);
		saveTimer = setTimeout(function () {
			osmand.storage.set(SETTINGS_KEY, JSON.stringify(settings)).catch(function () {});
		}, 300);
	}

	// ------------------------------------------------------------ map state
	var mapCenter = null; // {lat, lon, zoom}
	var lastGeomKey = '';

	// Collapsed panel: only the header bar + Generate stay on screen, so the
	// map and its dashed sheet frame are visible while adjusting nothing.
	var collapsed = false;
	// Panel dock fraction per orientation: bottom height in portrait, left
	// width in landscape (the native side picks the dock side from the
	// screen aspect). The expanded size adapts to the content: the smallest
	// fraction that fits it, within the per-mode bounds.
	var PANEL = {
		portrait: { collapsed: 0.11, expandedMax: 0.62 },
		landscape: { collapsed: 0.16, expandedStart: 0.28, expandedMax: 0.42 }
	};
	var expandedByMode = { portrait: 0.62, landscape: 0.28 };
	var fitTimer = null;
	var fitLocked = false; // one shrink attempt per content/rotation change
	var uiOrientation = '';

	function updateSummary() {
		var el = $('panel-summary');
		if (!el) return;
		el.classList.remove('hidden');
		var paper = settings.paper === 'CUSTOM'
			? Math.round(settings.customWidthMm) + '×' + Math.round(settings.customHeightMm) + ' mm'
			: optionLabel('paper', settings.paper);
		el.textContent = paper
			+ ' · ' + (settings.orientation === 'PORTRAIT' ? 'portrait' : 'landscape')
			+ ' · 1:' + String(settings.scaleDenominator).replace(/(\d)(?=(\d{3})+$)/g, '$1 ')
			+ ' · ' + settings.dpi + ' dpi';
		fitGenerateWidth();
	}

	/** Collapsed portrait: Generate is right-aligned and as wide as the
	 *  settings summary on the row above it. */
	function fitGenerateWidth() {
		if (!collapsed || uiOrientation === 'landscape') return;
		var summary = $('panel-summary');
		var generate = $('btn-generate');
		// scrollWidth = the summary's natural, untruncated width.
		generate.style.minWidth = summary.scrollWidth + 'px';
	}

	function setCollapsed(on) {
		collapsed = on;
		document.body.classList.toggle('collapsed', on);
		var btn = $('btn-collapse');
		if (btn) btn.textContent = on ? 'Settings' : 'Preview';
		updateSummary();
		relocateQuickControls();
		// The panel is an app-side FrameLayout; shrinking it is the only way to
		// give the map (and the frame overlay) room on screen.
		applyPanelFraction();
		if (on) updateOverlay();
	}

	/** Collapsed portrait preview keeps the controls reachable in two
	 * rows — [title input | summary] over [track switch | Generate]: the
	 * same single instances are moved into the quick bar and back. */
	function relocateQuickControls() {
		var bar = $('quick-bar');
		var row1 = $('quick-row1');
		var row2 = $('quick-row2');
		var label = $('in-label');
		var generate = $('btn-generate');
		var summary = $('panel-summary');
		var track = $('track-row');
		if (collapsed) {
			if (uiOrientation === 'landscape') {
				// Side strip: four stacked rows — summary, labelled title,
				// track switch, Generate (Title keeps its label here).
				row1.appendChild(summary);
				row2.appendChild(track);
				bar.appendChild(generate);
				$('label-cell').appendChild(label);
				bar.insertBefore($('label-cell'), row2);
			} else {
				row1.appendChild(label);
				row1.appendChild(summary);
				row2.appendChild(track);
				row2.appendChild(generate);
				fitGenerateWidth();
			}
			bar.classList.remove('hidden');
		} else {
			bar.classList.add('hidden');
			$('label-cell').appendChild(label);
			document.querySelector('.settings-grid').appendChild($('label-cell'));
			$('generate-home').appendChild(generate);
			generate.style.minWidth = '';
			document.querySelector('.settings-grid').appendChild(track);
			document.querySelector('.panel-header').appendChild(summary);
		}
	}

	/** Pushes the orientation-appropriate dock fraction to the native panel. */
	function applyPanelFraction() {
		if (!osmand || !osmand.setPanel) return;
		var mode = uiOrientation || 'portrait';
		var fraction = collapsed ? PANEL[mode].collapsed : expandedByMode[mode];
		osmand.setPanel({ height: fraction }).catch(function () {});
		if (!collapsed) scheduleFit();
	}

	/**
	 * Keeps the expanded panel as small as the content allows: portrait
	 * scales the bottom-sheet height to the measured content; landscape
	 * starts narrow and widens only while the content overflows the height
	 * (one guarded shrink attempt per content change keeps it minimal).
	 */
	function scheduleFit() {
		fitLocked = false;
		clearTimeout(fitTimer);
		fitTimer = setTimeout(fitPanelOnce, 180);
	}

	function contentHeightPx() {
		// documentElement.scrollHeight clamps to the viewport when the
		// content is shorter — measure the content container instead.
		var app = document.getElementById('app');
		if (app) return app.offsetHeight;
		var doc = document.documentElement;
		return Math.max(doc.scrollHeight, doc.body ? doc.body.scrollHeight : 0);
	}

	function fitPanelOnce() {
		if (collapsed || !osmand || !osmand.setPanel) return;
		var mode = uiOrientation || 'portrait';
		var viewport = window.innerHeight || 0;
		var content = contentHeightPx();
		// The WebView may not have laid out yet (fresh open, rotation):
		// keep retrying instead of fitting to a meaningless measurement.
		if (viewport < 50 || content < 50) { scheduleFitPass(); return; }
		var current = expandedByMode[mode];
		if (mode === 'portrait') {
			var needed = current * content / viewport;
			needed = Math.min(PANEL.portrait.expandedMax,
				Math.max(PANEL.portrait.collapsed + 0.04, needed));
			if (Math.abs(needed - current) > 0.01) {
				expandedByMode[mode] = needed;
				osmand.setPanel({ height: needed }).catch(function () {});
				scheduleFitPass();
			}
		} else if (content > viewport + 4 && current < PANEL.landscape.expandedMax) {
			expandedByMode[mode] = Math.min(PANEL.landscape.expandedMax, current + 0.05);
			osmand.setPanel({ height: expandedByMode[mode] }).catch(function () {});
			scheduleFitPass();
		} else if (!fitLocked && content < viewport - 60
				&& current > PANEL.landscape.expandedStart) {
			// One shrink attempt; if the narrower width makes the content
			// overflow again, the widen branch restores it and locks.
			fitLocked = true;
			expandedByMode[mode] = Math.max(PANEL.landscape.expandedStart, current - 0.05);
			osmand.setPanel({ height: expandedByMode[mode] }).catch(function () {});
			scheduleFitPass();
		}
	}

	function scheduleFitPass() {
		clearTimeout(fitTimer);
		fitTimer = setTimeout(fitPanelOnce, 180);
	}

	/** Switches the panel styling and dock fraction when the screen rotates. */
	function applyUiOrientation() {
		if (!mapCenter) return;
		var mode = mapCenter.width > mapCenter.height ? 'landscape' : 'portrait';
		if (mode === uiOrientation) return;
		uiOrientation = mode;
		document.body.classList.toggle('landscape', mode === 'landscape');
		fitLocked = false;
		applyPanelFraction();
	}

	function updateReadout() {
		var el = $('utm-readout');
		if (!mapCenter) { el.textContent = '—'; return; }
		var utm = Utm.fromLatLon(mapCenter.lat, mapCenter.lon);
		el.textContent = mapCenter.lat.toFixed(5) + ', ' + mapCenter.lon.toFixed(5)
			+ '  ·  ' + utm.zoneNumber + Utm.latitudeBand(mapCenter.lat)
			+ '  E ' + Math.trunc(utm.easting) + '  N ' + Math.trunc(utm.northing);
		updateDefaultLabel(utm);
	}

	/** `46R_325600_3260000` — the live map centre as a file-name-safe tag. */
	function utmLabel(utm) {
		return utm.zoneNumber + Utm.latitudeBand(mapCenter.lat)
			+ '_' + Math.trunc(utm.easting) + '_' + Math.trunc(utm.northing);
	}

	function updateDefaultLabel(utm) {
		if (!settings.trackTitle) return;
		settings.label = utmLabel(utm);
		$('in-label').value = settings.label;
	}

	/** Toggles following the map's UTM position; turning it on replaces
	 *  the title with the current position right away. */
	function setTrackTitle(on) {
		settings.trackTitle = on;
		var cb = $('cb-track');
		if (cb) cb.checked = on;
		if (on && mapCenter) {
			var utm = Utm.fromLatLon(mapCenter.lat, mapCenter.lon);
			settings.label = utmLabel(utm);
			$('in-label').value = settings.label;
		}
		persistSettings();
	}

	function currentGeometry() {
		var custom = settings.paper === 'CUSTOM';
		return G.computeGeometry(settings.paper, settings.orientation,
			settings.scaleDenominator, mapCenter.lat, mapCenter.lon, 0,
			custom ? settings.customWidthMm : 0, custom ? settings.customHeightMm : 0);
	}

	/** Live preview: the printed frame on the map (border + fill only). */
	function updateOverlay() {
		updateSummary();
		if (!osmand || !mapCenter) return;
		var geom;
		try {
			geom = currentGeometry();
		} catch (e) { return; }
		// The frame geometry is a function of the print settings and the UTM
		// zone only — never of the map centre. The native side re-centres the
		// shapes on the live tile box every frame, so panning and zooming do
		// not need to round-trip through JS at all (a centre round-trip under
		// a pinch gesture lags by hundreds of ms and missed states leave the
		// frame stuck at the old position until the next pan).
		var geomKey = [settings.paper, settings.orientation, settings.scaleDenominator,
			settings.dpi, geom.bbox.zoneNumber, geom.bbox.zoneLetter,
			settings.paper === 'CUSTOM'
				? Math.round(settings.customWidthMm) + 'x' + Math.round(settings.customHeightMm) : ''].join('|');
		if (geomKey === lastGeomKey) return;
		lastGeomKey = geomKey;
		// Everything is sent relative to the current centre: the native layer
		// shifts the whole set onto whatever the centre is at draw time.
		var origin = { lat: mapCenter.lat, lon: mapCenter.lon };
		console.log('tp: setOverlay origin ' + origin.lat + ',' + origin.lon + ' zone ' + geom.bbox.zoneNumber);
		osmand.setOverlay({
			shapes: [{
				type: 'polygon',
				points: framePoints(geom, origin),
				stroke: '#000000',
				fill: '#3332CD32',
				width: 2,
				origin: origin
			}]
		}).catch(function () {});
	}

	/** Frame corners in lat/lon: the UTM bbox rectangle of the sheet. */
	function framePoints(geom, origin) {
		var bbox = geom.bbox, zone = bbox.zoneNumber;
		function corner(e, n) {
			var ll = Utm.toLatLon({ zoneNumber: zone, zoneLetter: bbox.zoneLetter, easting: e, northing: n });
			return [ll.lat - origin.lat, ll.lon - origin.lon];
		}
		return [
			corner(bbox.left, bbox.top), corner(bbox.right, bbox.top),
			corner(bbox.right, bbox.bottom), corner(bbox.left, bbox.bottom),
			corner(bbox.left, bbox.top)
		];
	}

	// -------------------------------------------------------------- screens
	function showScreen(name) {
		// The result screen needs the full panel (preview + actions).
		if (name === 'result' && collapsed) setCollapsed(false);
		$('screen-settings').classList.toggle('hidden', name !== 'settings');
		$('screen-result').classList.toggle('hidden', name !== 'result');
		window.scrollTo(0, 0);
		// The result content is taller than the settings grid — re-fit.
		if (name === 'result') scheduleFit();
	}

	function showError(message) {
		var el = $('error-text');
		el.textContent = message || '';
		el.classList.toggle('hidden', !message);
	}

	function setProgress(text, fraction) {
		var row = $('progress');
		row.classList.toggle('hidden', !text);
		if (text) {
			$('progress-text').textContent = text;
			$('progress-fill').style.width = Math.round((fraction || 0) * 100) + '%';
		}
	}

	// ------------------------------------------------------------- generate
	var sheet = null; // {svg, geometry, renderResult, fileName}
	var generating = false;
	// Native render stages -> the fraction each stage reaches on the bar.
	var RENDER_STAGES = [
		['Preparing the render viewport', 0.2],
		['Setting up the GL renderer', 0.3],
		['Loading map tiles', 0.35],
		['Waiting for a stable frame', 0.85],
		['Captured', 0.95]
	];
	var renderBase = 0.35;

	function stageFraction(text) {
		for (var i = 0; i < RENDER_STAGES.length; i++) {
			if (text.indexOf(RENDER_STAGES[i][0]) === 0) return RENDER_STAGES[i][1];
		}
		return 0.9;
	}

	/** `osmand.on('render-progress')`: native stage + tile-load reports. */
	function onRenderProgress(d) {
		if (!generating) return;
		if (d.text) {
			renderBase = stageFraction(d.text);
			setProgress(d.text, renderBase);
		} else if (d.reset) {
			renderBase = Math.max(renderBase, 0.35);
		} else if (d.done != null && d.total > 0) {
			var text = (d.activity ? d.activity + ' · ' : '') + 'tiles ' + d.done + '/' + d.total;
			var f = renderBase + (0.9 - renderBase) * (d.done / d.total);
			setProgress(text, Math.min(0.9, Math.max(renderBase, f)));
		}
	}

	function generate() {
		if (!osmand) { showError('No OsmAnd bridge.'); return; }
		if (!mapCenter) { showError('Map position unavailable.'); return; }
		if (generating) return;
		// Supersede the result screen before the new render starts: pending
		// actions on the previous sheet must become stale immediately.
		sheet = null;
		generating = true;
		showError('');
		var btn = $('btn-generate');
		btn.disabled = true;
		btn.classList.add('busy');
		btn.textContent = 'Generating…';
		setProgress('Computing the sheet geometry…', 0.05);

		var declination = 0;
		osmand.declination({ lat: mapCenter.lat, lon: mapCenter.lon })
			.then(function (decl) { declination = decl; })
			.catch(function () { declination = 0; })
			.then(function () {
				var geom = currentGeometry();
				geom.declinationDeg = declination;
				geom.convergenceDeg = Utm.gridConvergenceFromBBox(geom.bbox);
				setProgress('Rendering the basemap (terrain + labels)…', 0.15);
				var size = G.renderPixelSize(geom, settings.dpi);
				var box = G.latLonBox(mapCenter.lat, mapCenter.lon,
					geom.bbox.right - geom.bbox.left, geom.bbox.top - geom.bbox.bottom);
				// The raster covers the overscanned box; the printed map frame
				// (no overscan) is what the render's capture gate must cover.
				var request = {
					north: box.north, south: box.south, west: box.west, east: box.east,
					width: size.widthPx, height: size.heightPx,
					renderDpi: size.renderDpi,
					frameWidth: geom.layout.mapWidthMm * geom.scaleDenominator / 1000.0,
					frameHeight: geom.layout.mapHeightMm * geom.scaleDenominator / 1000.0,
					spherical: settings.projection === 'spherical',
					symbolsScale: settings.symbolsScale,
					terrain: {} // follow the app's own terrain settings
				};
				return osmand.renderMap(request).then(function (render) {
					return composeSheet(geom, render);
				});
			})
			.then(function () {
				setProgress('');
				finishGenerate(btn);
				showScreen('result');
			})
			.catch(function (error) {
				setProgress('');
				finishGenerate(btn);
				showError('Render failed: ' + (error && error.message ? error.message : error));
			});
	}

	function finishGenerate(btn) {
		generating = false;
		btn.disabled = false;
		btn.classList.remove('busy');
		btn.textContent = 'Generate sheet';
	}

	function composeSheet(geometry, renderResult) {
		// All sheet geometry is expressed in the centre's UTM zone and
		// hemisphere, so northings stay continuous near boundaries/equator.
		var zone = geometry.bbox.zoneNumber;
		var northern = geometry.bbox.zoneLetter === 'N';
		var c = renderResult.corners; // [tl, tr, br, bl]
		var quad = Utm.quadrilateralFromLatLons(zone, northern,
			{ lat: c[0].lat, lon: c[0].lon }, { lat: c[1].lat, lon: c[1].lon },
			{ lat: c[2].lat, lon: c[2].lon }, { lat: c[3].lat, lon: c[3].lon });
		var raster = {
			href: renderResult.url,
			eastingTopLeft: quad.topLeft.easting,
			northingTopLeft: quad.topLeft.northing,
			eastingTopRight: quad.topRight.easting,
			northingTopRight: quad.topRight.northing,
			eastingBottomLeft: quad.bottomLeft.easting,
			northingBottomLeft: quad.bottomLeft.northing,
			eastingBottomRight: quad.bottomRight.easting,
			northingBottomRight: quad.bottomRight.northing
		};
		var svg = Composer.compose(geometry, settings.label, raster, Date.now());
		// The rasterisation variant carries no embedded basemap: the native
		// renderer reads the PNG region by region at full resolution.
		var noMapSvg = Composer.compose(geometry, settings.label, raster, Date.now(), true);
		var size = G.renderPixelSize(geometry, settings.dpi);
		var safeLabel = SheetExport.safeFileLabel(settings.label, 'map');
		sheet = {
			svg: svg,
			noMapSvg: noMapSvg,
			raster: raster,
			geometry: geometry,
			renderUrl: renderResult.url,
			fileName: safeLabel + '_' + geometry.layout.sizeTag + '_'
				+ Math.round(geometry.scaleDenominator / 1000) + 'K_'
				+ geometry.layout.orientation.toLowerCase(),
			sizePx: size
		};
		$('sheet-preview').innerHTML = svg;
		$('print-sheet').innerHTML = svg;
		$('result-title').textContent = sheet.fileName;
		$('result-meta').textContent = geometry.zoneLabel + ' · 1:' + geometry.scaleDenominator
			+ ' · ' + renderResult.width + '×' + renderResult.height + ' px'
			+ ' · rendered in ' + (renderResult.ms / 1000).toFixed(1) + ' s';
	}

	function escapeRegExp(s) {
		return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
	}

	function withEmbeddedBasemap() {
		// The saved SVG must be self-contained: fetch the render PNG through
		// the app's local file server and embed it as a data URI. The image
		// element carries both xlink:href and the SVG2 plain href — modern
		// renderers prefer the plain one, so BOTH must be replaced. Note a
		// plain 'href="' replace would also match inside 'xlink:href="',
		// leaving the SVG2 href pointing at the app-only URL.
		return fetch(sheet.renderUrl).then(function (response) {
			if (!response.ok) throw new Error('basemap fetch failed');
			return response.blob();
		}).then(function (blob) {
			return new Promise(function (resolve, reject) {
				var reader = new FileReader();
				reader.onload = function () { resolve(reader.result); };
				reader.onerror = function () { reject(new Error('basemap encode failed')); };
				reader.readAsDataURL(blob);
			});
		}).then(function (dataUri) {
			var re = new RegExp('(xlink:href|href)="' + escapeRegExp(sheet.renderUrl) + '"', 'g');
			return sheet.svg.replace(re, function (match, attr) {
				return attr + '="' + dataUri + '"';
			});
		});
	}

	/** Builds a native request for one captured sheet. Native tiles the SVG
	 *  and streams the PNG, reading the basemap region by region at full
	 *  resolution even at 600 dpi. */
	function rasterizeSheet(target) {
		var dpi = target.sizePx.renderDpi;
		var layout = target.geometry.layout;
		var width = Math.round(layout.paperWidthMm / 25.4 * dpi);
		var height = Math.round(layout.paperHeightMm / 25.4 * dpi);
		var place = Composer.placement(target.geometry, target.raster);
		return osmand.rasterize({
			name: target.fileName + '.png',
			svg: target.noMapSvg,
			width: width,
			height: height,
			paperWidthMm: layout.paperWidthMm,
			// Placement in paper millimetres: frame offset + raster box.
			basemap: {
				path: target.raster.href || '',
				x: layout.leftMarginMm + place.x,
				y: layout.topMarginMm + place.y,
				w: place.widthMm,
				h: place.heightMm
			},
			frame: {
				x: layout.leftMarginMm,
				y: layout.topMarginMm,
				w: layout.mapWidthMm,
				h: layout.mapHeightMm
			}
		});
	}

	var sheetExport = SheetExport.create({
		isCurrent: function (target) { return sheet === target; },
		rasterize: rasterizeSheet,
		saveFile: function (target, png) {
			return osmand.saveFile({
				name: target.fileName + '_' + SheetExport.outputTimestamp() + '.png',
				fromPath: png.path
			});
		},
		share: function (target, png) {
			return osmand.share({ path: png.path, mime: 'image/png' });
		},
		viewImage: function (target, png) {
			return osmand.viewImage({ path: png.path, mime: 'image/png' });
		},
		setProgress: setProgress,
		onError: function (action, error) {
			var labels = { save: 'Save', share: 'Share', view: 'View' };
			var message = error && error.message ? error.message : error;
			if (osmand.toast) osmand.toast(labels[action] + ' failed: ' + message);
		}
	});

	function saveSheet() {
		if (!sheet || !osmand) return;
		var target = sheet;
		sheetExport.save(target).then(function (saved) {
			if (!saved || saved.cancelled) return;
			if (osmand.toast) osmand.toast('Saved ' + (saved.path || saved.uri));
		});
	}

	function viewSheet() {
		if (!sheet || !osmand) return;
		sheetExport.view(sheet);
	}

	function shareSheet() {
		if (!sheet || !osmand) return;
		sheetExport.share(sheet);
	}

	// ----------------------------------------------------------------- init
	/** Styles the panel with the app's own palette (light/dark + accent). */
	function applyTheme(theme) {
		if (!theme) return;
		var style = document.documentElement.style;
		style.setProperty('--primary', theme.accent);
		style.setProperty('--primary-dark', theme.accentSecondary);
		style.setProperty('--bg', theme.background);
		style.setProperty('--surface', theme.surface);
		style.setProperty('--text', theme.text);
		style.setProperty('--text-secondary', theme.textSecondary);
		style.setProperty('--divider', theme.divider);
		document.body.classList.toggle('night', !!theme.night);
	}

	function initUi() {
		$('btn-close').addEventListener('click', function () {
			if (osmand && osmand.close) osmand.close().catch(function () {});
		});
		$('btn-collapse').addEventListener('click', function () {
			setCollapsed(!collapsed);
		});

		// Settings grid: icon cells, paired where they belong together.
		// Multi-option cells open the picker; two-option cells toggle.
		bindSettingRow('cell-paper', 'paper', 'Paper', null, updateOverlay);
		bindToggleRow('cell-orientation', 'orientation', ['PORTRAIT', 'LANDSCAPE'], updateOverlay);
		bindSettingRow('cell-scale', 'scaleDenominator', 'Scale', parseInt, updateOverlay);
		bindSettingRow('cell-dpi', 'dpi', 'Basemap resolution', parseInt);
		bindToggleRow('cell-projection', 'projection', ['spherical', 'mercator']);
		bindSettingRow('cell-symbols', 'symbolsScale', 'Symbols size', parseFloat);

		$('custom-w').value = settings.customWidthMm;
		$('custom-h').value = settings.customHeightMm;
		$('custom-w').addEventListener('change', function () {
			settings.customWidthMm = parseFloat($('custom-w').value) || 400;
			persistSettings(); updateOverlay(); refreshSettingValues();
		});
		$('custom-h').addEventListener('change', function () {
			settings.customHeightMm = parseFloat($('custom-h').value) || 600;
			persistSettings(); updateOverlay(); refreshSettingValues();
		});

		$('in-label').value = settings.label;
		$('in-label').addEventListener('focus', function () {
			// Selecting on focus: typing right away replaces the whole tag.
			this.select();
		});
		$('in-label').addEventListener('input', function () {
			// Any manual edit (typing or clearing) stops the tracking, so
			// keystrokes are never overwritten by a map update; the
			// "Use map position" switch turns it back on.
			if (settings.trackTitle) setTrackTitle(false);
		});
		$('in-label').addEventListener('change', function () {
			settings.label = $('in-label').value.trim() || 'map';
			persistSettings();
		});
		var trackBox = $('cb-track');
		trackBox.checked = !!settings.trackTitle;
		trackBox.addEventListener('change', function () {
			setTrackTitle(trackBox.checked);
		});

		$('option-dialog').addEventListener('click', function (event) {
			if (event.target === this) closeOptionDialog();
		});
		refreshSettingValues();

		$('btn-generate').addEventListener('click', generate);
		$('btn-back').addEventListener('click', function () { showScreen('settings'); });
		$('btn-view').addEventListener('click', viewSheet);
		$('btn-save').addEventListener('click', saveSheet);
		$('btn-share').addEventListener('click', shareSheet);
	}

	// ------------------------------------------- settings list + option picker
	var SETTING_OPTIONS = {
		paper: function () {
			return [
				{ value: 'A3', label: 'A3' },
				{ value: 'A4', label: 'A4' },
				{ value: 'A5', label: 'A5' },
				{ value: 'LETTER', label: 'Letter' },
				{ value: 'PHOTO_4X6', label: 'Photo 4×6"' },
				{ value: 'PHOTO_5X7', label: 'Photo 5×7"' },
				{ value: 'PHOTO_8X10', label: 'Photo 8×10"' },
				{ value: 'CUSTOM', label: 'Custom size' }
			];
		},
		orientation: function () {
			return [
				{ value: 'PORTRAIT', label: 'Portrait' },
				{ value: 'LANDSCAPE', label: 'Landscape' }
			];
		},
		scaleDenominator: function () {
			return G.SUPPORTED_SCALES.map(function (scale) {
				return { value: String(scale), label: '1:' + scale.toLocaleString('en-US') };
			});
		},
		dpi: function () {
			return G.SUPPORTED_DPI.map(function (dpi) {
				return { value: String(dpi), label: dpi + ' dpi' };
			});
		},
		projection: function () {
			return [
				{ value: 'spherical', label: 'Spherical' },
				{ value: 'mercator', label: 'Mercator' }
			];
		},
		symbolsScale: function () {
			return [
				{ value: '0.75', label: '0.75×' },
				{ value: '1', label: '1×' },
				{ value: '1.25', label: '1.25×' },
				{ value: '1.5', label: '1.5×' },
				{ value: '2', label: '2×' }
			];
		}
	};

	function optionLabel(key, value) {
		var options = SETTING_OPTIONS[key]();
		for (var i = 0; i < options.length; i++) {
			if (options[i].value === String(value)) return options[i].label;
		}
		return String(value);
	}

	function refreshSettingValues() {
		$('val-paper').textContent = settings.paper === 'CUSTOM'
			? Math.round(settings.customWidthMm) + '×' + Math.round(settings.customHeightMm) + ' mm'
			: optionLabel('paper', settings.paper);
		$('val-orientation').textContent = optionLabel('orientation', settings.orientation);
		$('val-scale').textContent = '1:' + settings.scaleDenominator.toLocaleString('en-US');
		$('val-dpi').textContent = settings.dpi + ' dpi';
		$('val-projection').textContent = optionLabel('projection', settings.projection);
		$('val-symbols').textContent = optionLabel('symbolsScale', settings.symbolsScale);
		$('custom-paper').classList.toggle('hidden', settings.paper !== 'CUSTOM');
		scheduleFit();
	}

	function bindSettingRow(rowId, key, title, parse, after) {
		$(rowId).addEventListener('click', function () {
			var options = SETTING_OPTIONS[key]();
			openOptionDialog(title, options, String(settings[key]), function (value) {
				settings[key] = parse ? parse(value) : value;
				persistSettings();
				refreshSettingValues();
				if (after) after();
			});
		});
	}

	/** A two-option row: tapping flips the value, no picker involved. */
	function bindToggleRow(rowId, key, values, after) {
		$(rowId).addEventListener('click', function () {
			var current = String(settings[key]);
			settings[key] = values[0] === current ? values[1] : values[0];
			persistSettings();
			refreshSettingValues();
			if (after) after();
		});
	}

	function closeOptionDialog() {
		$('option-dialog').classList.add('hidden');
	}

	function openOptionDialog(title, options, current, onPick) {
		var container = $('dialog-options');
		container.innerHTML = '';
		for (var i = 0; i < options.length; i++) {
			(function (option) {
				var row = document.createElement('button');
				row.className = 'option' + (option.value === String(current) ? ' selected' : '');
				row.textContent = option.label;
				row.addEventListener('click', function () {
					closeOptionDialog();
					onPick(option.value);
				});
				container.appendChild(row);
			})(options[i]);
		}
		$('dialog-title').textContent = title;
		$('option-dialog').classList.remove('hidden');
	}

	function initBridge() {
		if (!osmand) {
			$('bridge-warning').classList.remove('hidden');
			// A synthetic stand-in position so the panel is explorable in a
			// plain browser (no render/print without the bridge).
			mapCenter = { lat: 40.0665, lon: 116.183, zoom: 14 };
			updateReadout();
			return;
		}
		osmand.getTheme().then(applyTheme).catch(function () {});
		osmand.getMap().then(function (state) {
			mapCenter = { lat: state.lat, lon: state.lon, zoom: state.zoom,
				width: state.width, height: state.height };
			applyUiOrientation();
			updateReadout(); updateOverlay();
		}).catch(function () {});
		osmand.on('render-progress', onRenderProgress);
		osmand.on('map', function (state) {
			console.log('tp: map event ' + state.lat + ',' + state.lon + ' z' + state.zoom);
			mapCenter = { lat: state.lat, lon: state.lon, zoom: state.zoom,
				width: state.width, height: state.height };
			applyUiOrientation();
			updateReadout(); updateOverlay();
		});
	}

	loadSettings().then(function () {
		initUi();
		initBridge();
	});
})();
