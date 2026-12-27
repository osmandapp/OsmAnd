package net.osmand.plus.widgets.popup;

import android.view.View;

import androidx.annotation.ColorInt;
import androidx.annotation.IntRange;
import androidx.annotation.LayoutRes;

import net.osmand.plus.R;

import java.util.List;

public class PopUpMenuDisplayData {

	private static final int DEFAULT_LAYOUT_ID = R.layout.popup_menu_item;

	public View anchorView;

	/**
	 * @deprecated Unused with Compose dropdown menus. Custom XML layout is not inflated.
	 */
	@Deprecated
	public @LayoutRes int layoutId = DEFAULT_LAYOUT_ID;

	public @ColorInt int bgColor;

	/**
	 * Theme of the screen the menu is shown on. Map widgets and buttons pass the map theme,
	 * which can differ from the application theme.
	 */
	public boolean nightMode;

	public PopUpMenuWidthMode widthMode = PopUpMenuWidthMode.AS_ANCHOR_VIEW;

	public @IntRange(from = 1) int itemTitleMaxLines = 1;

	public List<PopUpMenuItem> menuItems;
	public OnPopUpMenuItemClickListener onItemClickListener;
	public CustomDropDown customDropDown = CustomDropDown.AUTO_DROP_DOWN;

	/**
	 * @deprecated Unused with Compose dropdown menus. Compound controls are configured on each {@link PopUpMenuItem}.
	 */
	@Deprecated
	public boolean showCompound = true;

	/**
	 * @deprecated Unused with Compose dropdown menus. Height and scrolling are managed automatically by Compose.
	 */
	@Deprecated
	public boolean limitHeight = false;

	public enum CustomDropDown {
		AUTO_DROP_DOWN,
		TOP_DROPDOWN,
		BOTTOM_DROPDOWN,
		NONE
	}
}
