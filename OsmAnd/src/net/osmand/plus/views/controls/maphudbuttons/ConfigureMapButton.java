package net.osmand.plus.views.controls.maphudbuttons;

import static net.osmand.plus.dashboard.DashboardType.CONFIGURE_MAP;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.util.AttributeSet;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.views.mapwidgets.configure.buttons.ConfigureMapButtonState;
import net.osmand.plus.views.mapwidgets.configure.buttons.MapButtonState;

public class ConfigureMapButton extends MapButton {

	private static final float FOCUS_STROKE_DP = 2.5f;
	private static final float FOCUS_GAP_RATIO = 0.55f;

	private final ConfigureMapButtonState buttonState;
	private boolean focused;
	private final Path contour = new Path();
	private final PathMeasure contourMeasure = new PathMeasure();
	private final Paint focusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

	public ConfigureMapButton(@NonNull Context context) {
		this(context, null);
	}

	public ConfigureMapButton(@NonNull Context context, @Nullable AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public ConfigureMapButton(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		buttonState = app.getMapButtonsHelper().getConfigureMapButtonState();
		focusPaint.setStyle(Paint.Style.STROKE);
		focusPaint.setStrokeCap(Paint.Cap.ROUND);

		setOnClickListener(v -> {
			if (AndroidUtils.isActivityNotDestroyed(mapActivity)) {
				MapActivity.clearPrevActivityIntent();
				mapActivity.getDashboard().setDashboardVisibility(true, CONFIGURE_MAP, AndroidUtils.getCenterViewCoordinates(v));
			}
		});
	}

	@Nullable
	@Override
	public MapButtonState getButtonState() {
		return buttonState;
	}

	@Override
	public void update() {
		boolean focused = !useDefaultAppearance && customAppearanceParams == null
				&& app.getMapFocusManager().getActive() != null;
		if (this.focused != focused) {
			this.focused = focused;
			this.invalidated = true;
		}
		super.update();
	}

	@Override
	protected void updateContent() {
		super.updateContent();
		invalidate();
	}

	@Override
	protected void dispatchDraw(@NonNull Canvas canvas) {
		super.dispatchDraw(canvas);
		if (focused) {
			drawFocusContour(canvas);
		}
	}

	private void drawFocusContour(@NonNull Canvas canvas) {
		float strokeWidth = AndroidUtils.dpToPxF(getContext(), FOCUS_STROKE_DP);
		float start = shadowPadding + strokeWidth / 2;
		float end = getWidth() - start;
		float center = getWidth() / 2f;
		float radius = Math.min(AndroidUtils.dpToPxF(getContext(), getCornerRadius()) - strokeWidth / 2, center - start);
		float diameter = Math.max(radius, 0) * 2;

		contour.reset();
		contour.moveTo(center, start);
		contour.arcTo(end - diameter, start, end, start + diameter, 270, 90, false);
		contour.arcTo(end - diameter, end - diameter, end, end, 0, 90, false);
		contour.arcTo(start, end - diameter, start + diameter, end, 90, 90, false);
		contour.arcTo(start, start, start + diameter, start + diameter, 180, 90, false);
		contour.close();

		focusPaint.setColor(iconColor);
		focusPaint.setStrokeWidth(strokeWidth);
		contourMeasure.setPath(contour, false);
		float quarter = contourMeasure.getLength() / 4;
		float gap = quarter * FOCUS_GAP_RATIO / 2;
		contour.reset();
		for (int i = 0; i < 4; i++) {
			contourMeasure.getSegment(quarter * i + gap, quarter * (i + 1) - gap, contour, true);
		}
		canvas.drawPath(contour, focusPaint);
	}

	@Override
	protected void updateColors(boolean nightMode) {
		setIconColor(settings.getApplicationMode().getProfileColor(nightMode));
		setBackgroundColors(ColorUtilities.getMapButtonBackgroundColor(getContext(), nightMode),
				ColorUtilities.getMapButtonBackgroundPressedColor(getContext(), nightMode));
	}

	@Override
	protected boolean shouldShow() {
		return !routeDialogOpened && visibilityHelper.shouldShowTopButtons();
	}
}