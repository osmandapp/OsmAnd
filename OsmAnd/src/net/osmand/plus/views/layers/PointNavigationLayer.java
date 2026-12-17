package net.osmand.plus.views.layers;

import static net.osmand.plus.settings.backend.OsmAndAppCustomizationFields.ROUTE_INTERMEDIATE_POINT;
import static net.osmand.plus.settings.backend.OsmAndAppCustomizationFields.ROUTE_START_POINT;
import static net.osmand.plus.settings.backend.OsmAndAppCustomizationFields.ROUTE_TARGET_POINT;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Paint.Align;
import android.graphics.PointF;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.core.android.MapRendererView;
import net.osmand.core.jni.MapMarker;
import net.osmand.core.jni.MapMarkerBuilder;
import net.osmand.core.jni.MapMarkersCollection;
import net.osmand.core.jni.PointI;
import net.osmand.core.jni.QListMapMarker;
import net.osmand.core.jni.TextRasterizer;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.data.RotatedTileBox;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.base.containers.ShiftedBitmap;
import net.osmand.plus.helpers.TargetPoint;
import net.osmand.plus.helpers.TargetPointsHelper;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.NativeUtilities;
import net.osmand.plus.views.OsmandMapTileView;
import net.osmand.plus.views.layers.ContextMenuLayer.IContextMenuProvider;
import net.osmand.plus.views.layers.ContextMenuLayer.IMoveObjectProvider;
import net.osmand.plus.views.layers.base.OsmandMapLayer;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;

import java.util.List;

public class PointNavigationLayer extends OsmandMapLayer implements
		IContextMenuProvider, IMoveObjectProvider {

	private static final Log LOG = PlatformUtil.getLog(PointNavigationLayer.class);

	private static final float CAPTION_TEXT_SIZE = 18f;

	private final TargetPointsHelper targetPoints;

	private boolean carView;
	private float textScale = 1f;
	private double pointSizePx;

	private Bitmap mStartPoint;
	private Bitmap mTargetPoint;
	private Bitmap mIntermediatePoint;

	private Paint mBitmapPaint;
	private Paint mTextPaint;

	private ContextMenuLayer contextMenuLayer;

	//OpenGL
	private float renderedCaptionSize;
	private List<TargetPoint> renderedPoints;
	private int outlineColor;
	private boolean nightMode;

	public PointNavigationLayer(@NonNull Context context) {
		super(context);
		targetPoints = getApplication().getTargetPointsHelper();
	}

	private void initUI() {
		mBitmapPaint = new Paint();
		mBitmapPaint.setDither(true);
		mBitmapPaint.setAntiAlias(true);
		mBitmapPaint.setFilterBitmap(true);

		mTextPaint = new Paint();
		mTextPaint.setTextAlign(Align.CENTER);
		mTextPaint.setAntiAlias(true);

		updateTextSize();
		updateBitmaps(true);
	}

	@Override
	public void initLayer(@NonNull OsmandMapTileView view) {
		super.initLayer(view);

		initUI();
		outlineColor = getColor(R.color.osmand_orange);
		contextMenuLayer = view.getLayerByClass(ContextMenuLayer.class);
	}

	@Override
	protected void updateResources() {
		super.updateResources();
		updateBitmaps(true);
	}

	@Override
	public void onDraw(Canvas canvas, RotatedTileBox tb, DrawSettings nightMode) {
		if (tb.getZoom() < 3) {
			clearMapMarkersCollections();
			return;
		}
		updateBitmaps(false);
		if (getMapView().hasMapRenderer()) {
			Object movableObject = contextMenuLayer.getMoveableObject();
			if (movableObject instanceof TargetPoint targetPoint) {
				setMovableObject(targetPoint.getLatitude(), targetPoint.getLongitude());
			}
			if (this.movableObject != null && !contextMenuLayer.isInChangeMarkerPositionMode()) {
				cancelMovableObject();
			}
			return;
		}
		TargetPoint pointToStart = targetPoints.getPointToStart();
		if (pointToStart != null) {
			if (isLocationVisible(tb, pointToStart)) {
				drawStartPoint(canvas, tb, pointToStart);
			}
		}
		int index = 0;
		for (TargetPoint ip : targetPoints.getIntermediatePoints()) {
			index++;
			if (isLocationVisible(tb, ip)) {
				drawIntermediatePoint(canvas, tb, ip, index);
			}
		}
		TargetPoint pointToNavigate = targetPoints.getPointToNavigate();
		if (isLocationVisible(tb, pointToNavigate)) {
			drawPointToNavigate(canvas, tb, pointToNavigate);
		}
	}

	@Override
	public void onPrepareBufferImage(Canvas canvas, RotatedTileBox tileBox, DrawSettings settings) {
		super.onPrepareBufferImage(canvas, tileBox, settings);
		MapRendererView mapRenderer = getMapView().getMapRenderer();
		if (mapRenderer != null) {
			//OpenGL
			if (nightMode != settings.isNightMode() || mapActivityInvalidated || textSizeChanged()) {
				renderedCaptionSize = 0;
				clearMapMarkersCollections();
				nightMode = settings.isNightMode();
			}
			List<TargetPoint> allPoints = targetPoints.getAllPoints();
			List<TargetPoint> renderedPoints = this.renderedPoints;
			if (renderedPoints != null) {
				if (allPoints.isEmpty() || renderedPoints.size() != allPoints.size()) {
					clearMapMarkersCollections();
				} else {
					for (int i = 0; i < allPoints.size(); i++) {
						TargetPoint r = renderedPoints.get(i);
						TargetPoint a = allPoints.get(i);
						if (!a.equals(r)) {
							clearMapMarkersCollections();
							break;
						}
					}
				}
			}
			MapMarkersCollection markersCollection = this.mapMarkersCollection;
			if (markersCollection == null && !allPoints.isEmpty()) {
				markersCollection = new MapMarkersCollection();
				addScaledTargetPoints(markersCollection, nightMode, 1f);
				renderedCaptionSize = mTextPaint.getTextSize();
				mapRenderer.addSymbolsProvider(markersCollection);
				this.mapMarkersCollection = markersCollection;
			}
			OsmandApplication app = getApplication();
			Integer customColor = app.getAppCustomization().getHighlight3dObjectsColor();
			int color = customColor != null ? customColor : outlineColor;

			for (int i = 0; i < allPoints.size(); i++) {
				TargetPoint point = allPoints.get(i);
				LatLon latLon = point.getLatLon();
				if (!hasHighlight3dObjectColor(latLon)) {
					add3DObjectColor(latLon, color);
				}
			}
			this.renderedPoints = allPoints;
		}
		mapActivityInvalidated = false;
	}

	private void updateBitmaps(boolean forceUpdate) {
		OsmandApplication app = getApplication();
		float textScale = getTextScale();
		boolean carView = app.getOsmandMap().getMapView().isCarView();
		boolean carViewChanged = this.carView != carView;
		if (this.textScale != textScale || carViewChanged || forceUpdate) {
			this.textScale = textScale;
			this.carView = carView;
			recreateBitmaps();
			pointSizePx = Math.sqrt(mTargetPoint.getWidth() * mTargetPoint.getWidth()
					+ mTargetPoint.getHeight() * mTargetPoint.getHeight());
			updateTextSize();
		}
	}

	private void updateTextSize() {
		float density = view.getDensity();
		float textSize = CAPTION_TEXT_SIZE * textScale * density;
		mTextPaint.setTextSize(textSize);
	}

	private boolean textSizeChanged() {
		return mTextPaint != null && renderedCaptionSize != 0 && mTextPaint.getTextSize() != renderedCaptionSize;
	}

	private void recreateBitmaps() {
		mStartPoint = getScaledBitmap(ROUTE_START_POINT);
		mTargetPoint = getScaledBitmap(ROUTE_TARGET_POINT);
		mIntermediatePoint = getScaledBitmap(ROUTE_INTERMEDIATE_POINT);
		clearMapMarkersCollections();
	}

	@Nullable
	@Override
	protected Bitmap getScaledBitmap(int drawableId) {
		return getScaledBitmap(drawableId, textScale);
	}

	public boolean isLocationVisible(RotatedTileBox tb, TargetPoint p) {
		if (contextMenuLayer.getMoveableObject() != null
				&& p == contextMenuLayer.getMoveableObject()) {
			return true;
		} else if (p == null || tb == null) {
			return false;
		}
		double tx = tb.getPixXFromLatLon(p.getLatitude(), p.getLongitude());
		double ty = tb.getPixYFromLatLon(p.getLatitude(), p.getLongitude());
		return tx >= -pointSizePx && tx <= tb.getPixWidth() + pointSizePx && ty >= -pointSizePx && ty <= tb.getPixHeight() + pointSizePx;
	}

	@Override
	public boolean drawInScreenPixels() {
		return false;
	}

	@Override
	public void collectObjectsFromPoint(@NonNull MapSelectionResult result, @NonNull MapSelectionRules rules) {
		PointF point = result.getPoint();
		RotatedTileBox tileBox = result.getTileBox();
		if (tileBox.getZoom() >= 3 && !rules.isOnlyTouchableObjects()) {
			TargetPointsHelper tg = getApplication().getTargetPointsHelper();
			List<TargetPoint> intermediatePoints = tg.getAllPoints();
			int r = tileBox.getDefaultRadiusPoi();
			for (int i = 0; i < intermediatePoints.size(); i++) {
				TargetPoint tp = intermediatePoints.get(i);
				LatLon latLon = tp.getLatLon();
				if (latLon != null) {
					int ex = (int) point.x;
					int ey = (int) point.y;
					PointF pixel = NativeUtilities.getElevatedPixelFromLatLon(getMapRenderer(), tileBox, latLon);
					if (calculateBelongs(ex, ey, (int) pixel.x, (int) pixel.y, r)) {
						result.collect(tp, this);
					}
				}
			}
		}
	}

	private boolean calculateBelongs(int ex, int ey, int objx, int objy, int radius) {
		return Math.abs(objx - ex) <= radius && (ey - objy) <= radius && (objy - ey) <= 2.5 * radius;
	}

	@Override
	public LatLon getObjectLocation(Object o) {
		if (o instanceof TargetPoint) {
			return ((TargetPoint) o).getLatLon();
		}
		return null;
	}

	@Override
	public PointDescription getObjectName(Object o) {
		if (o instanceof TargetPoint) {
			return ((TargetPoint) o).getPointDescription(getContext());
		}
		return null;
	}

	@Override
	public boolean isObjectMovable(Object o) {
		if (o instanceof TargetPoint) {
			TargetPointsHelper targetPointsHelper = getApplication().getTargetPointsHelper();
			return targetPointsHelper.getAllPoints().contains(o);
		}
		return false;
	}

	@Override
	public Object getMoveableObjectIcon(@NonNull Object o) {
		if (o instanceof TargetPoint targetPoint) {
			if (Algorithms.objectEquals(targetPoints.getPointToStart(), targetPoint)) {
				return getStartPointIcon();
			} else if (Algorithms.objectEquals(targetPoints.getPointToNavigate(), targetPoint)) {
				return getPointToNavigateIcon();
			} else if (targetPoints.getIntermediatePoints().contains(targetPoint)) {
				return getIntermediatePointIcon();
			}
		}
		return null;
	}

	@Nullable
	@Override
	public String getMoveableObjectLabel(@NonNull Object o) {
		if (o instanceof TargetPoint targetPoint) {
			int index = targetPoints.getIntermediatePoints().indexOf(targetPoint);
			if (index >= 0) {
				return String.valueOf(++index);
			}
		}
		return null;
	}

	@Override
	public void applyNewObjectPosition(@NonNull Object o, @NonNull LatLon position,
	                                   @Nullable ContextMenuLayer.ApplyMovedObjectCallback callback) {
		boolean result = false;
		TargetPoint newTargetPoint = null;
		if (o instanceof TargetPoint oldPoint) {
			TargetPointsHelper targetPointsHelper = getApplication().getTargetPointsHelper();
			if (oldPoint.start) {
				targetPointsHelper.setStartPoint(position, true, null);
				newTargetPoint = targetPointsHelper.getPointToStart();
			} else if (oldPoint == targetPointsHelper.getPointToNavigate()) {
				targetPointsHelper.navigateToPoint(position, true, -1, null);
				newTargetPoint = targetPointsHelper.getPointToNavigate();
			} else if (oldPoint.intermediate) {
				List<TargetPoint> points = targetPointsHelper.getIntermediatePointsWithTarget();
				int i = points.indexOf(oldPoint);
				if (i != -1) {
					newTargetPoint = new TargetPoint(position,
							new PointDescription(PointDescription.POINT_TYPE_LOCATION, ""));
					points.set(i, newTargetPoint);
					targetPointsHelper.reorderAllTargetPoints(points, true);
				}

			}
			LatLon latLon = oldPoint.getLatLon();
			if (hasHighlight3dObjectColor(latLon)) {
				remove3DObjectColor(latLon);
			}
			result = true;
		}
		if (callback != null) {
			callback.onApplyMovedObject(result, newTargetPoint == null ? o : newTargetPoint);
		}
		applyMovableObject(position);
	}

	/**
	 * OpenGL. Adds the flags of the start, the numbered intermediate points and the destination to the
	 * {@code collection} of a map on another screen, whose icons and captions are {@code scale} times as large as
	 * on the phone.
	 */
	public void addTargetPoints(@NonNull MapMarkersCollection collection, boolean nightMode, float scale) {
		addScaledTargetPoints(collection, nightMode, getOtherMapScale(scale));
	}

	/**
	 * How much the flags of this layer are scaled for a map on another screen: they are also scaled by the car
	 * screen's density while this map is shown in the car, the other map takes the text scale only.
	 */
	private float getOtherMapScale(float scale) {
		return scale * getOriginalTextScale() / textScale;
	}

	private void addScaledTargetPoints(@NonNull MapMarkersCollection collection, boolean nightMode, float scale) {
		TargetPoint pointToStart = targetPoints.getPointToStart();
		if (pointToStart != null) {
			addTargetPoint(collection, scaleIcon(mStartPoint, scale), pointToStart, null, null);
		}
		List<TargetPoint> intermediatePoints = targetPoints.getIntermediatePoints();
		if (!intermediatePoints.isEmpty()) {
			Bitmap icon = scaleIcon(mIntermediatePoint, scale);
			TextRasterizer.Style captionStyle = createCaptionStyle(nightMode, scale);
			for (int i = 0; i < intermediatePoints.size(); i++) {
				addTargetPoint(collection, icon, intermediatePoints.get(i), String.valueOf(i + 1), captionStyle);
			}
		}
		TargetPoint pointToNavigate = targetPoints.getPointToNavigate();
		if (pointToNavigate != null) {
			addTargetPoint(collection, scaleIcon(mTargetPoint, scale), pointToNavigate, null, null);
		}
	}

	@NonNull
	private Bitmap scaleIcon(@NonNull Bitmap icon, float scale) {
		if (scale == 1f) {
			return icon;
		}
		return AndroidUtils.scaleBitmap(icon, (int) (icon.getWidth() * scale), (int) (icon.getHeight() * scale), true);
	}

	private void addTargetPoint(@NonNull MapMarkersCollection collection, @NonNull Bitmap icon,
	                            @NonNull TargetPoint point, @Nullable String caption,
	                            @Nullable TextRasterizer.Style captionStyle) {
		MapMarkerBuilder mapMarkerBuilder = new MapMarkerBuilder();
		mapMarkerBuilder
				.setPosition(NativeUtilities.getPoint31FromLatLon(point.getLatitude(), point.getLongitude()))
				.setIsHidden(false)
				.setBaseOrder(getPointsOrder())
				.setPinIcon(NativeUtilities.createSkImageFromBitmap(icon))
				.setPinIconVerticalAlignment(MapMarker.PinIconVerticalAlignment.Top)
				.setPinIconHorisontalAlignment(MapMarker.PinIconHorisontalAlignment.Right);

		if (caption != null && captionStyle != null) {
			mapMarkerBuilder
					.setCaptionStyle(captionStyle)
					.setCaptionTopSpace(-icon.getHeight() * 0.7 - captionStyle.getSize() / 2)
					.setCaption(caption);
		}
		mapMarkerBuilder.buildAndAddToCollection(collection);
	}

	@NonNull
	private TextRasterizer.Style createCaptionStyle(boolean nightMode, float scale) {
		int captionColor = getContext().getResources().getColor(
				nightMode ? R.color.widgettext_night : R.color.widgettext_day, null);
		TextRasterizer.Style captionStyle = new TextRasterizer.Style();
		captionStyle.setSize(mTextPaint.getTextSize() * scale);
		captionStyle.setWrapWidth(20);
		captionStyle.setMaxLines(3);
		captionStyle.setBold(false);
		captionStyle.setItalic(false);
		captionStyle.setColor(NativeUtilities.createColorARGB(captionColor));
		return captionStyle;
	}

	private void drawStartPoint(@NonNull Canvas canvas, @NonNull RotatedTileBox tb,
	                            @NonNull TargetPoint pointToStart) {
		drawPointImpl(canvas, tb, pointToStart, getStartPointIcon(), null);
	}

	private void drawIntermediatePoint(@NonNull Canvas canvas, @NonNull RotatedTileBox tb,
	                                   @NonNull TargetPoint ip, int index) {
		drawPointImpl(canvas, tb, ip, getIntermediatePointIcon(), index + "");
	}

	private void drawPointToNavigate(@NonNull Canvas canvas, @NonNull RotatedTileBox tb,
	                                 @NonNull TargetPoint pointToNavigate) {
		drawPointImpl(canvas, tb, pointToNavigate, getPointToNavigateIcon(), null);
	}

	@NonNull
	public ShiftedBitmap getStartPointIcon() {
		return getShiftedBitmap(mStartPoint);
	}

	@NonNull
	public ShiftedBitmap getIntermediatePointIcon() {
		return getShiftedBitmap(mIntermediatePoint);
	}

	@NonNull
	public ShiftedBitmap getPointToNavigateIcon() {
		return getShiftedBitmap(mTargetPoint);
	}

	@NonNull
	private ShiftedBitmap getShiftedBitmap(@NonNull Bitmap bitmap) {
		return new ShiftedBitmap(bitmap, bitmap.getWidth() / 6f, bitmap.getHeight());
	}

	/**
	 * The flags and the caption paint for a map on another screen that has no OpenGL renderer, {@code scale}
	 * times as large as on the phone.
	 */
	public record TargetPointIcons(@NonNull ShiftedBitmap start, @NonNull ShiftedBitmap intermediate,
	                               @NonNull ShiftedBitmap target, @NonNull Paint textPaint) {
	}

	@NonNull
	public TargetPointIcons createTargetPointIcons(float scale) {
		float layerScale = getOtherMapScale(scale);
		Paint textPaint = new Paint(mTextPaint);
		textPaint.setTextSize(mTextPaint.getTextSize() * layerScale);
		return new TargetPointIcons(getShiftedBitmap(scaleIcon(mStartPoint, layerScale)),
				getShiftedBitmap(scaleIcon(mIntermediatePoint, layerScale)),
				getShiftedBitmap(scaleIcon(mTargetPoint, layerScale)), textPaint);
	}

	/**
	 * Draws the flags of the start, the numbered intermediate points and the destination on the canvas of a map on
	 * another screen that has no OpenGL renderer.
	 */
	public void drawTargetPoints(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox,
	                             @NonNull TargetPointIcons icons) {
		TargetPoint pointToStart = targetPoints.getPointToStart();
		if (pointToStart != null) {
			drawPoint(canvas, tileBox, pointToStart, icons.start(), null, icons.textPaint());
		}
		List<TargetPoint> intermediatePoints = targetPoints.getIntermediatePoints();
		for (int i = 0; i < intermediatePoints.size(); i++) {
			drawPoint(canvas, tileBox, intermediatePoints.get(i), icons.intermediate(), String.valueOf(i + 1),
					icons.textPaint());
		}
		TargetPoint pointToNavigate = targetPoints.getPointToNavigate();
		if (pointToNavigate != null) {
			drawPoint(canvas, tileBox, pointToNavigate, icons.target(), null, icons.textPaint());
		}
	}

	private void drawPoint(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox, @NonNull TargetPoint point,
	                       @NonNull ShiftedBitmap shiftedBitmap, @Nullable String label, @NonNull Paint textPaint) {
		float x = tileBox.getPixXFromLonNoRot(point.getLongitude());
		float y = tileBox.getPixYFromLatNoRot(point.getLatitude());
		drawPoint(canvas, tileBox, shiftedBitmap, label, x, y, x, y, textPaint);
	}

	private void drawPointImpl(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox,
	                           @NonNull TargetPoint point, @NonNull ShiftedBitmap shiftedBitmap,
	                           @Nullable String label) {
		float x, y, rotationX, rotationY;
		
		if (contextMenuLayer.getMoveableObject() != null && point == contextMenuLayer.getMoveableObject()) {
			PointF centerPoint = contextMenuLayer.getMovableCenterPoint(tileBox);
			x = centerPoint.x;
			y = centerPoint.y;
			rotationX = tileBox.getCenterPixelX();
			rotationY = tileBox.getCenterPixelY();
		} else {
			rotationX = x = tileBox.getPixXFromLonNoRot(point.getLongitude());
			rotationY = y = tileBox.getPixYFromLatNoRot(point.getLatitude());
		}
		drawPoint(canvas, tileBox, shiftedBitmap, label, x, y, rotationX, rotationY, mTextPaint);
	}

	private void drawPoint(@NonNull Canvas canvas, @NonNull RotatedTileBox tileBox,
	                       @NonNull ShiftedBitmap shiftedBitmap, @Nullable String label, float x, float y,
	                       float rotationX, float rotationY, @NonNull Paint textPaint) {
		Bitmap bitmap = shiftedBitmap.getBitmap();
		float marginX = shiftedBitmap.getMarginX();
		float marginY = shiftedBitmap.getMarginY();

		canvas.save();
		canvas.rotate(-tileBox.getRotate(), rotationX, rotationY);
		canvas.drawBitmap(bitmap, x - marginX, y - marginY, mBitmapPaint);
		if (label != null) {
			marginX = bitmap.getWidth() / 3f;
			canvas.drawText(label, x + marginX, y - 3 * marginY / 5f, textPaint);
		}
		canvas.restore();
	}

	/**OpenGL*/
	@Override
	protected void clearMapMarkersCollections() {
		remove3DObjectColors();
		super.clearMapMarkersCollections();
	}

	private void remove3DObjectColors() {
		if (mapMarkersCollection != null) {
			QListMapMarker markers = mapMarkersCollection.getMarkers();
			for (int i = 0; i < markers.size(); ++i) {
				MapMarker mapMarker = markers.get(i);
				PointI position = mapMarker != null ? mapMarker.getPosition() : null;
				LatLon latLon = position != null ? NativeUtilities.getLatLonFromPoint31(position) : null;
				if (latLon != null && hasHighlight3dObjectColor(latLon)) {
					remove3DObjectColor(latLon);
				}
			}
		}
	}
}
