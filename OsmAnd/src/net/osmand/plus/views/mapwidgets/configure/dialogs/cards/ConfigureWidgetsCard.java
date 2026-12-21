package net.osmand.plus.views.mapwidgets.configure.dialogs.cards;

import static net.osmand.plus.views.mapwidgets.MapWidgetRegistry.AVAILABLE_MODE;
import static net.osmand.plus.views.mapwidgets.MapWidgetRegistry.ENABLED_MODE;
import static net.osmand.plus.views.mapwidgets.MapWidgetRegistry.MATCHING_PANELS_MODE;
import static net.osmand.plus.views.mapwidgets.WidgetsPanel.BOTTOM;
import static net.osmand.plus.views.mapwidgets.WidgetsPanel.LEFT;
import static net.osmand.plus.views.mapwidgets.WidgetsPanel.RIGHT;
import static net.osmand.plus.views.mapwidgets.WidgetsPanel.TOP;
import static net.osmand.plus.views.mapwidgets.configure.dialogs.ConfigureScreenFragment.SCREEN_LAYOUT_MODE;

import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.routepreparationmenu.cards.MapBaseCard;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.enums.PanelsLayoutMode;
import net.osmand.plus.settings.enums.ScreenLayoutMode;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.views.mapwidgets.MapWidgetInfo;
import net.osmand.plus.views.mapwidgets.MapWidgetRegistry;
import net.osmand.plus.views.mapwidgets.WidgetsPanel;
import net.osmand.plus.views.mapwidgets.configure.appearance.WidgetsAppearanceFragment;
import net.osmand.plus.views.mapwidgets.configure.dialogs.PanelsLayoutFragment;
import net.osmand.plus.views.mapwidgets.configure.panel.ConfigureWidgetsFragment;
import net.osmand.util.CollectionUtils;

import java.util.Collections;
import java.util.List;

public class ConfigureWidgetsCard extends MapBaseCard {

	private final MapWidgetRegistry widgetRegistry;
	@Nullable
	private final ScreenLayoutMode layoutMode;

	private final int profileColor;
	private final int defaultIconColor;

	@Override
	public int getCardLayoutId() {
		return R.layout.configure_widgets_card;
	}

	public ConfigureWidgetsCard(@NonNull MapActivity mapActivity, @Nullable ScreenLayoutMode layoutMode) {
		super(mapActivity, false);
		this.layoutMode = layoutMode;
		this.widgetRegistry = mapActivity.getMapLayers().getMapWidgetRegistry();
		this.profileColor = appMode.getProfileColor(nightMode);
		this.defaultIconColor = ColorUtilities.getDefaultIconColor(app, nightMode);
	}

	@Override
	protected void updateContent() {
		TextView title = view.findViewById(R.id.title);
		TextView description = view.findViewById(R.id.description);

		title.setText(R.string.shared_string_widgets);
		description.setText(R.string.configure_screen_widgets_descr);

		ApplicationMode appMode = settings.getApplicationMode();
		List<MapWidgetInfo> widgets = widgetRegistry.getWidgets(mapActivity, appMode, layoutMode);

		setupWidgetGroupView(view.findViewById(R.id.left_panel), widgets, LEFT, appMode);
		setupWidgetGroupView(view.findViewById(R.id.right_panel), widgets, RIGHT, appMode);
		setupWidgetGroupView(view.findViewById(R.id.top_panel), widgets, TOP, appMode);
		setupWidgetGroupView(view.findViewById(R.id.bottom_panel), widgets, BOTTOM, appMode);

		boolean car = layoutMode != null && layoutMode.isCar();
		boolean useSeparateLayouts = settings.USE_SEPARATE_LAYOUTS.get() && !car;
		setupAppearanceButton(appMode, useSeparateLayouts);
		setupPanelsLayout(view.findViewById(R.id.panels_layout), useSeparateLayouts);
		if (car) {
			setupCarPanels();
		}
	}

	// Android Auto shows only the right panel, as one column next to the map
	private void setupCarPanels() {
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.left_panel), false);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.top_panel), false);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.bottom_panel), false);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.appearance_button), false);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.right_panel).findViewById(R.id.short_divider), false);
	}

	private void setupWidgetGroupView(@NonNull View view, @NonNull List<MapWidgetInfo> widgets,
			@NonNull WidgetsPanel panel, @NonNull ApplicationMode appMode) {
		boolean rtl = AndroidUtils.isLayoutRtl(app);
		int count = getWidgetsCount(widgets, panel, appMode);

		ImageView icon = view.findViewById(R.id.icon);
		TextView title = view.findViewById(R.id.title);
		TextView description = view.findViewById(R.id.items_count_descr);

		title.setText(panel.getTitleId(rtl));
		description.setText(String.valueOf(count));

		int iconColor = count > 0 ? profileColor : defaultIconColor;
		icon.setImageDrawable(getPaintedIcon(panel.getIconId(rtl, layoutMode), iconColor));

		view.findViewById(R.id.button_container).setOnClickListener(v -> {
			Bundle args = new Bundle();
			args.putSerializable(SCREEN_LAYOUT_MODE, layoutMode);
			ConfigureWidgetsFragment.showInstance(getMapActivity(), panel, appMode, args);
		});

		view.setTag(panel.name());
		setupListItemBackground(view, appMode);
		AndroidUiHelper.updateVisibility(description, true);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.short_divider), CollectionUtils.equalsToAny(panel, RIGHT, BOTTOM));
	}

	private void setupPanelsLayout(@NonNull View view, boolean useSeparateLayouts) {
		ApplicationMode appMode = settings.getApplicationMode();
		PanelsLayoutMode panelsMode = settings.getPanelsLayoutMode(mapActivity, layoutMode).get();

		ImageView icon = view.findViewById(R.id.icon);
		TextView title = view.findViewById(R.id.title);
		TextView description = view.findViewById(R.id.items_count_descr);

		title.setText(R.string.panels_layout);
		description.setText(panelsMode.toHumanString(app));
		icon.setImageDrawable(getPaintedIcon(panelsMode.getIcon(layoutMode), profileColor));

		view.findViewById(R.id.button_container).setOnClickListener(v -> PanelsLayoutFragment.showInstance(activity, layoutMode));

		setupListItemBackground(view, appMode);
		AndroidUiHelper.updateVisibility(view, useSeparateLayouts);
		AndroidUiHelper.updateVisibility(description, true);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.short_divider), false);
		AndroidUiHelper.updateVisibility(view.findViewById(R.id.long_divider), false);
	}

	private int getWidgetsCount(@NonNull List<MapWidgetInfo> widgets, @NonNull WidgetsPanel panel, @NonNull ApplicationMode appMode) {
		int filter = ENABLED_MODE | AVAILABLE_MODE | MATCHING_PANELS_MODE;
		return widgetRegistry.getFilteredWidgets(widgets, appMode, layoutMode, filter, Collections.singletonList(panel)).size();
	}

	private void setupAppearanceButton(@NonNull ApplicationMode appMode, boolean showShortDivider) {
		View button = view.findViewById(R.id.appearance_button);
		ConfigureButtonsCard.setupButton(button, getString(R.string.shared_string_appearance),
				null, R.drawable.ic_action_appearance, true, nightMode);

		button.setOnClickListener(v -> WidgetsAppearanceFragment.showInstance(getMapActivity(), appMode, layoutMode));

		AndroidUiHelper.updateVisibility(button.findViewById(R.id.compound_button), false);
		AndroidUiHelper.updateVisibility(button.findViewById(R.id.short_divider), showShortDivider);
	}

	private void setupListItemBackground(@NonNull View view, @NonNull ApplicationMode appMode) {
		int color = appMode.getProfileColor(nightMode);
		Drawable background = UiUtilities.getColoredSelectableDrawable(app, color, 0.3f);
		AndroidUtils.setBackground(view.findViewById(R.id.button_container), background);
	}
}