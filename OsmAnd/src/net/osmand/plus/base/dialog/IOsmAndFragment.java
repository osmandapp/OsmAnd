package net.osmand.plus.base.dialog;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.*;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.FragmentActivity;

import net.osmand.OnResultCallback;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.activities.OsmandActionBarActivity;
import net.osmand.plus.base.AppModeDependentComponent;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.shared.util.Localization;

import java.util.Objects;

/**
 * Interface that defines common functionality for OsmAnd fragments
 * which are aware of ApplicationMode, theme usage, and UI utilities.
 *
 * <p>Provides access to:
 * <ul>
 *     <li>MapActivity and its safe references</li>
 *     <li>Night mode resolution and themed inflater</li>
 *     <li>Application resources and utilities</li>
 *     <li>Icon and drawable accessors</li>
 *     <li>Layout inflation</li>
 * </ul>
 *
 * <p>Should be implemented by all fragments that need to integrate
 * consistently into the OsmAnd theming and application mode system.
 */
public interface IOsmAndFragment extends AppModeDependentComponent {

	// === Required implementations ===

	@NonNull
	OsmandApplication getApp();

	@Nullable
	FragmentActivity getActivity();

	@NonNull
	default Context getThemedContext() {
		return getThemedInflater().getContext();
	}

	@NonNull
	LayoutInflater getThemedInflater();

	@NonNull
	ThemeUsageContext getThemeUsageContext();

	@NonNull
	UiUtilities getIconsCache();

	/**
	 * Screen name for the screen_open analytics event, null logs nothing.
	 * Always a string literal: class names are obfuscated in release builds.
	 */
	@Nullable
	default String getAnalyticsScreen() {
		return null;
	}

	// === Activity access ===

	default void callActivity(@NonNull OnResultCallback<FragmentActivity> callback) {
		callActivity(FragmentActivity.class, callback);
	}

	default void callMapActivity(@NonNull OnResultCallback<MapActivity> callback) {
		callActivity(MapActivity.class, callback);
	}

	default <T extends FragmentActivity> void callActivity(@NonNull Class<T> activityClass, @NonNull OnResultCallback<T> callback) {
		FragmentActivity activity = getActivity();
		if (AndroidUtils.isActivityNotDestroyed(activity)) {
			if (activityClass.isInstance(activity)) {
				callback.onResult(activityClass.cast(activity));
			}
		}
	}

	@Nullable
	default MapActivity getMapActivity() {
		FragmentActivity activity = getActivity();
		if (activity instanceof MapActivity mapActivity) {
			return mapActivity;
		}
		return null;
	}

	/**
	 * Returns the MapActivity or throws IllegalStateException
	 * if the current activity is not attached or of the wrong type.
	 */
	@NonNull
	default MapActivity requireMapActivity() {
		FragmentActivity activity = getActivity();
		if (activity instanceof MapActivity mapActivity) {
			return mapActivity;
		}
		throw new IllegalStateException("Fragment " + this + " not attached to MapActivity.");
	}

	@Nullable
	default OsmandActionBarActivity getActionBarActivity() {
		if (getActivity() instanceof OsmandActionBarActivity activity) {
			return activity;
		}
		return null;
	}

	@NonNull
	default OsmandActionBarActivity requireActionBarActivity() {
		if (getActivity() instanceof OsmandActionBarActivity activity) {
			return activity;
		}
		throw new IllegalStateException("Fragment " + this + " not attached to OsmandActionBarActivity.");
	}

	// === Theme and night mode resolution ===

	/**
	 * Resolves the night mode status for the current application mode and usage context.
	 */
	default boolean resolveNightMode() {
		ApplicationMode appMode = getAppMode();
		ThemeUsageContext usageContext = getThemeUsageContext();
		return getApp().getDaynightHelper().isNightMode(appMode, usageContext);
	}

	// === Layout inflation ===

	@NonNull
	default View inflate(@LayoutRes int layoutResId) {
		return inflate(layoutResId, null);
	}

	@NonNull
	default View inflate(@LayoutRes int layoutResId, @Nullable ViewGroup parent) {
		return getThemedInflater().inflate(layoutResId, parent);
	}

	@NonNull
	default View inflate(@LayoutRes int layoutResId, @Nullable ViewGroup parent, boolean attachToRoot) {
		return getThemedInflater().inflate(layoutResId, parent, attachToRoot);
	}

	// === Resource access: dimensions, dp, colors, strings ===

	default int dpToPx(float dp) {
		return AndroidUtils.dpToPx(getApp(), dp);
	}

	@Dimension
	default float getDimension(@DimenRes int resId) {
		return getApp().getResources().getDimension(resId);
	}

	@Dimension
	default int getDimensionPixelSize(@DimenRes int resId) {
		return getApp().getResources().getDimensionPixelSize(resId);
	}

	@ColorInt
	default int getColor(@ColorRes int colorId) {
		return ColorUtilities.getColor(getApp(), colorId);
	}

	@NonNull
	default String getString(@NonNull String resId) {
		return Localization.INSTANCE.getString(resId);
	}

	// === Icon access and customization ===

	@NonNull
	default Drawable requireIcon(@DrawableRes int id) {
		return Objects.requireNonNull(getIcon(id));
	}

	@Nullable
	default Drawable getIcon(@DrawableRes int id) {
		return getIconsCache().getIcon(id);
	}

	@NonNull
	default Drawable requireIcon(@DrawableRes int id, @ColorRes int colorId) {
		return Objects.requireNonNull(getIcon(id, colorId));
	}

	@Nullable
	default Drawable getIcon(@DrawableRes int id, @ColorRes int colorId) {
		return getIconsCache().getIcon(id, colorId);
	}

	@Nullable
	default Drawable getContentIcon(@DrawableRes int id) {
		return getIconsCache().getThemedIcon(id);
	}

	@Nullable
	default Drawable getPaintedIcon(@DrawableRes int id, @ColorInt int color) {
		return getIconsCache().getPaintedIcon(id, color);
	}

	@DrawableRes
	default int getDrawableId(@Nullable String iconName) {
		return AndroidUtils.getDrawableId(getApp(), iconName);
	}

	// === App bar ===

	/**
	 * Title and back navigation of a native app bar. The navigation icon follows the layout
	 * direction; its tint comes from the toolbar layout.
	 */
	default void setupToolbar(@NonNull Toolbar toolbar, @Nullable CharSequence title,
	                          @NonNull View.OnClickListener onBack) {
		toolbar.setTitle(title);
		toolbar.setNavigationIcon(AndroidUtils.getNavigationIconResId(toolbar.getContext()));
		toolbar.setNavigationOnClickListener(onBack);
	}

	/**
	 * Trailing icon action of a native app bar, always shown. {@code titleId} is its content
	 * description.
	 */
	@NonNull
	default MenuItem addToolbarAction(@NonNull Toolbar toolbar, @StringRes int titleId,
	                                  @Nullable Drawable icon, @NonNull Runnable onClick) {
		MenuItem item = toolbar.getMenu().add(titleId);
		item.setIcon(icon);
		item.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
		item.setOnMenuItemClickListener(i -> {
			onClick.run();
			return true;
		});
		return item;
	}
}
