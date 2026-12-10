package net.osmand.plus.helpers;

import static net.osmand.data.Amenity.MAPILLARY;
import static net.osmand.data.Amenity.PANORAMAX;
import static net.osmand.data.Amenity.WIKIDATA;
import static net.osmand.data.Amenity.WIKIMEDIA_COMMONS;
import static net.osmand.data.Amenity.WIKIPEDIA;
import static net.osmand.gpx.GPXUtilities.OSM_PREFIX;
import static net.osmand.shared.gpx.GpxUtilities.AMENITY_PREFIX;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.PlatformUtil;
import net.osmand.data.Amenity;
import net.osmand.data.LatLon;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.utils.OsmAndFormatter;
import net.osmand.plus.utils.OsmAndFormatterParams;
import net.osmand.plus.wikivoyage.data.TravelGpx;
import net.osmand.search.AmenitySearcher;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class AmenityExtensionsHelper {
	public static final double MIN_UPHILL_DOWNHILL_FIXED_TO_SHOW = 10.0;
	public static final double MIN_UPHILL_DOWNHILL_PERCENT_TO_SHOW = 0.0; // customizable (default 0)

	private static final Log LOG = PlatformUtil.getLog(AmenityExtensionsHelper.class);

	private final OsmandApplication app;

	public AmenityExtensionsHelper(@NonNull OsmandApplication app) {
		this.app = app;
	}

	@Nullable
	public Amenity findAmenity(@NonNull String nameEn, double lat, double lon) {
		return findAmenity(nameEn, lat, lon, null);
	}

	/**
	 * Resolves the source amenity using identity hints persisted with a favorite or waypoint.
	 * Wikidata is matched first by {@link AmenitySearcher}; the origin name remains the fallback.
	 */
	@Nullable
	public Amenity findAmenityByIdentity(@Nullable String originName, double lat, double lon,
	                                     @NonNull Map<String, String> extensions) {
		Map<String, String> normalizedExtensions = getUpdatedAmenityExtensions(extensions, null);
		String wikidata = normalizedExtensions.get(WIKIDATA);
		if (Algorithms.isEmpty(originName) && Algorithms.isEmpty(wikidata)) {
			return null;
		}
		return findAmenity(originName, lat, lon, wikidata);
	}

	@Nullable
	private Amenity findAmenity(@Nullable String nameEn, double lat, double lon,
	                            @Nullable String wikidata) {
		List<String> names = Algorithms.isEmpty(nameEn)
				? Collections.emptyList()
				: Collections.singletonList(nameEn);
		AmenitySearcher searcher = app.getResourceManager().getAmenitySearcher();
		AmenitySearcher.Settings settings = app.getResourceManager().getDefaultAmenitySearchSettings();

		Amenity requestAmenity = new Amenity();
		requestAmenity.setLocation(new LatLon(lat, lon));
		if (!Algorithms.isEmpty(wikidata)) {
			requestAmenity.setAdditionalInfo(WIKIDATA, wikidata);
		}
		AmenitySearcher.Request request = new AmenitySearcher.Request(requestAmenity, names, true);
		return searcher.searchDetailedAmenity(request, settings);
	}

	@NonNull
	public Map<String, String> getUpdatedAmenityExtensions(@NonNull Map<String, String> extensions, @Nullable Amenity amenity) {
		Map<String, String> updatedExtensions = new HashMap<>();
		for (Map.Entry<String, String> entry : extensions.entrySet()) {
			String key = entry.getKey();
			String value = entry.getValue();
			if (key.startsWith(AMENITY_PREFIX)) {
				updatedExtensions.put(key.replace(AMENITY_PREFIX, ""), value);
			} else if (key.startsWith(OSM_PREFIX)) {
				updatedExtensions.put(key.replace(OSM_PREFIX, ""), value);
			} else {
				updatedExtensions.put(key, value);
			}
		}
		if (amenity != null) {
			updatedExtensions.putAll(amenity.getAmenityExtensions(app.getPoiTypes(), false));
		}
		return updatedExtensions;
	}

	@NonNull
	public static Map<String, String> getImagesParams(@NonNull OsmandApplication app, @NonNull Map<String, String> extensions) {
		List<String> langs = Arrays.asList(app.getSettings().MAP_PREFERRED_LOCALE.get(), app.getLanguage());
		return getImagesParams(extensions, langs);
	}

	@NonNull
	public static Map<String, String> getImagesParams(@NonNull Map<String, String> extensions, @NonNull List<String> preferredLangs) {
		Map<String, String> params = new HashMap<>();
		List<String> imageTags = Arrays.asList("image", MAPILLARY, PANORAMAX, WIKIDATA, WIKIPEDIA, WIKIMEDIA_COMMONS);
		for (String imageTag : imageTags) {
			String value = extensions.get(imageTag);
			if (!Algorithms.isEmpty(value)) {
				if (imageTag.equals("image")) {
					params.put("osm_image", getDecodedAdditionalInfo(value));
				} else {
					params.put(imageTag, getDecodedAdditionalInfo(value));
				}
			}
		}
		if (!params.containsKey(WIKIPEDIA)) {
			String wikipedia = getLocalizedWikipedia(extensions, preferredLangs);
			if (wikipedia != null) {
				params.put(WIKIPEDIA, getDecodedAdditionalInfo(wikipedia));
			}
		}
		return params;
	}

	@Nullable
	private static String getLocalizedWikipedia(@NonNull Map<String, String> extensions, @NonNull List<String> preferredLangs) {
		String prefix = WIKIPEDIA + ":";
		Map<String, String> titles = new TreeMap<>();
		for (Map.Entry<String, String> entry : extensions.entrySet()) {
			String key = entry.getKey();
			if (key.startsWith(prefix) && key.length() > prefix.length() && !Algorithms.isEmpty(entry.getValue())) {
				titles.put(key.substring(prefix.length()).toLowerCase(), entry.getValue());
			}
		}
		if (titles.isEmpty()) {
			return null;
		}
		List<String> langs = new ArrayList<>();
		for (String lang : preferredLangs) {
			if (!Algorithms.isEmpty(lang)) {
				String normalized = lang.replace('_', '-').toLowerCase();
				langs.add(normalized);
				langs.add(normalized.split("-")[0]);
			}
		}
		langs.add("en");
		langs.add(titles.keySet().iterator().next());
		for (String lang : langs) {
			String title = titles.get(lang);
			if (title != null) {
				boolean prefixed = title.regionMatches(true, 0, lang + ":", 0, lang.length() + 1);
				return prefixed || title.contains(".wikipedia.org/wiki/") ? title : lang + ":" + title;
			}
		}
		return null;
	}

	private static String getDecodedAdditionalInfo(@NonNull String value) {
		try {
			return URLDecoder.decode(value, "UTF-8");
		} catch (UnsupportedEncodingException | IllegalArgumentException e) {
			LOG.error(e);
		}
		return value;
	}

	@Nullable
	public static String getAmenityMetricsFormatted(@NonNull Amenity amenity, @NonNull OsmandApplication app) {
		float distMeters = getAmenityDistanceMeters(amenity);
		float upMeters = getAmenityUphillMeters(amenity);
		float downMeters = getAmenityDownhillMeters(amenity);

		String dist = OsmAndFormatter.getFormattedDistance(distMeters, app, OsmAndFormatterParams.NO_TRAILING_ZEROS);
		String uphill = OsmAndFormatter.getFormattedDistance(upMeters, app, OsmAndFormatterParams.NO_TRAILING_ZEROS);
		String downhill = OsmAndFormatter.getFormattedDistance(downMeters, app, OsmAndFormatterParams.NO_TRAILING_ZEROS);

		List<String> metrics = new ArrayList<>();
		if (distMeters > 0) {
			metrics.add(TrkSegment.SegmentSlopeType.FLAT.getSymbol() + dist);
			if (upMeters >= MIN_UPHILL_DOWNHILL_FIXED_TO_SHOW &&
					upMeters / distMeters * 100 > MIN_UPHILL_DOWNHILL_PERCENT_TO_SHOW) {
				metrics.add(TrkSegment.SegmentSlopeType.UPHILL.getSymbol() + uphill);
			}
			if (downMeters >= MIN_UPHILL_DOWNHILL_FIXED_TO_SHOW &&
					downMeters / distMeters * 100 > MIN_UPHILL_DOWNHILL_PERCENT_TO_SHOW) {
				metrics.add(TrkSegment.SegmentSlopeType.DOWNHILL.getSymbol() + downhill);
			}
		}

		return metrics.isEmpty() ? null : String.join(" ", metrics);
	}

	public static float getAmenityUphillMeters(@NonNull Amenity amenity) {
		return Algorithms.parseFloatSilently(amenity.getAdditionalInfo(TravelGpx.DIFF_ELEVATION_UP), 0);
	}

	public static float getAmenityDownhillMeters(@NonNull Amenity amenity) {
		return Algorithms.parseFloatSilently(amenity.getAdditionalInfo(TravelGpx.DIFF_ELEVATION_DOWN), 0);
	}

	public static float getAmenityDistanceMeters(@NonNull Amenity amenity) {
		String distanceTag = amenity.getAdditionalInfo(TravelGpx.DISTANCE);
		float km = Algorithms.parseFloatSilently(distanceTag, 0);
		if (km > 0 && !distanceTag.contains(".")) {
			// Before 1 Apr 2025 distance format was MMMMM (meters, no fractional part).
			// Since 1 Apr 2025 format has been fixed to KM.D (km, 1 fractional digit).
			km /= 1000;
		}
		return km * 1000;
	}
}
