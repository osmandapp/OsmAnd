package net.osmand.plus.settings.enums;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import net.osmand.plus.R;

public enum DistanceByTapBearing {

	OFF(R.string.shared_string_off),
	TRUE(R.string.map_widget_true_bearing),
	MAGNETIC(R.string.map_widget_magnetic_bearing);

	@StringRes
	private final int key;

	DistanceByTapBearing(@StringRes int key) {
		this.key = key;
	}

	@NonNull
	public String toHumanString(@NonNull Context ctx) {
		return ctx.getString(key);
	}
}
