package net.osmand.plus.views.mapwidgets.configure.panel;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import net.osmand.plus.views.mapwidgets.WidgetsPanel;

import java.util.List;

public class WidgetsTabAdapter extends FragmentStateAdapter {

	private final List<WidgetsPanel> panels;

	public WidgetsTabAdapter(@NonNull Fragment fragment, @NonNull List<WidgetsPanel> panels) {
		super(fragment);
		this.panels = panels;
	}

	@NonNull
	@Override
	public Fragment createFragment(int position) {
		WidgetsListFragment fragment = new WidgetsListFragment();
		fragment.setSelectedPanel(panels.get(position));
		return fragment;
	}

	@Override
	public int getItemCount() {
		return panels.size();
	}
}
