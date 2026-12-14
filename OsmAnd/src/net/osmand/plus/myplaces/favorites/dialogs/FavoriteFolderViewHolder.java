package net.osmand.plus.myplaces.favorites.dialogs;

import android.view.View;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.plus.myplaces.favorites.FavoriteFolder;
import net.osmand.plus.myplaces.favorites.FavoriteFolderFormatter;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.myplaces.favorites.dialogs.FavoriteFoldersAdapter.FavoriteAdapterListener;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.utils.UiUtilities;

public class FavoriteFolderViewHolder extends RecyclerView.ViewHolder {

	protected final OsmandApplication app;
	protected final UiUtilities uiUtilities;
	private final FavoriteFolderAppearance appearance;

	protected final TextView title;
	protected final TextView description;
	protected final ImageView icon;
	protected final CompoundButton checkbox;
	protected final View checkboxContainer;
	protected final View menuButton;
	protected final View divider;
	protected final View fullDivider;

	protected final boolean nightMode;

	public FavoriteFolderViewHolder(@NonNull View view, boolean nightMode) {
		super(view);
		this.nightMode = nightMode;
		app = (OsmandApplication) view.getContext().getApplicationContext().getApplicationContext();
		uiUtilities = app.getUIUtilities();
		appearance = new FavoriteFolderAppearance(app);

		title = view.findViewById(R.id.title);
		description = view.findViewById(R.id.description);
		icon = view.findViewById(R.id.icon);
		checkbox = view.findViewById(R.id.checkbox);
		checkboxContainer = view.findViewById(R.id.checkbox_container);
		menuButton = view.findViewById(R.id.menu_button);
		divider = view.findViewById(R.id.divider);
		fullDivider = view.findViewById(R.id.full_divider);

		setupSelectionMode();
	}

	private void setupSelectionMode() {
		AndroidUiHelper.updateVisibility(menuButton, true);
		AndroidUiHelper.updateVisibility(checkboxContainer, false);
		AndroidUiHelper.updateVisibility(itemView.findViewById(R.id.direction_icon), false);
		UiUtilities.setupCompoundButton(nightMode, ColorUtilities.getActiveColor(app, nightMode), checkbox);
	}

	public void bindView(@NonNull FavoriteGroup group, boolean showDivider, boolean showFullDivider, boolean selectionMode, FavoriteAdapterListener listener) {
		itemView.setOnLongClickListener(v -> {
			listener.onItemLongClick(group);
			return true;
		});
		itemView.setOnClickListener(v -> listener.onItemSingleClick(group));
		menuButton.setOnClickListener(v -> listener.onActionButtonClick(group, menuButton));

		title.setText(FavoriteFolderFormatter.getDisplayName(app, group.getName()));
		boolean visible = app.getFavoriteFolderVisibility().isVisible(group.getName());
		description.setText(appearance.getDescription(group.getTimeModified(), group.getPoints().size(), visible));
		bindAppearance(group, visible);
		AndroidUiHelper.updateVisibility(divider, showDivider);
		AndroidUiHelper.updateVisibility(fullDivider, showFullDivider);

		bindSelectionMode(selectionMode, listener, group);
	}

	public void bindView(@NonNull FavoriteFolder folder, boolean showDivider, boolean showFullDivider,
	                     boolean selectionMode, FavoriteAdapterListener listener) {
		itemView.setOnLongClickListener(v -> {
			listener.onItemLongClick(folder);
			return true;
		});
		itemView.setOnClickListener(v -> listener.onItemSingleClick(folder));
		menuButton.setOnClickListener(v -> listener.onActionButtonClick(folder, menuButton));

		title.setText(FavoriteFolderFormatter.getDisplayName(app, folder.getFullPath()));
		description.setText(getFolderDescription(folder));
		bindAppearance(folder);
		AndroidUiHelper.updateVisibility(divider, showDivider);
		AndroidUiHelper.updateVisibility(fullDivider, showFullDivider);

		bindSelectionMode(selectionMode, listener, folder);
	}

	private void bindAppearance(@NonNull FavoriteFolder folder) {
		bindAppearance(folder.getGroup(), app.getFavoriteFolderVisibility().isVisible(folder.getFullPath()));
	}

	private void bindAppearance(@Nullable FavoriteGroup group, boolean visible) {
		appearance.bindTitleAndIcon(title, icon, group, visible, nightMode);
	}

	@NonNull
	private String getFolderDescription(@NonNull FavoriteFolder folder) {
		boolean visible = app.getFavoriteFolderVisibility().isVisible(folder.getFullPath());
		return appearance.getDescription(folder.getSubtreeLastModified(), folder.getSubtreePointsCount(), visible);
	}

	public void bindSelectionMode(boolean selectionMode, @NonNull FavoriteAdapterListener listener, @NonNull FavoriteGroup favoriteFolder) {
		AndroidUiHelper.updateVisibility(checkboxContainer, selectionMode);
		AndroidUiHelper.updateVisibility(menuButton, !selectionMode);

		checkbox.setChecked(listener.isItemSelected(favoriteFolder));
	}

	public void bindSelectionToggle(boolean selectionMode, @NonNull FavoriteAdapterListener listener, @NonNull FavoriteGroup favoriteFolder) {
		if (selectionMode) {
			checkbox.setChecked(listener.isItemSelected(favoriteFolder));
		}
	}

	public void bindSelectionMode(boolean selectionMode, @NonNull FavoriteAdapterListener listener, @NonNull FavoriteFolder folder) {
		AndroidUiHelper.updateVisibility(checkboxContainer, selectionMode);
		AndroidUiHelper.updateVisibility(menuButton, !selectionMode);

		checkbox.setChecked(listener.isItemSelected(folder));
	}

	public void bindSelectionToggle(boolean selectionMode, @NonNull FavoriteAdapterListener listener, @NonNull FavoriteFolder folder) {
		if (selectionMode) {
			checkbox.setChecked(listener.isItemSelected(folder));
		}
	}
}
