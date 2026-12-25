package net.osmand.plus.views.mapwidgets.widgets;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.text.style.ReplacementSpan;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Draws the direction arrow in place of a sign before the digits. The arrow glyphs may come from
 * different fallback fonts, so all four directions are drawn here with the weight of the digits.
 */
public class TiltArrowSpan extends ReplacementSpan {

	private static final float WIDTH = 0.68f;
	private static final float HALF_LENGTH = 0.3f;
	private static final float HEAD_SIZE = 0.22f;
	private static final float DIGITS_CENTER = 0.355f;
	private static final float LINE_WIDTH = 0.08f;
	private static final float LINE_WIDTH_BOLD = 0.125f;

	private final Paint arrowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path path = new Path();
	private final float rotation;

	/**
	 * @param rotation clockwise rotation of the arrow, 0 points up
	 */
	public TiltArrowSpan(float rotation) {
		this.rotation = rotation;
		arrowPaint.setStyle(Paint.Style.STROKE);
	}

	@Override
	public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
		if (fm != null) {
			paint.getFontMetricsInt(fm);
		}
		return Math.round(paint.getTextSize() * WIDTH);
	}

	@Override
	public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end,
	                 float x, int top, int y, int bottom, @NonNull Paint paint) {
		float size = paint.getTextSize();
		Typeface typeface = paint.getTypeface();
		boolean bold = paint.isFakeBoldText() || typeface != null && typeface.isBold();
		float lineWidth = size * (bold ? LINE_WIDTH_BOLD : LINE_WIDTH);
		if (paint.getStyle() != Paint.Style.FILL) {
			lineWidth += paint.getStrokeWidth();
		}
		arrowPaint.setStrokeWidth(lineWidth);
		arrowPaint.setColor(paint.getColor());

		float halfLength = size * HALF_LENGTH;
		float head = size * HEAD_SIZE;
		path.rewind();
		path.moveTo(0, halfLength);
		path.lineTo(0, -halfLength);
		path.moveTo(-head, head - halfLength);
		path.lineTo(0, -halfLength);
		path.lineTo(head, head - halfLength);

		int saved = canvas.save();
		canvas.translate(x + halfLength, y - size * DIGITS_CENTER);
		canvas.rotate(rotation);
		canvas.drawPath(path, arrowPaint);
		canvas.restoreToCount(saved);
	}
}
