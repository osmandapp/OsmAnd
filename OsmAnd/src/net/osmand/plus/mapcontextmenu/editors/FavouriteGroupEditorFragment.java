package net.osmand.plus.mapcontextmenu.editors;

import android.os.Bundle;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.fragment.app.FragmentManager;

import net.osmand.shared.gpx.GpxUtilities.PointsGroup;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.mapcontextmenu.editors.SelectPointsCategoryBottomSheet.CategorySelectionListener;
import net.osmand.plus.mapcontextmenu.editors.icon.EditorIconController;
import net.osmand.plus.mapcontextmenu.editors.icon.FolderEditorIconController;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.shared.favorites.FavoriteFolderPath;
import net.osmand.util.Algorithms;

public class FavouriteGroupEditorFragment extends GroupEditorFragment {

	private FavouritesHelper favouritesHelper;

	@Nullable
	private FavoriteGroup favoriteGroup;
	@Nullable
	private String parentFolderPath;
	private boolean launchPrevIntent;

	@ColorInt
	@Override
	public int getDefaultColor() {
		return ContextCompat.getColor(requireContext(), R.color.color_favorite);
	}

	@Nullable
	@Override
	protected PointEditor getEditor() {
		MapActivity activity = getMapActivity();
		if (activity != null) {
			return activity.getContextMenu().getFavoritePointEditor();
		}
		return null;
	}

	@Override
	protected void applyToPointEditor(@NonNull PointsGroup pointsGroup) {
		FragmentActivity activity = getActivity();
		if (activity == null || activity instanceof MapActivity) {
			super.applyToPointEditor(pointsGroup);
		} else {
			FavoritePointEditorFragment.setPointsGroupOutsideMap(activity, pointsGroup);
		}
	}

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		favouritesHelper = app.getFavoritesHelper();

		if (pointsGroup != null) {
			favoriteGroup = favouritesHelper.getGroup(pointsGroup.getName());
		}
	}

	@NonNull
	@Override
	protected EditorIconController createIconController() {
		return new FolderEditorIconController(app);
	}

	@Override
	protected boolean isCategoryExists(@NonNull String name) {
		return favouritesHelper.groupExists(getFullGroupName(name));
	}

	@Override
	public void addNewGroup() {
		FavoriteGroup favoriteGroup = favouritesHelper.addFavoriteGroup(getFullGroupName(groupName), getColor(), getIconName(), getBackgroundType());
		pointsGroup = favoriteGroup.toPointsGroup(app);
	}

	@Override
	public void editPointsGroup(boolean updatePoints) {
		if (favoriteGroup != null) {
			favouritesHelper.updateGroupColor(favoriteGroup, getColor(), updatePoints, false);
			favouritesHelper.updateGroupIconName(favoriteGroup, getIconName(), updatePoints, false);
			favouritesHelper.updateGroupBackgroundType(favoriteGroup, getBackgroundType(), updatePoints, false);
			favouritesHelper.updateGroupName(favoriteGroup, getNameTextValue(), false);

			favouritesHelper.saveCurrentPointsIntoFile(true);
			saved = true;
		}
		dismiss();
	}

	@Override
	protected int getEditToolbarTitleId() {
		return R.string.edit_folder;
	}

	@Override
	protected int getAddToolbarTitleId() {
		return R.string.add_new_folder;
	}

	@Override
	protected int getNameHintId() {
		return R.string.favorite_folder_name;
	}

	@Override
	protected int getDuplicateNameErrorId() {
		return R.string.favorite_folder_duplicate_message;
	}

	@Nullable
	@Override
	protected String getInvalidNameError(@NonNull String trimmedName) {
		return pointsGroup != null || trimmedName.isEmpty() || FavoriteFolderPath.isValidSegment(trimmedName)
				? null
				: getString(R.string.favorite_folder_invalid_name, FavoriteFolderPath.SUBFOLDER_PLACEHOLDER);
	}

	@NonNull
	private String getFullGroupName(@NonNull String name) {
		if (Algorithms.isEmpty(parentFolderPath)) {
			return name;
		}
		return parentFolderPath + FavoriteFolderPath.DELIMITER + name;
	}

	@Override
	public void onDestroy() {
		MapActivity mapActivity = getMapActivity();
		if (launchPrevIntent && mapActivity != null && !mapActivity.isChangingConfigurations()) {
			mapActivity.launchPrevActivityIntent();
		}
		super.onDestroy();
	}

	public static void showInstance(@NonNull FragmentManager manager,
	                                @Nullable PointsGroup pointsGroup,
	                                @Nullable CategorySelectionListener listener,
	                                boolean launchPrevIntent) {
		showInstance(manager, pointsGroup, listener, launchPrevIntent, null, null);
	}

	// a target fragment, unlike a listener of this retained editor, leads to the list recreated after a rotation
	public static void showInstance(@NonNull FragmentManager manager,
	                                @Nullable String parentFolderPath,
	                                @NonNull Fragment target) {
		showInstance(manager, null, null, false, parentFolderPath, target);
	}

	private static void showInstance(@NonNull FragmentManager manager,
	                                 @Nullable PointsGroup pointsGroup,
	                                 @Nullable CategorySelectionListener listener,
	                                 boolean launchPrevIntent,
	                                 @Nullable String parentFolderPath,
	                                 @Nullable Fragment target) {
		if (AndroidUtils.isFragmentCanBeAdded(manager, TAG)) {
			FavouriteGroupEditorFragment fragment = new FavouriteGroupEditorFragment();
			fragment.listener = listener;
			fragment.pointsGroup = pointsGroup;
			fragment.parentFolderPath = parentFolderPath;
			fragment.launchPrevIntent = launchPrevIntent;
			fragment.setTargetFragment(target, 0);
			fragment.setRetainInstance(true);
			manager.beginTransaction()
					.add(R.id.fragmentContainer, fragment, TAG)
					.addToBackStack(TAG)
					.commitAllowingStateLoss();
		}
	}

	@Override
	public String getAnalyticsScreen() {
		return "favourite_group_editor";
	}
}