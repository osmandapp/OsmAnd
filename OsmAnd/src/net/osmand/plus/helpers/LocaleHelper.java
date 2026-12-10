package net.osmand.plus.helpers;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Build;
import android.text.format.DateFormat;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.app.LocaleManagerCompat;
import androidx.core.os.ConfigurationCompat;
import androidx.core.os.LocaleListCompat;

import net.osmand.PlatformUtil;
import net.osmand.StateChangedListener;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.settings.backend.OsmandSettings;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.util.Algorithms;
import net.osmand.util.OpeningHoursParser;

import org.apache.commons.logging.Log;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class LocaleHelper {

	private final static Log log = PlatformUtil.getLog(LocaleHelper.class);
	private static final String LOCALE_STATE_PREFS = "locale_helper";
	private static final String LAST_SYSTEM_LOCALE = "last_system_locale";

	private final OsmandApplication app;

	private Locale defaultLocale;
	private final StateChangedListener<String> localeListener;

	private Locale preferredLocale;
	private volatile Resources localizedResources;
	private volatile Configuration localizedConf;

	public LocaleHelper(@NonNull OsmandApplication app) {
		this.app = app;
		this.defaultLocale = Locale.getDefault();
		localeListener = change -> onPreferredLocaleChanged();
	}

	public void onCreateApplication() {
		app.getSettings().PREFERRED_LOCALE.addListener(localeListener);
		checkPreferredLocale();
	}

	private void onPreferredLocaleChanged() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			String preferredLocale = app.getSettings().PREFERRED_LOCALE.get();
			SharedPreferences localeState = getLocaleState();
			if (!Algorithms.stringsEqual(preferredLocale, localeState.getString(LAST_SYSTEM_LOCALE, null))) {
				localeState.edit().remove(LAST_SYSTEM_LOCALE).apply();
			}

			if (!Algorithms.isEmpty(preferredLocale)) {
				Locale locale = SupportedLocale.parseLocale(preferredLocale);
				if (locale != null) {
					Locale.setDefault(locale);
					app.runInUIThread(() -> {
						// A newer choice made before this ran has its own hand-over queued: the check here would undo it
						if (Algorithms.stringsEqual(preferredLocale, app.getSettings().PREFERRED_LOCALE.get())) {
							AppCompatDelegate.setApplicationLocales(LocaleListCompat.create(locale));
							// Sync with what Android now reports, so that System default in App info resets this choice
							checkPreferredLocale();
						}
					});
				}
			} else {
				app.runInUIThread(() -> AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList()));
			}
		}
	}

	@NonNull
	private SharedPreferences getLocaleState() {
		return app.getSharedPreferences(LOCALE_STATE_PREFS, Context.MODE_PRIVATE);
	}

	// Android shows the first system language the app has translations for, so resolve the list the same way
	@VisibleForTesting
	@NonNull
	Locale resolveSystemLocale(@NonNull LocaleListCompat systemLocales) {
		if (systemLocales.isEmpty()) {
			return defaultLocale;
		}
		Configuration config = new Configuration(app.getBaseContext().getResources().getConfiguration());
		config.setLocales((android.os.LocaleList) systemLocales.unwrap());
		return app.createConfigurationContext(config).getResources().getConfiguration().getLocales().get(0);
	}

	public void checkPreferredLocale() {
		OsmandSettings settings = app.getSettings();
		String locale = settings.PREFERRED_LOCALE.get();

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			defaultLocale = resolveSystemLocale(LocaleManagerCompat.getSystemLocales(app));
			SharedPreferences localeState = getLocaleState();
			LocaleListCompat appLocales = LocaleManagerCompat.getApplicationLocales(app);
			String currentLocale = appLocales.isEmpty() ? "" : appLocales.get(0).toLanguageTag();
			currentLocale = SupportedLocale.normalizeToOsmandLegacy(currentLocale);

			if (!Algorithms.isEmpty(currentLocale)) {
				if (!Algorithms.stringsEqual(currentLocale, locale)) {
					locale = currentLocale;
					settings.PREFERRED_LOCALE.set(locale);
				}
				localeState.edit().putString(LAST_SYSTEM_LOCALE, currentLocale).apply();
			} else if (Algorithms.stringsEqual(locale, localeState.getString(LAST_SYSTEM_LOCALE, null))) {
				locale = "";
				settings.PREFERRED_LOCALE.set(locale);
			}
		}

		boolean useSystemDefault = Algorithms.isEmpty(locale);
		if (useSystemDefault) {
			preferredLocale = null;
		} else {
			Locale parsed = SupportedLocale.parseLocale(locale);
			if (parsed != null) {
				preferredLocale = parsed;
			}
		}

		Locale selectedLocale = null;
		Configuration config = app.getBaseContext().getResources().getConfiguration();

		if (!useSystemDefault && !Objects.equals(config.getLocales().get(0), preferredLocale)) {
			selectedLocale = preferredLocale;
		} else if (useSystemDefault && defaultLocale != null && !Objects.equals(Locale.getDefault(), defaultLocale)) {
			selectedLocale = defaultLocale;
		}

		updateTimeFormatting(selectedLocale != null ? selectedLocale : Locale.getDefault());

		if (selectedLocale != null) {
			Locale.setDefault(selectedLocale);
			Configuration newConfig = new Configuration(config);

			newConfig.setLocales(new android.os.LocaleList(selectedLocale));
			newConfig.setLayoutDirection(selectedLocale);

			Resources resources = app.getBaseContext().getResources();
			resources.updateConfiguration(newConfig, resources.getDisplayMetrics());

			setLocalizedConfiguration(newConfig);
		}
	}

	public void setLanguage(@NonNull Context context) {
		Locale newLocale = null;
		if (preferredLocale != null) {
			Configuration config = context.getResources().getConfiguration();
			String lang = preferredLocale.getLanguage();
			boolean localeChanged = !config.locale.equals(preferredLocale);
			if (!Algorithms.isEmpty(lang) && localeChanged) {
				Locale.setDefault(preferredLocale);
				config.locale = preferredLocale;
				context.getResources().updateConfiguration(config, context.getResources().getDisplayMetrics());
			} else if (Algorithms.isEmpty(lang) && defaultLocale != null && Locale.getDefault() != defaultLocale) {
				newLocale = defaultLocale;
				Locale.setDefault(defaultLocale);
				config.locale = defaultLocale;
				Resources resources = app.getBaseContext().getResources();
				resources.updateConfiguration(config, resources.getDisplayMetrics());
			}
		}
		updateTimeFormatting(newLocale != null ? newLocale : Locale.getDefault());
	}

	private void setLocalizedConfiguration(@NonNull Configuration config) {
		Configuration conf = new Configuration(config);
		localizedConf = conf;
		if (localizedResources != null) {
			localizedResources = app.getBaseContext().createConfigurationContext(conf).getResources();
		}
	}

	// Resources made by createConfigurationContext() share their implementation with every context made for the same
	// configuration, resolveSystemLocale() included: updated in place, they would change those as well
	public void updateLocalizedResources(@NonNull Configuration config) {
		if (localizedConf != null) {
			setLocalizedConfiguration(config);
		}
	}

	@Nullable
	public Resources getLocalizedResources(Context ctx, Resources ctxRes) {
		Resources res = localizedResources;
		Configuration conf = localizedConf;
		if (conf != null && (res == null || res.getDisplayMetrics().density != ctxRes.getDisplayMetrics().density)) {
			res = ctx.createConfigurationContext(conf).getResources();
			localizedResources = res;
		}
		return res;
	}

	@Nullable
	public Locale getPreferredLocale() {
		return preferredLocale;
	}

	@NonNull
	public Locale getDefaultLocale() {
		return defaultLocale;
	}

	@NonNull
	public String getCountry() {
		String country;
		if (preferredLocale != null) {
			country = preferredLocale.getCountry();
		} else {
			country = Locale.getDefault().getCountry();
		}
		return country;
	}

	@NonNull
	public String getLanguage() {
		return getLanguage(preferredLocale != null ? preferredLocale : Locale.getDefault());
	}

	@NonNull
	public String getLanguage(@NonNull Locale locale) {
		String lang = locale.getLanguage();
		if (lang.length() > 3) {
			lang = lang.substring(0, 2).toLowerCase(Locale.ROOT);
		}
		return lang;
	}

	public void updateTimeFormatting() {
		updateTimeFormatting(Locale.getDefault());
	}

	public void updateTimeFormatting(@NonNull Locale locale) {
		updateTimeFormatting(!DateFormat.is24HourFormat(app), locale);
	}

	public void updateTimeFormatting(boolean twelveHoursFormatting, @NonNull Locale locale) {
		OpeningHoursParser.initLocalStrings(locale);
		OpeningHoursParser.setTwelveHourFormattingEnabled(twelveHoursFormatting, locale);
		OsmAndFormatter.setTwelveHoursFormatting(twelveHoursFormatting, locale);
	}

	@NonNull
	public Resources getLocalizedResources(@NonNull Locale locale) {
		return getLocalizedContext(locale).getResources();
	}

	@NonNull
	public Context getLocalizedContext(@NonNull Locale locale) {
		Configuration configuration = app.getResources().getConfiguration();
		configuration = new Configuration(configuration);
		configuration.setLocale(locale);
		return app.createConfigurationContext(configuration);
	}

	@Nullable
	public static Locale getPreferredNameLocale(@NonNull OsmandApplication app,
			@NonNull Collection<String> localeIds) {
		String preferredLocaleId = app.getSettings().PREFERRED_LOCALE.get();
		Locale availablePreferredLocale = getAvailablePreferredLocale(localeIds);

		return localeIds.contains(preferredLocaleId)
				? SupportedLocale.parseLocale(preferredLocaleId)
				: availablePreferredLocale;
	}

	@Nullable
	private static Locale getAvailablePreferredLocale(@NonNull Collection<String> localeIds) {
		LocaleListCompat deviceLanguages = ConfigurationCompat.getLocales(Resources.getSystem().getConfiguration());

		for (int index = 0; index < deviceLanguages.size(); index++) {
			Locale locale = deviceLanguages.get(index);
			if (locale != null) {
				String localeId = locale.getLanguage();
				if (localeIds.contains(localeId)) {
					return locale;
				}
			}
		}
		return null;
	}

	@NonNull
	public static List<String> getPreferredLangCandidates(@NonNull OsmandApplication app) {
		List<String> candidates = new ArrayList<>();
		String preferredLocaleId = app.getSettings().PREFERRED_LOCALE.get();
		if (!Algorithms.isEmpty(preferredLocaleId)) {
			candidates.add(preferredLocaleId);
		}
		LocaleListCompat deviceLanguages = ConfigurationCompat.getLocales(Resources.getSystem().getConfiguration());
		for (int index = 0; index < deviceLanguages.size(); index++) {
			Locale locale = deviceLanguages.get(index);
			if (locale != null) {
				candidates.add(locale.getLanguage());
			}
		}
		return candidates;
	}

	@NonNull
	public static String getPreferredPlacesLanguage(@NonNull OsmandApplication app) {
		String locale = app.getSettings().MAP_PREFERRED_LOCALE.get();
		return Algorithms.isEmpty(locale) ? app.getLanguage() : locale;
	}
}