package net.osmand.plus.views.mapwidgets.widgets;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.PathParser;

/**
 * Car on a slope that is drawn with the current tilt: side view for pitch, rear view for roll.
 * The static widget_inclinometer_* icons show the same picture with a fixed tilt.
 */
public class InclinometerIconDrawable extends Drawable {

	private static final float VIEWPORT_SIZE = 24;
	private static final float CENTER_X = 12;
	private static final float GROUND_BOTTOM = 21;
	private static final float GROUND_HALF_WIDTH = 11;
	private static final float GROUND_LEVEL_HEIGHT = 1.6f;
	private static final float GROUND_LEVEL_MAX_ANGLE = 10;
	private static final float MAX_ANGLE = 30;
	private static final float CAR_SCALE = 0.68f;

	private static final int CAR_COLOR = 0xFFFFC107;
	private static final int GROUND_COLOR = 0xFF2C7AF6;
	private static final int HUB_COLOR = 0xFFFFFFFF;

	private static final String SIDE_BODY = "M4,5C2.8954,5 2,5.8954 2,7V8H0V14H2V16H4C4,17.6569 5.3432,19 7,19C8.6568,19 10,17.6569 10,16H16C16,17.6569 17.3431,19 19,19C20.6569,19 22,17.6569 22,16H24V14H23V11L22,10H17L15,5H4Z";
	private static final String SIDE_DETAILS = "M3.9,6.7H9.2V10.8H3.9ZM11,6.7H13.9L15.7,10.8H11ZM0,8H2V14H0Z";
	private static final String REAR_BODY = "M5,3H19Q20.5,3 20.5,4.5V13.5H3.5V4.5Q3.5,3 5,3Z";
	private static final String REAR_WINDOW = "M5.8,4.7H18.2V7.2H5.8Z";

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path ground = new Path();
	private final Path body;
	private final Path details;
	private final boolean sideView;
	@ColorInt
	private final int outlineColor;
	private int angle;

	public InclinometerIconDrawable(boolean sideView, @ColorInt int outlineColor) {
		this.sideView = sideView;
		this.outlineColor = outlineColor;
		body = PathParser.createPathFromPathData(sideView ? SIDE_BODY : REAR_BODY);
		details = PathParser.createPathFromPathData(sideView ? SIDE_DETAILS : REAR_WINDOW);
		paint.setStrokeJoin(Paint.Join.ROUND);
	}

	/**
	 * @param degrees positive for the raised front (side view) or for the lowered right side (rear view)
	 */
	public void setTilt(float degrees) {
		int newAngle = Math.round(degrees);
		if (angle != newAngle) {
			angle = newAngle;
			invalidateSelf();
		}
	}

	@Override
	public void draw(@NonNull Canvas canvas) {
		Rect bounds = getBounds();
		float rotation = Math.max(-MAX_ANGLE, Math.min(MAX_ANGLE, sideView ? -angle : angle));
		float slope = (float) Math.tan(Math.toRadians(rotation));
		float levelHeight = GROUND_LEVEL_HEIGHT * Math.max(0, 1 - Math.abs(rotation) / GROUND_LEVEL_MAX_ANGLE);
		float groundY = GROUND_BOTTOM - levelHeight - GROUND_HALF_WIDTH * Math.abs(slope);

		ground.rewind();
		ground.moveTo(CENTER_X - GROUND_HALF_WIDTH, GROUND_BOTTOM);
		ground.lineTo(CENTER_X - GROUND_HALF_WIDTH, groundY - GROUND_HALF_WIDTH * slope);
		ground.lineTo(CENTER_X + GROUND_HALF_WIDTH, groundY + GROUND_HALF_WIDTH * slope);
		ground.lineTo(CENTER_X + GROUND_HALF_WIDTH, GROUND_BOTTOM);
		ground.close();

		int saved = canvas.save();
		canvas.translate(bounds.left, bounds.top);
		canvas.scale(bounds.width() / VIEWPORT_SIZE, bounds.height() / VIEWPORT_SIZE);

		setStroke(3);
		canvas.drawPath(ground, paint);
		drawCar(canvas, groundY, rotation, true);
		setFill(GROUND_COLOR);
		canvas.drawPath(ground, paint);
		drawCar(canvas, groundY, rotation, false);

		canvas.restoreToCount(saved);
	}

	private void drawCar(@NonNull Canvas canvas, float groundY, float rotation, boolean outline) {
		int saved = canvas.save();
		canvas.translate(CENTER_X, groundY);
		canvas.rotate(rotation);
		canvas.scale(CAR_SCALE, CAR_SCALE);
		canvas.translate(-CENTER_X, sideView ? -20.7f : -20);
		if (sideView) {
			drawSideView(canvas, outline);
		} else {
			drawRearView(canvas, outline);
		}
		canvas.restoreToCount(saved);
	}

	private void drawSideView(@NonNull Canvas canvas, boolean outline) {
		if (outline) {
			setStroke(3);
			canvas.drawPath(body, paint);
			setStroke(1.6f);
			drawSideWheels(canvas, 4.2f);
		} else {
			setFill(CAR_COLOR);
			canvas.drawPath(body, paint);
			setFill(outlineColor);
			canvas.drawPath(details, paint);
			drawSideWheels(canvas, 4.2f);
			setFill(HUB_COLOR);
			drawSideWheels(canvas, 2.2f);
		}
	}

	private void drawSideWheels(@NonNull Canvas canvas, float radius) {
		canvas.drawCircle(7, 16.5f, radius, paint);
		canvas.drawCircle(19, 16.5f, radius, paint);
	}

	private void drawRearView(@NonNull Canvas canvas, boolean outline) {
		if (outline) {
			setStroke(4);
			canvas.drawPath(body, paint);
			drawRearWheels(canvas);
		} else {
			setFill(outlineColor);
			drawRearWheels(canvas);
			setFill(CAR_COLOR);
			canvas.drawPath(body, paint);
			setFill(outlineColor);
			canvas.drawPath(details, paint);
			canvas.drawCircle(CENTER_X, 11.3f, 3.1f, paint);
			setFill(HUB_COLOR);
			canvas.drawCircle(CENTER_X, 11.3f, 1.54f, paint);
		}
	}

	private void drawRearWheels(@NonNull Canvas canvas) {
		canvas.drawRoundRect(3.4f, 11, 5.15f, 20, 0.85f, 0.85f, paint);
		canvas.drawRoundRect(18.85f, 11, 20.6f, 20, 0.85f, 0.85f, paint);
	}

	private void setStroke(float width) {
		paint.setStyle(Paint.Style.STROKE);
		paint.setStrokeWidth(width);
		paint.setColor(outlineColor);
	}

	private void setFill(@ColorInt int color) {
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(color);
	}

	@Override
	public void setAlpha(int alpha) {
	}

	@Override
	public void setColorFilter(@Nullable ColorFilter colorFilter) {
		paint.setColorFilter(colorFilter);
	}

	@Override
	public int getOpacity() {
		return PixelFormat.TRANSLUCENT;
	}
}
