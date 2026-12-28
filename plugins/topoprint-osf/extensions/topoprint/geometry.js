'use strict';
/**
 * Print geometry for the TopoPrint web extension — a faithful JS port of the
 * deleted Android plugin's PrintParameters/PrintLayout/PrintGeometry plus the
 * render-sizing math of its OffscreenMapRenderer.
 *
 * Exposed as window.TopoPrintGeometry in the WebView; module.exports for Node.
 */
(function (root) {
	var Utm = root.TopoPrintUtm
		|| (typeof require !== 'undefined' && require('./utm.js'));

	// Paper sizes: short side first. tag is the export file-name token.
	var PAPERS = {
		A3: { shortSideMm: 297.0, longSideMm: 420.0, tag: 'A3' },
		A4: { shortSideMm: 210.0, longSideMm: 297.0, tag: 'A4' },
		A5: { shortSideMm: 148.0, longSideMm: 210.0, tag: 'A5' },
		A6: { shortSideMm: 105.0, longSideMm: 148.0, tag: 'A6' },
		B3: { shortSideMm: 353.0, longSideMm: 500.0, tag: 'B3' },
		B4: { shortSideMm: 250.0, longSideMm: 353.0, tag: 'B4' },
		B5: { shortSideMm: 176.0, longSideMm: 250.0, tag: 'B5' },
		B6: { shortSideMm: 125.0, longSideMm: 176.0, tag: 'B6' },
		LETTER: { shortSideMm: 215.9, longSideMm: 279.4, tag: 'LETTER' },
		// Common photo papers (inches, rounded to mm in the UI labels).
		PHOTO_4X6: { shortSideMm: 101.6, longSideMm: 152.4, tag: 'P4x6' },
		PHOTO_5X7: { shortSideMm: 127.0, longSideMm: 177.8, tag: 'P5x7' },
		PHOTO_8X10: { shortSideMm: 203.2, longSideMm: 254.0, tag: 'P8x10' },
		CUSTOM: { shortSideMm: 0.0, longSideMm: 0.0, tag: 'CUSTOM' }
	};

	var MM_PER_INCH = 25.4;
	var SUPPORTED_DPI = [150, 300, 600];
	var SUPPORTED_SCALES = [5000, 10000, 24000, 25000, 50000, 63360, 100000];

	/**
	 * Physical layout of the printable map: sheet size, margins and the map
	 * area. Sheets at least A4 large use the absolute A4 margins (portrait:
	 * 17.5/29/58 mm, landscape: 22.5/29/58 mm), so the chrome keeps the A4
	 * size and the map area grows with the sheet. Smaller sheets scale the
	 * A4 factors with their short side.
	 */
	function printLayout(paperName, orientation, customWidthMm, customHeightMm) {
		var paper = PAPERS[paperName] || PAPERS.A4;
		var custom = paper === PAPERS.CUSTOM
			&& customWidthMm >= 50.0 && customWidthMm <= 3000.0
			&& customHeightMm >= 50.0 && customHeightMm <= 3000.0;
		var shortSide = custom ? Math.min(customWidthMm, customHeightMm) : paper.shortSideMm;
		var longSide = custom ? Math.max(customWidthMm, customHeightMm) : paper.longSideMm;
		var absolute = shortSide >= 210.0;
		var layout = {};
		if (orientation === 'LANDSCAPE') {
			layout.paperWidthMm = longSide;
			layout.paperHeightMm = shortSide;
			layout.leftMarginMm = absolute ? 22.5 : shortSide * 22.5 / 210.0;
			layout.topMarginMm = absolute ? 29.0 : shortSide * 29.0 / 210.0;
			layout.bottomMarginMm = absolute ? 58.0 : shortSide * 58.0 / 210.0;
		} else {
			layout.paperWidthMm = shortSide;
			layout.paperHeightMm = longSide;
			layout.leftMarginMm = absolute ? 17.5 : shortSide / 12.0;
			layout.topMarginMm = absolute ? 29.0 : shortSide * 29.0 / 210.0;
			layout.bottomMarginMm = absolute ? 58.0 : shortSide * 58.0 / 210.0;
		}
		layout.rightMarginMm = layout.leftMarginMm;
		layout.mapWidthMm = layout.paperWidthMm - layout.leftMarginMm - layout.rightMarginMm;
		layout.mapHeightMm = layout.paperHeightMm - layout.topMarginMm - layout.bottomMarginMm;
		layout.paper = paperName;
		layout.orientation = orientation === 'LANDSCAPE' ? 'LANDSCAPE' : 'PORTRAIT';
		layout.sizeTag = paper === PAPERS.CUSTOM
			? Math.round(customWidthMm) + 'x' + Math.round(customHeightMm) : paper.tag;
		return layout;
	}

	/**
	 * Grid spacing in ground metres: the smallest 1/2/5x10^n unit whose
	 * on-paper spacing reaches 3 cm at this scale (8 cm upper bound comes
	 * free: neighbours are at most 2.5x apart).
	 */
	function gridStepMeters(scaleDenominator) {
		var steps = [100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000,
			100000, 200000, 500000, 1000000, 2000000, 5000000];
		for (var i = 0; i < steps.length; i++) {
			if (steps[i] * 1000.0 / scaleDenominator >= 30.0) {
				return steps[i];
			}
		}
		return steps[steps.length - 1];
	}

	/**
	 * Full print geometry, mirroring TopoMap.__init__ in the desktop
	 * pipeline: bbox (map frame x 1.02 overscan), grid (bbox extended to
	 * whole km lines) and the numeric convergence.
	 */
	function computeGeometry(paperName, orientation, scaleDenominator,
	                         latitude, longitude, declinationDeg, customWidthMm, customHeightMm) {
		var layout = printLayout(paperName, orientation, customWidthMm, customHeightMm);
		var centerUtm = Utm.fromLatLon(latitude, longitude);
		var bbox = Utm.mapFrameBoundingBox(centerUtm,
			layout.mapWidthMm, layout.mapHeightMm, scaleDenominator);
		var convergenceDeg = Utm.gridConvergenceFromBBox(bbox);
		var grid = Utm.bboxToKilometreGrid(bbox);
		grid.step = gridStepMeters(scaleDenominator);
		return {
			layout: layout,
			scaleDenominator: scaleDenominator,
			centerLatitude: latitude,
			centerLongitude: longitude,
			centerUtm: centerUtm,
			bbox: bbox,
			grid: grid,
			gridStep: grid.step,
			convergenceDeg: convergenceDeg,
			declinationDeg: declinationDeg,
			zoneBand: Utm.latitudeBand(latitude),
			zoneLabel: String(centerUtm.zoneNumber) + Utm.latitudeBand(latitude),
			kMm: 1000.0 / scaleDenominator
			};
			}

	/**
	 * Raster pixel size for the offscreen basemap: the style stays laid out
	 * for a fixed 300 dpi reference view (physical sizes of roads/labels
	 * stable), a higher target dpi is pure supersampling. Capped at 600 dpi
	 * because full-resolution offscreen bitmaps exceed device memory.
	 * The raster is placed axis-aligned (scale + translate only — the UTM
	 * grid tilts, not the basemap), so the coverage is the plain bbox: no
	 * convergence-rotation inflation.
	 */
	function renderPixelSize(geometry, dpi) {
		var renderDpi = Math.min(dpi, 600);
		var groundMetersPerPixel = 25.4 * geometry.scaleDenominator / (1000.0 * renderDpi);
		return {
			renderDpi: renderDpi,
			groundMetersPerPixel: groundMetersPerPixel,
			widthPx: Math.ceil((geometry.bbox.right - geometry.bbox.left) / groundMetersPerPixel),
			heightPx: Math.ceil((geometry.bbox.top - geometry.bbox.bottom) / groundMetersPerPixel)
		};
	}

	/**
	 * The lat/lon box a north-up raster must cover: the centre plus half the
	 * requested ground extent in degrees (equirectangular metric).
	 */
	function latLonBox(latitude, longitude, widthMeters, heightMeters) {
		var metersPerDegree = 111320.0;
		return {
			north: latitude + heightMeters / 2 / metersPerDegree,
			south: latitude - heightMeters / 2 / metersPerDegree,
			west: longitude - widthMeters / 2 / (metersPerDegree * Math.cos(latitude * Math.PI / 180.0)),
			east: longitude + widthMeters / 2 / (metersPerDegree * Math.cos(latitude * Math.PI / 180.0))
		};
	}

	var api = {
		PAPERS: PAPERS,
		MM_PER_INCH: MM_PER_INCH,
		SUPPORTED_DPI: SUPPORTED_DPI,
		SUPPORTED_SCALES: SUPPORTED_SCALES,
		printLayout: printLayout,
		gridStepMeters: gridStepMeters,
		computeGeometry: computeGeometry,
		renderPixelSize: renderPixelSize,
		latLonBox: latLonBox
	};

	if (typeof module !== 'undefined' && module.exports) {
		module.exports = api;
	}
	root.TopoPrintGeometry = api;
})(typeof window !== 'undefined' ? window : globalThis);
