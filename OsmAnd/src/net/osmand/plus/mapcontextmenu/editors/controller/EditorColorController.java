package net.osmand.plus.mapcontextmenu.editors.controller;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import net.osmand.plus.OsmandApplication;
import net.osmand.plus.base.BaseFullScreenFragment;
import net.osmand.plus.base.dialog.interfaces.controller.IDialogController;
import net.osmand.plus.card.color.palette.solid.SolidPaletteController;

public class EditorColorController extends SolidPaletteController implements IDialogController {

	private Fragment targetFragment;

	public EditorColorController(@NonNull OsmandApplication app, @ColorInt int selectedColorInt) {
		super(app, selectedColorInt);
	}

	public void setTargetFragment(@NonNull Fragment targetFragment) {
		this.targetFragment = targetFragment;
	}

	@Nullable
	public Fragment getTargetFragment() {
		return targetFragment;
	}

	@Override
	public void onPaletteScreenClosed() {
		if (getTargetFragment() instanceof BaseFullScreenFragment fragment) {
			fragment.updateStatusBar();
		}
	}
}
