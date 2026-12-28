'use strict';
/**
 * Print-ready map SVG composer — a faithful JS port of the deleted Android
 * plugin's SvgMapComposer (ported there from topo_map_generator.py).
 *
 * All coordinates are paper millimetres; the root viewBox spans the paper.
 * The paper is true-north-up. The basemap raster is embedded axis-aligned,
 * centred on the frame, at its true georeferenced size (corner UTM spans x
 * scale). Every grid line is interpolated along the georeferenced raster
 * edges, so the grid inherits the convergence directly from the corner
 * coordinates.
 *
 * Exposed as window.TopoPrintSvgComposer; module.exports for Node tests.
 */
(function (root) {
	var Utm = root.TopoPrintUtm || (typeof require !== 'undefined' && require('./utm.js'));
	var Svg = root.TopoPrintScaleBar || (typeof require !== 'undefined' && require('./scalebar.js'));
	var fmt = Svg.fmt, fmt2 = Svg.fmt2, text = Svg.text, escapeXml = Svg.escapeXml;
	var GRAY_COLOR = Svg.GRAY_COLOR;
	var SECONDARY_COLOR = Svg.SECONDARY_COLOR;

	/**
	 * A synthetic georeferenced raster centred on the UTM centre — test
	 * helper and fallback for previews before a real capture arrives.
	 */
	function rasterAroundCenter(centerUtm, halfWidthMeters, halfHeightMeters, href) {
		return {
			href: href,
			eastingTopLeft: centerUtm.easting - halfWidthMeters,
			northingTopLeft: centerUtm.northing + halfHeightMeters,
			eastingTopRight: centerUtm.easting + halfWidthMeters,
			northingTopRight: centerUtm.northing + halfHeightMeters,
			eastingBottomLeft: centerUtm.easting - halfWidthMeters,
			northingBottomLeft: centerUtm.northing - halfHeightMeters,
			eastingBottomRight: centerUtm.easting + halfWidthMeters,
			northingBottomRight: centerUtm.northing - halfHeightMeters
		};
	}

	/**
	 * Exact UTM spans of the raster in paper millimetres (top/bottom and
	 * left/right edges averaged against the UTM non-linearity), and the
	 * axis-aligned centred placement inside the map frame.
	 */
	function placement(geometry, raster) {
		var k = geometry.kMm;
		var widthMm = ((raster.eastingTopRight - raster.eastingTopLeft
			+ raster.eastingBottomRight - raster.eastingBottomLeft) / 2.0) * k;
		var heightMm = ((raster.northingTopLeft - raster.northingBottomLeft
			+ raster.northingTopRight - raster.northingBottomRight) / 2.0) * k;
		return {
			x: (geometry.layout.mapWidthMm - widthMm) / 2.0,
			y: (geometry.layout.mapHeightMm - heightMm) / 2.0,
			widthMm: widthMm,
			heightMm: heightMm
		};
	}

	/**
	 * Grid spacing helper over a raster: easting/northing grid lines
	 * interpolated along the georeferenced raster edges. Line positions
	 * inherit the UTM convergence from the corner coordinates — on the
	 * true-north-up paper the lines tilt by the local convergence without
	 * any explicit rotation.
	 */
	function computeGridLines(geometry, raster) {
		var place = placement(geometry, raster);
		var step = geometry.gridStep;
		var lines = { eastings: [], northings: [] };

		var fromE = Math.ceil(Math.max(raster.eastingTopLeft, raster.eastingBottomLeft) / step);
		var toE = Math.floor(Math.min(raster.eastingTopRight, raster.eastingBottomRight) / step);
		var spanTop = raster.eastingTopRight - raster.eastingTopLeft;
		var spanBottom = raster.eastingBottomRight - raster.eastingBottomLeft;
		for (var m = fromE; m <= toE; m++) {
			var easting = m * step;
			var fxTop = (easting - raster.eastingTopLeft) / spanTop;
			var fxBottom = (easting - raster.eastingBottomLeft) / spanBottom;
			lines.eastings.push({
				metres: easting,
				startX: place.x + fxTop * place.widthMm,
				startY: place.y,
				endX: place.x + fxBottom * place.widthMm,
				endY: place.y + place.heightMm
			});
		}

		var fromN = Math.ceil(raster.northingBottomRight / step);
		var toN = Math.floor(raster.northingTopLeft / step);
		var spanLeft = raster.northingTopLeft - raster.northingBottomLeft;
		var spanRight = raster.northingTopRight - raster.northingBottomRight;
		for (var n = fromN; n <= toN; n++) {
			var northing = n * step;
			var fyLeft = (raster.northingTopLeft - northing) / spanLeft;
			var fyRight = (raster.northingTopRight - northing) / spanRight;
			lines.northings.push({
				metres: northing,
				startX: place.x,
				startY: place.y + fyLeft * place.heightMm,
				endX: place.x + place.widthMm,
				endY: place.y + fyRight * place.heightMm
			});
		}
		return lines;
	}

	/**
	 * Splits a grid line's UTM value (metres) into the two-part edge label:
	 * the downsized prefix (millions + hundred-thousands) and the normal-size
	 * standard digits (thousands+hectometres on sub-km grids, thousands only
	 * at km-or-coarser). Southern-sheet false northings are complemented.
	 */
	function gridLabelParts(rawMetres, stepMeters) {
		var metres = rawMetres;
		if (metres >= 10000000) metres -= 10000000;
		else if (metres < 0) metres += 10000000;
		var subKmGrid = stepMeters < 1000;
		var prefix = Math.trunc(metres / 100000);
		var standardDigits = subKmGrid ? 3 : 2;
		var divisor = subKmGrid ? 100 : 1000;
		var modulus = subKmGrid ? 1000 : 100;
		var standard = String(Math.trunc(metres / divisor) % modulus);
		while (standard.length < standardDigits) standard = '0' + standard;
		return [prefix, standard];
	}

	/** Occupied coordinate intervals along one frame edge (label collisions). */
	function EdgeIntervals() {
		var intervals = [];
		return {
			add: function (from, to) { intervals.push([from, to]); },
			isFree: function (from, to) {
				for (var i = 0; i < intervals.length; i++) {
					if (from < intervals[i][1] && to > intervals[i][0]) return false;
				}
				return true;
			}
		};
	}

	function labelInterval(position, prefix, prefixSize, standard, standardSize) {
		return [position - String(prefix).length * prefixSize * 0.62,
			position + standard.length * standardSize * 0.62];
	}

	/** Slides a label along the edge in whole-label steps until it fits. */
	function freePosition(intervals, preferred, hw, sw, min, max) {
		var step = hw + sw;
		for (var k = 0; k <= 8; k++) {
			var sign = k === 0 ? 0.0 : (k % 2 === 1 ? 1.0 : -1.0);
			var candidate = preferred + sign * Math.trunc((k + 1) / 2) * step;
			if (candidate - hw >= min && candidate + sw <= max && intervals.isFree(candidate - hw, candidate + sw)) {
				return candidate;
			}
		}
		return null;
	}

	// Lat/lon of the four georeferenced raster corners (centre-zone UTM).
	function rasterCornerLatLons(raster, zone, letter) {
		function coord(e, n) { return Utm.toLatLon({ zoneNumber: zone, zoneLetter: letter, easting: e, northing: n }); }
		return [
			coord(raster.eastingTopLeft, raster.northingTopLeft),
			coord(raster.eastingTopRight, raster.northingTopRight),
			coord(raster.eastingBottomLeft, raster.northingBottomLeft),
			coord(raster.eastingBottomRight, raster.northingBottomRight)
		];
	}

	/** The adjacent UTM zone whose grid appears on this sheet, or null. */
	function secondaryZone(geometry, raster) {
		var zone1 = geometry.centerUtm.zoneNumber;
		var corners = rasterCornerLatLons(raster, zone1, geometry.centerUtm.zoneLetter);
		for (var i = 0; i < corners.length; i++) {
			var natural = Utm.zoneNumber(corners[i].lat, corners[i].lon);
			if (natural !== zone1) return natural;
		}
		return null;
	}

	/** Paper position (frame mm) of a centre-zone UTM point (bilinear). */
	function paperPosFactory(geometry, raster) {
		var place = placement(geometry, raster);
		var spanTop = raster.eastingTopRight - raster.eastingTopLeft;
		var spanBottom = raster.eastingBottomRight - raster.eastingBottomLeft;
		var spanLeft = raster.northingTopLeft - raster.northingBottomLeft;
		var spanRight = raster.northingTopRight - raster.northingBottomRight;
		return function (easting, northing) {
			var fxTop = (easting - raster.eastingTopLeft) / spanTop;
			var fxBottom = (easting - raster.eastingBottomLeft) / spanBottom;
			var fyLeft = (raster.northingTopLeft - northing) / spanLeft;
			var fyRight = (raster.northingTopRight - northing) / spanRight;
			var x = place.x + (fxTop + (fxBottom - fxTop) * fyLeft) * place.widthMm;
			var y = place.y + (fyLeft + (fyRight - fyLeft) * fxTop) * place.heightMm;
			return [x, y];
		};
	}

	/** Convergence of the secondary zone's grid at the sheet centre (numeric). */
	function secondaryConvergenceDeg(geometry, zone2) {
		var letter = geometry.centerUtm.zoneLetter;
		var centre = Utm.toLatLon(geometry.centerUtm);
		var inZone2 = Utm.fromLatLon(centre.lat, centre.lon, zone2, geometry.centerUtm.isNorthern);
		var north2 = Utm.toLatLon({
			zoneNumber: zone2, zoneLetter: letter,
			easting: inZone2.easting, northing: inZone2.northing + (geometry.bbox.top - geometry.bbox.bottom)
		});
		return Utm.bearingDegrees(centre, north2);
	}

	/** Zone-2 grid lines sampled and re-projected into the centre zone. */
	function secondaryPolylines(geometry, raster, zone2) {
		var zone1 = geometry.centerUtm.zoneNumber;
		var letter = geometry.centerUtm.zoneLetter;
		var isNorthern = geometry.centerUtm.isNorthern;
		var step = geometry.gridStep;
		var samples = 24;
		var paperPos = paperPosFactory(geometry, raster);
		var bboxHeight = geometry.bbox.top - geometry.bbox.bottom;

		function toPaper(easting2, northing2) {
			var ll = Utm.toLatLon({ zoneNumber: zone2, zoneLetter: letter, easting: easting2, northing: northing2 });
			// Centre-hemisphere conversion keeps northings continuous for
			// sheets that cross the equator.
			var centre = Utm.fromLatLon(ll.lat, ll.lon, zone1, isNorthern);
			return paperPos(centre.easting, centre.northing);
		}

		var eastings2 = [], northings2 = [];
		var corners = rasterCornerLatLons(raster, zone1, letter);
		for (var i = 0; i < corners.length; i++) {
			var inZone2 = Utm.fromLatLon(corners[i].lat, corners[i].lon, zone2, isNorthern);
			eastings2.push(inZone2.easting);
			northings2.push(inZone2.northing);
		}
		var minE2 = Math.min.apply(null, eastings2), maxE2 = Math.max.apply(null, eastings2);
		var minN2 = Math.min.apply(null, northings2), maxN2 = Math.max.apply(null, northings2);

		var lines = [];
		for (var e2 = Math.ceil(minE2 / step) * step; e2 <= maxE2; e2 += step) {
			var epoints = [];
			for (var s = 0; s <= samples; s++) {
				epoints.push(toPaper(e2, minN2 + (maxN2 - minN2) * s / samples));
			}
			lines.push({ metres: Math.round(e2), isEasting: true, points: epoints });
		}
		for (var n2 = Math.ceil(minN2 / step) * step; n2 <= maxN2; n2 += step) {
			var npoints = [];
			for (var s2 = 0; s2 <= samples; s2++) {
				npoints.push(toPaper(minE2 + (maxE2 - minE2) * s2 / samples, n2));
			}
			lines.push({ metres: Math.round(n2), isEasting: false, points: npoints });
		}
		return lines;
	}

	function polylinePath(line) {
		var start = line.points[0];
		var d = 'M ' + fmt(start[0]) + ' ' + fmt(start[1]);
		for (var i = 1; i < line.points.length; i++) {
			d += ' L ' + fmt(line.points[i][0]) + ' ' + fmt(line.points[i][1]);
		}
		return '          <path d="' + d + '" stroke="' + SECONDARY_COLOR
			+ '" stroke-width="0.2" stroke-dasharray="1.2 0.8" fill="none"/>\n';
	}

	function crossingsY(line, y) {
		var result = [], seen = {};
		var prev = line.points[0];
		for (var i = 1; i < line.points.length; i++) {
			var point = line.points[i];
			if ((prev[1] - y) * (point[1] - y) <= 0.0 && prev[1] !== point[1]) {
				var t = (y - prev[1]) / (point[1] - prev[1]);
				var x = prev[0] + t * (point[0] - prev[0]);
				var key = Math.round(x * 100.0);
				if (!seen[key]) { seen[key] = true; result.push(x); }
			}
			prev = point;
		}
		return result;
	}

	function crossingsX(line, x) {
		var result = [], seen = {};
		var prev = line.points[0];
		for (var i = 1; i < line.points.length; i++) {
			var point = line.points[i];
			if ((prev[0] - x) * (point[0] - x) <= 0.0 && prev[0] !== point[0]) {
				var t = (x - prev[0]) / (point[0] - prev[0]);
				var y = prev[1] + t * (point[1] - prev[1]);
				var key = Math.round(y * 100.0);
				if (!seen[key]) { seen[key] = true; result.push(y); }
			}
			prev = point;
		}
		return result;
	}

	/** Five-pointed compass star. */
	function starPath(radius) {
		var innerRadius = radius * (3 - Math.sqrt(5.0)) / 2;
		var d = 'M ' + fmt(radius) + ' 0';
		for (var angle = 36; angle < 360; angle += 72) {
			var rad = angle * Math.PI / 180.0;
			var nextRad = (angle + 36) * Math.PI / 180.0;
			d += ' L ' + fmt(innerRadius * Math.cos(rad)) + ' ' + fmt(innerRadius * Math.sin(rad));
			d += ' L ' + fmt(radius * Math.cos(nextRad)) + ' ' + fmt(radius * Math.sin(nextRad));
		}
		return d + ' Z';
	}

	function gridLineSvg(x1, y1, x2, y2) {
		return '          <path d="M ' + fmt(x1) + ' ' + fmt(y1) + ' L ' + fmt(x2) + ' ' + fmt(y2)
			+ '" stroke="#000000" stroke-width="0.1" fill="none"/>\n';
	}

	// ------------------------------------------------------------------ main

	function compose(geometry, label, raster, createdTimeMillis, omitBasemap) {
		var layout = geometry.layout;
		var params = geometry;
		var out = [];
		out.push('<?xml version="1.0" encoding="UTF-8"?>\n');
		out.push('<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" ');
		out.push('viewBox="0 0 ' + fmt(layout.paperWidthMm) + ' ' + fmt(layout.paperHeightMm) + '" ');
		out.push('width="' + fmt(layout.paperWidthMm) + 'mm" height="' + fmt(layout.paperHeightMm) + 'mm">\n');
		out.push('  <defs><clipPath id="frame_clip"><rect x="0" y="0" ');
		out.push('width="' + fmt(layout.mapWidthMm) + '" height="' + fmt(layout.mapHeightMm) + '" fill="none"/>');
		out.push('</clipPath></defs>\n');

		// Title.
		var fontSize = layout.topMarginMm / 5;
		var labelY = layout.topMarginMm - fontSize * 1.5;
		var created = new Date(createdTimeMillis);
		var dateText = created.getFullYear() + '.' + (created.getMonth() + 1);
		out.push('  <g id="label">\n');
		out.push(text('1:' + geometry.scaleDenominator, layout.leftMarginMm, labelY, fontSize, 'start'));
		out.push(text(escapeXml(label), layout.paperWidthMm / 2, labelY, fontSize, 'middle'));
		out.push(text(dateText, layout.paperWidthMm - layout.rightMarginMm, labelY, fontSize, 'end'));
		out.push('  </g>\n');

		var zone2 = secondaryZone(geometry, raster);
		appendFrame(out, geometry, raster, zone2, omitBasemap);
		appendScaleBar(out, geometry, zone2);
		appendCompass(out, geometry, raster, zone2);
		out.push('</svg>\n');
		return out.join('');
	}

	function appendFrame(out, geometry, raster, zone2, omitBasemap) {
		var layout = geometry.layout;
		var labelSize = layout.leftMarginMm / 5;
		var prefixSize = labelSize * 0.8;
		var topLabelY = -labelSize * 0.8;
		var bottomLabelY = layout.mapHeightMm + labelSize * 1.5;
		var leftLabelX = -labelSize * 0.8;
		var rightLabelX = layout.mapWidthMm + labelSize * 0.8;

		out.push('  <g id="frame" transform="translate(' + fmt(layout.leftMarginMm)
			+ ' ' + fmt(layout.topMarginMm) + ')">\n');
		out.push('    <rect x="0" y="0" width="' + fmt(layout.mapWidthMm) + '" height="'
			+ fmt(layout.mapHeightMm) + '" stroke="#000000" stroke-width="1.0" fill="none"/>\n');
		out.push('    <g clip-path="url(#frame_clip)">\n');

		// Basemap image: axis-aligned and centred (the raster is rendered
		// Mercator-north-up, the paper true-north-up; the calibration makes
		// the raster centre coincide with the requested map centre).
		// Omitted in the rasterisation variant: the native renderer reads
		// the basemap region by region at full resolution instead.
		if (!omitBasemap) {
			var place = placement(geometry, raster);
			var href = escapeXml(raster.href);
			out.push('      <image xlink:href="' + href + '" href="' + href + '" ');
			out.push('x="' + fmt(place.x) + '" y="' + fmt(place.y) + '" width="' + fmt(place.widthMm)
				+ '" height="' + fmt(place.heightMm) + '" preserveAspectRatio="none"/>\n');
		}

		var lines = computeGridLines(geometry, raster);
		out.push('      <g id="grid">\n');
		lines.eastings.forEach(function (l) { out.push(gridLineSvg(l.startX, l.startY, l.endX, l.endY)); });
		lines.northings.forEach(function (l) { out.push(gridLineSvg(l.startX, l.startY, l.endX, l.endY)); });
		out.push('      </g>\n');

		var secondary = zone2 != null ? secondaryPolylines(geometry, raster, zone2) : [];
		if (secondary.length > 0) {
			out.push('      <g id="grid_secondary">\n');
			secondary.forEach(function (line) { out.push(polylinePath(line)); });
			out.push('      </g>\n');
		}
		out.push('    </g>\n');

		appendGridLabels(out, geometry, raster, lines, secondary, zone2,
			labelSize, prefixSize, topLabelY, bottomLabelY, leftLabelX, rightLabelX);
		out.push('  </g>\n');
	}

	function appendGridLabels(out, geometry, raster, lines, secondary, zone2,
	                          labelSize, prefixSize, topLabelY, bottomLabelY,
	                          leftLabelX, rightLabelX) {
		var layout = geometry.layout;
		var step = geometry.gridStep;
		var labels = [], left = [], right = [];
		var topIntervals = EdgeIntervals(), bottomIntervals = EdgeIntervals();
		var leftIntervals = EdgeIntervals(), rightIntervals = EdgeIntervals();

		function addEdgeLabel(bucket, prefix, standard, x, y, pSize, sSize, color) {
			bucket.push(text(String(prefix), x, y, pSize, 'end', color));
			bucket.push(text(standard, x, y, sSize, 'start', color));
		}

		lines.eastings.forEach(function (line) {
			var gradX = line.endX - line.startX;
			var gradY = line.endY - line.startY;
			if (gradY === 0.0) return;
			var parts = gridLabelParts(line.metres, step);
			var t0 = -line.startY / gradY;
			if (t0 >= 0) {
				var x0 = line.startX + t0 * gradX;
				if (x0 >= 0.0 && x0 <= layout.mapWidthMm) {
					addEdgeLabel(labels, parts[0], parts[1], x0, topLabelY, prefixSize, labelSize);
					var iv = labelInterval(x0, parts[0], prefixSize, parts[1], labelSize);
					topIntervals.add(iv[0], iv[1]);
				}
			}
			var t1 = (layout.mapHeightMm - line.startY) / gradY;
			if (t1 <= 1.0) {
				var x1 = line.startX + t1 * gradX;
				if (x1 >= 0.0 && x1 <= layout.mapWidthMm) {
					addEdgeLabel(labels, parts[0], parts[1], x1, bottomLabelY, prefixSize, labelSize);
					var iv2 = labelInterval(x1, parts[0], prefixSize, parts[1], labelSize);
					bottomIntervals.add(iv2[0], iv2[1]);
				}
			}
		});

		lines.northings.forEach(function (line) {
			var gradX = line.endX - line.startX;
			var gradY = line.endY - line.startY;
			if (gradX === 0.0) return;
			var parts = gridLabelParts(line.metres, step);
			var t0 = -line.startX / gradX;
			if (t0 >= 0) {
				var y0 = line.startY + t0 * gradY;
				if (y0 >= 0.0 && y0 <= layout.mapHeightMm) {
					// Rotated left group: x runs along the sheet's height.
					addEdgeLabel(left, parts[0], parts[1], layout.mapHeightMm - y0, 0.0, prefixSize, labelSize);
					var half = Math.max(String(parts[0]).length * prefixSize, parts[1].length * labelSize) * 0.62;
					leftIntervals.add(y0 - half, y0 + half);
				}
			}
			var t1 = (layout.mapWidthMm - line.startX) / gradX;
			if (t1 <= 1.0) {
				var y1 = line.startY + t1 * gradY;
				if (y1 >= 0.0 && y1 <= layout.mapHeightMm) {
					addEdgeLabel(right, parts[0], parts[1], y1, 0.0, prefixSize, labelSize);
					var half2 = Math.max(String(parts[0]).length * prefixSize, parts[1].length * labelSize) * 0.62;
					rightIntervals.add(y1 - half2, y1 + half2);
				}
			}
		});

		// Secondary-zone labels: pale red, one font size below the primary
		// ones; they slide along the edge to a free slot or get dropped.
		if (zone2 != null && secondary.length > 0) {
			var size2 = labelSize * 0.8;
			var prefix2 = size2 * 0.8;
			secondary.forEach(function (line) {
				var parts = gridLabelParts(line.metres, geometry.gridStep);
				var prefix = String(parts[0]), standard = parts[1];
				var hw = prefix.length * prefix2 * 0.62;
				var sw = standard.length * size2 * 0.62;
				if (line.isEasting) {
					crossingsY(line, 0.0).forEach(function (x) {
						if (x < 0.0 || x > layout.mapWidthMm) return;
						var anchor = freePosition(topIntervals, x, hw, sw, 0.0, layout.mapWidthMm);
						if (anchor == null) return;
						addEdgeLabel(labels, prefix, standard, anchor, topLabelY, prefix2, size2, SECONDARY_COLOR);
						topIntervals.add(anchor - hw, anchor + sw);
					});
					crossingsY(line, layout.mapHeightMm).forEach(function (x) {
						if (x < 0.0 || x > layout.mapWidthMm) return;
						var anchor = freePosition(bottomIntervals, x, hw, sw, 0.0, layout.mapWidthMm);
						if (anchor == null) return;
						addEdgeLabel(labels, prefix, standard, anchor, bottomLabelY, prefix2, size2, SECONDARY_COLOR);
						bottomIntervals.add(anchor - hw, anchor + sw);
					});
				} else {
					var halfSpan = Math.max(prefix.length * prefix2, standard.length * size2) * 0.62;
					crossingsX(line, 0.0).forEach(function (y) {
						if (y < 0.0 || y > layout.mapHeightMm) return;
						var anchor = freePosition(leftIntervals, y, halfSpan, halfSpan, 0.0, layout.mapHeightMm);
						if (anchor == null) return;
						addEdgeLabel(left, prefix, standard, layout.mapHeightMm - anchor, 0.0, prefix2, size2, SECONDARY_COLOR);
						leftIntervals.add(anchor - halfSpan, anchor + halfSpan);
					});
					crossingsX(line, layout.mapWidthMm).forEach(function (y) {
						if (y < 0.0 || y > layout.mapHeightMm) return;
						var anchor = freePosition(rightIntervals, y, halfSpan, halfSpan, 0.0, layout.mapHeightMm);
						if (anchor == null) return;
						addEdgeLabel(right, prefix, standard, anchor, 0.0, prefix2, size2, SECONDARY_COLOR);
						rightIntervals.add(anchor - halfSpan, anchor + halfSpan);
					});
				}
			});
		}

		out.push('    <!-- grid labels -->\n');
		labels.forEach(function (t) { out.push(t); });
		out.push('    <g transform="translate(' + fmt(leftLabelX) + ' ' + fmt(layout.mapHeightMm)
			+ ') rotate(-90)">');
		left.forEach(function (t) { out.push(t); });
		out.push('</g>\n');
		out.push('    <g transform="translate(' + fmt(rightLabelX) + ' 0) rotate(90)">');
		right.forEach(function (t) { out.push(t); });
		out.push('</g>\n');
	}

	function appendScaleBar(out, geometry, zone2) {
		var layout = geometry.layout;
		var fontSize = layout.bottomMarginMm * 0.6 / 15;
		var barHeight = fontSize / 2;
		out.push('  <g id="scale_bar" transform="translate(' + fmt(layout.leftMarginMm) + ' '
			+ fmt(layout.paperHeightMm - layout.bottomMarginMm) + ')">\n');
		out.push(Svg.metricBarSvg(geometry.scaleDenominator, layout.paperWidthMm,
			layout.mapWidthMm, layout.bottomMarginMm));
		out.push(Svg.imperialBarSvg(geometry.scaleDenominator, layout.paperWidthMm,
			layout.mapWidthMm, layout.bottomMarginMm));

		var unitY = fontSize * 12;
		var centerUtm = geometry.centerUtm;
		var zoneLine = 'WGS84 UTM Zone ' + geometry.zoneLabel;
		out.push(text(zoneLine, 0.0, unitY + fontSize * 1.5, fontSize, 'start'));
		if (zone2 != null) {
			var sep = ' / ';
			out.push(text(sep, zoneLine.length * fontSize * 0.62, unitY + fontSize * 1.5, fontSize, 'start'));
			out.push(text(zone2 + geometry.zoneBand,
				(zoneLine.length + sep.length) * fontSize * 0.62, unitY + fontSize * 1.5,
				fontSize, 'start', SECONDARY_COLOR));
		}
		out.push(text('Parameters: ' + geometry.zoneLabel + ' ' + Math.trunc(centerUtm.easting)
			+ ' ' + Math.trunc(centerUtm.northing) + ' 1:' + geometry.scaleDenominator,
			0.0, unitY + fontSize * 3, fontSize, 'start', GRAY_COLOR));
		out.push(text('Map is provided by OsmAnd Maps &amp; Navigation https://osmand.net/',
			0.0, unitY + fontSize * 4.5, fontSize, 'start', GRAY_COLOR));
		out.push(text('Full data credits: OsmAnd License — github.com/osmandapp/OsmAnd/blob/master/LICENSE',
			0.0, unitY + fontSize * 6, fontSize, 'start', GRAY_COLOR));
		out.push('  </g>\n');
	}

	function appendCompass(out, geometry, raster, zone2) {
		var layout = geometry.layout;
		var compassSize = layout.bottomMarginMm * 0.6;
		var lineLength = compassSize * 0.85;
		var gamma = geometry.convergenceDeg;
		var gammaRad = gamma * Math.PI / 180.0;
		var decl = geometry.declinationDeg;
		var declRad = decl * Math.PI / 180.0;

		var starRadius = (compassSize - lineLength) * 0.2;
		var starTransform = 'translate(0 ' + fmt(compassSize - lineLength) + ') rotate(-90)';
		var labelSize = compassSize / 15;
		var labelMargin = labelSize / 2;
		var angleSize = compassSize / 20;
		var angleMargin = angleSize / 2;

		out.push('  <g id="compass" transform="translate(');
		out.push(fmt(layout.paperWidthMm - layout.rightMarginMm - compassSize * 0.5) + ' ');
		out.push(fmt(layout.paperHeightMm - layout.bottomMarginMm + (layout.bottomMarginMm - compassSize) / 4));
		out.push(')">\n');

		// True north line + label.
		out.push('    <path d="M 0 ' + fmt(compassSize) + ' L 0 ' + fmt(compassSize - lineLength)
			+ '" stroke="#000000" stroke-width="0.2" fill="none"/>\n');
		out.push(text('TN', labelMargin, compassSize - lineLength + labelMargin, labelSize, 'start'));

		// Magnetic north.
		var mnX = lineLength * Math.sin(declRad);
		var mnY = compassSize - lineLength * Math.cos(declRad);
		out.push('    <path d="M 0 ' + fmt(compassSize) + ' L ' + fmt(mnX) + ' ' + fmt(mnY)
			+ '" stroke="#000000" stroke-width="0.1" fill="none"/>\n');
		var mnAnchor = mnX < 0 ? 'end' : 'start';
		var mnTextX = mnX < 0 ? mnX - labelMargin : mnX + labelMargin;
		out.push(text('MN', mnTextX, mnY + labelSize * 1.5, labelSize, mnAnchor));
		var mnAngleAnchor = decl < 0 ? 'end' : 'start';
		var mnAngleX = lineLength * 0.5 * Math.sin(declRad) + (decl < 0 ? -angleMargin : angleMargin);
		out.push(text(fmt2(decl) + '\u00B0', mnAngleX,
			compassSize - lineLength * 0.5 * Math.cos(declRad) - angleMargin, angleSize, mnAngleAnchor));
		out.push('    <path id="tn_mn_arc" d="M 0 ' + fmt(compassSize - lineLength * 0.85)
			+ ' A ' + fmt(lineLength * 0.85) + ' ' + fmt(lineLength * 0.85) + ' 0 0 0 '
			+ fmt(lineLength * 0.85 * Math.sin(declRad)) + ' '
			+ fmt(compassSize - lineLength * 0.85 * Math.cos(declRad))
			+ '" fill="none" stroke="#000000" stroke-width="0.1" stroke-dasharray="0.1 0.8"/>\n');

		// Grid north.
		var gnX = lineLength * 0.75 * Math.sin(gammaRad);
		var gnY = compassSize - lineLength * 0.75 * Math.cos(gammaRad);
		out.push('    <path d="M 0 ' + fmt(compassSize) + ' L ' + fmt(gnX) + ' ' + fmt(gnY)
			+ '" stroke="#000000" stroke-width="0.1" fill="none"/>\n');
		var gnAnchor = gnX < 0 ? 'end' : 'start';
		var gnTextX = gnX < 0 ? gnX - labelMargin : gnX + labelMargin;
		out.push(text('GN', gnTextX, gnY + labelMargin, labelSize, gnAnchor));
		var gnAngleAnchor = gamma < 0 ? 'end' : 'start';
		var gnAngleX = lineLength * 0.375 * Math.sin(gammaRad) + (gamma < 0 ? -angleMargin : angleMargin);
		out.push(text(fmt2(gamma) + '\u00B0', gnAngleX,
			compassSize - lineLength * 0.375 * Math.cos(gammaRad) - angleMargin, angleSize, gnAngleAnchor));
		out.push('    <path id="tn_gn_arc" d="M 0 ' + fmt(compassSize - lineLength * 0.75)
			+ ' A ' + fmt(lineLength * 0.75) + ' ' + fmt(lineLength * 0.75) + ' 0 0 0 '
			+ fmt(gnX) + ' ' + fmt(gnY)
			+ '" fill="none" stroke="#000000" stroke-width="0.1" stroke-dasharray="0.1 0.8"/>\n');

		// Secondary-zone grid north (the relative rotation of the two grids).
		if (zone2 != null) {
			var gamma2 = secondaryConvergenceDeg(geometry, zone2);
			var gamma2Rad = gamma2 * Math.PI / 180.0;
			var gn2X = lineLength * 0.55 * Math.sin(gamma2Rad);
			var gn2Y = compassSize - lineLength * 0.55 * Math.cos(gamma2Rad);
			out.push('    <path d="M 0 ' + fmt(compassSize) + ' L ' + fmt(gn2X) + ' ' + fmt(gn2Y)
				+ '" stroke="' + SECONDARY_COLOR + '" stroke-width="0.1" fill="none"/>\n');
			var gn2Anchor = gn2X < 0 ? 'end' : 'start';
			var gn2AngleX = lineLength * 0.275 * Math.sin(gamma2Rad) + (gamma2 < 0 ? -angleMargin : angleMargin);
			out.push(text(fmt2(gamma2) + '\u00B0', gn2AngleX,
				compassSize - lineLength * 0.275 * Math.cos(gamma2Rad) - angleMargin,
				angleSize, gn2Anchor, SECONDARY_COLOR));
			out.push('    <path id="tn_gn2_arc" d="M 0 ' + fmt(compassSize - lineLength * 0.55)
				+ ' A ' + fmt(lineLength * 0.55) + ' ' + fmt(lineLength * 0.55) + ' 0 0 0 '
				+ fmt(gn2X) + ' ' + fmt(gn2Y)
				+ '" fill="none" stroke="' + SECONDARY_COLOR
				+ '" stroke-width="0.1" stroke-dasharray="0.1 0.8"/>\n');
		}

		// Compass star.
		out.push('    <path d="' + starPath(starRadius) + '" fill="#000000" transform="'
			+ starTransform + '"/>\n');
		out.push('  </g>\n');
	}

	var api = {
		rasterAroundCenter: rasterAroundCenter,
		placement: placement,
		computeGridLines: computeGridLines,
		gridLabelParts: gridLabelParts,
		secondaryZone: secondaryZone,
		secondaryPolylines: secondaryPolylines,
		secondaryConvergenceDeg: secondaryConvergenceDeg,
		starPath: starPath,
		compose: compose
	};

	if (typeof module !== 'undefined' && module.exports) {
		module.exports = api;
	}
	root.TopoPrintSvgComposer = api;
})(typeof window !== 'undefined' ? window : globalThis);
