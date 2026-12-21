package net.osmand.plus.views.mapwidgets.configure.dialogs;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import net.osmand.plus.settings.enums.ScreenLayoutMode;

import java.util.ArrayList;
import java.util.List;

class ConfigureScreenAdapter extends FragmentStateAdapter {

	private static final long COMMON_LAYOUT_ID = -1;

	private final List<ScreenLayoutMode> layoutModes = new ArrayList<>();

	public ConfigureScreenAdapter(@NonNull Fragment fragment) {
		super(fragment);
	}

	public void setLayoutModes(@NonNull List<ScreenLayoutMode> layoutModes) {
		this.layoutModes.clear();
		this.layoutModes.addAll(layoutModes);
		notifyDataSetChanged();
	}

	@NonNull
	@Override
	public Fragment createFragment(int position) {
		return ConfigureScreenPageFragment.newInstance(layoutModes.get(position));
	}

	@Override
	public int getItemCount() {
		return layoutModes.size();
	}

	@Override
	public long getItemId(int position) {
		return getLayoutId(layoutModes.get(position));
	}

	@Override
	public boolean containsItem(long itemId) {
		for (ScreenLayoutMode layoutMode : layoutModes) {
			if (getLayoutId(layoutMode) == itemId) {
				return true;
			}
		}
		return false;
	}

	private static long getLayoutId(@Nullable ScreenLayoutMode layoutMode) {
		return layoutMode != null ? layoutMode.ordinal() : COMMON_LAYOUT_ID;
	}
}
