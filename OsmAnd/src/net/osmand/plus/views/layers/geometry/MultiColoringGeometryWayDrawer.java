package net.osmand.plus.views.layers.geometry;

import android.content.Context;
import android.graphics.*;
import android.util.Pair;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.core.jni.QListFColorARGB;
import net.osmand.core.jni.SingleSkImage;
import net.osmand.core.jni.VectorLinesCollection;
import net.osmand.plus.render.OsmandDashPathEffect;
import net.osmand.plus.track.Gpx3DVisualizationType;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.views.layers.MapTileLayer;
import net.osmand.shared.ColorPalette;
import net.osmand.shared.routing.ColoringType;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.List;

public class MultiColoringGeometryWayDrawer<T extends MultiColoringGeometryWayContext>
		extends GeometryWayDrawer<T> {

	private static final int BORDER_TYPE_ZOOM_THRESHOLD = MapTileLayer.DEFAULT_MAX_ZOOM + MapTileLayer.OVERZOOM_IN;
	private static final boolean DRAW_BORDER = true;

	@NonNull
	protected ColoringType coloringType;

	public MultiColoringGeometryWayDrawer(T context) {
		super(context);
		coloringType = context.getDefaultColoringType();
	}

	public void setColoringType(@NonNull ColoringType coloringType) {
		this.coloringType = coloringType;
	}

	@Override
	protected void drawFullBorder(@NonNull Canvas canvas, int zoom, @NonNull List<DrawPathData> pathsData) {
		if (DRAW_BORDER && zoom < BORDER_TYPE_ZOOM_THRESHOLD) {
			Path fullPath = new Path();
			for (DrawPathData data : pathsData) {
				if (data.style != null && data.style.color != 0 && requireDrawingBorder(data.style, true)) {
					fullPath.addPath(data.path);
				}
			}
			if (!fullPath.isEmpty()) {
				canvas.drawPath(fullPath, getContext().getBorderPaint());
			}
		}
	}

	@Override
	public void drawPath(@NonNull VectorLinesCollection collection, int baseOrder,
	                     boolean shouldDrawArrows, @NonNull List<DrawPathData31> pathsData) {
		if (coloringType.isDefault() || coloringType.isCustomColor() || coloringType.isTrackSolid() || coloringType.isRouteInfoAttribute()) {
			super.drawPath(collection, baseOrder, shouldDrawArrows, pathsData);
		} else if (coloringType.isGradient()) {
			drawGradient(collection, baseOrder, shouldDrawArrows, pathsData);
		}
	}

	protected void drawGradient(@NonNull VectorLinesCollection collection, int baseOrder,
	                            boolean shouldDrawArrows, @NonNull List<DrawPathData31> pathsData) {
		GeometryWayStyle<?> prevStyle = null;
		List<DrawPathData31> dataArr = new ArrayList<>();
		int lineId = LINE_ID;
		for (DrawPathData31 data : pathsData) {
			if (!dataArr.isEmpty() && prevStyle != null && data.style == null) {
				drawVectorLine(collection, lineId++, baseOrder--, shouldDrawArrows, true, prevStyle, dataArr);
				dataArr.clear();
			}
			prevStyle = data.style;
			data.lineId = lineId;
			dataArr.add(data);
		}
		if (!dataArr.isEmpty() && prevStyle != null) {
			drawVectorLine(collection, lineId, baseOrder, shouldDrawArrows, true, prevStyle, dataArr);
		}
	}

	@Override
	protected void drawVectorLine(@NonNull VectorLinesCollection collection,
	                              int lineId, int baseOrder, boolean shouldDrawArrows, boolean approximationEnabled,
	                              @NonNull GeometryWayStyle<?> style,
	                              @NonNull List<DrawPathData31> pathsData) {
		Paint borderPaint = getContext().getBorderPaint();
		boolean drawBorder = DRAW_BORDER && requireDrawingBorder(style, false);
		int borderColor = drawBorder ? borderPaint.getColor() : 0;
		float borderWidth = drawBorder ? borderPaint.getStrokeWidth() : 0;

		Bitmap pointBitmap = getArrowBitmap(style, false);
		Bitmap specialPointBitmap = getArrowBitmap(style, true);

		if (pointBitmap == null) {
			pointBitmap = style.getPointBitmap();
		}

		float bitmapStep;
		float specialBitmapStep;
		if (style instanceof GeometrySolidWayStyle<?> solidWayStyle) {
			bitmapStep = (float) solidWayStyle.getRegularPointStepPx();
			specialBitmapStep = (float) solidWayStyle.getSpecialPointStepPx();
		} else {
			bitmapStep = (float) style.getPointStepPx(1);
			specialBitmapStep = (float) style.getPointStepPx(1);
		}

		Pair<QListFColorARGB, QListFColorARGB> mappings = getColorizationMappings(pathsData);

		buildVectorLine(collection, baseOrder, lineId,
				style.getColor(0), style.getWidth(0), borderColor, borderWidth, style.getDashPattern(),
				approximationEnabled, shouldDrawArrows, pointBitmap, specialPointBitmap, bitmapStep,
				specialBitmapStep, true, mappings.first, mappings.second,
				style.getColorizationScheme(), pathsData);
	}

	@NonNull
	protected Pair<QListFColorARGB, QListFColorARGB> getColorizationMappings(@NonNull List<DrawPathData31> pathsData) {
		QListFColorARGB mapping = getColorizationMapping(pathsData, coloringType, false);
		return new Pair<>(mapping, null);
	}

	@NonNull
	protected QListFColorARGB getColorizationMapping(@NonNull List<DrawPathData31> pathsData, @NonNull ColoringType type, boolean outline) {
		QListFColorARGB colors = new QListFColorARGB();
		if (!pathsData.isEmpty() && !type.isSolidSingleColor()) {
			int lastColor = 0;
			for (DrawPathData31 data : pathsData) {
				int color = 0;
				GeometryWayStyle<?> style = data.style;
				if (style != null) {
					if (style instanceof GeometryGradient3DWayStyle<?> wayStyle) {
						color = outline ? wayStyle.currOutlineColor : wayStyle.currColor;
						lastColor = outline ? wayStyle.nextOutlineColor : wayStyle.nextColor;
					} else if (style instanceof GeometryGradientWayStyle<?> wayStyle) {
						color = wayStyle.currColor;
						lastColor = wayStyle.nextColor;
					} else {
						color = style.getColor() == null ? 0 : style.getColor();
						lastColor = color;
					}
				}
				for (int i = 0; i < data.tx.length - 1; i++) {
					colors.add(NativeUtilities.createFColorARGB(color));
				}
				colors.add(NativeUtilities.createFColorARGB(lastColor));
			}
		}
		return colors;
	}

	@Override
	public void drawPath(Canvas canvas, DrawPathData pathData) {
		Paint strokePaint = getContext().getCustomPaint();
		if (coloringType.isCustomColor() || coloringType.isTrackSolid() || coloringType.isRouteInfoAttribute()) {
			drawCustomSolid(canvas, pathData);
		} else if (coloringType.isDefault()) {
			super.drawPath(canvas, pathData);
		} else if (coloringType.isGradient()) {
			GeometryGradientWayStyle<?> style = (GeometryGradientWayStyle<?>) pathData.style;
			LinearGradient gradient = new LinearGradient(pathData.start.x, pathData.start.y,
					pathData.end.x, pathData.end.y, style.currColor, style.nextColor, Shader.TileMode.CLAMP);
			strokePaint.setShader(gradient);
			strokePaint.setStrokeWidth(style.width);
			strokePaint.setAlpha(0xFF);
			applyDashPattern(strokePaint, style.getDashPattern());
			canvas.drawPath(pathData.path, strokePaint);
		}
	}

	protected void drawCustomSolid(Canvas canvas, DrawPathData pathData) {
		Paint paint = getContext().getCustomPaint();
		paint.setColor(pathData.style.color);
		paint.setStrokeWidth(pathData.style.width);
		applyDashPattern(paint, pathData.style.getDashPattern());
		canvas.drawPath(pathData.path, paint);
	}

	private void applyDashPattern(@NonNull Paint paint, @Nullable float[] dashPattern) {
		paint.setPathEffect(dashPattern != null ? new OsmandDashPathEffect(dashPattern, 0) : null);
	}

	@Override
	protected void drawSegmentBorder(@NonNull Canvas canvas, int zoom, @NonNull DrawPathData pathData) {
		if (DRAW_BORDER && zoom >= BORDER_TYPE_ZOOM_THRESHOLD && requireDrawingBorder(pathData.style, true)) {
			if (pathData.style.color != 0) {
				canvas.drawPath(pathData.path, getContext().getBorderPaint());
			}
		}
	}

	/**
	 * @param opaqueOnly a canvas draws the border under the line, so it would show through a translucent one;
	 *                   OpenGL draws the outline only outside the line
	 */
	private boolean requireDrawingBorder(@NonNull GeometryWayStyle<?> style, boolean opaqueOnly) {
		if (coloringType.isGradient() || coloringType.isRouteInfoAttribute()) {
			return true;
		}
		// A single-colour line gets the border when it is visible, solid and flat: a 3D line uses its outline for the wall
		Integer color = style.getColor();
		int alpha = color != null ? Color.alpha(color) : 0;
		return coloringType.isSolidSingleColor() && alpha > 0 && (!opaqueOnly || alpha == 0xFF)
				&& style.hasPathLine() && style.getDashPattern() == null
				&& style.trackVisualizationType == Gpx3DVisualizationType.NONE;
	}

	@Override
	protected PathPoint getArrowPathPoint(float iconX, float iconY, GeometryWayStyle<?> style, double angle, double percent) {
		boolean useSpecialArrow = style instanceof GeometrySolidWayStyle && ((GeometrySolidWayStyle<?>) style).useSpecialArrow();
		return new ArrowPathPoint(iconX, iconY, angle, style, percent, useSpecialArrow);
	}

	// A track of many segments draws a vector line per segment, mostly with the same colors: the arrow icon is drawn
	// again only when the colors or the sizes it is drawn with change
	@Nullable
	private Bitmap getArrowBitmap(@NonNull GeometryWayStyle<?> style, boolean useSpecialArrow) {
		ArrowPathPoint pathPoint = new ArrowPathPoint(0, 0, 0, style, 0, useSpecialArrow);
		pathPoint.scaled = false;
		if (!(style instanceof GeometrySolidWayStyle<?> solidStyle)) {
			return pathPoint.drawBitmap(getContext());
		}
		boolean visible = pathPoint.shouldDrawArrow();
		int arrowColor = solidStyle.getPointColor();
		int circleColor = useSpecialArrow ? pathPoint.getCircleColor(solidStyle) : 0;
		// the circle radii are dp at the style's creation, the other dp sizes are taken now: both with the car scale
		float outerRadius = useSpecialArrow ? solidStyle.getOuterCircleRadius() : 0;
		float innerRadius = useSpecialArrow ? solidStyle.getInnerCircleRadius() : 0;
		float carScale = getContext().getApp().getOsmandMap().getCarDensityScaleCoef();
		MultiColoringGeometryWayContext.ArrowIcon icon = getContext().getArrowIcon(useSpecialArrow);
		if (icon.bitmap == null || icon.visible != visible || icon.arrowColor != arrowColor
				|| icon.circleColor != circleColor || icon.outerRadius != outerRadius
				|| icon.innerRadius != innerRadius || icon.carScale != carScale) {
			icon.bitmap = pathPoint.drawBitmap(getContext());
			icon.pixels = null;
			icon.visible = visible;
			icon.arrowColor = arrowColor;
			icon.circleColor = circleColor;
			icon.outerRadius = outerRadius;
			icon.innerRadius = innerRadius;
			icon.carScale = carScale;
		}
		return icon.bitmap;
	}

	// a SingleSkImage gives its image away when it is copied, so it is not shared (as in IconPixelsCache): every line
	// gets its own, made from the pixels copied once per arrow icon
	@NonNull
	@Override
	protected SingleSkImage createPathIcon(@NonNull Bitmap bitmap) {
		MultiColoringGeometryWayContext.ArrowIcon icon = getContext().getArrowIcon(false);
		if (icon.bitmap != bitmap) {
			icon = getContext().getArrowIcon(true);
		}
		if (icon.bitmap != bitmap) {
			return super.createPathIcon(bitmap);
		}
		if (icon.pixels == null) {
			icon.pixels = AndroidUtils.getByteArrayFromBitmap(bitmap);
		}
		return NativeUtilities.createSkImage(bitmap.getWidth(), bitmap.getHeight(), icon.pixels);
	}

	private static class ArrowPathPoint extends PathPoint {

		private final double percent;
		private final boolean useSpecialArrow;

		ArrowPathPoint(float x, float y, double angle, GeometryWayStyle<?> style, double percent, boolean useSpecialArrow) {
			super(x, y, angle, style);
			this.percent = percent;
			this.useSpecialArrow = useSpecialArrow;
		}

		@Nullable
		@Override
		protected int[] getPointBitmapSize() {
			Bitmap bitmap = getPointBitmap();
			if (bitmap != null && style instanceof GeometrySolidWayStyle<?> arrowsWayStyle) {
				Context ctx = style.getCtx();
				if (useSpecialArrow) {
					int bitmapSize = (int) (arrowsWayStyle.getOuterCircleRadius() * 2 + AndroidUtils.dpToPxAuto(ctx, 2));
					return new int[] {bitmapSize, bitmapSize};
				} else {
					float scaleCoef = 1f;
					float styleWidth = arrowsWayStyle.getWidth(0);
					if (styleWidth > 0 && scaled) {
						scaleCoef = (styleWidth / 2f) / bitmap.getWidth();
					}
					return new int[] {(int) (bitmap.getWidth() * scaleCoef), bitmap.getHeight()};
				}
			}
			return null;
		}

		// getArrowBitmap caches the icons drawn here by their inputs: a new input here must go into its key
		@Override
		protected void draw(@NonNull Canvas canvas, @NonNull GeometryWayContext context) {
			if (style instanceof GeometrySolidWayStyle<?> arrowsWayStyle && shouldDrawArrow()) {
				Bitmap bitmap = getPointBitmap();
				if (bitmap == null) {
					return;
				}
				Context ctx = style.getCtx();

				float newWidth;
				if (useSpecialArrow) {
					newWidth = AndroidUtils.dpToPxAuto(ctx, 12);
				} else {
					newWidth = scaled ? arrowsWayStyle.getWidth(0) / 2f : bitmap.getWidth();
				}

				float scale = newWidth / bitmap.getWidth();
				float paintW2 = newWidth / 2f;
				float paintH2 = bitmap.getHeight() * scale / 2f;

				Matrix matrix = getMatrix();
				matrix.reset();
				matrix.postScale(scale, scale);
				matrix.postRotate((float) angle, paintW2, paintH2);
				matrix.postTranslate(x - paintW2, y - paintH2);

				if (useSpecialArrow) {
					drawCircle(canvas, arrowsWayStyle);
				}

				Paint paint = context.getPaintIconCustom();
				int arrowColor = arrowsWayStyle.getPointColor();
				paint.setColorFilter(new PorterDuffColorFilter(arrowColor, PorterDuff.Mode.SRC_IN));
				canvas.drawBitmap(bitmap, matrix, paint);
			} else if (style instanceof GeometryWalkWayStyle walkWayStyle && shouldDrawArrow()) {
				Bitmap bitmap = walkWayStyle.getPointBitmap();
				if (bitmap == null) {
					return;
				}
				float paintW2 = bitmap.getWidth() / 2f;
				float paintH2 = bitmap.getHeight() / 2f;
				Matrix matrix = getMatrix();
				matrix.reset();
				matrix.postRotate((float) angle, paintW2, paintH2);
				matrix.postTranslate(x - paintW2, y - paintH2);
				if (style.hasPaintedPointBitmap()) {
					Paint paint = context.getPaintIconCustom();
					paint.setColorFilter(null);
					canvas.drawBitmap(bitmap, matrix, paint);
				} else {
					canvas.drawBitmap(bitmap, matrix, context.getPaintIcon());
				}
			}
		}

		private void drawCircle(Canvas canvas, GeometrySolidWayStyle<?> style) {
			Paint paint = style.getContext().getCirclePaint();
			paint.setColor(GeometrySolidWayStyle.OUTER_CIRCLE_COLOR);
			canvas.drawCircle(x, y, style.getOuterCircleRadius(), paint);
			paint.setColor(getCircleColor(style));
			canvas.drawCircle(x, y, style.getInnerCircleRadius(), paint);
		}

		private int getCircleColor(@NonNull GeometrySolidWayStyle<?> style) {
			if (style instanceof GeometryGradientWayStyle<?> gradientStyle) {
				return ColorPalette.Companion.getIntermediateColor(gradientStyle.currColor, gradientStyle.nextColor, percent);
			}
			return style.getColor(0);
		}

		protected boolean shouldDrawArrow() {
			return !Algorithms.objectEquals(style.color, Color.TRANSPARENT);
		}

		@Nullable
		@Override
		protected Bitmap getPointBitmap() {
			MultiColoringGeometryWayContext context = (MultiColoringGeometryWayContext) style.getContext();
			return useSpecialArrow ? context.getSpecialArrowBitmap() : context.getArrowBitmap();
		}
	}
}