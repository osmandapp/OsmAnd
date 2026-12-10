package net.osmand.plus.wikivoyage.article;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.Drawable;
import android.os.AsyncTask;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ExpandableListView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import net.osmand.plus.OsmAndTaskManager;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.base.MenuBottomSheetDialogFragment;
import net.osmand.plus.base.OsmandBaseExpandableListAdapter;
import net.osmand.plus.base.bottomsheetmenu.SimpleBottomSheetItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.ProgressItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem;
import net.osmand.plus.download.DownloadActivity;
import net.osmand.plus.download.DownloadResourceGroupType;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.wikivoyage.data.TravelArticle;
import net.osmand.plus.wikivoyage.data.TravelArticle.TravelArticleIdentifier;
import net.osmand.plus.wikivoyage.data.WikivoyageSearchResult;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class WikivoyageArticleNavigationFragment extends MenuBottomSheetDialogFragment {

	public static final String TAG = WikivoyageArticleNavigationFragment.class.getSimpleName();

	public static final String ARTICLE_ID_KEY = "article_id";
	public static final String SELECTED_LANG_KEY = "selected_lang";

	public static final int OPEN_ARTICLE_REQUEST_CODE = 2;

	private TravelArticleIdentifier articleId;
	private String selectedLang;
	private TravelArticle article;
	private List<String> parentsList;

	private ExpandableListView expListView;
	private Map<WikivoyageSearchResult, List<WikivoyageSearchResult>> navigationMap;

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		Context ctx = getContext();
		if (ctx == null) return;

		if (savedInstanceState != null) {
			selectedLang = savedInstanceState.getString(SELECTED_LANG_KEY);
			articleId = savedInstanceState.getParcelable(ARTICLE_ID_KEY);
		} else {
			Bundle args = getArguments();
			if (args != null) {
				selectedLang = args.getString(SELECTED_LANG_KEY);
				articleId = args.getParcelable(ARTICLE_ID_KEY);
			}
		}

		if (articleId == null || TextUtils.isEmpty(selectedLang)) {
			return;
		}

		article = app.getTravelHelper().getArticleById(articleId, selectedLang, false, null);
		if (article == null) {
			return;
		}
		parentsList = new ArrayList<>(Arrays.asList(article.getAggregatedPartOf().split(",")));

		items.add(new TitleItem(getString(R.string.shared_string_navigation)));

		if (navigationMap == null) {
			items.add(new ProgressItem());
			OsmAndTaskManager.executeTask(new BuildNavigationTask(app));
		} else {
			ExpandableListAdapter listAdapter = createNavigationListView(navigationMap);
			LinearLayout container = new LinearLayout(ctx);
			container.addView(expListView);

			items.add(new SimpleBottomSheetItem.Builder().setCustomView(container).create());

			if (listAdapter.getGroupCount() > 0) {
				expListView.expandGroup(listAdapter.getGroupCount() - 1);
			}
		}
	}

	@Override
	public void onSaveInstanceState(@NonNull Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putParcelable(ARTICLE_ID_KEY, articleId);
		outState.putString(SELECTED_LANG_KEY, selectedLang);
	}

	@Override
	protected boolean useScrollableItemsContainer() {
		return false;
	}

	@Override
	protected int getBgColorId() {
		return nightMode ? R.color.wikivoyage_bottom_bar_bg_dark : R.color.list_background_color_light;
	}

	public static boolean showInstance(@NonNull FragmentManager fm,
	                                   @Nullable Fragment targetFragment,
	                                   @NonNull TravelArticleIdentifier articleId,
	                                   @NonNull String selectedLang) {
		if (AndroidUtils.isFragmentCanBeAdded(fm, TAG)) {
			Bundle args = new Bundle();
			args.putParcelable(ARTICLE_ID_KEY, articleId);
			args.putString(SELECTED_LANG_KEY, selectedLang);
			WikivoyageArticleNavigationFragment fragment = new WikivoyageArticleNavigationFragment();
			if (targetFragment != null) {
				fragment.setTargetFragment(targetFragment, OPEN_ARTICLE_REQUEST_CODE);
			}
			fragment.setArguments(args);
			fragment.show(fm, TAG);
			return true;
		}
		return false;
	}

	class ExpandableListAdapter extends OsmandBaseExpandableListAdapter {

		private final Context context;

		private final Map<WikivoyageSearchResult, List<WikivoyageSearchResult>> navigationMap;
		private final List<WikivoyageSearchResult> headers;

		private final Drawable itemGroupIcon;
		private final Drawable itemChildIcon;
		private final Drawable itemMissingIcon;

		ExpandableListAdapter(Context context, Map<WikivoyageSearchResult, List<WikivoyageSearchResult>> navigationMap) {
			this.context = context;
			this.navigationMap = navigationMap;
			headers = new ArrayList<>(navigationMap.keySet());

			itemGroupIcon = getIcon(R.drawable.ic_action_list_header, nightMode
					? R.color.icon_color_active_dark : R.color.icon_color_active_light);
			itemChildIcon = getIcon(R.drawable.ic_action_list_bullet, nightMode
					? R.color.icon_color_default_dark
					: R.color.icon_color_default_light);
			itemMissingIcon = getIcon(R.drawable.ic_action_import, nightMode
					? R.color.icon_color_default_dark
					: R.color.icon_color_default_light);
		}

		private List<WikivoyageSearchResult> getArticleItems(int groupPosition) {
			return navigationMap.get(headers.get(groupPosition));
		}

		public WikivoyageSearchResult getArticleItem(int groupPosition, int childPosititon) {
			return navigationMap.get(headers.get(groupPosition)).get(childPosititon);
		}

		@Override
		public Object getChild(int groupPosition, int childPosititon) {
			return getArticleItem(groupPosition, childPosititon).getArticleTitle();
		}

		@Override
		public long getChildId(int groupPosition, int childPosition) {
			return childPosition;
		}

		@Override
		public int getChildrenCount(int groupPosition) {
			return getArticleItems(groupPosition).size();
		}

		@Override
		public Object getGroup(int groupPosition) {
			return headers.get(groupPosition);
		}

		@Override
		public int getGroupCount() {
			return headers.size();
		}

		@Override
		public long getGroupId(int groupPosition) {
			return groupPosition;
		}

		@Override
		public View getChildView(int groupPosition, int childPosition,
								 boolean isLastChild, View convertView, ViewGroup parent) {
			WikivoyageSearchResult articleItem = getArticleItem(groupPosition, childPosition);
			String childTitle = articleItem.getArticleTitle();
			boolean selected = childTitle.equals(article.getTitle()) || parentsList.contains(childTitle);

			if (convertView == null) {
				convertView = inflate(R.layout.wikivoyage_contents_list_item, parent, false);
			}
			TextView txtListChild = convertView.findViewById(R.id.item_label);
			txtListChild.setText(childTitle);
			if (selected) {
				txtListChild.setTextColor(ContextCompat.getColor(context, nightMode
						? R.color.icon_color_active_dark : R.color.icon_color_active_light));
			} else {
				txtListChild.setTextColor(ColorUtilities.getSecondaryTextColor(context, nightMode));
			}
			txtListChild.setCompoundDrawablesWithIntrinsicBounds(itemChildIcon, null, null, null);

			convertView.findViewById(R.id.upper_row_divider).setVisibility(View.GONE);
			txtListChild.setTypeface(null);

			return convertView;
		}

		@Override
		public View getGroupView(int groupPosition, boolean isExpanded,
		                         View convertView, ViewGroup parent) {
			String groupTitle = ((WikivoyageSearchResult) getGroup(groupPosition)).getArticleTitle();
			boolean selected = parentsList.contains(groupTitle) || article.getTitle().equals(groupTitle);
			if (convertView == null) {
				convertView = inflate(R.layout.wikivoyage_contents_list_item, parent, false);
			}
			TextView lblListHeader = convertView.findViewById(R.id.item_label);
			lblListHeader.setText(groupTitle);
			if (selected) {
				lblListHeader.setTextColor(ColorUtilities.getActiveIconColor(app, nightMode));
			} else {
				lblListHeader.setTextColor(ColorUtilities.getSecondaryTextColor(context, nightMode));
			}
			// a level without children is one whose travel guide is not downloaded
			boolean missing = getChildrenCount(groupPosition) == 0;
			lblListHeader.setCompoundDrawablesWithIntrinsicBounds(missing ? itemMissingIcon : itemGroupIcon, null, null, null);

			adjustIndicator(app, groupPosition, isExpanded, convertView, !nightMode);
			ImageView indicator = convertView.findViewById(R.id.explicit_indicator);
			indicator.setOnClickListener(v -> {
				if (isExpanded) {
					expListView.collapseGroup(groupPosition);
				} else {
					expListView.expandGroup(groupPosition);
				}
			});
			return convertView;
		}

		@Override
		public boolean hasStableIds() {
			return false;
		}

		@Override
		public boolean isChildSelectable(int groupPosition, int childPosition) {
			return true;
		}
	}

	private ExpandableListAdapter createNavigationListView(Map<WikivoyageSearchResult, List<WikivoyageSearchResult>> navigationMap) {
		Context ctx = getThemedContext();

		expListView = new ExpandableListView(ctx);
		ExpandableListAdapter listAdapter = new ExpandableListAdapter(ctx, navigationMap);

		expListView.setAdapter(listAdapter);
		Drawable transparent = AppCompatResources.getDrawable(ctx, R.color.color_transparent);
		expListView.setDivider(transparent);
		expListView.setGroupIndicator(transparent);
		expListView.setSelector(transparent);
		expListView.setLayoutParams(new LinearLayout.LayoutParams(
				LinearLayout.LayoutParams.MATCH_PARENT,
				LinearLayout.LayoutParams.MATCH_PARENT)
		);

		expListView.setOnChildClickListener((parent, v, groupPosition, childPosition, id) -> {
			WikivoyageSearchResult articleItem = listAdapter.getArticleItem(groupPosition, childPosition);
			if (!showWikivoyageArticleDialogFragment(articleItem)) {
				showTravelGuidesDownload();
			}
			dismiss();
			return true;
		});
		expListView.setOnGroupClickListener((parent, v, groupPosition, id) -> {
			WikivoyageSearchResult articleItem = (WikivoyageSearchResult) listAdapter.getGroup(groupPosition);
			String title = articleItem.getArticleTitle();
			if (Algorithms.isEmpty(title)) {
				app.showToastMessage(R.string.wiki_article_not_found);
			} else {
				if (!showWikivoyageArticleDialogFragment(articleItem)) {
					showTravelGuidesDownload();
				}
				dismiss();
			}
			return true;
		});
		return listAdapter;
	}

	private void showTravelGuidesDownload() {
		Intent intent = new Intent(requireActivity(), app.getAppCustomization().getDownloadActivity());
		// a group is found by its id from the root, and the id of the root is empty
		String groupId = "#" + DownloadResourceGroupType.TRAVEL_GROUP.getDefaultId()
				+ "#" + DownloadResourceGroupType.WIKIVOYAGE_MAPS.getDefaultId();
		intent.putExtra(DownloadActivity.FILTER_GROUP, groupId);
		intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
		startActivity(intent);
	}

	private boolean showWikivoyageArticleDialogFragment(@NonNull WikivoyageSearchResult articleItem) {
		String title = articleItem.getArticleTitle();
		String lang = articleItem.getLangs().get(0);
		TravelArticleIdentifier articleId = app.getTravelHelper().getArticleId(title, lang);
		if (articleId != null) {
			WikivoyageArticleDialogFragment.showInstance(app, getParentFragmentManager(), articleId, lang);
			return true;
		}
		return false;
	}

	private class BuildNavigationTask extends AsyncTask<Void, Void, Map<WikivoyageSearchResult, List<WikivoyageSearchResult>>> {

		private final OsmandApplication app;

		public BuildNavigationTask(@NonNull OsmandApplication app) {
			this.app = app;
		}

		@Override
		protected Map<WikivoyageSearchResult, List<WikivoyageSearchResult>> doInBackground(Void... voids) {
			return app.getTravelHelper().getNavigationMap(article);
		}

		@Override
		protected void onPostExecute(Map<WikivoyageSearchResult, List<WikivoyageSearchResult>> navigationMap) {
			WikivoyageArticleNavigationFragment.this.navigationMap = navigationMap;
			updateMenuItems();
		}
	}
}
