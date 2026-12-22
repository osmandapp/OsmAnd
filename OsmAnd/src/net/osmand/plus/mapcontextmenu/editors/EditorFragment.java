package net.osmand.plus.mapcontextmenu.editors;

import net.osmand.shared.gpx.primitives.PointCircle;
import static net.osmand.data.FavouritePoint.DEFAULT_BACKGROUND_TYPE;
import static net.osmand.data.FavouritePoint.DEFAULT_UI_ICON_ID;
import static net.osmand.shared.gpx.GpxUtilities.DEFAULT_ICON_NAME;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.Editable;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver.OnGlobalLayoutListener;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.LayoutRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.widget.Toolbar;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.textfield.TextInputLayout;

import net.osmand.data.BackgroundType;
import net.osmand.data.LatLon;
import net.osmand.plus.gallery.attached.AttachedMediaRowController;
import net.osmand.plus.gallery.data.GalleryKey;
import net.osmand.shared.gpx.primitives.Linkable;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.activities.OsmandActionBarActivity;
import net.osmand.plus.base.BaseFullScreenFragment;
import net.osmand.plus.card.base.multistate.MultiStateCard;
import net.osmand.plus.card.color.palette.solid.ColorsPaletteCard;
import net.osmand.plus.card.color.palette.solid.SolidPaletteController;
import net.osmand.plus.palette.contract.IExternalPaletteListener;
import net.osmand.plus.card.icon.OnIconsPaletteListener;
import net.osmand.plus.mapcontextmenu.editors.controller.EditorColorController;
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconController;
import net.osmand.plus.myplaces.MyPlacesActivity;
import net.osmand.plus.utils.InsetsUtils;
import net.osmand.plus.widgets.dialogbutton.DialogButtonType;
import net.osmand.plus.widgets.dialogbutton.DialogButton;
import net.osmand.plus.widgets.tools.SimpleTextWatcher;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.measurementtool.ExitBottomSheetDialogFragment;
import net.osmand.plus.render.RenderingIcons;
import net.osmand.plus.routepreparationmenu.cards.BaseCard;
import net.osmand.plus.routepreparationmenu.cards.BaseCard.CardListener;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.shared.palette.domain.PaletteItem;
import net.osmand.util.Algorithms;

import java.util.List;

public abstract class EditorFragment extends BaseFullScreenFragment
		implements CardListener, IExternalPaletteListener, OnIconsPaletteListener<String> {

	private static final String COLOR_KEY = "editor_color";
	private static final String ICON_NAME_KEY = "editor_icon_name";
	private static final String BACKGROUND_TYPE_KEY = "editor_background_type";
	private static final String RADIUS_KEY = "editor_circle_radius";
	private static final String CIRCLE_STYLE_KEY = "editor_circle_style";
	private static final String CIRCLE_FILL_KEY = "editor_circle_fill";

	protected ShapesCard shapesCard;
	@Nullable
	protected EditorMediaCardBuilder mediaCardBuilder;

	protected View view;
	protected EditText nameEdit;
	protected TextInputLayout nameCaption;
	private OnGlobalLayoutListener onGlobalLayoutListener;

	private int color;
	protected final ManualAppearanceChanges manualChanges = new ManualAppearanceChanges();
	private boolean selectingIconInPalette;
	private String iconName = DEFAULT_ICON_NAME;
	private BackgroundType backgroundType = DEFAULT_BACKGROUND_TYPE;
	private PointCircle circle = PointCircle.Companion.getNONE();
	@Nullable
	private PointCircleRow circleRow;
	private EditorColorController colorController;
	private EditorIconController iconController;

	private int scrollViewY;
	private int layoutHeightPrevious;
	private boolean touchScrolling;

	protected boolean cancelled;

	@ColorInt
	public int getColor() {
		return color;
	}

	public void setColor(@ColorInt int color) {
		this.color = color;
	}

	public String getIconName() {
		return iconName;
	}

	public void setIconName(@Nullable String iconName) {
		this.iconName = iconName != null ? iconName : DEFAULT_ICON_NAME;
	}

	@DrawableRes
	public int getIconId() {
		return AndroidUtils.getDrawableId(app, iconName, DEFAULT_UI_ICON_ID);
	}

	public void setIcon(@DrawableRes int iconId) {
		String name = RenderingIcons.getBigIconName(iconId);
		iconName = name != null ? name : DEFAULT_ICON_NAME;
	}

	@NonNull
	public BackgroundType getBackgroundType() {
		return backgroundType;
	}

	public void setBackgroundType(@NonNull String typeName) {
		setBackgroundType(BackgroundType.getByTypeName(typeName, DEFAULT_BACKGROUND_TYPE));
	}

	public void setBackgroundType(@NonNull BackgroundType backgroundType) {
		this.backgroundType = backgroundType;
	}

	@NonNull
	public PointCircle getCircle() {
		return circle;
	}

	public void setCircle(@NonNull PointCircle circle) {
		this.circle = circle;
		if (circleRow != null) {
			circleRow.setCircle(circle);
		}
	}

	@Override
	protected boolean isUsedOnMap() {
		return true;
	}

	@Override
	public void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		requireMyActivity().getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
			public void handleOnBackPressed() {
				MapActivity mapActivity = getMapActivity();
				if (mapActivity != null) {
					showExitDialog();
				}
				if (getActivity() instanceof MyPlacesActivity) {
					showExitDialog();
				}
			}
		});
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(COLOR_KEY, color);
		manualChanges.saveState(outState);
		outState.putString(ICON_NAME_KEY, iconName);
		outState.putString(BACKGROUND_TYPE_KEY, backgroundType.getTypeName());
		outState.putDouble(RADIUS_KEY, circle.getRadius());
		outState.putString(CIRCLE_STYLE_KEY, circle.getLineStyle().getTypeName());
		outState.putBoolean(CIRCLE_FILL_KEY, circle.getFilled());
	}

	/**
	 * Restores what the user changed before the fragment was recreated (e.g. on rotation).
	 * A subclass calls it at the end of onCreate(), after it has set the initial values.
	 */
	protected void restoreEditorState(@NonNull Bundle savedInstanceState) {
		if (savedInstanceState.containsKey(COLOR_KEY)) {
			setColor(savedInstanceState.getInt(COLOR_KEY));
			manualChanges.restoreState(savedInstanceState);
			setIconName(savedInstanceState.getString(ICON_NAME_KEY));
			setBackgroundType(savedInstanceState.getString(BACKGROUND_TYPE_KEY, DEFAULT_BACKGROUND_TYPE.getTypeName()));
			setCircle(PointCircle.Companion.create(savedInstanceState.getDouble(RADIUS_KEY),
					savedInstanceState.getString(CIRCLE_STYLE_KEY), savedInstanceState.getBoolean(CIRCLE_FILL_KEY)));
		}
	}

	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
		updateNightMode();
		view = inflate(getLayoutId(), container, false);
		AndroidUtils.addStatusBarPadding21v(requireMyActivity(), view);

		setupToolbar();
		setupScrollListener();
		setupButtons();

		nameCaption = view.findViewById(R.id.name_caption);
		nameEdit = view.findViewById(R.id.name_edit);
		nameEdit.setText(getNameInitValue());
		setupNameChangeListener();
		if (app.accessibilityEnabled()) {
			nameCaption.setFocusable(true);
			nameEdit.setHint(R.string.access_hint_enter_name);
		}

		createIconSelector();
		createColorSelector();
		createShapeSelector();
		createCircleSelector();
		createMediaSelector();
		updateContent();

		return view;
	}

	@Override
	public void onResume() {
		super.onResume();
		MapActivity activity = getMapActivity();
		if (activity != null) {
			activity.disableDrawer();
		}
		if (!InsetsUtils.isEdgeToEdgeSupported()) {
			view.getViewTreeObserver().addOnGlobalLayoutListener(getOnGlobalLayoutListener());
		}
		OsmandActionBarActivity actionBarActivity = getActionBarActivity();
		if (actionBarActivity instanceof MyPlacesActivity myPlacesActivity) {
			ActionBar actionBar = myPlacesActivity.getSupportActionBar();
			if (actionBar != null) {
				actionBar.hide();
			}
		}
	}

	@Override
	public void onPause() {
		super.onPause();
		MapActivity activity = getMapActivity();
		if (activity != null) {
			activity.enableDrawer();
		}
		if (!InsetsUtils.isEdgeToEdgeSupported()) {
			view.getViewTreeObserver().removeOnGlobalLayoutListener(getOnGlobalLayoutListener());
		}
		OsmandActionBarActivity actionBarActivity = getActionBarActivity();
		if (actionBarActivity instanceof MyPlacesActivity myPlacesActivity) {
			ActionBar actionBar = myPlacesActivity.getSupportActionBar();
			if (actionBar != null) {
				actionBar.show();
			}
		}
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		if (mediaCardBuilder != null) {
			mediaCardBuilder.detach();
			mediaCardBuilder = null;
		}
	}

	private void setupToolbar() {
		Toolbar toolbar = view.findViewById(R.id.toolbar);
		toolbar.setTitle(getToolbarTitle());

		int navigationIconColorId = nightMode
				? R.color.active_buttons_and_links_text_dark
				: R.color.icon_color_default_light;
		Drawable navigationIcon = getIcon(getToolbarNavigationIconId(), navigationIconColorId);
		toolbar.setNavigationIcon(navigationIcon);
		toolbar.setNavigationContentDescription(R.string.access_shared_string_navigate_up);
		toolbar.setNavigationOnClickListener(v -> showExitDialog());
	}

	@SuppressLint("ClickableViewAccessibility")
	private void setupScrollListener() {
		ScrollView scrollView = view.findViewById(R.id.editor_scroll_view);
		scrollViewY = scrollView.getScrollY();
		touchScrolling = false;
		scrollView.setOnTouchListener((v, event) -> {
			int action = event.getActionMasked();
			touchScrolling = action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL;
			onScrollViewTouched(v, event);
			return false;
		});
		scrollView.getViewTreeObserver().addOnScrollChangedListener(() -> {
			int scrollY = scrollView.getScrollY();
			if (scrollViewY != scrollY) {
				scrollViewY = scrollY;
				if (touchScrolling) {
					onMainScrollChanged();
				}
			}
		});
	}

	protected void onScrollViewTouched(@NonNull View scrollView, @NonNull MotionEvent event) {
	}

	protected void onMainScrollChanged() {
		hideKeyboard();
		nameEdit.clearFocus();
	}

	protected void setupButtons() {
		DialogButton saveButton = view.findViewById(R.id.right_bottom_button);
		AndroidUiHelper.updateVisibility(saveButton, true);
		saveButton.setOnClickListener(v -> savePressed());
		saveButton.setButtonType(DialogButtonType.PRIMARY);
		saveButton.setTitleId(R.string.shared_string_save);
		AndroidUtils.setBackgroundColor(app, view.findViewById(R.id.bottom_buttons_container), ColorUtilities.getListBgColorId(nightMode));
	}

	protected void setupNameChangeListener() {
		View saveButton = view.findViewById(R.id.right_bottom_button);
		nameEdit.addTextChangedListener(new SimpleTextWatcher() {
			@Override
			public void afterTextChanged(Editable s) {
				checkEnteredName(s.toString(), saveButton);
			}
		});
		checkEnteredName(nameEdit.getText().toString(), saveButton);
	}

	protected void checkEnteredName(@NonNull String name, @NonNull View saveButton) {
		if (name.trim().isEmpty()) {
			nameCaption.setError(app.getString(R.string.please_provide_point_name_error));
			saveButton.setEnabled(false);
		} else {
			nameCaption.setError(null);
			saveButton.setEnabled(true);
		}
	}

	private OnGlobalLayoutListener getOnGlobalLayoutListener() {
		if (onGlobalLayoutListener == null) {
			onGlobalLayoutListener = () -> {
				FragmentActivity activity = getActivity();
				if (activity != null) {
					int layoutHeight = AndroidUtils.resizeViewForKeyboard(activity, view, layoutHeightPrevious);
					if (layoutHeight != layoutHeightPrevious) {
						layoutHeightPrevious = layoutHeight;
					}
				}
			};
		}
		return onGlobalLayoutListener;
	}

	private void createIconSelector() {
		FragmentActivity activity = getActivity();
		if (activity != null) {
			EditorIconController iconController = getIconController();
			ViewGroup iconsCardContainer = view.findViewById(R.id.icons_card_container);
			iconsCardContainer.addView(new MultiStateCard(activity, iconController.getCardController()) {
				@Override
				public int getCardLayoutId() {
					return R.layout.card_select_editor_icon;
				}
			}.build());
		}
	}

	private void createColorSelector() {
		FragmentActivity activity = getActivity();
		if (activity != null) {
			ColorsPaletteCard colorsPaletteCard = new ColorsPaletteCard(activity, getColorController());
			ViewGroup colorsCardContainer = view.findViewById(R.id.colors_card_container);
			colorsCardContainer.addView(colorsPaletteCard.build(view.getContext()));
		}
	}

	private void createShapeSelector() {
		FragmentActivity activity = getActivity();
		if (activity != null) {
			shapesCard = new ShapesCard(activity, getBackgroundType(), getColor());
			shapesCard.setListener(this);
			ViewGroup shapesCardContainer = view.findViewById(R.id.shapes_card_container);
			shapesCardContainer.addView(shapesCard.build(activity));
			updateSelectedShapeText();
		}
	}

	private void createCircleSelector() {
		circleRow = new PointCircleRow(this, view.findViewById(R.id.circle_row), circle, this::getColor, selected -> {
			circle = selected;
			manualChanges.onCircleChanged();
			return kotlin.Unit.INSTANCE;
		});
	}

	private void createMediaSelector() {
		View mediaSection = view.findViewById(R.id.media_card_section);
		MapActivity mapActivity = getMapActivity();
		GalleryKey key = getMediaGalleryKey();
		Linkable target = getMediaTarget();
		LatLon latLon = getMediaLatLon();
		if (mapActivity == null || key == null || target == null || latLon == null) {
			if (mediaSection != null) {
				mediaSection.setVisibility(View.GONE);
			}
			return;
		}
		app.getGalleryHelper().getAttachedMediaRegistry().register(key, target);
		AttachedMediaRowController controller =
				new AttachedMediaRowController(app, key, target, latLon, true);
		mediaCardBuilder = new EditorMediaCardBuilder(mapActivity, nightMode, controller);

		ViewGroup container = view.findViewById(R.id.media_card_container);
		container.addView(mediaCardBuilder.getCardView());
		mediaSection.setVisibility(View.VISIBLE);
		mediaCardBuilder.load();
	}

	@Nullable
	protected GalleryKey getMediaGalleryKey() {
		return null;
	}

	@Nullable
	protected Linkable getMediaTarget() {
		return null;
	}

	@Nullable
	protected LatLon getMediaLatLon() {
		return null;
	}

	@Override
	public void onCardPressed(@NonNull BaseCard card) {
		if (card instanceof ShapesCard) {
			manualChanges.onShapeChanged();
			setBackgroundType(shapesCard.getSelectedShape());
			updateSelectedShapeText();
		}
	}

	@Override
	public void onPaletteItemSelected(@NonNull PaletteItem item) {
		if (item instanceof PaletteItem.Solid solidItem) {
			manualChanges.onColorChanged();
			setColor(solidItem.getColorInt());
			updateContent();
		}
	}

	@Override
	public void onPaletteItemAdded(@Nullable PaletteItem oldItem, @NonNull PaletteItem newItem) {
	}

	@Override
	public void onIconSelectedFromPalette(@Nullable String icon) {
		if (!selectingIconInPalette) {
			manualChanges.onIconChanged();
		}
		setIconName(icon);
		updateContent();
	}

	/**
	 * Shows the current icon as selected in the palette. It is not a choice of the user.
	 */
	protected void selectIconInPalette(@Nullable String categoryKey) {
		selectingIconInPalette = true;
		try {
			getIconController().onIconSelectedFromPalette(getIconName(), categoryKey);
		} finally {
			selectingIconInPalette = false;
		}
	}

	@NonNull
	private SolidPaletteController getColorController() {
		if (colorController == null) {
			PaletteControllers controllers = getPaletteControllers();
			if (controllers.colorController == null) {
				controllers.colorController = new EditorColorController(app, getColor());
			}
			colorController = controllers.colorController;
			colorController.setTargetFragment(this);
			colorController.setPaletteListener(this);
		}
		return colorController;
	}

	@NonNull
	public EditorIconController getIconController() {
		if (iconController == null) {
			PaletteControllers controllers = getPaletteControllers();
			if (controllers.iconController == null) {
				EditorIconController controller = createIconController();
				controller.setSelectedIconKey(iconName);
				controller.setOriginalIconKey(getOriginalIconKey());
				controller.init();
				controllers.iconController = controller;
			}
			iconController = controllers.iconController;
			iconController.setTargetFragment(this);
		}
		return iconController;
	}

	@NonNull
	protected EditorIconController createIconController() {
		return new EditorIconController(app);
	}

	@NonNull
	private PaletteControllers getPaletteControllers() {
		return new ViewModelProvider(this).get(PaletteControllers.class);
	}

	@Nullable
	protected String getOriginalIconKey() {
		return null;
	}

	protected void updateContent() {
		updateSelectedColorText();
		getIconController().updateAccentColor(color);
		shapesCard.updateSelectedShape(color, backgroundType);
		updateSelectedShapeText();
		if (circleRow != null) {
			circleRow.updateView();
		}
	}

	protected void updateSelectedShapeText() {
		((TextView) view.findViewById(R.id.shape_name)).setText(backgroundType.getNameId());
	}

	protected void selectColorInPalette() {
		SolidPaletteController controller = getColorController();
		// only a colour already in the palette is highlighted, a group colour is never added to it
		controller.selectPaletteItemSilently(controller.findPaletteItem(color));
	}

	protected void updateSelectedColorText() {
		SolidPaletteController controller = getColorController();
		((TextView) view.findViewById(R.id.color_name)).setText(controller.getColorName(color));
	}

	@DrawableRes
	protected int getDefaultIconId() {
		String iconName = getDefaultIconName();
		int iconId = RenderingIcons.getBigIconResourceId(iconName);
		return iconId == 0 ? DEFAULT_UI_ICON_ID : iconId;
	}

	@NonNull
	protected String getDefaultIconName() {
		String preselectedIconName = getPreselectedIconName();
		List<String> lastUsedIcons = app.getSettings().LAST_USED_FAV_ICONS.getStringsList();
		if (!Algorithms.isEmpty(preselectedIconName)) {
			return preselectedIconName;
		} else if (!Algorithms.isEmpty(lastUsedIcons)) {
			return lastUsedIcons.get(0);
		}
		return DEFAULT_ICON_NAME;
	}

	protected void addLastUsedIcon(@DrawableRes int iconId) {
		String iconName = RenderingIcons.getBigIconName(iconId);
		if (!Algorithms.isEmpty(iconName)) {
			addLastUsedIcon(iconName);
		}
	}

	protected void addLastUsedIcon(@NonNull String iconName) {
		getIconController().addIconToLastUsed(iconName);
	}

	@Override
	public int getStatusBarColorId() {
		AndroidUiHelper.setStatusBarContentColor(getView(), nightMode);
		return ColorUtilities.getListBgColorId(nightMode);
	}

	public boolean getContentStatusBarNightMode() {
		return nightMode;
	}

	protected void showKeyboard() {
		FragmentActivity activity = getActivity();
		if (activity != null) {
			InputMethodManager inputMethodManager = (InputMethodManager) activity.getSystemService(Activity.INPUT_METHOD_SERVICE);
			if (inputMethodManager != null) {
				inputMethodManager.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0);
			}
		}
	}

	protected void hideKeyboard() {
		FragmentActivity activity = getActivity();
		if (activity != null) {
			AndroidUtils.hideSoftKeyboard(activity, activity.getCurrentFocus());
		}
	}

	protected void savePressed() {
		if (manualChanges.isColorChanged()) {
			getColorController().renewLastUsedTime();
		}
		save(true);
	}

	public void dismiss() {
		hideKeyboard();
		FragmentActivity activity = getActivity();
		if (activity != null) {
			activity.getSupportFragmentManager().popBackStack();
		}
	}

	@DrawableRes
	protected int getToolbarNavigationIconId() {
		return AndroidUtils.getNavigationIconResId(app);
	}

	@Nullable
	protected abstract PointEditor getEditor();

	@LayoutRes
	protected abstract int getLayoutId();

	@NonNull
	protected abstract String getToolbarTitle();

	@Nullable
	public abstract String getNameInitValue();

	@ColorInt
	protected abstract int getDefaultColor();

	protected abstract boolean wasSaved();

	protected abstract void save(boolean needDismiss);

	@Nullable
	protected String getPreselectedIconName() {
		PointEditor editor = getEditor();
		return editor != null ? editor.getPreselectedIconName() : null;
	}

	@NonNull
	protected String getNameTextValue() {
		return nameEdit.getText().toString().trim();
	}

	public void showExitDialog() {
		hideKeyboard();
		if (wasSaved()) {
			exitEditing();
		} else {
			FragmentActivity activity = getActivity();
			if (activity != null) {
				FragmentManager manager = activity.getSupportFragmentManager();
				String message = getString(R.string.exit_without_saving_warning);
				ExitBottomSheetDialogFragment.showInstance(manager, this, message);
			}
		}
	}

	@Override
	public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode == ExitBottomSheetDialogFragment.REQUEST_CODE) {
			if (resultCode == ExitBottomSheetDialogFragment.EXIT_RESULT_CODE) {
				exitEditing();
			} else if (resultCode == ExitBottomSheetDialogFragment.SAVE_RESULT_CODE) {
				savePressed();
			}
		}
	}

	public void exitEditing() {
		cancelled = true;
		dismiss();
	}

	/**
	 * Keeps the palette controllers of the editor over a rotation: an open "All colors" or
	 * "All icons" screen keeps the same controller, so what is picked there reaches the new editor.
	 */
	public static class PaletteControllers extends ViewModel {
		private EditorColorController colorController;
		private EditorIconController iconController;
	}
}
