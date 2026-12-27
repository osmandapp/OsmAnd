package net.osmand.plus.mapcontextmenu.editors.icon;

public interface IEditorIconPaletteScreen {

	void updateScreenContent();
	void onScreenModeChanged();
	void updateSelectedCategory();
	void dismiss();
	boolean isNightMode();

}
