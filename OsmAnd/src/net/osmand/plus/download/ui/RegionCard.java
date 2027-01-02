package net.osmand.plus.download.ui;

import android.graphics.PointF;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.google.android.material.progressindicator.LinearProgressIndicator;

import net.osmand.data.RotatedTileBox;
import net.osmand.map.WorldRegion;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.widgets.dialogbutton.DialogButton;

public abstract class RegionCard {

	public static final int SWITCH_DEPTH_DP = 64;

	private static final int WIDTH_DP = 280;
	private static final int CENTER_OFFSET_DP = 40;
	private static final int CORNER_RADIUS_DP = 12;
	private static final int ELEVATION_DP = 4;
	private static final int SCREEN_MARGIN_DP = 8;
	private static final int MAX_SHIFT_DP = 56;
	private static final int BORDER_RADIUS_DP = 140;
	private static final int ANIMATION_MS = 200;

	protected final MapActivity mapActivity;
	protected final OsmandApplication app;
	protected final WorldRegion region;
	private final boolean nightMode;

	private final RegionBorder border;
	private final RegionCardLayout view;
	protected final TextView description;
	protected final LinearProgressIndicator progress;
	protected final DialogButton actionButton;

	private boolean placed;
	private boolean hidden;

	protected RegionCard(@NonNull MapActivity mapActivity, @NonNull WorldRegion region,
	                     @NonNull RegionBorder border, @NonNull Runnable onClose) {
		this.mapActivity = mapActivity;
		this.app = mapActivity.getApp();
		this.region = region;
		this.border = border;
		this.nightMode = isNightMode();

		view = (RegionCardLayout) UiUtilities.inflate(mapActivity, nightMode, R.layout.map_region_card);
		view.setMapView(mapActivity.findViewById(R.id.map_view_with_layers));
		description = view.findViewById(R.id.description);
		progress = view.findViewById(R.id.progress);
		actionButton = view.findViewById(R.id.action_button);

		TextView title = view.findViewById(R.id.title);
		title.setText(region.getLocaleName());
		view.findViewById(R.id.close_button).setOnClickListener(v -> onClose.run());
		actionButton.setOnClickListener(v -> {
			if (!hidden) {
				onActionClick();
			}
		});

		GradientDrawable background = new GradientDrawable();
		background.setColor(ColorUtilities.getCardAndListBackgroundColor(mapActivity, nightMode));
		background.setCornerRadius(AndroidUtils.dpToPx(mapActivity, CORNER_RADIUS_DP));
		view.setBackground(background);
		view.setElevation(AndroidUtils.dpToPx(mapActivity, ELEVATION_DP));
	}

	public abstract void update();

	protected abstract void onActionClick();

	@NonNull
	protected abstract Object getItem();

	public boolean isActual(@NonNull MapActivity activity, @NonNull Object item) {
		return mapActivity == activity && getItem().equals(item) && nightMode == isNightMode();
	}

	private boolean isNightMode() {
		return app.getDaynightHelper().isNightMode(ThemeUsageContext.OVER_MAP);
	}

	public void show() {
		ViewGroup container = mapActivity.findViewById(R.id.map_hud_layout);
		if (container != null) {
			view.setAlpha(0);
			container.addView(view, 0, new FrameLayout.LayoutParams(
					AndroidUtils.dpToPx(mapActivity, WIDTH_DP), ViewGroup.LayoutParams.WRAP_CONTENT));
		}
	}

	public void hide() {
		hidden = true;
		view.animate().alpha(0).setDuration(ANIMATION_MS).withEndAction(() -> {
			if (view.getParent() instanceof ViewGroup container) {
				container.removeView(view);
			}
		}).start();
	}

	public void place(@NonNull RotatedTileBox tileBox) {
		if (!(view.getParent() instanceof View container) || view.getWidth() == 0) {
			return;
		}
		int margin = AndroidUtils.dpToPx(mapActivity, SCREEN_MARGIN_DP);
		float left = (container.getWidth() - view.getWidth()) / 2f;
		float top = container.getHeight() / 2f + AndroidUtils.dpToPx(mapActivity, CENTER_OFFSET_DP);
		float maxShift = Math.max(0, Math.min(AndroidUtils.dpToPx(mapActivity, MAX_SHIFT_DP), left - margin));
		PointF shift = border.getShift(tileBox, AndroidUtils.dpToPx(mapActivity, BORDER_RADIUS_DP), maxShift);
		view.setX(left + shift.x);
		view.setY(top + shift.y);
		if (!placed) {
			placed = true;
			view.animate().alpha(1).setDuration(ANIMATION_MS).start();
		}
	}
}
