package net.osmand.plus.mapcontextmenu.editors.icon;

import static net.osmand.plus.mapcontextmenu.editors.icon.EditorIconController.ORIGINAL_KEY;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.FragmentActivity;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.card.base.multistate.BaseMultiStateCardController;
import net.osmand.plus.card.base.multistate.CardState;
import net.osmand.plus.card.base.simple.DescriptionCard;
import net.osmand.plus.card.icon.IconsPaletteCard;
import net.osmand.plus.card.icon.IconsPaletteController;
import net.osmand.plus.card.icon.IconsPaletteElements;
import net.osmand.plus.mapcontextmenu.editors.icon.data.IconsCategory;
import net.osmand.plus.utils.UiUtilities;

import java.util.ArrayList;
import java.util.List;

public class EditorIconCardController extends BaseMultiStateCardController {

	private final EditorIconController centralController;
	protected IconsPaletteController<String> paletteController;

	public EditorIconCardController(@NonNull OsmandApplication app,
	                                @NonNull EditorIconController centralController) {
		super(app);
		this.centralController = centralController;
		this.selectedState = findCardState(centralController.getSelectedCategory());
		initPaletteController();
	}

	@NonNull
	@Override
	protected List<CardState> collectSupportedCardStates() {
		boolean previousCategoryIsTop = false;
		List<CardState> result = new ArrayList<>();
		for (IconsCategory category : centralController.getCategories()) {
			CardState cardState = new CardState(category.getTranslation());
			cardState.setTag(category);
			cardState.setShowTopDivider(previousCategoryIsTop && !category.isTopCategory());
			previousCategoryIsTop = category.isTopCategory();
			result.add(cardState);
		}
		return result;
	}

	@Override
	protected void onSelectCardState(@NonNull CardState cardState) {
		centralController.setSelectedCategory((IconsCategory) cardState.getTag());
	}

	public void updateSelectedCardState() {
		selectedState = findCardState(centralController.getSelectedCategory());
		if (card != null) {
			card.updateSelectedCardState();
		}
	}

	public void updateIconsSelection() {
		String iconKey = centralController.getSelectedIconKey();
		if (!paletteController.isSelectedIcon(iconKey)) {
			paletteController.onSelectIconFromPalette(iconKey);
		}
	}

	@NonNull
	@Override
	public String getCardTitle() {
		return app.getString(R.string.select_icon_profile_dialog_title);
	}

	@NonNull
	@Override
	public String getCardStateSelectorTitle() {
		IconsCategory selectedCategory = (IconsCategory) selectedState.getTag();
		return selectedCategory != null ? selectedCategory.getTranslation() : "";
	}

	@Override
	public void onBindCardContent(@NonNull FragmentActivity activity, @NonNull ViewGroup container,
	                              boolean nightMode, boolean usedOnMap) {
		container.removeAllViews();
		List<String> iconKeys = getSelectedCategoryIconKeys();
		IconsCategory selectedCategory = (IconsCategory) selectedState.getTag();
		if (selectedCategory != null && ORIGINAL_KEY.equals(selectedCategory.getKey()) && iconKeys.isEmpty()) {
			// "Original" without an icon of its own: each point keeps its icon
			LayoutInflater inflater = UiUtilities.getInflater(activity, nightMode);
			inflater.inflate(R.layout.list_item_divider_with_padding_basic, container, true);
			container.addView(new DescriptionCard(activity, R.string.original_icon_description).build());
		} else {
			paletteController.setIcons(iconKeys);
			paletteController.setSelectedIcon(getSelectedIconKey());
			container.addView(new IconsPaletteCard<>(activity, paletteController, usedOnMap).build());
		}
	}

	@NonNull
	protected List<String> getSelectedCategoryIconKeys() {
		IconsCategory selectedCategory = (IconsCategory) selectedState.getTag();
		return selectedCategory != null ? selectedCategory.getIconKeys() : new ArrayList<>();
	}

	@NonNull
	protected String getSelectedIconKey() {
		String selectedIconKey = centralController.getSelectedIconKey();
		return selectedIconKey != null ? selectedIconKey : "";
	}

	private void initPaletteController() {
		paletteController = new IconsPaletteController<>(app) {
			@NonNull
			@Override
			public IconsPaletteElements<String> getPaletteElements(@NonNull Context context, boolean nightMode) {
				return centralController.getPaletteElements(context, nightMode);
			}

			@Override
			public String getPaletteTitle() {
				return getCardTitle();
			}

			@Override
			public void onAllIconsButtonClicked(@NonNull FragmentActivity activity) {
				EditorIconPaletteFragment.showInstance(activity, centralController.getScreenController());
			}

			@Override
			public int getIconsAccentColor(boolean nightMode) {
				return centralController.getControlsAccentColor();
			}

			@Override
			public boolean isAccentColorCanBeChanged() {
				return true;
			}

			@Override
			public void onSelectIconFromPalette(@NonNull String icon) {
				if (isSelectedIcon(icon)) {
					// a tap on the selected icon is a choice too, as in the full list of icons
					onIconSelected(icon);
				} else {
					super.onSelectIconFromPalette(icon);
				}
			}
		};
		paletteController.setPaletteListener(icon -> centralController.onIconSelectedFromPalette(icon, null));
	}

	public void askUpdateColoredPaletteElements() {
		paletteController.askUpdateColoredPaletteElements();
	}

	public boolean isNightMode() {
		return card.isNightMode();
	}
}
