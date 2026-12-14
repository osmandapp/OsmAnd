package net.osmand.plus.mapmarkers;

import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.snackbar.Snackbar;

import net.osmand.plus.R;
import net.osmand.plus.mapmarkers.adapters.FavouritesGroupsAdapter;
import net.osmand.plus.mapmarkers.adapters.GroupsAdapter;
import net.osmand.plus.myplaces.favorites.FavoriteFolderFormatter;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.myplaces.favorites.FavoritesListener;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.UiUtilities;

public class AddFavouritesGroupBottomSheetDialogFragment extends AddGroupBottomSheetDialogFragment {

	private FavouritesHelper favouritesHelper;

	private FavoritesListener listener;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		favouritesHelper = app.getFavoritesHelper();
	}

	@Override
	public void onPause() {
		super.onPause();
		if (listener != null) {
			favouritesHelper.removeListener(listener);
			listener = null;
		}
	}

	@Override
	public GroupsAdapter createAdapter() {
		if (!favouritesHelper.isFavoritesLoaded()) {
			favouritesHelper.addListener(listener = new FavoritesListener() {
				@Override
				public void onFavoritesLoaded() {
					if (adapter != null) {
						adapter.notifyDataSetChanged();
					}
				}
			});
		}
		return new FavouritesGroupsAdapter(getContext(), favouritesHelper.getFavoriteGroups());
	}

	@Override
	protected void onItemClick(int position) {
		FavoriteGroup favoriteGroup = favouritesHelper.getFavoriteGroups().get(position - 1);
		if (!app.getFavoriteFolderVisibility().isVisible(favoriteGroup.getName())) {
			String shownParent = favouritesHelper.updateFolderVisibility(favoriteGroup.getName(), true, true, false);
			if (shownParent != null) {
				showParentShownSnackbar(shownParent);
			}
		}
		app.getMapMarkersHelper().addOrEnableGroup(favoriteGroup);
		dismiss();
	}

	private void showParentShownSnackbar(@NonNull String parentPath) {
		Fragment fragment = getParentFragment();
		View view = fragment != null ? fragment.getView() : null;
		if (view != null) {
			String folderName = FavoriteFolderFormatter.getBreadcrumb(app, parentPath);
			Snackbar snackbar = Snackbar.make(view, getString(R.string.favorite_parent_folder_shown, folderName), Snackbar.LENGTH_LONG);
			UiUtilities.setupSnackbar(snackbar, nightMode);
			snackbar.show();
		}
	}

	public static void showInstance(@NonNull FragmentManager childFragmentManager) {
		if (AndroidUtils.isFragmentCanBeAdded(childFragmentManager, TAG)) {
			AddGroupBottomSheetDialogFragment fragment = new AddFavouritesGroupBottomSheetDialogFragment();
			fragment.setUsedOnMap(false);
			fragment.setRetainInstance(true);
			fragment.show(childFragmentManager, TAG);
		}
	}
}
