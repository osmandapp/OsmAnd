package net.osmand.plus.search.listitems;

import android.view.View;

import androidx.annotation.NonNull;

import net.osmand.plus.OsmandApplication;
import net.osmand.search.core.SearchResult;

public class QuickSearchCityListItem extends QuickSearchListItem {

	private final View.OnClickListener searchAddressListener;

	public QuickSearchCityListItem(@NonNull OsmandApplication app, @NonNull SearchResult searchResult,
			@NonNull View.OnClickListener searchAddressListener) {
		super(app, searchResult);
		this.searchAddressListener = searchAddressListener;
	}

	@NonNull
	public View.OnClickListener getSearchAddressListener() {
		return searchAddressListener;
	}
}
