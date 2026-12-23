package net.osmand.plus.mapcontextmenu.editors.icon;

import androidx.annotation.NonNull;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.configmap.tracks.appearance.favorite.FavoriteAppearanceController;
import net.osmand.plus.mapcontextmenu.editors.icon.data.IconsCategory;

import java.util.ArrayList;
import java.util.List;

public class FavoriteEditorIconController extends EditorIconController {

	private final FavoriteAppearanceController favoriteAppearanceController;

	public static final String PROCESS_ID = "favorite_editor_process_select_icon";

	public FavoriteEditorIconController(@NonNull OsmandApplication app, @NonNull FavoriteAppearanceController favoriteAppearanceController) {
		super(app);
		this.favoriteAppearanceController = favoriteAppearanceController;
	}

	@Override
	protected void initOriginalCategory() {
		List<String> iconKeys = new ArrayList<>();
		categories.add(new IconsCategory(ORIGINAL_KEY, app.getString(R.string.shared_string_original), iconKeys, true));
	}

	@Override
	public void setSelectedCategory(@NonNull IconsCategory category) {
		super.setSelectedCategory(category);
		if (ORIGINAL_KEY.equals(category.getKey())) {
			if (iconsPaletteListener != null) {
				iconsPaletteListener.onIconSelectedFromPalette(null);
			}
		} else if (getSelectedIconKey() != null) {
			onIconSelectedFromPalette(getSelectedIconKey(), null);
		} else if (getSelectedIconKey() == null) {
			onIconSelectedFromPalette(favoriteAppearanceController.requireIcon(), null);
			cardController.updateIconsSelection();
		}
	}

	@NonNull
	@Override
	protected EditorIconCardController createCardController() {
		return new EditorIconCardController(app, this) {

			@NonNull
			@Override
			public String getCardTitle() {
				return app.getString(R.string.shared_string_icon);
			}
		};
	}
}
