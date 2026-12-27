package net.osmand.router;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

import net.osmand.Location;

import org.junit.Assert;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.Parameterized;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Follow track on a real GPX: a drive described in track_drive/*.json, the remaining distance to the finish checked
 * after every step as the navigator shows it.
 * <p>
 * A JSON holds one drive: "tests" are its steps, "expect" the remaining distance after each of them ("1.43 km",
 * "210 m"; for a step with "check" the last check; "check": "decreasing" also wants the distance to go down from
 * check to check). The car always drives along the track, the shortest way
 * forward from the start point to the end point; "u-turn" drives back to the start. Every check calculates the route
 * around the place on the track ({@link FollowedTrackPlace}), as {@code RoutingHelper} and {@code GpxRouteHelper}
 * do: unknown on the first step and until the route leads onto the track. A step with "restart" stops navigation and
 * starts it anew, the place forgotten; "app-restart" restarts the app, navigation goes on from the place saved
 * before. "startPoint" ("nearest" or "start", required) is Point of the track to navigate; "start" follows the whole
 * track while the place is unknown. A step with "startPoint" changes it at its first check, which starts the place
 * anew.
 * <p>
 * Run with -DtrackDrive.sim=&lt;dir&gt; (or TRACK_DRIVE_SIM=&lt;dir&gt; in the environment of Gradle) to write the same drive as a GPX for "Simulate your position", with a
 * waypoint and a stop at every check.
 */
@RunWith(Parameterized.class)
public class GpxTrackDriveTest {

	private static final String DIR = "src/test/resources/track_drive/";
	// Gradle does not pass -D of its command line to the tests, so an environment variable works too
	private static final String SIM_DIR = System.getProperty("trackDrive.sim", System.getenv("TRACK_DRIVE_SIM"));
	private static final String DECREASING = "decreasing";

	private static final float SPEED = 8;
	private static final float STEP = 10;
	private static final float BEARING_DISTANCE = 20;
	private static final float CHECK_EVERY = 100;
	// a point or a position farther than this from the track is not on it
	private static final float ON_TRACK = 30;
	// passes of one road through a point are this close to each other
	private static final float SAME_PASS_DISTANCE = 5;
	// track points may be far apart: the position is projected onto the track this far around the found point
	private static final float PROJECTION_WINDOW = 200;
	// as GpxRouteHelper: a way to the track this short is not a part of the route
	private static final float MIN_APPROACH = 60;
	private static final int SIM_STOP_SECONDS = 10;
	private static final int SIM_RESTART_SECONDS = 15;

	private final String name;
	private final Drive drive;

	private List<Location> track;
	private float[] meters;
	private float length;

	public GpxTrackDriveTest(String name, Drive drive) {
		this.name = name;
		this.drive = drive;
	}

	@Parameterized.Parameters(name = "{0}")
	public static Iterable<Object[]> data() throws IOException {
		File[] files = new File(DIR).listFiles((d, n) -> n.endsWith(".json"));
		Assert.assertNotNull(DIR, files);
		Arrays.sort(files);
		List<Object[]> res = new ArrayList<>();
		for (File f : files) {
			try (Reader r = Files.newBufferedReader(f.toPath(), StandardCharsets.UTF_8)) {
				Drive d = new Gson().fromJson(r, Drive.class);
				if (!d.ignore) {
					res.add(new Object[] {f.getName().replace(".json", ""), d});
				}
			}
		}
		return res;
	}

	@Test
	public void drive() throws IOException {
		loadTrack(new File(DIR + "src", drive.gpx + ".gz"));
		Assert.assertEquals(name + ": one expect per step", drive.tests.size(), drive.expect.size());
		float tolerance = parseDistance(drive.tolerance);
		checkStartPoint(drive.startPoint);

		Navigation nav = new Navigation(drive.startPoint);
		Sim sim = new Sim();
		List<String> failures = new ArrayList<>();
		for (int s = 0; s < drive.tests.size(); s++) {
			Step step = drive.tests.get(s);
			String expected = drive.expect.get(s);
			List<Location> path = path(step);
			List<Float> left = new ArrayList<>();
			Location checked = null;
			float travelled = 0;
			float nextCheck = CHECK_EVERY;
			for (int k = 0; k < path.size(); k++) {
				Location pos = path.get(k);
				if (k > 0) {
					travelled += path.get(k - 1).distanceTo(pos);
				}
				nav.move(pos);
				sim.fix(pos);
				boolean last = k == path.size() - 1;
				if (last || (step.checks() && travelled >= nextCheck)) {
					nextCheck += CHECK_EVERY;
					String action = left.isEmpty() ? nav.act(step) : "";
					float l = nav.calculate(pos);
					left.add(l);
					checked = pos;
					String label = "step " + (s + 1) + action + ": " + (last ? expected : format(l));
					sim.stop(pos, label, action.isEmpty() ? SIM_STOP_SECONDS : SIM_RESTART_SECONDS);
				}
			}
			String where = String.format(Locale.US, "%s step %d at %.5f,%.5f%s", name, s + 1,
					checked.getLatitude(), checked.getLongitude(),
					checked.hasBearing() ? " bearing " + Math.round(checked.getBearing()) : "");
			String got = format(left.get(left.size() - 1)) + (left.size() == 1 ? "" : " (checks: " + formatAll(left) + ")");
			boolean ok = Math.abs(left.get(left.size() - 1) - parseDistance(expected)) <= tolerance;
			String expectedText = expected;
			if (step.decreasing()) {
				expectedText += ", decreasing";
				boolean decreasing = left.size() > 1;
				for (int i = 1; i < left.size(); i++) {
					decreasing &= left.get(i) < left.get(i - 1);
				}
				ok &= decreasing;
			}
			String line = where + ": expected " + expectedText + ", got " + got;
			System.out.println((ok ? "ok      " : "FAILED  ") + line);
			if (!ok) {
				failures.add(line);
			}
		}
		if (SIM_DIR != null) {
			sim.write(new File(SIM_DIR, name + ".sim.gpx"));
		}
		Assert.assertTrue(String.join("\n", failures), failures.isEmpty());
	}

	private void checkStartPoint(String startPoint) {
		Assert.assertTrue(name + ": \"startPoint\" must be \"start\" or \"nearest\", got " + startPoint,
				"start".equals(startPoint) || "nearest".equals(startPoint));
	}

	// what the navigation has: the route joins the track at a meter, the car got that far along it, and the place on
	// the track the next route is calculated around, kept and saved for a restart as RoutingHelper does
	private class Navigation {
		// Point of the track: another one starts the place anew, as another track does
		private String startPoint;
		private final FollowedTrackPlace place = new FollowedTrackPlace();
		// the place saved for a restart of the app
		private float saved = -1;
		private float joined = -1;
		private float reached;
		// the route as calculated, with the way to the track (straight here, by roads in the app)
		private float routeLeft;
		private float approach;

		Navigation(String startPoint) {
			this.startPoint = startPoint;
		}

		// what a step does before its first check, for the label of the stop
		String act(Step step) {
			String res = "";
			if (step.restart) {
				place.set(null, -1);
				saved = -1;
				res += " Stop → Start";
			}
			if (step.appRestart) {
				place.set(startPoint, saved);
				res += " app restart";
			}
			if (step.startPoint != null) {
				checkStartPoint(step.startPoint);
				startPoint = step.startPoint;
				res += " Point of the track: " + startPoint;
			}
			return res;
		}

		// driving on along the route takes what is left of it; driving back does not give it back
		void move(Location pos) {
			if (joined >= 0) {
				Projection p = project(pos, reached - ON_TRACK, reached + 2 * STEP);
				if (p != null && p.distance <= ON_TRACK && p.meter > reached) {
					reached = p.meter;
				}
				update();
			}
		}

		// GpxRouteHelper: "start" takes the whole track while the place is unknown, else the start point is looked
		// for around the place
		float calculate(Location pos) {
			float previous = place.get(startPoint);
			float toTrack;
			if ("start".equals(startPoint) && previous < 0) {
				joined = reached = 0;
				toTrack = pos.distanceTo(track.get(0));
			} else {
				int index = new TrackStartPointFinder(track).findStartIndex(pos, previous);
				Projection p = project(pos, meters[index] - PROJECTION_WINDOW, meters[index] + PROJECTION_WINDOW);
				joined = reached = p.meter;
				toTrack = p.distance;
			}
			routeLeft = toTrack + length - joined;
			approach = toTrack > MIN_APPROACH ? toTrack : 0;
			update();
			return routeLeft;
		}

		private void update() {
			if (place.update(startPoint, routeLeft - (reached - joined), routeLeft - approach)) {
				saved = place.get(startPoint);
			}
		}
	}

	// positions every STEP metres along the track, with the bearing over the last BEARING_DISTANCE metres
	private List<Location> path(Step step) {
		Location start = point(step.start);
		List<Location> res = new ArrayList<>();
		if (step.end == null) {
			res.add(start);
			return res;
		}
		Location end = point(step.end);
		float from = -1;
		float to = -1;
		for (Projection a : occurrences(start, label(step.start))) {
			for (Projection b : occurrences(end, label(step.end))) {
				if (b.meter > a.meter && (from < 0 || b.meter - a.meter < to - from)) {
					from = a.meter;
					to = b.meter;
				}
			}
		}
		Assert.assertTrue(name + ": the track does not go from " + label(step.start) + " to " + label(step.end), from >= 0);
		List<Location> line = new ArrayList<>();
		for (float m = from; m < to; m += STEP) {
			line.add(at(m));
		}
		line.add(at(to));
		if (step.uTurn) {
			for (int i = line.size() - 2; i >= 0; i--) {
				line.add(line.get(i));
			}
		}
		int back = Math.round(BEARING_DISTANCE / STEP);
		for (int i = 0; i < line.size(); i++) {
			Location p = new Location(line.get(i));
			Location a = i >= back ? line.get(i - back) : line.get(i);
			Location b = i >= back ? line.get(i) : line.get(Math.min(i + back, line.size() - 1));
			// a GPS heading differs from the track by a few degrees; step.bearing sets it over the last metres
			boolean last = i >= line.size() - 1 - back;
			p.setBearing(step.bearing != null && last ? step.bearing : a.bearingTo(b));
			p.setSpeed(SPEED);
			res.add(p);
		}
		return res;
	}

	// a point name from "points" or a point used once, [lat, lon]
	private Location point(JsonElement point) {
		if (point.isJsonArray()) {
			JsonArray a = point.getAsJsonArray();
			return new Location("", a.get(0).getAsDouble(), a.get(1).getAsDouble());
		}
		double[] p = drive.points == null ? null : drive.points.get(point.getAsString());
		Assert.assertNotNull(name + ": no point " + point.getAsString(), p);
		return new Location("", p[0], p[1]);
	}

	private static String label(JsonElement point) {
		return point.isJsonArray() ? point.toString() : point.getAsString();
	}

	// every pass of the track through the point: where the distance to the track has a local minimum, so the two legs
	// of a hairpin, joined by the bend, are two passes, and only as near as the nearest pass, so the other leg of a
	// hairpin a few metres away is not a pass through the point
	private List<Projection> occurrences(Location p, String pointName) {
		List<Projection> all = new ArrayList<>();
		float nearest = Float.MAX_VALUE;
		for (int i = 0; i < track.size() - 1; i++) {
			Projection q = projectOnSegment(p, i);
			if (q != null) {
				all.add(q);
				nearest = Math.min(nearest, q.distance);
			}
		}
		float near = Math.min(ON_TRACK, nearest + SAME_PASS_DISTANCE);
		List<Projection> res = new ArrayList<>();
		for (int i = 0; i < all.size(); i++) {
			Projection q = all.get(i);
			boolean min = q.distance <= near
					&& (i == 0 || q.distance <= all.get(i - 1).distance)
					&& (i == all.size() - 1 || q.distance <= all.get(i + 1).distance);
			// a projection onto a shared vertex is the minimum of both segments
			if (min && (res.isEmpty() || q.meter - res.get(res.size() - 1).meter > 1)) {
				res.add(q);
			}
		}
		Assert.assertFalse(name + ": point " + pointName + " is not on the track", res.isEmpty());
		return res;
	}

	private Projection project(Location p, float fromMeter, float toMeter) {
		Projection best = null;
		for (int i = 0; i < track.size() - 1; i++) {
			if (meters[i + 1] < fromMeter || meters[i] > toMeter) {
				continue;
			}
			Projection q = projectOnSegment(p, i);
			if (q != null && (best == null || q.distance < best.distance)) {
				best = q;
			}
		}
		return best;
	}

	private Projection projectOnSegment(Location p, int i) {
		Location a = track.get(i);
		Location b = track.get(i + 1);
		float segment = meters[i + 1] - meters[i];
		if (segment <= 0) {
			return null;
		}
		double kLon = Math.cos(Math.toRadians(a.getLatitude()));
		double bx = (b.getLongitude() - a.getLongitude()) * kLon;
		double by = b.getLatitude() - a.getLatitude();
		double px = (p.getLongitude() - a.getLongitude()) * kLon;
		double py = p.getLatitude() - a.getLatitude();
		double t = Math.max(0, Math.min(1, (px * bx + py * by) / (bx * bx + by * by)));
		Location onTrack = new Location("", a.getLatitude() + by * t, a.getLongitude() + bx * t / kLon);
		return new Projection(meters[i] + (float) t * segment, p.distanceTo(onTrack));
	}

	private Location at(float meter) {
		int i = 0;
		while (i < track.size() - 2 && meters[i + 1] < meter) {
			i++;
		}
		Location a = track.get(i);
		Location b = track.get(i + 1);
		float segment = meters[i + 1] - meters[i];
		double t = segment > 0 ? Math.max(0, Math.min(1, (meter - meters[i]) / segment)) : 0;
		return new Location("", a.getLatitude() + (b.getLatitude() - a.getLatitude()) * t,
				a.getLongitude() + (b.getLongitude() - a.getLongitude()) * t);
	}

	private void loadTrack(File gpx) throws IOException {
		String s;
		try (InputStream in = new GZIPInputStream(Files.newInputStream(gpx.toPath()))) {
			s = new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
		Matcher m = Pattern.compile("<trkpt\\s+lat=\"([-\\d.]+)\"\\s+lon=\"([-\\d.]+)\"").matcher(s);
		track = new ArrayList<>();
		while (m.find()) {
			track.add(new Location("", Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2))));
		}
		Assert.assertTrue(gpx + ": no track points", track.size() > 1);
		meters = new float[track.size()];
		for (int i = 1; i < track.size(); i++) {
			meters[i] = meters[i - 1] + track.get(i - 1).distanceTo(track.get(i));
		}
		length = meters[track.size() - 1];
	}

	// as OsmAndFormatter.getFormattedDistance shows kilometres and metres
	static String format(float m) {
		if (m >= 100_000) {
			return Math.round(m / 1000) + " km";
		} else if (m > 9_990) {
			return String.format(Locale.US, "%.1f km", m / 1000);
		} else if (m > 999) {
			return String.format(Locale.US, "%.2f km", m / 1000);
		}
		return Math.round(m) + " m";
	}

	private static String formatAll(List<Float> left) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < left.size(); i++) {
			sb.append(i == 0 ? "" : ", ").append(i + 1).append(". ").append(format(left.get(i)));
		}
		return sb.toString();
	}

	static float parseDistance(String s) {
		Matcher m = Pattern.compile("\\s*([\\d.]+)\\s*(km|m)\\s*").matcher(s);
		Assert.assertTrue("not a distance: " + s, m.matches());
		float v = Float.parseFloat(m.group(1));
		return "km".equals(m.group(2)) ? v * 1000 : v;
	}

	// the drive as a GPX for "Simulate your position": one fix per STEP at SPEED, a stop at every check
	private class Sim {
		private final StringBuilder trk = new StringBuilder();
		private final StringBuilder wpt = new StringBuilder();
		private final SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
		private long ms = 0;
		private Location prev;

		Sim() {
			time.setTimeZone(TimeZone.getTimeZone("UTC"));
		}

		void fix(Location p) {
			if (prev != null) {
				ms += Math.round(prev.distanceTo(p) / SPEED * 1000);
			}
			add(p, p.hasSpeed() ? SPEED : 0);
		}

		void stop(Location p, String label, int seconds) {
			wpt.append(String.format(Locale.US, "<wpt lat=\"%.7f\" lon=\"%.7f\"><name>%s</name></wpt>\n",
					p.getLatitude(), p.getLongitude(), label));
			for (int i = 0; i < seconds; i++) {
				ms += 1000;
				// standing with the bearing kept: the navigation still knows which way the car goes
				add(p, p.hasBearing() ? 2 : 0);
			}
		}

		private void add(Location p, float speed) {
			trk.append(String.format(Locale.US, "<trkpt lat=\"%.7f\" lon=\"%.7f\"><time>%s</time><extensions>"
					+ "<osmand:speed>%.1f</osmand:speed>%s</extensions></trkpt>\n",
					p.getLatitude(), p.getLongitude(), time.format(new Date(1_800_000_000_000L + ms)), speed,
					p.hasBearing() ? String.format(Locale.US, "<osmand:bearing>%.1f</osmand:bearing>", p.getBearing()) : ""));
			prev = p;
		}

		void write(File f) throws IOException {
			f.getParentFile().mkdirs();
			try (Writer w = Files.newBufferedWriter(f.toPath(), StandardCharsets.UTF_8)) {
				w.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<gpx version=\"1.1\" creator=\"GPXTrackDriveTest\" "
						+ "xmlns=\"http://www.topografix.com/GPX/1/1\" "
						+ "xmlns:osmand=\"https://osmand.net/docs/technical/osmand-file-formats/osmand-gpx\">\n");
				w.write(wpt.toString());
				w.write("<trk><name>" + name + "</name><desc>Follow track " + drive.gpx + ", Point of the track: "
						+ drive.startPoint + ", Driving</desc><trkseg>\n");
				w.write(trk.toString());
				w.write("</trkseg></trk>\n</gpx>\n");
			}
		}
	}

	private record Projection(float meter, float distance) {
	}

	static class Drive {
		String gpx;
		// required: "nearest" or "start" (Point of the track to navigate)
		String startPoint;
		String tolerance = "100 m";
		boolean ignore;
		Map<String, double[]> points;
		List<Step> tests;
		List<String> expect;
	}

	static class Step {
		JsonElement start;
		JsonElement end;
		@SerializedName("u-turn")
		boolean uTurn;
		boolean restart;
		@SerializedName("app-restart")
		boolean appRestart;
		// Point of the track from this step on: "nearest" or "start"
		String startPoint;
		// false (default): check at the end of the step only; true: also every CHECK_EVERY metres;
		// "decreasing": as true, and the distance must go down from check to check
		JsonElement check;
		// heading at the end of the step, degrees; none = the track heading
		Float bearing;

		boolean checks() {
			return decreasing() || (check != null && check.getAsJsonPrimitive().isBoolean() && check.getAsBoolean());
		}

		boolean decreasing() {
			return check != null && DECREASING.equals(check.getAsString());
		}
	}
}
