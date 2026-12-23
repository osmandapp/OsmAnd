package net.osmand.plus.plugins.osmedit.dialogs;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.viewpager2.adapter.FragmentStateAdapter;

import net.osmand.plus.plugins.osmedit.fragments.AdvancedEditPoiFragment;
import net.osmand.plus.plugins.osmedit.fragments.BasicEditPoiFragment;

public class PoiInfoPagerAdapter extends FragmentStateAdapter {

	private final String[] titles;

	PoiInfoPagerAdapter(Fragment fragment, String[] titles) {
		super(fragment);
		this.titles = titles;
	}

	public CharSequence getPageTitle(int position) {
		return titles[position];
	}

	@NonNull
	@Override
	public Fragment createFragment(int position) {
		return position == 0 ? new BasicEditPoiFragment() : new AdvancedEditPoiFragment();
	}

	@Override
	public int getItemCount() {
		return titles.length;
	}
}
