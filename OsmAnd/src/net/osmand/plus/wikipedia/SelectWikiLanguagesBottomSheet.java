package net.osmand.plus.wikipedia;

import android.content.res.Resources;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.SpannableString;
import android.view.View;
import android.widget.CompoundButton;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.os.ConfigurationCompat;
import androidx.core.os.LocaleListCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;

import com.google.android.material.snackbar.Snackbar;

import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.utils.ColorUtilities;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.R;
import net.osmand.plus.utils.UiUtilities;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.MenuBottomSheetDialogFragment;
import net.osmand.plus.base.bottomsheetmenu.BottomSheetItemWithCompoundButton;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.DividerItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.DividerSpaceItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.LongDescriptionItem;
import net.osmand.plus.base.bottomsheetmenu.simpleitems.TitleItem;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.settings.fragments.OnPreferenceChanged;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SelectWikiLanguagesBottomSheet extends MenuBottomSheetDialogFragment {

	public static final String TAG = SelectWikiLanguagesBottomSheet.class.getSimpleName();

	private WikipediaPlugin wikiPlugin;

	private List<BottomSheetItemWithCompoundButton> languageItems;

	private ArrayList<WikiLanguageItem> languages;
	private boolean isGlobalWikiPoiEnabled;

	@Override
	public void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		wikiPlugin = PluginsHelper.getPlugin(WikipediaPlugin.class);
		if (app.getPoiTypes().isInit()) {
			initLanguagesData();
		} else {
			// restored before the POI types are loaded: no languages to show yet, and the choice is saved only on Apply
			languages = new ArrayList<>();
			dismiss();
		}
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		setLanguageListEnable(!isGlobalWikiPoiEnabled);
	}

	@Override
	public void createMenuItems(Bundle savedInstanceState) {
		int activeColorResId = ColorUtilities.getActiveColorId(nightMode);
		int profileColor = appMode.getProfileColor(nightMode);

		int contentPadding = getDimensionPixelSize(R.dimen.content_padding);
		int contentPaddingSmall = getDimensionPixelSize(R.dimen.content_padding_small);
		int contentPaddingHalf = getDimensionPixelSize(R.dimen.content_padding_half);

		items.add(new TitleItem(getString(R.string.shared_string_languages)));
		items.add(new LongDescriptionItem(getString(R.string.some_articles_may_not_available_in_lang)));
		items.add(new DividerSpaceItem(app, contentPadding));
		items.add(new LongDescriptionItem(getString(R.string.select_wikipedia_article_langs)));
		items.add(new DividerSpaceItem(app, contentPaddingSmall));

		BottomSheetItemWithCompoundButton[] btnSelectAll = new BottomSheetItemWithCompoundButton[1];
		btnSelectAll[0] = (BottomSheetItemWithCompoundButton) new BottomSheetItemWithCompoundButton.Builder()
				.setChecked(this.isGlobalWikiPoiEnabled)
				.setCompoundButtonColor(profileColor)
				.setTitle(getString(R.string.shared_string_all_languages))
				.setTitleColorId(activeColorResId)
				.setCustomView(getCustomButtonView())
				.setOnClickListener(v -> {
					isGlobalWikiPoiEnabled = !isGlobalWikiPoiEnabled;
					btnSelectAll[0].setChecked(isGlobalWikiPoiEnabled);
					setLanguageListEnable(!isGlobalWikiPoiEnabled);
				})
				.create();
		items.add(btnSelectAll[0]);
		items.add(new DividerSpaceItem(app, contentPaddingHalf));

		languageItems = new ArrayList<>();
		boolean categoryChanged = false;
		for (WikiLanguageItem language : languages) {
			if (!categoryChanged && !language.isTopDefined()) {
				categoryChanged = true;
				DividerItem divider = new DividerItem(app);
				divider.setMargins(contentPadding, 0, 0, 0);
				items.add(divider);
			}
			BottomSheetItemWithCompoundButton[] languageItem = new BottomSheetItemWithCompoundButton[1];
			languageItem[0] = (BottomSheetItemWithCompoundButton) new BottomSheetItemWithCompoundButton.Builder()
					.setChecked(language.isChecked())
					.setTitle(language.getTitle())
					.setLayoutId(R.layout.bottom_sheet_item_title_with_checkbox)
					.setOnClickListener(v -> {
						boolean newValue = !languageItem[0].isChecked();
						languageItem[0].setChecked(newValue);
						language.setChecked(newValue);
					})
					.create();
			languageItems.add(languageItem[0]);
			items.add(languageItem[0]);
		}
	}

	private void initLanguagesData() {
		languages = new ArrayList<>();

		Set<String> preferredLocales = new HashSet<>();
		LocaleListCompat locales = ConfigurationCompat.getLocales(Resources.getSystem().getConfiguration());
		for (int i = 0; i < locales.size(); i++) {
			preferredLocales.add(locales.get(i).getLanguage());
		}
		preferredLocales.add(app.getLanguage());
		preferredLocales.add(Locale.getDefault().getLanguage());

		isGlobalWikiPoiEnabled = wikiPlugin.isShowAllLanguages(appMode);
		if (wikiPlugin.hasLanguagesFilter(appMode)) {
			List<String> enabledWikiPoiLocales = wikiPlugin.getLanguagesToShow(appMode);
			for (String locale : app.getPoiTypes().getAllAvailableWikiLocales()) {
				boolean checked = enabledWikiPoiLocales.contains(locale);
				boolean topDefined = preferredLocales.contains(locale) || checked;
				languages.add(new WikiLanguageItem(locale,
						wikiPlugin.getWikiLanguageTranslation(locale), checked, topDefined));
			}
		} else {
			isGlobalWikiPoiEnabled = true;
			for (String locale : app.getPoiTypes().getAllAvailableWikiLocales()) {
				boolean topDefined = preferredLocales.contains(locale);
				languages.add(new WikiLanguageItem(locale,
						wikiPlugin.getWikiLanguageTranslation(locale), false, topDefined));
			}
		}

		Collections.sort(languages);
	}

	private void setLanguageListEnable(boolean enable) {
		int textColorPrimaryId = ColorUtilities.getPrimaryTextColorId(nightMode);
		int disableColorId = nightMode ?
				R.color.text_color_secondary_dark :
				R.color.text_color_secondary_light;
		int profileColor = appMode.getProfileColor(nightMode);
		int disableColor = ContextCompat.getColor(app, disableColorId);
		for (BottomSheetItemWithCompoundButton item : languageItems) {
			item.getView().setEnabled(enable);
			item.setTitleColorId(enable ? textColorPrimaryId : disableColorId);
			CompoundButton cb = item.getCompoundButton();
			if (cb != null) {
				cb.setEnabled(enable);
				UiUtilities.setupCompoundButton(nightMode, enable ? profileColor : disableColor, cb);
			}
		}
	}

	@Override
	protected int getRightBottomButtonTextId() {
		return R.string.shared_string_apply;
	}

	@Override
	protected void onRightBottomButtonClick() {
		List<String> localesForSaving = new ArrayList<>();
		for (WikiLanguageItem language : languages) {
			if (language.isChecked()) {
				localesForSaving.add(language.getLocale());
			}
		}
		applyPreferenceWithSnackBar(localesForSaving, isGlobalWikiPoiEnabled);
		dismiss();
	}

	protected final void applyPreference(boolean applyToAllProfiles, List<String> localesForSaving, boolean global) {
		if (applyToAllProfiles) {
			for (ApplicationMode mode : ApplicationMode.allPossibleValues()) {
				wikiPlugin.setLanguagesToShow(mode, localesForSaving);
				wikiPlugin.setShowAllLanguages(mode, global);
			}
		} else {
			wikiPlugin.setLanguagesToShow(appMode, localesForSaving);
			wikiPlugin.setShowAllLanguages(appMode, global);
		}
		wikiPlugin.updateWikipediaState();
		Fragment target = getTargetFragment();
		if (target instanceof OnPreferenceChanged listener) {
			listener.onPreferenceChanged(wikiPlugin.WIKIPEDIA_POI_ENABLED_LANGUAGES.getId());
		}
	}

	protected void applyPreferenceWithSnackBar(List<String> localesForSaving, boolean global) {
		applyPreference(false, localesForSaving, global);
		callMapActivity(mapActivity -> {
			String modeName = appMode.toHumanString();
			String text = getString(R.string.changes_applied_to_profile, modeName);
			SpannableString message = UiUtilities.createSpannableString(text, Typeface.BOLD, modeName);
			Snackbar snackbar = Snackbar.make(mapActivity.getLayout(), message, Snackbar.LENGTH_LONG)
					.setAction(R.string.apply_to_all_profiles, view -> applyPreference(true, localesForSaving, global));
			UiUtilities.setupSnackbarVerticalLayout(snackbar);
			UiUtilities.setupSnackbar(snackbar, nightMode);
			snackbar.show();
		});
	}

	private View getCustomButtonView() {
		View buttonView = inflate(R.layout.bottom_sheet_item_title_with_swith_56dp);
		CompoundButton cb = buttonView.findViewById(R.id.compound_button);

		int color = ColorUtilities.getDividerColor(app, nightMode);
		int bgColor = ColorUtilities.getColorWithAlpha(color, 0.5f);

		int bgResId = R.drawable.rectangle_rounded_right;
		Drawable bgDrawable = app.getUIUtilities().getPaintedIcon(bgResId, bgColor);
		AndroidUtils.setBackground(buttonView, bgDrawable);

		int selectedModeColorId = appMode.getProfileColor(nightMode);
		UiUtilities.setupCompoundButton(nightMode, selectedModeColorId, cb);

		return buttonView;
	}

	@Override
	public void onPause() {
		super.onPause();
		if (requireActivity().isChangingConfigurations()) {
			dismiss();
		}
	}

	public static void showInstance(@NonNull MapActivity mapActivity, boolean usedOnMap) {
		FragmentManager fragmentManager = mapActivity.getSupportFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(fragmentManager, TAG)) {
			SelectWikiLanguagesBottomSheet fragment = new SelectWikiLanguagesBottomSheet();
			fragment.setUsedOnMap(usedOnMap);
			fragment.show(fragmentManager, TAG);
		}
	}

	public static void showInstance(@NonNull MapActivity mapActivity, @NonNull ApplicationMode appMode,
	                                @NonNull Fragment target) {
		FragmentManager fragmentManager = mapActivity.getSupportFragmentManager();
		if (AndroidUtils.isFragmentCanBeAdded(fragmentManager, TAG)) {
			SelectWikiLanguagesBottomSheet fragment = new SelectWikiLanguagesBottomSheet();
			fragment.setUsedOnMap(false);
			fragment.setAppMode(appMode);
			fragment.setTargetFragment(target, 0);
			fragment.show(fragmentManager, TAG);
		}
	}

	private static class WikiLanguageItem implements Comparable<WikiLanguageItem> {
		private final String locale;
		private final String title;
		private boolean checked;
		private final boolean topDefined;

		public WikiLanguageItem(String locale, String title, boolean checked, boolean topDefined) {
			this.locale = locale;
			this.title = title;
			this.checked = checked;
			this.topDefined = topDefined;
		}

		public String getLocale() {
			return locale;
		}

		public boolean isChecked() {
			return checked;
		}

		public void setChecked(boolean checked) {
			this.checked = checked;
		}

		public boolean isTopDefined() {
			return topDefined;
		}

		public String getTitle() {
			return title;
		}

		@Override
		public int compareTo(WikiLanguageItem other) {
			int result = other.topDefined ? (!this.topDefined ? 1 : 0) : (this.topDefined ? -1 : 0);
			return result != 0 ? result : this.title.compareToIgnoreCase(other.title);
		}
	}
}
