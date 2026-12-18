package net.osmand.plus.search.dialogs;

import static net.osmand.plus.search.ShowQuickSearchMode.CURRENT;
import static net.osmand.plus.views.mapwidgets.TopToolbarController.TopToolbarControllerType.QUICK_SEARCH;

import android.view.View;
import android.widget.ImageButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;

import com.google.android.material.snackbar.Snackbar;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.exploreplaces.ExplorePlacesFragment;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.helpers.MapFragmentsHelper;
import net.osmand.plus.poi.PoiFiltersHelper;
import net.osmand.plus.poi.PoiUIFilter;
import net.osmand.plus.settings.enums.ThemeUsageContext;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.mapwidgets.TopToolbarController;
import net.osmand.plus.views.mapwidgets.TopToolbarView;

public class QuickSearchToolbarController extends TopToolbarController {

	private final OsmandApplication app;
	private final MapFragmentsHelper fragmentsHelper;
	private final View.OnClickListener keepClickListener;
	private PoiUIFilter selectedFilter;

	public QuickSearchToolbarController(@NonNull MapActivity activity) {
		super(QUICK_SEARCH);

		app = activity.getApp();
		fragmentsHelper = activity.getFragmentsHelper();

		setOnBackButtonClickListener(v -> showQuickSearch());
		setOnTitleClickListener(v -> showQuickSearch());
		setOnCloseButtonClickListener(v -> {
			fragmentsHelper.closeExplore();
			fragmentsHelper.closeQuickSearch();
		});

		setOnCloseToolbarListener(fragmentsHelper::closeExplore);
		setOnActionButtonClickListener(v -> {
			ExplorePlacesFragment fragment = getExplorePlacesFragment();
			if (fragment != null) {
				fragment.toggleState();
			}
		});
		setActionButtonIcons(R.drawable.ic_flat_list_dark, R.drawable.ic_flat_list_dark);
		setActionButtonVisible(getExplorePlacesFragment() != null);
		keepClickListener = v -> keepFilterOnMap(activity);
	}

	@Nullable
	private PoiUIFilter getKeepableFilter() {
		return app.getPoiFilters().getKeepablePoiFilter(selectedFilter);
	}

	private void keepFilterOnMap(@NonNull MapActivity activity) {
		PoiUIFilter filter = getKeepableFilter();
		if (filter == null) {
			return;
		}
		PoiFiltersHelper helper = app.getPoiFilters();
		helper.keepOverwrittenPoiFilter(filter);
		fragmentsHelper.closeExplore();
		fragmentsHelper.closeQuickSearch();

		String message = app.getString(R.string.poi_filter_kept_on_map, filter.getName());
		Snackbar snackbar = Snackbar.make(activity.getLayout(), message, Snackbar.LENGTH_LONG)
				.setAction(R.string.shared_string_undo, v -> {
					helper.removeSelectedPoiFilter(filter);
					activity.refreshMap();
				});
		UiUtilities.setupSnackbar(snackbar, app.getDaynightHelper().isNightMode(ThemeUsageContext.MAP));
		snackbar.show();
	}

	private void showQuickSearch() {
		fragmentsHelper.closeExplore();
		fragmentsHelper.showQuickSearch(CURRENT, false);
	}

	@Override
	public void updateToolbar(@NonNull TopToolbarView toolbarView) {
		super.updateToolbar(toolbarView);

		boolean visible = getExplorePlacesFragment() != null;
		setActionButtonVisible(visible);
		AndroidUiHelper.updateVisibility(toolbarView.getActionButton(), visible);

		ImageButton keepButton = toolbarView.getSecondaryButton();
		boolean keep = getKeepableFilter() != null;
		if (keep) {
			String text = app.getString(R.string.poi_filter_keep_on_map);
			boolean nightMode = app.getDaynightHelper().isNightMode(ThemeUsageContext.MAP);
			keepButton.setImageDrawable(app.getUIUtilities().getIcon(R.drawable.ic_action_layers,
					nightMode ? R.color.icon_color_default_dark : R.color.icon_color_default_light));
			keepButton.setContentDescription(text);
			TooltipCompat.setTooltipText(keepButton, text);
			keepButton.setOnClickListener(keepClickListener);
		}
		AndroidUiHelper.updateVisibility(keepButton, keep);
	}

	@Nullable
	private ExplorePlacesFragment getExplorePlacesFragment() {
		return fragmentsHelper.getFragment(ExplorePlacesFragment.Companion.getTAG());
	}

	@Nullable
	public PoiUIFilter getSelectedFilter() {
		return selectedFilter;
	}

	public void setSelectedFilter(@Nullable PoiUIFilter filter) {
		selectedFilter = filter;
	}
}
