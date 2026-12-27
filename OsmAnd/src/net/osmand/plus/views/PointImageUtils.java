package net.osmand.plus.views;

import static net.osmand.data.BackgroundType.CIRCLE;
import static net.osmand.data.FavouritePoint.DEFAULT_BACKGROUND_TYPE;
import static net.osmand.data.FavouritePoint.DEFAULT_UI_ICON_ID;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.data.BackgroundType;
import net.osmand.data.FavouritePoint;
import net.osmand.shared.gpx.primitives.WptPt;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

public class PointImageUtils {

	private static final Map<String, PointImageDrawable> DRAWABLE_CACHE = new ConcurrentHashMap<>();
	// A background depends only on its type, layer and density (the colour is a filter applied when it is drawn),
	// so all drawables share one bitmap of each. A bitmap is kept under the density it was decoded at, so one
	// decoded before a density change and put here after clearCache() is never reused at the new density.
	private static final Map<String, Bitmap> BACKGROUND_CACHE = new ConcurrentHashMap<>();

	@NonNull
	private static PointImageDrawable getOrCreate(@NonNull Context context, @NonNull PointImageInfo info) {
		String uniqueId = context.getResources().getResourceEntryName(info.iconId);
		uniqueId += info.type.name();
		int color = info.color | 0xff000000;
		int hash = (color << 4) + ((info.withShadow ? 1 : 0) << 2) + ((info.synced ? 3 : 0) << 2);
		uniqueId = hash + uniqueId;
		PointImageDrawable drawable = DRAWABLE_CACHE.get(uniqueId);
		if (drawable == null) {
			synchronized (PointImageUtils.class) {
				drawable = new PointImageDrawable(context, info);
				drawable.setBounds(0, 0, drawable.getIntrinsicWidth(), drawable.getIntrinsicHeight());
				DRAWABLE_CACHE.put(uniqueId, drawable);
			}
		}
		return drawable;
	}

	@NonNull
	public static PointImageDrawable getOrCreateSyncedIcon(@NonNull Context context, @ColorInt int color, @Nullable FavouritePoint point) {
		return getFromPoint(context, color, true, true, point);
	}

	@NonNull
	public static PointImageDrawable getOrCreateSyncedIcon(@NonNull Context context, @ColorInt int color, @Nullable WptPt point) {
		return getFromPoint(context, color, true, true, point);
	}

	@NonNull
	public static PointImageDrawable getFromPoint(@NonNull Context context, @ColorInt int color,
	                                              boolean withShadow, @Nullable WptPt point) {
		return getFromPoint(context, color, withShadow, false, point);
	}

	@NonNull
	public static PointImageDrawable getFromPoint(@NonNull Context context, @ColorInt int color,
	                                              boolean withShadow, boolean synced, @Nullable WptPt point) {
		if (point != null) {
			return getFromPoint(context, color, withShadow, synced, point.getIconNameOrDefault(),
					point.getBackgroundType());
		} else {
			return getOrCreate(context, color, withShadow);
		}
	}

	@NonNull
	public static PointImageDrawable getFromPoint(@NonNull Context context, @ColorInt int color,
	                                              boolean withShadow, boolean synced, @NonNull String iconName,
	                                              @Nullable String bgTypeName) {
		int overlayIconId = getOverlayIconId(context, iconName);
		BackgroundType backgroundType = getBackgroundType(bgTypeName);
		return getOrCreate(context, color, withShadow, synced, overlayIconId, backgroundType);
	}

	@NonNull
	public static PointImageDrawable getFromPoint(@NonNull Context context, @ColorInt int color,
	                                              boolean withShadow, @Nullable FavouritePoint point) {
		return getFromPoint(context, color, withShadow, false, point);
	}

	@NonNull
	public static PointImageDrawable getFromPoint(@NonNull Context context, @ColorInt int color,
	                                              boolean withShadow, boolean synced,
	                                              @Nullable FavouritePoint point) {
		if (point != null) {
			return getOrCreate(context, color, withShadow, synced, point.getOverlayIconId(context),
					point.getBackgroundType());
		} else {
			return getOrCreate(context, color, withShadow);
		}
	}

	@NonNull
	public static PointImageDrawable getOrCreate(@NonNull Context context, @ColorInt int color, boolean withShadow) {
		return getOrCreate(context, color, withShadow, DEFAULT_UI_ICON_ID);
	}

	@NonNull
	public static PointImageDrawable getOrCreate(@NonNull Context context, @ColorInt int color,
	                                             boolean withShadow, @DrawableRes int iconId) {
		return getOrCreate(context, color, withShadow, false, iconId, CIRCLE);
	}

	@NonNull
	public static PointImageDrawable getOrCreate(@NonNull Context context, @ColorInt int color,
	                                             boolean withShadow, boolean synced,
	                                             @DrawableRes int iconId, @NonNull BackgroundType type) {
		iconId = iconId == 0 ? DEFAULT_UI_ICON_ID : iconId;
		return getOrCreate(context, new PointImageInfo(type, color, iconId, synced, withShadow));
	}

	@DrawableRes
	public static int getOverlayIconId(@NonNull Context context, @NonNull String iconName) {
		return context.getResources().getIdentifier(
				"mx_" + iconName, "drawable", context.getPackageName());
	}

	@NonNull
	public static BackgroundType getBackgroundType(@Nullable String bgTypeName) {
		return BackgroundType.getByTypeName(bgTypeName, DEFAULT_BACKGROUND_TYPE);
	}

	public static Bitmap getMapBackground(@NonNull Context context, @NonNull BackgroundType type,
	                                      @NonNull String layer, boolean isSmall) {
		String key = type.name() + layer + isSmall;
		Bitmap bitmap = BACKGROUND_CACHE.get(key + context.getResources().getDisplayMetrics().densityDpi);
		if (bitmap == null) {
			bitmap = type.getMapBackgroundIconId(context, layer, isSmall);
			if (bitmap != null) {
				BACKGROUND_CACHE.put(key + bitmap.getDensity(), bitmap);
			}
		}
		return bitmap;
	}

	public static void clearCache() {
		DRAWABLE_CACHE.clear();
		BACKGROUND_CACHE.clear();
	}

	public static class PointImageInfo {

		@ColorInt
		protected final int color;
		@DrawableRes
		protected final int iconId;
		protected final boolean synced;
		protected final boolean withShadow;
		protected final BackgroundType type;

		private PointImageInfo(@NonNull BackgroundType type, @ColorInt int color,
		                       @DrawableRes int iconId, boolean synced, boolean withShadow) {
			this.iconId = iconId;
			this.color = color;
			this.synced = synced;
			this.withShadow = withShadow;
			this.type = type;
		}
	}
}