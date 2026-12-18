'use strict';
/**
 * Survey-style scale bars — a faithful JS port of the deleted Android
 * plugin's ScaleBarGenerator (USGS bar pair: metric row + imperial mirror).
 * Also hosts the shared SVG text/format helpers used by the composer
 * (they were package-level functions in ScaleBarGenerator.kt).
 *
 * Exposed as window.TopoPrintScaleBar in the WebView; module.exports for Node.
 */
(function (root) {
	var FONT_FAMILY = 'Noto Sans CJK SC, Noto Sans, sans-serif';
	var GRAY_COLOR = '#808080';
	var SECONDARY_COLOR = '#cc5555';

	/** 4-decimal fixed formatting with trailing zeros/point trimmed ("0" for -0). */
	function fmt(value) {
		if (!isFinite(value)) return '0';
		var formatted = value.toFixed(4);
		while (formatted.indexOf('.') >= 0 && formatted.charAt(formatted.length - 1) === '0') {
			formatted = formatted.substring(0, formatted.length - 1);
		}
		if (formatted.charAt(formatted.length - 1) === '.') {
			formatted = formatted.substring(0, formatted.length - 1);
		}
		return formatted === '-0' ? '0' : formatted;
	}

	/** 2-decimal fixed formatting (angles). */
	function fmt2(value) {
		return value.toFixed(2);
	}

	/** "%.1f" with a trailing ".0" trimmed ("1" stays "1", "2.5" stays "2.5"). */
	function trimNumber(value) {
		var formatted = value.toFixed(1);
		return formatted.endsWith('.0') ? formatted.substring(0, formatted.length - 2) : formatted;
	}

	/** "%.2f" with trailing zeros trimmed, keeping significant decimals ("0.25"). */
	function trimNumber2(value) {
		var formatted = value.toFixed(2);
		while (formatted.charAt(formatted.length - 1) === '0') {
			formatted = formatted.substring(0, formatted.length - 1);
		}
		return formatted.charAt(formatted.length - 1) === '.'
			? formatted.substring(0, formatted.length - 1) : formatted;
	}

	/** Shared SVG <text> primitive (stroke = fill keeps thin fonts bold enough on paper). */
	function text(content, x, y, fontSize, anchor, color) {
		return '      <text x="' + fmt(x) + '" y="' + fmt(y) + '" fill="' + (color || '#000000')
			+ '" stroke="' + (color || '#000000') + '" stroke-width="0.1" '
			+ 'font-family="' + FONT_FAMILY + '" font-size="' + fmt(fontSize)
			+ '" text-anchor="' + anchor + '">' + content + '</text>\n';
	}

	function escapeXml(value) {
		return String(value)
			.replace(/&/g, '&amp;')
			.replace(/</g, '&lt;')
			.replace(/>/g, '&gt;')
			.replace(/"/g, '&quot;');
	}

	// ------------------------------------------------------------------ bars

	/**
	 * Metric bar spec: under 2 km across half the paper width -> 100 m unit
	 * with 10 m fine steps and plain-metre labels; otherwise 1 km unit with
	 * 100 m fine steps and km labels. A fine step under 2 mm on paper is
	 * multiplied by 5.
	 */
	function metricSpec(scaleDenominator, paperWidthMm) {
		var halfGroundM = paperWidthMm / 2.0 * scaleDenominator / 1000.0;
		var metricMode = halfGroundM < 2000.0;
		var unitM = metricMode ? 100 : 1000;
		var fineM = metricMode ? 10 : 100;
		if (fineM * 1000.0 / scaleDenominator < 2.0) {
			fineM *= 5;
		}
		return {
			unitMeters: unitM,
			fineMeters: fineM,
			unitLabel: function (k) {
				return metricMode ? String(k * unitM) : trimNumber(k);
			},
			halfLabel: metricMode ? String(unitM / 2) : '0.5',
			caption: metricMode ? 'm' : 'km'
		};
	}

	/**
	 * Imperial mirror (USGS style). USGS 7.5'-quad scales (>= 1:24000) skip
	 * the 1000-ft rung so miles win; smaller scales keep it. Mile bars use
	 * whole 1/2/5x10^n-mile units with ten 0.1-unit fine steps.
	 */
	function imperialSpec(scaleDenominator, paperWidthMm, mapWidthMm) {
		var ftM = 0.3048;
		var miM = 1609.344;
		var ladder = scaleDenominator >= 24000
			? [100 * ftM, miM, 2 * miM, 5 * miM, 10 * miM, 20 * miM, 50 * miM]
			: [100 * ftM, 1000 * ftM, miM, 2 * miM, 5 * miM, 10 * miM, 20 * miM, 50 * miM];
		var unitMeters = ladder[ladder.length - 1];
		for (var i = 0; i < ladder.length; i++) {
			if (Math.ceil(mapWidthMm / 3.0 / (ladder[i] * 1000.0 / scaleDenominator)) <= 5.0) {
				unitMeters = ladder[i];
				break;
			}
		}
		var unitFt = unitMeters / ftM;
		var milesMode = unitFt >= 5279.5;
		var fineMeters = unitMeters / 10.0;
		if (fineMeters * 1000.0 / scaleDenominator < 2.0) {
			fineMeters *= 5.0;
		}
		return {
			unitMeters: unitMeters,
			fineMeters: fineMeters,
			unitLabel: function (k) {
				return milesMode ? trimNumber(k * unitMeters / miM) : String(Math.round(k * unitFt));
			},
			halfLabel: milesMode ? trimNumber2(unitMeters / miM / 2.0) : String(Math.round(unitFt / 2.0)),
			caption: milesMode ? 'mi' : 'ft'
		};
	}

	/**
	 * One survey-style bar row: a left extension of one base unit in fine
	 * grey/white steps, then the main section counting up from 0 at its
	 * start (same division scheme as the Kotlin original).
	 */
	function barRowSvg(spec, scaleDenominator, topMm, fontSize, barHeight, minBarMm, maxBarMm) {
		var out = [];
		var textY = topMm - fontSize;
		var unitY = topMm + fontSize * 1.5;
		var unitMm = spec.unitMeters * 1000.0 / scaleDenominator;
		var fineMm = spec.fineMeters * 1000.0 / scaleDenominator;
		var needUnits = Math.max(Math.ceil(minBarMm / unitMm), 1);
		var pageCapUnits = Math.max(Math.trunc(maxBarMm / unitMm) - 1, 0);
		var mainUnits = needUnits >= 10 ? 10 : needUnits >= 5 ? 5 : needUnits;
		mainUnits = Math.min(Math.max(mainUnits, 0), pageCapUnits);
		var barWidth = unitMm * (1 + mainUnits);

		var segments = [];
		var x = 0.0;
		while (x < unitMm - 0.01) {
			var w = Math.min(fineMm, unitMm - x);
			segments.push([x, x + w]);
			x += w;
		}
		for (var k = 1; k <= mainUnits; k++) {
			segments.push([unitMm * k, unitMm * (k + 1)]);
		}
		for (var i = 0; i < segments.length; i++) {
			out.push('    <rect x="' + fmt(segments[i][0]) + '" y="' + fmt(topMm - barHeight)
				+ '" width="' + fmt(segments[i][1] - segments[i][0]) + '" height="' + fmt(barHeight)
				+ '" stroke="#000000" stroke-width="0.2" fill="'
				+ (i % 2 === 0 ? '#cccccc' : 'none') + '"/>\n');
		}
		function label(content, pos) {
			out.push(text(content, pos, textY, fontSize, 'middle'));
		}
		if (mainUnits === 0) {
			// Extension-only bar: a plain ruler — 0 at the left edge, the
			// base unit (the bar's maximum) at its right end.
			label('0', 0.0);
			if (unitMm / 2.0 >= 4.0) label(spec.halfLabel, unitMm / 2.0);
			label(spec.unitLabel(1), unitMm);
		} else {
			label(spec.unitLabel(1), 0.0);
			if (unitMm / 2.0 >= 4.0) label(spec.halfLabel, unitMm / 2.0);
			label('0', unitMm);
			if (mainUnits < 5) {
				for (var k2 = 1; k2 <= mainUnits; k2++) {
					label(spec.unitLabel(k2), unitMm * (k2 + 1));
				}
			} else {
				label(spec.unitLabel(1), unitMm * 2);
				label(spec.unitLabel(5), unitMm * 6);
				if (mainUnits === 10) label(spec.unitLabel(10), unitMm * 11);
			}
		}
		out.push(text(spec.caption, barWidth, unitY, fontSize, 'end'));
		return out.join('');
	}

	/** Metric bar: the first row band, capped at half of the paper width. */
	function metricBarSvg(scaleDenominator, paperWidthMm, mapWidthMm, bottomMarginMm) {
		var fontSize = bottomMarginMm * 0.6 / 15;
		return barRowSvg(metricSpec(scaleDenominator, paperWidthMm), scaleDenominator,
			fontSize * 6, fontSize, fontSize / 2, mapWidthMm / 3.0, paperWidthMm / 2.0);
	}

	/** Imperial mirror: second row band, capped at map width minus the compass. */
	function imperialBarSvg(scaleDenominator, paperWidthMm, mapWidthMm, bottomMarginMm) {
		var fontSize = bottomMarginMm * 0.6 / 15;
		return barRowSvg(imperialSpec(scaleDenominator, paperWidthMm, mapWidthMm), scaleDenominator,
			fontSize * 10.5, fontSize, fontSize / 2, mapWidthMm / 3.0,
			mapWidthMm - bottomMarginMm * 0.6 - bottomMarginMm * 0.1);
	}

	var api = {
		FONT_FAMILY: FONT_FAMILY,
		GRAY_COLOR: GRAY_COLOR,
		SECONDARY_COLOR: SECONDARY_COLOR,
		fmt: fmt,
		fmt2: fmt2,
		trimNumber: trimNumber,
		trimNumber2: trimNumber2,
		text: text,
		escapeXml: escapeXml,
		metricSpec: metricSpec,
		imperialSpec: imperialSpec,
		barRowSvg: barRowSvg,
		metricBarSvg: metricBarSvg,
		imperialBarSvg: imperialBarSvg
	};

	if (typeof module !== 'undefined' && module.exports) {
		module.exports = api;
	}
	root.TopoPrintScaleBar = api;
})(typeof window !== 'undefined' ? window : globalThis);
