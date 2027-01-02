package net.osmand.plus.wikivoyage.data;

import static net.osmand.data.Amenity.REF;
import static net.osmand.data.Amenity.ROUTE_ID;
import static net.osmand.osm.MapPoiTypes.ROUTES_PREFIX;
import static net.osmand.osm.MapPoiTypes.ROUTE_TRACK;
import static net.osmand.osm.MapPoiTypes.ROUTE_TRACK_POINT;
import static net.osmand.plus.wikivoyage.data.TravelGpx.ELE_GRAPH;
import static net.osmand.plus.wikivoyage.data.TravelGpx.ROUTE_ACTIVITY_TYPE;
import static net.osmand.plus.wikivoyage.data.TravelGpx.ROUTE_SEGMENT_INDEX;
import static net.osmand.plus.wikivoyage.data.TravelGpx.ROUTE_TYPE;
import static net.osmand.plus.wikivoyage.data.TravelGpx.START_ELEVATION;
import static net.osmand.plus.wikivoyage.data.TravelObfHelper.EXTENSIONS_EXTRA_TAGS;
import static net.osmand.plus.wikivoyage.data.TravelObfHelper.METADATA_EXTRA_TAGS;
import static net.osmand.plus.wikivoyage.data.TravelObfHelper.TAG_URL;
import static net.osmand.plus.wikivoyage.data.TravelObfHelper.TAG_URL_TEXT;
import static net.osmand.plus.wikivoyage.data.TravelObfHelper.getSearchFilter;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup.OBF_POINTS_GROUPS_BACKGROUNDS;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup.OBF_POINTS_GROUPS_COLORS;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup.OBF_POINTS_GROUPS_DELIMITER;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup.OBF_POINTS_GROUPS_EMPTY_NAME_STUB;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup.OBF_POINTS_GROUPS_ICONS;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup.OBF_POINTS_GROUPS_NAMES;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup.OBF_POINTS_GROUPS_PREFIX;

import android.icu.text.Collator;
import android.icu.text.RuleBasedCollator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;

import net.osmand.PlatformUtil;
import net.osmand.ResultMatcher;
import net.osmand.binary.BinaryMapDataObject;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.binary.BinaryMapIndexReader.SearchRequest;
import net.osmand.binary.HeightDataLoader;
import net.osmand.data.Amenity;
import net.osmand.data.QuadRect;
import net.osmand.gpx.TravelObfGpxTrackOptimizer;
import net.osmand.osm.PoiCategory;
import net.osmand.plus.Version;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.base.BaseLoadAsyncTask;
import net.osmand.plus.measurementtool.GpxApproximationHelper;
import net.osmand.plus.measurementtool.GpxApproximationParams;
import net.osmand.plus.routing.GpxApproximator;
import net.osmand.plus.routing.RoutingHelper;
import net.osmand.plus.routing.TransportRoutingHelper;
import net.osmand.plus.settings.backend.ApplicationMode;
import net.osmand.plus.utils.FileUtils;
import net.osmand.search.core.AmenityIndexRepository;
import net.osmand.shared.gpx.GpxElevationTransfer;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.GpxUtilities;
import net.osmand.shared.gpx.RouteActivityHelper;
import net.osmand.shared.gpx.primitives.Link;
import net.osmand.shared.gpx.primitives.Metadata;
import net.osmand.shared.gpx.primitives.RouteActivity;
import net.osmand.shared.gpx.primitives.Track;
import net.osmand.shared.gpx.primitives.TrkSegment;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.shared.util.KAlgorithms;
import net.osmand.shared.util.KMapAlgorithms;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import org.apache.commons.logging.Log;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutionException;

import gnu.trove.list.array.TIntArrayList;

public class TravelObfGpxFileReader extends BaseLoadAsyncTask<Void, Void, GpxFile> {
    private static final Log LOG = PlatformUtil.getLog(TravelObfGpxFileReader.class);
    private static final long ROUTE_CALCULATION_POLL_MS = 100;

    // Do not clutter GPX with tags that are always generated.
    private static final Set<String> doNotSaveAmenityGpxTags = Set.of(
            "date", "distance", "route_name", "route_bbox_radius", "start_ele", "ele_graph",
            "avg_speed", "min_speed", "max_speed", "time_moving", "time_moving_no_gaps", "time_span", "time_span_no_gaps"
    );

    private static final Map<String, ApplicationMode> HEIGHT_APPROXIMATION_PROFILES = Map.ofEntries(
            Map.entry("driving", ApplicationMode.CAR),
            Map.entry("motorcycling", ApplicationMode.MOTORCYCLE),
            Map.entry("foot", ApplicationMode.PEDESTRIAN),
            Map.entry("winter_sport", ApplicationMode.SKI),
            Map.entry("cycling", ApplicationMode.BICYCLE),
            Map.entry("water_sport", ApplicationMode.BOAT),
            Map.entry("other", ApplicationMode.PEDESTRIAN)
            // taken from poi_type tag="route_type" excluding "air_sports"
    );

    private final TravelArticle article;
    private final TravelHelper.GpxReadCallback callback;
    private final List<AmenityIndexRepository> repos;
    private final RuleBasedCollator icuNumericCollator;
    private GpxApproximationHelper gpxApproximationHelper;

    public TravelObfGpxFileReader(@NonNull MapActivity mapActivity,
                                  @NonNull TravelArticle article,
                                  @Nullable TravelHelper.GpxReadCallback callback,
                                  @NonNull List<AmenityIndexRepository> repos) {
        super(mapActivity);
        this.article = article;
        this.callback = callback;
        this.repos = repos;
        this.setShouldShowProgress(article instanceof TravelGpx);
        this.icuNumericCollator = (RuleBasedCollator) Collator.getInstance(Locale.ROOT);
        icuNumericCollator.setNumericCollation(true);
    }

    @Override
    protected void onDialogCancelled() {
        if (gpxApproximationHelper != null) {
            gpxApproximationHelper.cancelApproximationIfPossible();
        }
    }

    @Override
    protected void onPreExecute() {
        if (isShouldShowProgress()) {
            showProgress(true);
        }
        if (callback != null) {
            callback.onGpxFileReading();
        }
    }

    @Override
    protected GpxFile doInBackground(Void... voids) {
        GpxFile result = buildGpxFile(repos, article, this::isCancelled);
        if (result != null && article instanceof TravelGpx travelGpx && !travelGpx.isSuperRoute) {
            acquireGpxFileHeightData(result);
        }
        return result;
    }

    @Override
    protected void onPostExecute(@Nullable GpxFile gpxFile) {
        article.gpxFileRead = gpxFile != null;
        article.gpxFile = gpxFile;
        if (callback != null) {
            callback.onGpxFileRead(gpxFile);
        }
        hideProgress();
    }

    private synchronized void acquireGpxFileHeightData(@NonNull GpxFile targetGpxFile) {
        Metadata metadata = targetGpxFile.getMetadata();
        RouteActivityHelper routeActivityHelper = app.getRouteActivityHelper();
        RouteActivity routeActivity = metadata.getRouteActivity(routeActivityHelper.getActivities());

        if (routeActivity != null) {
            ApplicationMode mode = HEIGHT_APPROXIMATION_PROFILES.get(routeActivity.getGroup().getId());
            if (mode != null) {
                GpxApproximationParams params = new GpxApproximationParams();
                params.setAppMode(mode);
                gpxApproximationHelper = new GpxApproximationHelper(app, params);
                GpxApproximationHelper helper = gpxApproximationHelper;
                // the approximation reads the maps natively as route calculations do, and two of them must not do it
                // at once: it waits for the route being calculated and runs on the thread of the other approximations
                waitForRouteCalculation();
                GpxFile approximatedGpxFile = null;
                try {
                    approximatedGpxFile = GpxApproximator.runOnApproximationThread(() -> isCancelled() ? null
                            : GpxApproximationHelper.approximateGpxSync(app, targetGpxFile, params, helper));
                } catch (ExecutionException | InterruptedException e) {
                    LOG.error("Height data approximation failed", e);
                }
                if (approximatedGpxFile != null) {
                    new GpxElevationTransfer(approximatedGpxFile, targetGpxFile).transfer();
                }
            }
        }
    }

    private void waitForRouteCalculation() {
        RoutingHelper routingHelper = app.getRoutingHelper();
        TransportRoutingHelper transportRoutingHelper = app.getTransportRoutingHelper();
        while (!isCancelled()
                && (routingHelper.isRouteBeingCalculated() || transportRoutingHelper.isRouteBeingCalculated())) {
            try {
                Thread.sleep(ROUTE_CALCULATION_POLL_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    @Nullable
    private synchronized GpxFile buildGpxFile(@NonNull List<AmenityIndexRepository> repos,
                                              @NonNull TravelArticle article,
                                              @NonNull HeightDataLoader.Cancellable isCancelled) {
        List<BinaryMapDataObject> segmentList = new ArrayList<>();
        Map<String, String> gpxFileExtensions = new TreeMap<>();
        List<Amenity> pointList = new ArrayList<>();
        List<String> pgNames = new ArrayList<>();
        List<String> pgIcons = new ArrayList<>();
        List<String> pgColors = new ArrayList<>();
        List<String> pgBackgrounds = new ArrayList<>();

        Map<String, List<BinaryMapDataObject>> memberSegments = new LinkedHashMap<>();
        boolean loaded;
        if (article instanceof TravelGpx superRoute && superRoute.isSuperRoute && superRoute.getAmenity() != null) {
            Amenity amenity = superRoute.getAmenity();
            getPointList(Map.of(amenity.getId(), amenity), gpxFileExtensions, pgNames, pgIcons, pgColors, pgBackgrounds);
            loaded = fetchSuperRouteMembers(repos, amenity, memberSegments, pointList, isCancelled);
        } else {
            loaded = fetchSegmentsAndPoints(repos, article, segmentList, pointList, gpxFileExtensions,
                    pgNames, pgIcons, pgColors, pgBackgrounds, isCancelled);
        }

        if (!loaded || isCancelled.isCancelled()) {
            return null;
        }

        GpxFile gpxFile;
        boolean isSuperRoute = false;
        if (article instanceof TravelGpx travelGpx) {
            gpxFile = new GpxFile(Version.getFullVersion(app));
            gpxFile.getMetadata().setName(Objects.requireNonNullElse(article.title, article.routeId)); // path is name
            if (!Algorithms.isEmpty(article.title) && article.hasOsmRouteId()) {
                gpxFileExtensions.putIfAbsent("name", article.title);
            }
            if (!Algorithms.isEmpty(article.description)) {
                gpxFile.getMetadata().setDesc(article.description);
            }
            isSuperRoute = travelGpx.isSuperRoute;
        } else {
            String description = article.getDescription();
            String title = FileUtils.isValidFileName(description) ? description : article.getTitle();
            gpxFile = new GpxFile(title, article.getLang(), article.getContent());
            gpxFile.setAuthor(Version.getFullVersion(app));
        }

        if (gpxFileExtensions.containsKey(TAG_URL) && gpxFileExtensions.containsKey(TAG_URL_TEXT)) {
            gpxFile.getMetadata().setLink(new Link(gpxFileExtensions.get(TAG_URL), gpxFileExtensions.get(TAG_URL_TEXT), null));
            gpxFileExtensions.remove(TAG_URL_TEXT);
            gpxFileExtensions.remove(TAG_URL);
        } else if (gpxFileExtensions.containsKey(TAG_URL)) {
            gpxFile.getMetadata().setLink(new Link(gpxFileExtensions.get(TAG_URL)));
            gpxFileExtensions.remove(TAG_URL);
        }

        if (!Algorithms.isEmpty(article.getImageTitle())) {
            gpxFile.getMetadata().setLink(new Link(TravelArticle.getImageUrl(article.getImageTitle(), false)));
        }

        if (!segmentList.isEmpty() || isSuperRoute) {
            gpxFile.setTracks(new ArrayList<>());
            gpxFile.setHasAltitude(false);
            if (isSuperRoute) {
                memberSegments.forEach((name, segments) -> addTrack(gpxFile, name, segments));
            } else {
                addTrack(gpxFile, null, segmentList);
            }

            if (!(article instanceof TravelGpx)) {
                gpxFile.setRef(article.ref);
            }
            if (gpxFileExtensions.containsKey(GpxUtilities.ACTIVITY_TYPE)) {
                final String activityType =  gpxFileExtensions.get(GpxUtilities.ACTIVITY_TYPE);
                gpxFile.getMetadata().getExtensionsToWrite().put(GpxUtilities.ACTIVITY_TYPE, activityType);

                // cleanup type and activity tags
                gpxFileExtensions.remove(ROUTE_TYPE);
                gpxFileExtensions.remove(ROUTE_ACTIVITY_TYPE);
                gpxFileExtensions.remove(ROUTE_ACTIVITY_TYPE + "_" + activityType);
                gpxFileExtensions.remove(GpxUtilities.ACTIVITY_TYPE); // moved to the metadata
            }

            Gson gson = new Gson();
            Type type = new TypeToken<Map<String, String>>() {}.getType();
            if (gpxFileExtensions.containsKey(EXTENSIONS_EXTRA_TAGS)) {
                Map<String, String> jsonMap = gson.fromJson(gpxFileExtensions.get(EXTENSIONS_EXTRA_TAGS), type);
                if (jsonMap != null) {
                    gpxFile.getExtensionsToWrite().putAll(jsonMap);
                }
                gpxFileExtensions.remove(EXTENSIONS_EXTRA_TAGS);
            }
            if (gpxFileExtensions.containsKey(METADATA_EXTRA_TAGS)) {
                Map<String, String> jsonMap = gson.fromJson(gpxFileExtensions.get(METADATA_EXTRA_TAGS), type);
                if (jsonMap != null) {
                    gpxFile.getMetadata().getExtensionsToWrite().putAll(jsonMap);
                }
                gpxFileExtensions.remove(METADATA_EXTRA_TAGS);
            }

            gpxFile.getExtensionsToWrite().putAll(gpxFileExtensions); // finally
        }
        reconstructPointsGroups(gpxFile, pgNames, pgIcons, pgColors, pgBackgrounds); // create groups before points
        if (!pointList.isEmpty()) {
            sortPointList(pointList);
            for (Amenity wayPoint : pointList) {
                gpxFile.addPoint(article.createWptPt(wayPoint, article.getLang()));
            }
        }
        article.gpxFile = gpxFile;
        return gpxFile;
    }

    private void addTrack(@NonNull GpxFile gpxFile, @Nullable String name, @NonNull List<BinaryMapDataObject> segments) {
        Track track = new Track();
        for (BinaryMapDataObject segment : segments) {
            TrkSegment trkSegment = new TrkSegment();
            for (int i = 0; i < segment.getPointsLength(); i++) {
                WptPt point = new WptPt();
                point.setLat(MapUtils.get31LatitudeY(segment.getPoint31YTile(i)));
                point.setLon(MapUtils.get31LongitudeX(segment.getPoint31XTile(i)));
                trkSegment.getPoints().add(point);
            }
            String ele_graph = segment.getTagValue(ELE_GRAPH);
            if (!Algorithms.isEmpty(ele_graph)) {
                gpxFile.setHasAltitude(true);
                List<Integer> heightRes = KMapAlgorithms.INSTANCE.decodeIntHeightArrayGraph(ele_graph, 3);
                double startEle = Algorithms.parseDoubleSilently(segment.getTagValue(START_ELEVATION), 0);
                KMapAlgorithms.INSTANCE.augmentTrkSegmentWithAltitudes(trkSegment, heightRes, startEle);
            }
            track.getSegments().add(trkSegment);
        }
        Track mergedTrack = TravelObfGpxTrackOptimizer.mergeOverlappedSegmentsAtEdges(track);
        if (name != null) {
            mergedTrack.setName(name);
        }
        gpxFile.getTracks().add(mergedTrack);
    }

    private boolean fetchSuperRouteMembers(@NonNull List<AmenityIndexRepository> repos,
                                           @NonNull Amenity superRoute,
                                           @NonNull Map<String, List<BinaryMapDataObject>> memberSegments,
                                           @NonNull List<Amenity> pointList,
                                           @NonNull HeightDataLoader.Cancellable isCancelled) {
        String memberIds = superRoute.getAdditionalInfo(Amenity.ROUTE_MEMBERS_IDS);
        String routeId = Algorithms.emptyIfNull(superRoute.getRouteId());
        Map<String, List<Amenity>> members = app.getResourceManager().getAmenitySearcher()
                .searchRouteMembers((memberIds + " " + routeId).trim());
        List<Amenity> ownAmenities = members.get(routeId);
        if (ownAmenities != null) {
            for (Amenity amenity : ownAmenities) {
                if (ROUTE_TRACK_POINT.equals(amenity.getSubType())) {
                    pointList.add(amenity);
                }
            }
        }
        for (String memberId : memberIds.split(" ")) {
            List<Amenity> amenities = members.get(memberId);
            if (Algorithms.isEmpty(amenities) || !amenities.get(0).isRouteTrack()) {
                continue;
            }
            TravelGpx member = new TravelGpx(amenities.get(0));
            List<BinaryMapDataObject> segments = new ArrayList<>();
            if (!fetchTravelGpx(repos, member, segments, pointList, new TreeMap<>(), new ArrayList<>(),
                    new ArrayList<>(), new ArrayList<>(), new ArrayList<>(), isCancelled)) {
                return false;
            }
            if (!segments.isEmpty()) {
                String name = Algorithms.isEmpty(member.getTitle()) ? memberId : member.getTitle();
                memberSegments.computeIfAbsent(name, k -> new ArrayList<>()).addAll(segments);
            }
        }
        return !isCancelled.isCancelled();
    }

    private void sortPointList(List<Amenity> pointList) {
        // Sort mixed "String Number" names to prettify WptPt list:
        // [Station 5, Station 1, "", Station 15, Station 9, Station 17] =>
        // [Station 1, Station 5, Station 9, Station 15, Station 17, ""]
        pointList.sort((p1, p2) -> {
            String a = p1.getName(), b = p2.getName();
            if (a == null || a.isBlank()) return (b == null || b.isBlank()) ? 0 : 1;
            if (b == null || b.isBlank()) return -1;
            return icuNumericCollator.compare(a, b);
        });
    }

    private boolean fetchSegmentsAndPoints(@NonNull List<AmenityIndexRepository> repos,
                                           @NonNull TravelArticle article,
                                           @NonNull List<BinaryMapDataObject> segmentList,
                                           @NonNull List<Amenity> pointList,
                                           @NonNull Map<String, String> gpxFileExtensions,
                                           @NonNull List<String> pgNames,
                                           @NonNull List<String> pgIcons,
                                           @NonNull List<String> pgColors,
                                           @NonNull List<String> pgBackgrounds,
                                           @NonNull HeightDataLoader.Cancellable isCancelled) {
        if (article instanceof TravelGpx travelGpx) {
            // GPX files in OBF (track collections, OSM routes, etc)
            return fetchTravelGpx(repos, travelGpx, segmentList, pointList, gpxFileExtensions,
                    pgNames, pgIcons, pgColors, pgBackgrounds, isCancelled);
        } else {
            // Wikivoyage
            return fetchTravelArticle(repos, article, pointList, gpxFileExtensions,
                    pgNames, pgIcons, pgColors, pgBackgrounds, isCancelled);
        }
    }

    private boolean fetchTravelGpx(@NonNull List<AmenityIndexRepository> repos,
                                   @NonNull TravelGpx travelGpx,
                                   @NonNull List<BinaryMapDataObject> segmentList,
                                   @NonNull List<Amenity> pointList,
                                   @NonNull Map<String, String> gpxFileExtensions,
                                   @NonNull List<String> pgNames,
                                   @NonNull List<String> pgIcons,
                                   @NonNull List<String> pgColors,
                                   @NonNull List<String> pgBackgrounds,
                                   @NonNull HeightDataLoader.Cancellable isCancelled) {
        int left = 0, right = Integer.MAX_VALUE, top = 0, bottom = Integer.MAX_VALUE;
        if (travelGpx.hasBbox31()) {
            left = (int) travelGpx.getBbox31().left;
            right = (int) travelGpx.getBbox31().right;
            top = (int) travelGpx.getBbox31().top;
            bottom = (int) travelGpx.getBbox31().bottom;
        }

        BinaryMapIndexReader.SearchFilter mapRequestFilter = null;
        String routeType = travelGpx.getRouteType();
        if (routeType != null) {
            mapRequestFilter = new BinaryMapIndexReader.SearchFilter() {
                @Override
                public boolean accept(TIntArrayList types, BinaryMapIndexReader.MapIndex mapIndex) {
                    Integer osmRouteType = mapIndex.getRule(ROUTE_TYPE, routeType);
                    if (osmRouteType != null && types.contains(osmRouteType)) {
                        return true;
                    }
                    Integer userGpxType = mapIndex.getRule("route", "segment");
                    return userGpxType != null && types.contains(userGpxType);
                }
            };
        }

        BinaryMapIndexReader.SearchPoiTypeFilter poiTypeFilter = null;
        String subType = travelGpx.getAmenitySubType();
        if (!Algorithms.isEmpty(subType)) {
            poiTypeFilter = new BinaryMapIndexReader.SearchPoiTypeFilter() {
                @Override
                public boolean accept(PoiCategory poiCategory, String s) {
                    for (String type : subType.split(";")) {
                        if (type.equals(s) || ROUTE_TRACK.equals(s) || ROUTE_TRACK_POINT.equals(s)) {
                            return true;
                        }
                    }
                    return false;
                }

                @Override
                public boolean isEmpty() {
                    return false;
                }
            };
        } else {
            // Non-POI-based GPX (to keep compatibility with legacy data)
            poiTypeFilter = getSearchFilter(travelGpx.getMainFilterString(), travelGpx.getPointFilterString());
        }

        Map<Long, BinaryMapDataObject> geometryMap = new LinkedHashMap<>(); // live-updates
        Map<Long, Amenity> amenityMap = new LinkedHashMap<>(); // live-updates
        List<Amenity> currentAmenities = new ArrayList<>();

        SearchRequest<Amenity> pointRequest = BinaryMapIndexReader.buildSearchPoiRequest(
                0, 0, Algorithms.emptyIfNull(travelGpx.routeId), left, right, top, bottom, poiTypeFilter,
                getAmenityMatcher(travelGpx, amenityMap, currentAmenities, isCancelled), null);

        SearchRequest<BinaryMapDataObject> mapRequest = BinaryMapIndexReader
                .buildSearchRequest(left, right, top, bottom, 15, mapRequestFilter,
                        matchSegmentsByRefTitleRouteId(travelGpx, geometryMap, isCancelled));

        if (travelGpx.routeRadius > 0 && !travelGpx.hasBbox31()) {
            mapRequest.setBBoxRadius(travelGpx.lat, travelGpx.lon, travelGpx.routeRadius);
            pointRequest.setBBoxRadius(travelGpx.lat, travelGpx.lon, travelGpx.routeRadius);
        }

        // ResourceManager.getAmenityRepositories() returns OBF files list in Z-A order.
        // Live updates require A-Z order, so use reverted iterator as the easiest way.
        ListIterator<AmenityIndexRepository> li = repos.listIterator(repos.size());
        while (li.hasPrevious()) {
            AmenityIndexRepository repo = li.previous();
            if (isCancelled.isCancelled()) {
                return false;
            }
            if (shouldSkipRepository(repo, travelGpx)) {
                continue; // speed up reading (skip inappropriate obf files)
            }
            currentAmenities.clear();

            if (!repo.isPoiSectionIntersects(pointRequest)) {
                continue;
            }

            if (!Algorithms.isEmpty(travelGpx.routeId)) {
                repo.searchPoiByName(pointRequest); // indexed route_id
            }
            if (currentAmenities.isEmpty()) {
                repo.searchPoi(pointRequest); // try non-indexed route_id
            }
            if (currentAmenities.isEmpty()) {
                continue;
            }

            mapRequest.clearSearchBoxes();
            mapRequest.setSearchBoxes(getGroupedPoints(currentAmenities));
            repo.searchMapIndex(mapRequest);
        }

        pointList.addAll(getPointList(amenityMap, gpxFileExtensions, pgNames, pgIcons, pgColors, pgBackgrounds));
        segmentList.addAll(geometryMap.values());
        return !isCancelled.isCancelled();
    }

    private List<QuadRect> getGroupedPoints(List<Amenity> amenities) {
        if (Algorithms.isEmpty(amenities)) {
            return null;
        }
        Map<String, QuadRect> groups = new LinkedHashMap<>();
        List<QuadRect> result = new ArrayList<>();
        for (Amenity am : amenities) {
            if (!am.isRouteTrack()) {
                continue;
            }
            int x31 = MapUtils.get31TileNumberX(am.getLocation().getLongitude());
            int y31 = MapUtils.get31TileNumberY(am.getLocation().getLatitude());
            String group = am.getAdditionalInfo(ROUTE_SEGMENT_INDEX);
            if (group == null) {
                result.add(new QuadRect(x31, y31, x31, y31));
            } else {
                QuadRect qr = groups.computeIfAbsent(group, s -> new QuadRect(x31, y31, x31, y31));
                qr.expand(x31, y31, x31, y31);
            }
        }
        result.addAll(groups.values());
        return result;
    }

    private boolean shouldSkipRepository(AmenityIndexRepository repo, TravelArticle article) {
        if (repo.isWorldMap()) {
            return true; // World (basemap) files have huge bbox but never contain GPX data
        }
        if (article.hasOsmRouteId()) {
            return false; // OSM routes are always supposed to read from multiple files
        }
        if (article.file != null && !Algorithms.objectEquals(repo.getFile(), article.file)) {
            return true; // skip inappropriate File
        }
        if (article instanceof TravelGpx that) {
            if (!repo.getReaderPoiIndexes().isEmpty() && !Algorithms.objectEquals(
                    repo.getReaderPoiIndexes().get(0).getName(), that.getAmenityRegionName())) {
                return true; // skip inappropriate RegionName
            }
        }
        return false;
    }

    private boolean fetchTravelArticle(@NonNull List<AmenityIndexRepository> repos,
                                       @NonNull TravelArticle article,
                                       @NonNull List<Amenity> pointList,
                                       @NonNull Map<String, String> gpxFileExtensions,
                                       @NonNull List<String> pgNames,
                                       @NonNull List<String> pgIcons,
                                       @NonNull List<String> pgColors,
                                       @NonNull List<String> pgBackgrounds,
                                       @NonNull HeightDataLoader.Cancellable isCancelled) {
        Map<Long, Amenity> amenityMap = new LinkedHashMap<>();
        List<Amenity> currentAmenities = new ArrayList<>();
        String routeId = article.getRouteId();
        for (AmenityIndexRepository repo : repos) {
            try {
                if (isCancelled.isCancelled()) {
                    return false;
                }
                if (shouldSkipRepository(repo, article)) {
                    continue;
                }
                currentAmenities.clear();
                // route_name of article points is not in the POI name index, so search by title misses most of them
                if (!Algorithms.isEmpty(routeId)) {
                    repo.searchPoiByName(buildArticlePointsRequest(article, routeId, amenityMap,
                            currentAmenities, isCancelled)); // indexed route_id
                }
                if (currentAmenities.isEmpty()) {
                    BinaryMapIndexReader.SearchRequest<Amenity> pointRequest = buildArticlePointsRequest(article,
                            Algorithms.emptyIfNull(article.title), amenityMap, currentAmenities, isCancelled);
                    if (!Algorithms.isEmpty(article.title)) {
                        repo.searchPoiByName(pointRequest);
                    } else {
                        repo.searchPoi(pointRequest);
                    }
                }
            } catch (Exception e) {
                LOG.error(e.getMessage());
            }
        }
        List<Amenity> amenities = getPointList(amenityMap, gpxFileExtensions, pgNames, pgIcons, pgColors, pgBackgrounds);
        pointList.addAll(amenities);
        return !isCancelled.isCancelled();
    }

    @NonNull
    private BinaryMapIndexReader.SearchRequest<Amenity> buildArticlePointsRequest(@NonNull TravelArticle article,
                                                                                @NonNull String query,
                                                                                @NonNull Map<Long, Amenity> amenityMap,
                                                                                @NonNull List<Amenity> currentAmenities,
                                                                                @NonNull HeightDataLoader.Cancellable isCancelled) {
        BinaryMapIndexReader.SearchRequest<Amenity> request = BinaryMapIndexReader.buildSearchPoiRequest(
                0, 0, query, 0, Integer.MAX_VALUE, 0, Integer.MAX_VALUE,
                getSearchFilter(article.getMainFilterString(), article.getPointFilterString()),
                getAmenityMatcher(article, amenityMap, currentAmenities, isCancelled),
                null);
        if (article.routeRadius > 0 && !article.hasBbox31()) {
            request.setBBoxRadius(article.lat, article.lon, article.routeRadius);
        }
        return request;
    }

    private List<Amenity> getPointList(Map<Long, Amenity> amenityMap,
                                       Map<String, String> gpxFileExtensions,
                                       @NonNull List<String> pgNames,
                                       @NonNull List<String> pgIcons,
                                       @NonNull List<String> pgColors,
                                       @NonNull List<String> pgBackgrounds) {
        boolean isAlreadyProcessed = false;
        List<Amenity> result = new ArrayList<>();
        for (Amenity amenity : amenityMap.values()) {
            if (amenity.isRouteTrack() || amenity.isSuperRoute()) {
                if (!isAlreadyProcessed) {
                    isAlreadyProcessed = true;
                    reconstructActivityFromAmenity(amenity, gpxFileExtensions);
                    amenity.getNamesMap(true).forEach((lang, value) ->
                            {
                                if (!"ref".equals(lang) && !"sym".equals(lang)) {
                                    gpxFileExtensions.put("name:" + lang, value);
                                }
                            }
                    );
                    for (String tag : amenity.getAdditionalInfoKeys()) {
                        String value = amenity.getAdditionalInfo(tag);
                        if (tag.startsWith(OBF_POINTS_GROUPS_PREFIX)) {
                            List<String> values = Arrays.asList(value.split(OBF_POINTS_GROUPS_DELIMITER));
                            switch (tag) {
                                case OBF_POINTS_GROUPS_NAMES -> pgNames.addAll(values);
                                case OBF_POINTS_GROUPS_ICONS -> pgIcons.addAll(values);
                                case OBF_POINTS_GROUPS_COLORS -> pgColors.addAll(values);
                                case OBF_POINTS_GROUPS_BACKGROUNDS -> pgBackgrounds.addAll(values);
                            }
                        } else if (!doNotSaveAmenityGpxTags.contains(tag)) {
                            gpxFileExtensions.put(tag, value);
                        }
                    }
                }
            } else if (ROUTE_TRACK_POINT.equals(amenity.getSubType())) {
                result.add(amenity);
            } else {
                String amenityLang = amenity.getTagSuffix(Amenity.LANG_YES + ":");
                if (Algorithms.stringsEqual(article.lang, amenityLang)) {
                    result.add(amenity);
                }
            }
        }
        return result;
    }

    @NonNull
    private ResultMatcher<Amenity> getAmenityMatcher(@NonNull TravelArticle article,
                                                     @NonNull Map<Long, Amenity> commonMap,
                                                     @NonNull List<Amenity> currentList,
                                                     @NonNull HeightDataLoader.Cancellable isCancelled) {
        return new ResultMatcher<Amenity>() {
            @Override
            public boolean publish(Amenity amenity) {
                if (amenity.isClosed()) {
                    commonMap.remove(amenity.getId()); // live-updates
                }
                if (article.getRouteId() != null && article.getRouteId().equals(amenity.getRouteId())) {
                    commonMap.put(amenity.getId(), amenity);
                    currentList.add(amenity);
                }
                return false;
            }
            @Override
            public boolean isCancelled() {
                return isCancelled.isCancelled();
            }
        };
    }

    private void reconstructActivityFromAmenity(@NonNull Amenity amenity,
                                                @NonNull Map<String, String> gpxFileExtensions) {
        if ((amenity.isRouteTrack() || amenity.isSuperRoute()) && amenity.getSubType() != null) {
            for (String subType : amenity.getSubType().split(";")) {
                if (subType.startsWith(ROUTES_PREFIX)) {
                    String osmValue = amenity.getType().getPoiTypeByKeyName(subType).getOsmValue();
                    if (!Algorithms.isEmpty(osmValue)) {
                        if (amenity.hasOsmRouteId() || !"other".equals(osmValue)) {
                            gpxFileExtensions.put(ROUTE_TYPE, osmValue); // do not litter gpx with default route_type
                        }
                        RouteActivityHelper helper = app.getRouteActivityHelper();
                        for (String key : amenity.getAdditionalInfoKeys()) {
                            if (key.startsWith(ROUTE_ACTIVITY_TYPE + "_")) {
                                String activityType = amenity.getAdditionalInfo(key);
                                if (!activityType.isEmpty() && helper.findRouteActivity(activityType) != null) {
                                    gpxFileExtensions.put(GpxUtilities.ACTIVITY_TYPE, activityType); // osmand:activity in gpx
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @NonNull
    private ResultMatcher<BinaryMapDataObject> matchSegmentsByRefTitleRouteId(
            @NonNull TravelArticle article,
            @NonNull Map<Long, BinaryMapDataObject> binaryMapDataObjectMap,
            @NonNull HeightDataLoader.Cancellable isCancelled) {
        return new ResultMatcher<BinaryMapDataObject>() {
            @Override
            public boolean publish(BinaryMapDataObject object) {
                if (isDeletedBinaryMapDataObject(object)) {
                    binaryMapDataObjectMap.remove(object.getId()); // live-updates
                }
                if (object.getPointsLength() > 1) {
                    String routeId = article.getRouteId();
                    boolean equalRouteId = !Algorithms.isEmpty(routeId) && routeId.equals(object.getTagValue(ROUTE_ID));

                    if (article instanceof TravelGpx && equalRouteId) {
                        binaryMapDataObjectMap.put(object.getId(), object);// GPX-in-OBF requires mandatory route_id
                    } else {
                        String name = article.getTitle(), ref = article.ref;
                        boolean equalName = !Algorithms.isEmpty(name) && name.equals(object.getName());
                        boolean equalRef = !Algorithms.isEmpty(ref) && ref.equals(object.getTagValue(REF));
                        if ((equalRouteId && (equalRef || equalName) || (equalRef && equalName))) {
                            binaryMapDataObjectMap.put(object.getId(), object);// Wikivoyage is allowed to match mixed tags
                        }
                    }
                }
                return false;
            }
            @Override
            public boolean isCancelled() {
                return isCancelled.isCancelled();
            }
        };
    }

    public static boolean isDeletedBinaryMapDataObject(BinaryMapDataObject object) {
        if (object.getTypes().length == 0) {
            return false;
        }
        Integer delete = object.getMapIndex().getRule(Amenity.OSM_DELETE_TAG, Amenity.OSM_DELETE_VALUE);
        if (delete == null) {
            return false;
        }
        return object.getTypes()[0] == delete;
    }

    private void reconstructPointsGroups(@NonNull GpxFile gpxFile,
                                         @NonNull List<String> pgNames,
                                         @NonNull List<String> pgIcons,
                                         @NonNull List<String> pgColors,
                                         @NonNull List<String> pgBackgrounds) {
        if (pgNames.size() == pgIcons.size() &&
                pgIcons.size() == pgColors.size() && pgColors.size() == pgBackgrounds.size()) {
            for (int i = 0; i < pgNames.size(); i++) {
                String name = pgNames.get(i);
                String icon = pgIcons.get(i);
                String background = pgBackgrounds.get(i);
                int color = KAlgorithms.INSTANCE.parseColor(pgColors.get(i));
                if (name.isEmpty() || OBF_POINTS_GROUPS_EMPTY_NAME_STUB.equals(name)) {
                    name = GpxFile.DEFAULT_WPT_GROUP_NAME; // follow current default
                }
                GpxUtilities.PointsGroup pg = new GpxUtilities.PointsGroup(name, icon, background, color);
                gpxFile.addPointsGroup(pg);
            }
        }
    }
}
