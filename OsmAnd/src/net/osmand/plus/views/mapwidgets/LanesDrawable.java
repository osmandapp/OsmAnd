package net.osmand.plus.views.mapwidgets;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;

import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.views.TurnPathHelper;
import net.osmand.router.TurnType;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class LanesDrawable extends Drawable {

	private static final float LANE_UNITS = 36;
	private static final float BUS_BADGE_SIZE = 14;
	private static final float BUS_BADGE_BOTTOM = 34;
	private static final float BUS_BADGE_RADIUS = 3;
	private static final float BUS_ICON_SIZE = 11;

	public int[] lanes;
	@Nullable
	public String turnLanes;
	@Nullable
	public boolean[] busLanes;
	public boolean imminent;
	public boolean isTurnByTurn;
	public boolean isNightMode;
	private final Context ctx;
	private final OsmandSettings settings;
	private final Paint paintBlack;
	private final Paint paintRouteDirection;
	private final Paint paintSecondTurn;
	private final float size;

	private float delta;
	private final boolean leftSide;
	private final float imgMinDelta;
	private final float imgMargin;
	private final float laneHalfSize;

	@Nullable
	private int[] mergeTurns;
	private int height;
	private int width;

	public LanesDrawable(@NonNull Context ctx, float strokeWidth) {
		this(ctx, strokeWidth, ctx.getResources().getDimensionPixelSize(R.dimen.widget_turn_lane_size),
				ctx.getResources().getDimensionPixelSize(R.dimen.widget_turn_lane_min_delta),
				ctx.getResources().getDimensionPixelSize(R.dimen.widget_turn_lane_margin),
				ctx.getResources().getDimensionPixelSize(R.dimen.widget_turn_lane_size));
	}

	public LanesDrawable(@NonNull Context ctx, float strokeWidth, float size, float imgMinDeltaPx, float imgMarginPx, float laneSizePx) {
		this.ctx = ctx;
		settings = ((OsmandApplication) ctx.getApplicationContext()).getSettings();
		leftSide = settings.DRIVING_REGION.get().leftHandDriving;
		imgMinDelta = imgMinDeltaPx;
		imgMargin = imgMarginPx;
		laneHalfSize = laneSizePx / 2f;
		this.size = size;

		paintBlack = new Paint(Paint.ANTI_ALIAS_FLAG);
		paintBlack.setStyle(Paint.Style.STROKE);
		paintBlack.setColor(Color.BLACK);
		paintBlack.setStrokeWidth(strokeWidth);

		paintRouteDirection = new Paint(Paint.ANTI_ALIAS_FLAG);
		paintRouteDirection.setStyle(Paint.Style.FILL);
		paintRouteDirection.setColor(ContextCompat.getColor(ctx, R.color.nav_arrow));

		paintSecondTurn = new Paint(Paint.ANTI_ALIAS_FLAG);
		paintSecondTurn.setStyle(Paint.Style.FILL);
		paintSecondTurn.setColor(ContextCompat.getColor(ctx, R.color.nav_arrow_distant));
	}

	public void updateBounds() {
		mergeTurns = getMergeTurns();
		float w = 0;
		float h = 0;
		float delta = imgMinDelta;
		if (lanes != null) {
			List<RectF> boundsList = new ArrayList<>(lanes.length);
			for (int i = 0; i < lanes.length; i++) {
				int[] turns = getShownTurns(i);
				int secondTurnType = turns[1];
				int thirdTurnType = turns[2];

				RectF imgBounds = new RectF();
				if (thirdTurnType > 0) {
					Path p = getTurnPath(i, turns, TurnPathHelper.THIRD_TURN);
					if (p != null) {
						RectF b = new RectF();
						p.computeBounds(b, true);
						if (!b.isEmpty()) {
							if (imgBounds.isEmpty()) {
								imgBounds.set(b);
							} else {
								imgBounds.union(b);
							}
						}
					}
				}
				if (secondTurnType > 0) {
					Path p = getTurnPath(i, turns, TurnPathHelper.SECOND_TURN);
					if (p != null) {
						RectF b = new RectF();
						p.computeBounds(b, true);
						if (!b.isEmpty()) {
							if (imgBounds.isEmpty()) {
								imgBounds.set(b);
							} else {
								imgBounds.union(b);
							}
						}
					}
				}
				Path p = getTurnPath(i, turns, TurnPathHelper.FIRST_TURN);
				if (p != null) {
					RectF b = new RectF();
					p.computeBounds(b, true);
					if (!b.isEmpty()) {
						if (imgBounds.isEmpty()) {
							imgBounds.set(b);
						} else {
							imgBounds.union(b);
						}
					}
				}
				if (isBusLane(i)) {
					imgBounds.union(getBusBadgeBounds(paintBlack.getStrokeWidth() / 2));
				}
				if (imgBounds.right > 0) {
					boundsList.add(imgBounds);

					float imageHeight = imgBounds.bottom;
					if (imageHeight > h)
						h = imageHeight;
				}
			}
			if (boundsList.size() > 1) {
				for (int i = 1; i < boundsList.size(); i++) {
					RectF b1 = boundsList.get(i - 1);
					RectF b2 = boundsList.get(i);
					float d = b1.right + imgMargin * 2 - b2.left;
					if (delta < d)
						delta = d;
				}
				RectF b1 = boundsList.get(0);
				RectF b2 = boundsList.get(boundsList.size() - 1);
				w = -b1.left + (boundsList.size() - 1) * delta + b2.right;
			} else if (boundsList.size() > 0) {
				RectF b1 = boundsList.get(0);
				w = b1.width();
			}
			if (w > 0) {
				w += 4;
			}
			if (h > 0) {
				h += 4;
			}
		}
		this.width = (int) w;
		this.height = (int) h;
		this.delta = delta;
	}

	@Override
	public int getIntrinsicHeight() {
		return height;
	}

	@Override
	public int getIntrinsicWidth() {
		return width;
	}


	@Override
	public void draw(@NonNull Canvas canvas) {
		// setup default color
		//canvas.drawColor(0, PorterDuff.Mode.CLEAR);

		//to change color immediately when needed
		if (lanes != null && lanes.length > 0) {
			canvas.save();
			// canvas.translate((int) (16 * scaleCoefficient), 0);
			for (int i = 0; i < lanes.length; i++) {
				if (isHighlighted(i)) {
					if (isTurnByTurn) {
						paintRouteDirection.setColor(ColorUtilities.getActiveColor(ctx, isNightMode));
					} else {
						paintRouteDirection.setColor(imminent ? ContextCompat.getColor(ctx, R.color.nav_arrow_imminent) :
								ContextCompat.getColor(ctx, R.color.nav_arrow));
					}
				} else {
					paintRouteDirection.setColor(ContextCompat.getColor(ctx, R.color.nav_arrow_distant));
				}
				int[] turns = getShownTurns(i);
				int secondTurnType = turns[1];
				int thirdTurnType = turns[2];

				RectF imgBounds = new RectF();
				Path thirdTurnPath = null;
				Path secondTurnPath = null;
				Path firstTurnPath = null;

				if (thirdTurnType > 0) {
					Path p = getTurnPath(i, turns, TurnPathHelper.THIRD_TURN);
					if (p != null) {
						RectF b = new RectF();
						p.computeBounds(b, true);
						if (!b.isEmpty()) {
							if (imgBounds.isEmpty()) {
								imgBounds.set(b);
							} else {
								imgBounds.union(b);
							}
							thirdTurnPath = p;
						}
					}
				}
				if (secondTurnType > 0) {
					Path p = getTurnPath(i, turns, TurnPathHelper.SECOND_TURN);
					if (p != null) {
						RectF b = new RectF();
						p.computeBounds(b, true);
						if (!b.isEmpty()) {
							if (imgBounds.isEmpty()) {
								imgBounds.set(b);
							} else {
								imgBounds.union(b);
							}
							secondTurnPath = p;
						}
					}
				}
				Path p = getTurnPath(i, turns, TurnPathHelper.FIRST_TURN);
				if (p != null) {
					RectF b = new RectF();
					p.computeBounds(b, true);
					if (!b.isEmpty()) {
						if (imgBounds.isEmpty()) {
							imgBounds.set(b);
						} else {
							imgBounds.union(b);
						}
						firstTurnPath = p;
					}
				}

				if (firstTurnPath != null || secondTurnPath != null || thirdTurnPath != null) {
					if (isBusLane(i)) {
						imgBounds.union(getBusBadgeBounds(paintBlack.getStrokeWidth() / 2));
					}
					if (i == 0) {
						imgBounds.set(imgBounds.left - 2, imgBounds.top, imgBounds.right + 2, imgBounds.bottom);
						canvas.translate(-imgBounds.left, 0);
					} else {
						canvas.translate(-laneHalfSize, 0);
					}

					// 1st pass
					if (thirdTurnPath != null) {
						//canvas.drawPath(thirdTurnPath, paintSecondTurn);
						canvas.drawPath(thirdTurnPath, paintBlack);
					}
					if (secondTurnPath != null) {
						//canvas.drawPath(secondTurnPath, paintSecondTurn);
						canvas.drawPath(secondTurnPath, paintBlack);
					}
					if (firstTurnPath != null) {
						//canvas.drawPath(firstTurnPath, paintRouteDirection);
						canvas.drawPath(firstTurnPath, paintBlack);
					}

					// 2nd pass
					if (thirdTurnPath != null) {
						canvas.drawPath(thirdTurnPath, paintSecondTurn);
					}
					if (secondTurnPath != null) {
						canvas.drawPath(secondTurnPath, paintSecondTurn);
					}
					if (firstTurnPath != null) {
						canvas.drawPath(firstTurnPath, paintRouteDirection);
					}
					if (isBusLane(i)) {
						drawBusBadge(canvas);
					}

					canvas.translate(laneHalfSize + delta, 0);
				}
			}
			canvas.restore();
		}
	}

	private boolean isHighlighted(int lane) {
		if ((lanes[lane] & 1) == 0 || !isBusLane(lane)) {
			return (lanes[lane] & 1) == 1;
		}
		for (int i = 0; i < lanes.length; i++) {
			if ((lanes[i] & 1) == 1 && !isBusLane(i)) {
				return false;
			}
		}
		return true;
	}

	private boolean isBusLane(int lane) {
		return busLanes != null && busLanes.length == lanes.length && busLanes[lane]
				&& settings.getApplicationMode().isDerivedRoutingFrom(ApplicationMode.CAR);
	}

	@NonNull
	private RectF getBusBadgeBounds(float border) {
		float unit = size / LANE_UNITS;
		float left = (LANE_UNITS - BUS_BADGE_SIZE) / 2;
		return new RectF(left * unit - border, (BUS_BADGE_BOTTOM - BUS_BADGE_SIZE) * unit,
				(left + BUS_BADGE_SIZE) * unit + border, BUS_BADGE_BOTTOM * unit);
	}

	private void drawBusBadge(@NonNull Canvas canvas) {
		float unit = size / LANE_UNITS;
		RectF badge = getBusBadgeBounds(0);
		Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		paint.setColor(ContextCompat.getColor(ctx, R.color.active_color_primary_light));
		canvas.drawRoundRect(badge, BUS_BADGE_RADIUS * unit, BUS_BADGE_RADIUS * unit, paintBlack);
		canvas.drawRoundRect(badge, BUS_BADGE_RADIUS * unit, BUS_BADGE_RADIUS * unit, paint);

		Drawable icon = AppCompatResources.getDrawable(ctx, R.drawable.ic_action_bus_dark);
		if (icon != null) {
			icon = icon.mutate();
			icon.setTint(Color.WHITE);
			float inset = (BUS_BADGE_SIZE - BUS_ICON_SIZE) / 2 * unit;
			icon.setBounds(Math.round(badge.left + inset), Math.round(badge.top + inset),
					Math.round(badge.right - inset), Math.round(badge.bottom - inset));
			icon.draw(canvas);
		}
	}

	@Nullable
	private int[] getMergeTurns() {
		String[] tags = turnLanes != null ? turnLanes.split("\\|", -1) : null;
		if (lanes == null || tags == null || tags.length != lanes.length || !settings.SHOW_MINOR_TURNS.get()) {
			return null;
		}
		int[] merges = new int[lanes.length];
		for (int i = 0; i < merges.length; i++) {
			List<String> turns = Arrays.asList(tags[i].split(";"));
			boolean left = turns.contains("merge_to_left");
			boolean right = turns.contains("merge_to_right");
			if (left != right && !turns.contains("through") && !turns.contains("none")) {
				merges[i] = left ? TurnType.TSLL : TurnType.TSLR;
			}
		}
		return merges;
	}

	@NonNull
	private int[] getShownTurns(int lane) {
		int[] turns = {TurnType.getPrimaryTurn(lanes[lane]), TurnType.getSecondaryTurn(lanes[lane]), TurnType.getTertiaryTurn(lanes[lane])};
		int merge = mergeTurns != null ? mergeTurns[lane] : 0;
		if (merge == 0) {
			return turns;
		}
		boolean turnActive = (lanes[lane] & 1) == 1 && isSameSide(turns[0], merge);
		int[] shown = new int[turns.length];
		int count = 0;
		for (int turn : turns) {
			boolean hidden = turnActive ? turn == TurnType.C : isSameSide(turn, merge);
			if (!hidden) {
				shown[count++] = turn;
			}
		}
		return shown;
	}

	private boolean isSameSide(int turn, int merge) {
		return merge == TurnType.TSLL ? TurnType.isLeftTurnNoUTurn(turn) : TurnType.isRightTurnNoUTurn(turn);
	}

	@Nullable
	private Path getTurnPath(int lane, @NonNull int[] turns, int turnIndex) {
		int merge = mergeTurns != null ? mergeTurns[lane] : 0;
		if (merge != 0 && turns[turnIndex - 1] == TurnType.C) {
			return TurnPathHelper.getMergePath(merge == TurnType.TSLL, turns[1] != 0, size, true);
		}
		return TurnPathHelper.getPathFromTurnType(turns[0], turns[1], turns[2], turnIndex, size, leftSide, true);
	}

	@Override
	public void setAlpha(int alpha) {
	}

	@Override
	public void setColorFilter(ColorFilter cf) {
	}

	@SuppressLint("WrongConstant")
	@Override
	public int getOpacity() {
		return 0;
	}

}
