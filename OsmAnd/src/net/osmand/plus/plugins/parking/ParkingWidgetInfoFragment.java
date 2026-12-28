package net.osmand.plus.plugins.parking;

import static net.osmand.plus.views.mapwidgets.WidgetType.PARKING;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.R;
import net.osmand.plus.plugins.parking.ParkingWidgetState.ParkingWidgetMode;
import net.osmand.plus.settings.backend.preferences.OsmandPreference;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.views.mapwidgets.configure.settings.BaseSimpleWidgetInfoFragment;
import net.osmand.plus.widgets.alert.AlertDialogData;
import net.osmand.plus.widgets.alert.SingleSelectionDialogFragment;

public class ParkingWidgetInfoFragment extends BaseSimpleWidgetInfoFragment {

	private static final String SELECTED_MODE_KEY = "selected_mode";
	private static final String MODE_REQUEST_KEY = "parking_mode_request_key";

	@Nullable
	private OsmandPreference<ParkingWidgetMode> modePreference;
	private int selectedMode;

	@Override
	protected void initParams(@NonNull Bundle bundle) {
		super.initParams(bundle);
		if (widgetInfo != null && widgetInfo.widget instanceof ParkingMapWidget widget) {
			modePreference = widget.getWidgetState().getModePreference();
			selectedMode = bundle.getInt(SELECTED_MODE_KEY, modePreference.getModeValue(appMode).ordinal());
		}
	}

	@Override
	protected void setupMainContent(@NonNull ViewGroup container) {
		if (modePreference == null) {
			return;
		}
		View modeButton = inflate(R.layout.bottom_sheet_item_with_descr_72dp, container);
		ImageView icon = container.findViewById(R.id.icon);
		TextView title = container.findViewById(R.id.title);
		TextView description = container.findViewById(R.id.description);

		icon.setImageDrawable(getIcon(PARKING.getIconId(nightMode)));
		title.setText(R.string.shared_string_shows);
		description.setText(ParkingWidgetMode.values()[selectedMode].titleId);
		modeButton.setOnClickListener(v -> showModeDialog());
		modeButton.setBackground(getPressedStateDrawable());

		SingleSelectionDialogFragment.setResultListener(this, MODE_REQUEST_KEY, index -> {
			selectedMode = index;
			description.setText(ParkingWidgetMode.values()[selectedMode].titleId);
		});
	}

	private void showModeDialog() {
		ParkingWidgetMode[] modes = ParkingWidgetMode.values();
		CharSequence[] items = new CharSequence[modes.length];
		for (int i = 0; i < modes.length; i++) {
			items[i] = getString(modes[i].titleId);
		}
		AlertDialogData dialogData = new AlertDialogData(requireContext(), nightMode)
				.setTitle(R.string.shared_string_shows)
				.setControlsColor(ColorUtilities.getAppModeColor(app, nightMode));

		SingleSelectionDialogFragment.showInstance(this, MODE_REQUEST_KEY, dialogData, items, selectedMode);
	}

	@Override
	protected void applySettings() {
		if (modePreference != null) {
			modePreference.setModeValue(appMode, ParkingWidgetMode.values()[selectedMode]);
		}
		super.applySettings();
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(SELECTED_MODE_KEY, selectedMode);
	}

	@Override
	public String getAnalyticsScreen() {
		return "parking_widget_info";
	}
}
