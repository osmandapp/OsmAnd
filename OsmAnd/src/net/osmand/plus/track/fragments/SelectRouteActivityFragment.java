package net.osmand.plus.track.fragments;

import static net.osmand.plus.base.dialog.data.DialogExtra.TITLE;

import android.os.Bundle;
import android.text.Editable;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.Toolbar;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.R;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.fragments.customizable.CustomizableSingleSelectionDialogFragment;
import net.osmand.plus.track.fragments.controller.SelectRouteActivityController;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.InsetTarget;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.plus.widgets.tools.SimpleTextWatcher;

public class SelectRouteActivityFragment extends CustomizableSingleSelectionDialogFragment {

	private SelectRouteActivityController controller;
	private View searchContainer;
	private Toolbar toolbar;
	private MenuItem searchItem;
	protected View clearSearchQueryButton;
	protected EditText searchEditText;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		controller = SelectRouteActivityController.getExistedInstance(app);
		if (controller == null) {
			dismiss();
		}
	}

	@Override
	protected boolean isBackPressedCallbackEnabled() {
		return true;
	}

	@Override
	protected void handleBackPressed() {
		onBackPressed();
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		View view = super.onCreateView(inflater, container, savedInstanceState);
		setupSearch(view);
		onScreenModeChanged();
		return view;
	}

	@Override
	public InsetTargetsCollection getInsetTargets() {
		InsetTargetsCollection collection = super.getInsetTargets();
		collection.replace(InsetTarget.createScrollable(R.id.recycler_view));
		return collection;
	}

	@Override
	protected void setupToolbar(@NonNull View view) {
		View appbar = view.findViewById(R.id.appbar);
		ViewCompat.setElevation(appbar, 5.0f);
		appbar.setBackgroundColor(ColorUtilities.getAppBarColor(app, nightMode));
		setStatusBarBackgroundColor(ColorUtilities.getStatusBarColor(app, nightMode));

		toolbar = view.findViewById(R.id.toolbar);
		toolbar.setNavigationOnClickListener((v) -> onBackPressed());
		searchItem = addToolbarAction(toolbar, R.string.shared_string_search,
				getIcon(R.drawable.ic_action_search_dark), () -> controller.enterSearchMode());
	}

	private void onBackPressed() {
		FragmentActivity activity = getActivity();
		if (activity != null) {
			AndroidUtils.hideSoftKeyboard(activity, searchEditText);
		}
		if (controller.isInSearchMode()) {
			searchEditText.setText("");
			controller.exitSearchMode();
		} else {
			dismiss();
		}
	}

	private void setupSearch(@NonNull View view) {
		searchContainer = view.findViewById(R.id.search_container);
		clearSearchQueryButton = searchContainer.findViewById(R.id.clearButton);
		clearSearchQueryButton.setVisibility(View.GONE);
		searchEditText = searchContainer.findViewById(R.id.searchEditText);
		searchEditText.setHint(R.string.poi_filter_by_name);
		searchEditText.setTextColor(ColorUtilities.getColor(app, R.color.card_and_list_background_light));
		searchEditText.setHintTextColor(ColorUtilities.getColor(app, R.color.white_50_transparent));
		searchEditText.addTextChangedListener(new SimpleTextWatcher() {
			@Override
			public void afterTextChanged(Editable query) {
				controller.searchActivities(query.toString());
				AndroidUiHelper.updateVisibility(clearSearchQueryButton, query.length() > 0);
			}
		});
		searchEditText.setOnFocusChangeListener((v, hasFocus) -> {
			if (hasFocus) {
				searchEditText.setSelection(searchEditText.getText().length());
				AndroidUtils.showSoftKeyboard(requireActivity(), v);
			} else {
				AndroidUtils.hideSoftKeyboard(requireActivity(), v);
			}
		});
		clearSearchQueryButton.setOnClickListener((v) -> {
			controller.clearSearchQuery();
			searchEditText.setText(null);
		});
	}

	public void onScreenModeChanged() {
		boolean inSearchMode = controller.isInSearchMode();
		AndroidUiHelper.updateVisibility(searchContainer, inSearchMode);
		searchItem.setVisible(!inSearchMode);
		toolbar.setTitle(inSearchMode ? null : (String) displayData.getExtra(TITLE));
		toolbar.setNavigationIcon(getNavigationIconId());
		if (inSearchMode) {
			searchEditText.requestFocus();
		}
		View view = getView();
		if (view != null) {
			updateContent(view);
		}
	}

	private void setStatusBarBackgroundColor(@ColorInt int color) {
		Window window = requireDialog().getWindow();
		if (window != null) {
			AndroidUiHelper.setStatusBarContentColor(window.getDecorView(), true);
			AndroidUiHelper.setStatusBarColor(window, color);
		}
	}

	@DrawableRes
	private int getNavigationIconId() {
		return controller.isInSearchMode() ? AndroidUtils.getNavigationIconResId(app) : R.drawable.ic_action_close;
	}

	@Override
	protected int getLayoutId() {
		return R.layout.fragment_select_route_activity;
	}

	public static boolean showInstance(@NonNull FragmentManager fragmentManager,
	                                   @NonNull ApplicationMode appMode, @NonNull String processId) {
		if (AndroidUtils.isFragmentCanBeAdded(fragmentManager, TAG)) {
			SelectRouteActivityFragment fragment = new SelectRouteActivityFragment();
			fragment.setProcessId(processId);
			fragment.setAppMode(appMode);
			fragment.show(fragmentManager, TAG);
			return true;
		}
		return false;
	}

	@Override
	public String getAnalyticsScreen() {
		return "select_route_activity";
	}
}
