package net.osmand.plus.measurementtool;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.Rect;
import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.core.android.MapRendererView;
import net.osmand.core.jni.MapMarkerBuilder;
import net.osmand.core.jni.MapMarkersCollection;
import net.osmand.core.jni.QVectorPointI;
import net.osmand.core.jni.TextRasterizer;
import net.osmand.core.jni.VectorLine;
import net.osmand.core.jni.VectorLineBuilder;
import net.osmand.core.jni.VectorLinesCollection;
import net.osmand.data.LatLon;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.settings.enums.DistanceByTapTextSize;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.layers.DistanceByTapLabelFormatter;
import net.osmand.plus.views.layers.MapTextLayer;
import net.osmand.plus.views.layers.base.OsmandMapLayer.DrawSettings;
import net.osmand.plus.views.layers.base.OsmandMapLayer.RenderingLineAttributes;

import java.util.ArrayList;
import java.util.List;

/**
 * Labels on the Plan a route lines to the map center (distance, bearing, elevation difference),
 * shown while Distance by tap is on and formatted from its settings.
 */
class MeasurementLineLabels {

	private static final int LABEL_OFFSET = 20;
	private static final int VERTICAL_OFFSET = 15;

	private final OsmandApplication app;
	private final OsmandMapTileView view;
	private final int baseOrder;
	private final DistanceByTapLabelFormatter formatter;
	private final RenderingLineAttributes fontAttrs = new RenderingLineAttributes("rulerLineFont");

	private VectorLinesCollection linesCollection;
	private MapMarkersCollection markersCollection;
	private List<Pair<LatLon, LatLon>> cachedLines = new ArrayList<>();
	private List<String> cachedTexts = new ArrayList<>();
	private boolean cachedNightMode;

	MeasurementLineLabels(@NonNull OsmandMapTileView view, int baseOrder) {
		this.app = view.getApplication();
		this.view = view;
		this.baseOrder = baseOrder;
		this.formatter = new DistanceByTapLabelFormatter(app, () -> {
			cachedTexts = new ArrayList<>();
			view.refreshMap();
		});
	}

	boolean isEnabled() {
		return app.getSettings().SHOW_DISTANCE_RULER.get();
	}

	void draw(@NonNull Canvas canvas, @NonNull RotatedTileBox tb, @NonNull DrawSettings settings,
	          @Nullable MapRendererView mapRenderer, @NonNull List<Pair<LatLon, LatLon>> lines) {
		if (!isEnabled() || lines.isEmpty()) {
			clear(mapRenderer);
			return;
		}
		List<String> texts = new ArrayList<>();
		for (Pair<LatLon, LatLon> line : lines) {
			texts.add(formatter.getText(mapRenderer, line.first, line.second));
		}
		fontAttrs.updatePaints(app, settings, tb);
		fontAttrs.paint.setStyle(Paint.Style.FILL);
		float textSize = getTextSize();
		fontAttrs.paint.setTextSize(textSize);
		fontAttrs.paint2.setTextSize(textSize);

		if (mapRenderer != null) {
			boolean nightMode = settings.isNightMode();
			if (!lines.equals(cachedLines) || !texts.equals(cachedTexts) || nightMode != cachedNightMode
					|| linesCollection == null) {
				clear(mapRenderer);
				drawOpenGl(mapRenderer, lines, texts, nightMode);
				cachedLines = lines;
				cachedTexts = texts;
				cachedNightMode = nightMode;
			}
		} else {
			canvas.rotate(-tb.getRotate(), tb.getCenterPixelX(), tb.getCenterPixelY());
			for (int i = 0; i < lines.size(); i++) {
				Pair<LatLon, LatLon> line = lines.get(i);
				float x1 = tb.getPixXFromLatLon(line.first.getLatitude(), line.first.getLongitude());
				float y1 = tb.getPixYFromLatLon(line.first.getLatitude(), line.first.getLongitude());
				float x2 = tb.getPixXFromLatLon(line.second.getLatitude(), line.second.getLongitude());
				float y2 = tb.getPixYFromLatLon(line.second.getLatitude(), line.second.getLongitude());
				drawTextOnLine(canvas, x1, y1, x2, y2, texts.get(i));
			}
			canvas.rotate(tb.getRotate(), tb.getCenterPixelX(), tb.getCenterPixelY());
		}
	}

	private float getTextSize() {
		DistanceByTapTextSize textSize = app.getSettings().DISTANCE_BY_TAP_TEXT_SIZE.get();
		return app.getResources().getDimension(textSize.getTextSizeId());
	}

	private void drawTextOnLine(@NonNull Canvas canvas, float x1, float y1, float x2, float y2, @NonNull String text) {
		// text reads left to right whatever the direction of the line
		Path path = new Path();
		if (x1 <= x2) {
			path.moveTo(x1, y1);
			path.lineTo(x2, y2);
		} else {
			path.moveTo(x2, y2);
			path.lineTo(x1, y1);
		}
		PathMeasure pm = new PathMeasure(path, false);
		Rect bounds = new Rect();
		fontAttrs.paint.getTextBounds(text, 0, text.length(), bounds);
		float hOffset = pm.getLength() / 2 - bounds.width() / 2f;
		canvas.drawTextOnPath(text, path, hOffset, -VERTICAL_OFFSET, fontAttrs.paint2);
		canvas.drawTextOnPath(text, path, hOffset, -VERTICAL_OFFSET, fontAttrs.paint);
	}

	private void drawOpenGl(@NonNull MapRendererView mapRenderer, @NonNull List<Pair<LatLon, LatLon>> lines,
	                        @NonNull List<String> texts, boolean nightMode) {
		TextRasterizer.Style style = MapTextLayer.getTextStyle(view.getContext(), nightMode,
				app.getOsmandMap().getMapDensity(), view.getDensity());
		style.setSize(getTextSize());

		markersCollection = new MapMarkersCollection();
		linesCollection = new VectorLinesCollection();
		for (int i = 0; i < lines.size(); i++) {
			Pair<LatLon, LatLon> line = lines.get(i);
			MapMarkerBuilder markerBuilder = new MapMarkerBuilder();
			markerBuilder.setIsHidden(false)
					.setBaseOrder(baseOrder - 1)
					.setCaption(texts.get(i))
					.setCaptionStyle(style)
					.setUpdateAfterCreated(true);
			net.osmand.core.jni.MapMarker marker = markerBuilder.buildAndAddToCollection(markersCollection);
			marker.setOffsetFromLine(LABEL_OFFSET);

			QVectorPointI points31 = new QVectorPointI();
			points31.add(NativeUtilities.getPoint31FromLatLon(line.first));
			points31.add(NativeUtilities.getPoint31FromLatLon(line.second));

			// The visible line is drawn by the layer itself: this one only carries the label, so it is transparent
			VectorLineBuilder lineBuilder = new VectorLineBuilder();
			lineBuilder.setBaseOrder(baseOrder)
					.setIsHidden(false)
					.setLineId(i)
					.setLineWidth(1)
					.setPoints(points31)
					.setEndCapStyle(VectorLine.EndCapStyle.BUTT.swigValue())
					.setFillColor(NativeUtilities.createFColorARGB(0));
			lineBuilder.attachMarker(marker);
			lineBuilder.buildAndAddToCollection(linesCollection);
		}
		mapRenderer.addSymbolsProvider(markersCollection);
		mapRenderer.addSymbolsProvider(linesCollection);
	}

	void clear(@Nullable MapRendererView mapRenderer) {
		if (mapRenderer != null) {
			if (linesCollection != null) {
				mapRenderer.removeSymbolsProvider(linesCollection);
			}
			if (markersCollection != null) {
				mapRenderer.removeSymbolsProvider(markersCollection);
			}
		}
		linesCollection = null;
		markersCollection = null;
		cachedLines = new ArrayList<>();
		cachedTexts = new ArrayList<>();
	}
}
