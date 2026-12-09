package net.osmand.map;

import net.osmand.PlatformUtil;
import net.osmand.binary.BinaryMapDataObject;
import net.osmand.binary.BinaryMapIndexReader;
import net.osmand.data.LatLon;
import net.osmand.search.core.spatial.SpatialTextSearchAPI;

import net.osmand.data.LatLon;

import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class OsmandRegionsTest {
    OsmandRegions osmandRegions;

    public OsmandRegionsTest() {
        try {
            osmandRegions = PlatformUtil.getOsmandRegions();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void testRegionSearchMatching() {
        WorldRegion pennsylvania = osmandRegions.getRegionDataByDownloadName("us_pennsylvania_northamerica");
        Assert.assertFalse(matches("1", pennsylvania)); // 1-char queries matched all regions
        Assert.assertTrue(matches("PA", pennsylvania)); // ref

        WorldRegion meuse = osmandRegions.getRegionDataByDownloadName("france_great-east_meuse_europe");
        Assert.assertFalse(matches("55", meuse)); // ref

        WorldRegion bicol = osmandRegions.getRegionDataByDownloadName("philippines_bicol-region_asia");
        Assert.assertFalse(matches("5", bicol)); // alt_name

        WorldRegion centralVisayas = osmandRegions.getRegionDataByDownloadName("philippines_central-visayas_asia");
        Assert.assertFalse(matches("7", centralVisayas)); // alt_name

        WorldRegion bangkaBelitung = osmandRegions.getRegionDataByDownloadName("indonesia_bangka-belitung_asia");
        Assert.assertFalse(matches("1", bangkaBelitung)); // ref

        WorldRegion calabarzon = osmandRegions.getRegionDataByDownloadName("philippines_calabarzon_asia");
        Assert.assertFalse(matches("4", calabarzon)); // alt_name

        WorldRegion bali = osmandRegions.getRegionDataByDownloadName("indonesia_bali_asia");
        Assert.assertFalse(matches("22", bali)); // ref

        WorldRegion westNusaTenggara = osmandRegions.getRegionDataByDownloadName("indonesia_nusa-tenggara-barat_asia");
        Assert.assertFalse(matches("33", westNusaTenggara)); // ref

        WorldRegion westPapua = osmandRegions.getRegionDataByDownloadName("indonesia_irian-jaya-barat_asia");
        Assert.assertFalse(matches("44", westPapua)); // ref
    }

    @Test
    public void testTimezones() throws IOException {
        // skipped until the bundled regions.ocbf carries time zones
        Assume.assumeNotNull(osmandRegions.getTimezone(new LatLon(50.4501, 30.5234)));
        assertTimezone(50.4501, 30.5234, "Europe/Kyiv");
        assertTimezone(-35.2809, 149.1300, "Australia/Sydney"); // Canberra
        assertTimezone(31.7619, -106.4850, "America/Denver"); // El Paso inside a Chicago region of Texas
        assertTimezone(33.4484, -112.0740, "America/Phoenix");
        assertTimezone(35.6806, -109.0525, "America/Denver"); // Window Rock, Navajo Nation in Arizona
        assertTimezone(-43.9535, -176.5597, "Pacific/Chatham");
        assertTimezone(-27.1500, -109.4333, "Pacific/Easter");
        assertTimezone(37.7412, -25.6756, "Atlantic/Azores");
        assertTimezone(-31.5553, 159.0821, "Australia/Lord_Howe");
        assertTimezone(42.0786, -8.4805, "Europe/Lisbon"); // Monção: the Galicia polygon reaches over the border
        assertTimezone(45.1845, -67.2775, "America/New_York"); // Calais, Maine inside the New Brunswick polygon
        assertTimezone(-4.2129, -69.9426, "America/Bogota"); // Leticia
        List<String> urumqi = osmandRegions.getTimezones(new LatLon(43.8256, 87.6168));
        Assert.assertTrue(urumqi.toString(), urumqi.contains("Asia/Urumqi") && urumqi.contains("Asia/Shanghai"));
    }

    private void assertTimezone(double lat, double lon, String expected) throws IOException {
        Assert.assertEquals(lat + ", " + lon, expected, osmandRegions.getTimezone(new LatLon(lat, lon)));
    }

    private boolean matches(String query, WorldRegion region) {
        return OsmandRegions.isRegionNameMatched(query, region.getRegionSearchText());
    }

    @Test
    public void testRemoveDuplicates() {
        List<String> cz = List.of(
                "czech-republic_jihovychod_europe",
                "czech-republic_jihozapad_europe",
                "czech-republic_moravskoslezsko_europe",
                "czech-republic_praha_europe",
                "czech-republic_severovychod_europe",
                "czech-republic_severozapad_europe",
                "czech-republic_stredni-cechy_europe",
                "czech-republic_stredni-morava_europe"
        );
        List<WorldRegion> regions = new ArrayList<>();
        for (String downloadName : cz) {
            regions.add(osmandRegions.getRegionDataByDownloadName(downloadName));
        }
        Set<String> deduplicatedDownloadNames = new HashSet<>();
        for (WorldRegion region : WorldRegion.removeDuplicates(regions)) {
            deduplicatedDownloadNames.add(region.getRegionDownloadName());
        }
        Assert.assertEquals(deduplicatedDownloadNames.size(), cz.size());
        Assert.assertTrue(deduplicatedDownloadNames.contains("czech-republic_praha_europe"));
    }

    @Test
    public void testGetCountryRegion() {
        // a country is the region right under a continent
        Assert.assertEquals("europe_germany", countryId("germany_berlin_europe"));
        Assert.assertEquals("europe_germany", countryId("germany_europe"));
        Assert.assertEquals("europe_netherlands", countryId("netherlands_noord-holland_europe"));
        Assert.assertEquals("europe_ukraine", countryId("ukraine_kyiv-city_europe"));
        Assert.assertEquals("northamerica_us", countryId("us_new-hampshire_northamerica"));

        // a country that is placed next to the continents instead of under one
        Assert.assertEquals("russia", countryId("russia_moscow_asia"));
        Assert.assertEquals("russia", countryId("russia_north-caucasus-federal-district_asia"));

        // continents and the world itself are not countries
        Assert.assertNull(osmandRegions.getRegionData("europe").getCountryRegion());
        Assert.assertNull(osmandRegions.getWorldRegion().getCountryRegion());
    }

    private String countryId(String downloadName) {
        WorldRegion region = osmandRegions.getRegionDataByDownloadName(downloadName);
        Assert.assertNotNull("Unknown region " + downloadName, region);
        WorldRegion country = region.getCountryRegion();
        return country != null ? country.getRegionId() : null;
    }

    @Test
    public void testGetRegionsToDownload() {
        // Prague not part of Central Bohemia
        testIncludedExcluded(50.087463, 14.421259,
                "czech-republic_praha_europe", "czech-republic_stredni-cechy_europe");

        // ACT not part of New South Wales
        testIncludedExcluded(-35.308056, 149.124444,
                "australia-oceania_australian-capital-territory_australia-oceania",
                "australia-oceania_new-south-wales_australia-oceania");

        // Additional subregion query must return the main region name (Lienz, Tirol, Austria)
        testIncludedExcluded(46.82987, 12.76812, "austria_tyrol_europe", "");
    }

    @Test
    public void testRegionLookupsDuringSpatialSearch() throws Exception {
        // with the shared regions.getReader() this failed: "InputStream#read(byte[]) returned invalid result: 0"
        BinaryMapIndexReader searchReader = SpatialTextSearchAPI.openRegionsReader(osmandRegions);
        Assert.assertNotNull(searchReader);
        try {
            Assert.assertNotSame(osmandRegions.getReader(), searchReader);
            Assert.assertSame(osmandRegions.getReader().getFile(), searchReader.getFile());
            Throwable failure = readWhileLookingUp(searchReader);
            Assert.assertNull(String.valueOf(failure), failure);
        } finally {
            searchReader.close();
        }
    }

    @Test
    public void testRegionsFileMovedByDataStorage() throws Exception {
        // Data storage moves regions.ocbf while the app runs: the search copy opened the old path (ENOENT)
        File from = copyRegionsFile();
        File to = copyRegionsFile();
        OsmandRegions regions = new OsmandRegions(from.getAbsolutePath());
        try {
            regions.reopenFile(to);
            Assert.assertEquals("Don't move keeps the old file", from, regions.getReader().getFile());
            // the move deletes the old file; Windows cannot delete an open one
            regions.getReader().close();
            Assert.assertTrue(from.delete());
            regions.reopenFile(to);
            BinaryMapIndexReader searchReader = SpatialTextSearchAPI.openRegionsReader(regions);
            Assert.assertNotNull("the search copy did not open the moved file", searchReader);
            searchReader.close();
            Assert.assertFalse(regions.getWorldRegionsAt(new LatLon(49.1922, 16.6113)).isEmpty());
        } finally {
            regions.close();
            for (File file : new File[] {from, to}) {
                file.delete();
                file.getParentFile().delete();
            }
        }
    }

    private File copyRegionsFile() throws IOException {
        File file = new File(Files.createTempDirectory("regions").toFile(), OsmandRegions.REGIONS_OCBF);
        try (InputStream is = OsmandRegions.class.getResourceAsStream(OsmandRegions.REGIONS_OCBF)) {
            Files.copy(is, file.toPath());
        }
        return file;
    }

    private Throwable readWhileLookingUp(BinaryMapIndexReader reader) throws InterruptedException {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean done = new AtomicBoolean();
        Thread search = new Thread(() -> {
            try {
                for (int i = 0; i < 10 && failure.get() == null; i++) {
                    reader.searchMapIndex(BinaryMapIndexReader.buildSearchRequest(0, Integer.MAX_VALUE, 0, Integer.MAX_VALUE, 5, null));
                }
            } catch (Throwable e) {
                failure.compareAndSet(null, e);
            } finally {
                done.set(true);
            }
        });
        search.start();
        LatLon[] points = {new LatLon(50.087463, 14.421259), new LatLon(46.82987, 12.76812), new LatLon(-33.8688, 151.2093)};
        try {
            for (int i = 0; !done.get() && failure.get() == null; i++) {
                osmandRegions.getWorldRegionsAt(points[i % points.length]);
            }
        } catch (Throwable e) {
            failure.compareAndSet(null, e);
        }
        search.join();
        return failure.get();
    }

    private void testIncludedExcluded(double lat, double lon, String included, String excluded) {
        try {
            Set<String> downloadNames = new HashSet<>();
            for (BinaryMapDataObject region : osmandRegions.getRegionsToDownload(lat, lon)) {
                downloadNames.add(osmandRegions.getDownloadName(region));
            }
            Assert.assertTrue(downloadNames.contains(included));
            Assert.assertFalse(downloadNames.contains(excluded));
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
