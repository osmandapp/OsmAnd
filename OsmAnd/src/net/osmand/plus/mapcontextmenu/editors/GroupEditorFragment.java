package net.osmand.plus.mapcontextmenu.editors;

import static net.osmand.data.FavouritePoint.DEFAULT_BACKGROUND_TYPE;

import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver.OnGlobalLayoutListener;

import androidx.annotation.ColorRes;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.myplaces.MyPlacesActivity;
import net.osmand.plus.utils.InsetTarget;
import net.osmand.plus.utils.InsetTarget.Type;
import net.osmand.plus.utils.InsetTargetsCollection;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.widgets.ui.SegmentedList;
import net.osmand.shared.gpx.GpxUtilities.PointsGroup;
import net.osmand.data.BackgroundType;
import net.osmand.plus.R;
import net.osmand.plus.mapcontextmenu.editors.SelectPointsCategoryBottomSheet.CategorySelectionListener;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.util.Algorithms;

public abstract class GroupEditorFragment extends EditorFragment {

	public static final String TAG = GroupEditorFragment.class.getName();

	protected String groupName;
	protected PointsGroup pointsGroup;
	protected CategorySelectionListener listener;

	protected boolean saved;
	private boolean nameEntered;

	@Override
	protected int getLayoutId() {
		return R.layout.category_editor_fragment;
	}

	/**
	 * The screen is a Material 3 one, unlike the point editor that shares EditorFragment with it.
	 * The colour, icon and shape cards inflate themselves with the old theme, as on other screens.
	 */
	@NonNull
	@Override
	public LayoutInflater getThemedInflater() {
		Context context = UiUtilities.getThemedContext(requireContext(), nightMode,
				R.style.OsmandMaterialLightTheme, R.style.OsmandMaterialDarkTheme);
		return LayoutInflater.from(context);
	}

	@Override
	public InsetTargetsCollection getInsetTargets() {
		InsetTargetsCollection collection = super.getInsetTargets();
		// sides only: bottom_buttons_container below the scroll view takes the bottom inset
		collection.add(InsetTarget.createHorizontalLandscape(R.id.editor_scroll_view));
		if (getActionBarActivity() instanceof MyPlacesActivity) {
			collection.removeType(Type.ROOT_INSET);
		}
		return collection;
	}

	@ColorRes
	@Override
	public int getStatusBarColorId() {
		super.getStatusBarColorId();
		return nightMode ? R.color.surface_dark : R.color.surface_light;
	}

	@Override
	@DrawableRes
	protected int getToolbarNavigationIconId() {
		return R.drawable.ic_action_close;
	}

	@NonNull
	@Override
	protected String getToolbarTitle() {
		return getString(pointsGroup != null ? getEditToolbarTitleId() : getAddToolbarTitleId());
	}

	@Nullable
	@Override
	public String getNameInitValue() {
		return groupName;
	}

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);

		if (pointsGroup != null) {
			groupName = pointsGroup.getName();
			setColor(pointsGroup.getColor());
			setIconName(pointsGroup.getIconName());
			setBackgroundType(BackgroundType.getByTypeName(pointsGroup.getBackgroundType(), DEFAULT_BACKGROUND_TYPE));
		} else {
			setColor(getDefaultColor());
		}
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		super.onCreateView(inflater, container, savedInstanceState);

		SegmentedList.apply(view.findViewById(R.id.appearance_group));
		setupCategoryNameTextBox();
		setupCategoryNameEditText();

		return view;
	}

	private void setupCategoryNameTextBox() {
		nameCaption.setHint(getString(getNameHintId()));
		nameCaption.setStartIconTintList(ColorStateList.valueOf(getColor()));
	}

	private void setupCategoryNameEditText() {
		if (Algorithms.isEmpty(groupName) || isCategoryExists(groupName)) {
			nameEdit.requestFocus();
			showKeyboardOnOpen();
		}
	}

	/**
	 * The name field is connected to the input method only after its first layout in the window.
	 * showSoftInput() posted from onCreateView() runs before that and is dropped
	 * ("Ignoring showSoftInput() as view is not served"), so the keyboard never opened.
	 */
	private void showKeyboardOnOpen() {
		nameEdit.getViewTreeObserver().addOnGlobalLayoutListener(new OnGlobalLayoutListener() {
			@Override
			public void onGlobalLayout() {
				nameEdit.getViewTreeObserver().removeOnGlobalLayoutListener(this);
				FragmentActivity activity = getActivity();
				if (activity != null && nameEdit.hasFocus()) {
					AndroidUtils.softKeyboardDelayed(activity, nameEdit);
				}
			}
		});
	}

	protected abstract void addNewGroup();

	protected abstract void editPointsGroup(boolean updatePoints);

	protected abstract boolean isCategoryExists(@NonNull String name);

	protected int getEditToolbarTitleId() {
		return R.string.edit_category;
	}

	protected int getAddToolbarTitleId() {
		return R.string.favorite_category_add_new_title;
	}

	protected int getNameHintId() {
		return R.string.favorite_category_name;
	}

	protected int getDuplicateNameErrorId() {
		return R.string.favorite_category_dublicate_message;
	}

	@Nullable
	protected String getInvalidNameError(@NonNull String trimmedName) {
		return null;
	}

	@Override
	protected void setupButtons() {
		view.findViewById(R.id.right_bottom_button).setOnClickListener(v -> savePressed());
	}

	@Override
	protected void checkEnteredName(@NonNull String name, @NonNull View saveButton) {
		String trimmedName = name.trim();
		String invalidNameError = getInvalidNameError(trimmedName);
		nameEntered |= !name.isEmpty();
		if (trimmedName.isEmpty()) {
			// no error before anything was typed: on open, nor when a rotation restores the empty field
			nameCaption.setError(nameEntered ? app.getString(R.string.please_provide_point_name_error) : null);
			saveButton.setEnabled(false);
		} else if (invalidNameError != null) {
			nameCaption.setError(invalidNameError);
			saveButton.setEnabled(false);
		} else if (pointsGroup == null && isCategoryExists(trimmedName)) {
			nameCaption.setError(getString(getDuplicateNameErrorId()));
			saveButton.setEnabled(false);
		} else {
			nameCaption.setError(null);
			saveButton.setEnabled(true);
		}
		groupName = trimmedName;
	}

	@Override
	protected void updateContent() {
		super.updateContent();
		nameCaption.setStartIconTintList(ColorStateList.valueOf(getColor()));
	}

	@Override
	protected void savePressed() {
		if (pointsGroup != null) {
			PointEditor editor = getEditor();
			FragmentActivity activity = getActivity();
			if (editor != null && activity != null) {
				String tag = editor.getFragmentTag();
				FragmentManager manager = activity.getSupportFragmentManager();
				SaveGroupConfirmationBottomSheet.showInstance(manager, this, tag, pointsGroup.getPoints().size());
			}
		} else {
			save(true);
		}
	}

	@Override
	protected void save(boolean needDismiss) {
		if (pointsGroup == null) {
			addNewGroup();
		}
		applyToPointEditor(pointsGroup);
		Fragment target = getTargetFragment();
		CategorySelectionListener selectionListener = target instanceof CategorySelectionListener l ? l : listener;
		if (selectionListener != null) {
			selectionListener.onCategorySelected(pointsGroup);
		}
		if (needDismiss) {
			dismiss();
		}
		saved = true;
	}

	protected void applyToPointEditor(@NonNull PointsGroup pointsGroup) {
		PointEditor editor = getEditor();
		if (editor != null) {
			editor.setPointsGroup(pointsGroup);
		}
	}

	@Override
	protected boolean wasSaved() {
		return saved;
	}
}