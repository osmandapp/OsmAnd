package net.osmand.data;

import static net.osmand.data.Amenity.SHORT_DESCRIPTION;
import static net.osmand.data.SpecialPointType.HOME;
import static net.osmand.data.SpecialPointType.WORK;
import static net.osmand.shared.gpx.GpxUtilities.DEFAULT_ICON_NAME;
import static net.osmand.shared.gpx.GpxUtilities.OSM_PREFIX;
import static net.osmand.plus.mapmarkers.ItineraryDataHelper.CREATION_DATE;
import static net.osmand.plus.mapmarkers.ItineraryDataHelper.VISITED_DATE;
import static net.osmand.plus.myplaces.favorites.FavoriteGroup.PERSONAL_CATEGORY;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.shared.gpx.GpxUtilities;
import net.osmand.shared.gpx.primitives.Link;
import net.osmand.shared.gpx.primitives.Linkable;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.render.RenderingIcons;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;


public class FavouritePoint implements LocationPoint, Linkable {

	private static final String DELIMITER = "__";
	private static final String HIDDEN = "hidden";
	private static final String CALENDAR_EXTENSION = "calendar_event";
	private static final String PICKUP_DATE = "pickup_date";

	public static final BackgroundType DEFAULT_BACKGROUND_TYPE = BackgroundType.CIRCLE;
	public static final int DEFAULT_UI_ICON_ID = R.drawable.mx_special_star;

	private String name;
	private String category;
	private String description;
	private String address;
	private String comment;
	private List<Link> links;

	private double latitude;
	private double longitude;
	private double altitude = Double.NaN;

	private int color;
	private int iconId;
	private BackgroundType backgroundType;
	private SpecialPointType specialPointType;

	private long timestamp;
	private long visitedDate;
	private long pickupDate;
	private boolean calendarEvent;

	private String amenityOriginName;
	private Map<String, String> amenityExtensions = new HashMap<>();

	private boolean visible = true;

	public FavouritePoint(double latitude, double longitude, String name, String category) {
		this.latitude = latitude;
		this.longitude = longitude;
		this.category = category;
		this.name = name != null ? name : "";
		timestamp = System.currentTimeMillis();
		initPersonalType();
	}

	public FavouritePoint(double latitude, double longitude, String name, String category, double altitude, long timestamp) {
		this.latitude = latitude;
		this.longitude = longitude;
		this.category = category;
		this.name = name != null ? name : "";
		this.altitude = altitude;
		this.timestamp = timestamp != 0 ? timestamp : System.currentTimeMillis();
		initPersonalType();
	}

	public FavouritePoint(@NonNull FavouritePoint point) {
		this.latitude = point.latitude;
		this.longitude = point.longitude;
		this.category = point.category;
		this.name = point.name;
		this.color = point.color;
		this.description = point.description;
		this.visible = point.visible;
		this.amenityOriginName = point.amenityOriginName;
		this.address = point.address;
		this.comment = point.comment;
		this.iconId = point.iconId;
		this.backgroundType = point.backgroundType;
		this.altitude = point.altitude;
		this.timestamp = point.timestamp;
		this.visitedDate = point.visitedDate;
		this.pickupDate = point.pickupDate;
		this.calendarEvent = point.calendarEvent;
		this.amenityExtensions = new HashMap<>(point.amenityExtensions);
		this.links = copyLinks(point.links);
		initPersonalType();
	}

	private void initPersonalType() {
		if (PERSONAL_CATEGORY.equals(category)) {
			for (SpecialPointType pointType : SpecialPointType.values()) {
				if (Algorithms.stringsEqual(pointType.getName(), this.name)) {
					this.specialPointType = pointType;
				}
			}
		}
	}

	@Nullable
	public SpecialPointType getSpecialPointType() {
		return specialPointType;
	}

	public void setSpecialPointType(@Nullable SpecialPointType pointType) {
		this.specialPointType = pointType;
	}

	public boolean isHomeOrWork() {
		return specialPointType == HOME || specialPointType == WORK;
	}

	public int getColor() {
		return color;
	}

	@Nullable
	public String getAddress() {
		return address;
	}

	public void setAddress(String address) {
		this.address = address;
	}

	public boolean isAddressSpecified() {
		return !Algorithms.isEmpty(address);
	}

	public int getIconId() {
		return iconId;
	}

	public int getIconIdOrDefault(@NonNull Context ctx) {
		return iconId == 0 ? DEFAULT_UI_ICON_ID : iconId;
	}

	public String getIconEntryName(@NonNull Context ctx) {
		return ctx.getResources().getResourceEntryName(getOverlayIconId(ctx));
	}

	public void setIconId(int iconId) {
		this.iconId = iconId;
	}

	public void setIconIdFromName(@NonNull String iconName) {
		this.iconId = RenderingIcons.getBigIconResourceId(iconName);
	}

	public String getKey() {
		return name + DELIMITER + category;
	}

	@NonNull
	public String getIconName() {
		String name = RenderingIcons.getBigIconName(iconId);
		return name != null ? name : DEFAULT_ICON_NAME;
	}

	public boolean isSpecialPoint() {
		return specialPointType != null;
	}

	@Override
	public PointDescription getPointDescription(@NonNull Context ctx) {
		return new PointDescription(PointDescription.POINT_TYPE_FAVORITE, getDisplayName(ctx));
	}

	public void setColor(int color) {
		this.color = color;
	}

	public boolean isVisible() {
		return visible;
	}

	public void setVisible(boolean visible) {
		this.visible = visible;
	}

	public int getOverlayIconId(@NonNull Context ctx) {
		if (isSpecialPoint()) {
			return specialPointType.getIconId(ctx);
		}
		if (iconId == 0) {
			int groupIconId = getGroupIconId(ctx);
			if (groupIconId != 0) {
				return groupIconId;
			}
		}
		return getIconIdOrDefault(ctx);
	}

	private int getGroupIconId(@NonNull Context ctx) {
		if (ctx.getApplicationContext() instanceof OsmandApplication app) {
			FavoriteGroup group = app.getFavoritesHelper().getGroup(this);
			String iconName = group != null ? group.getIconName() : null;
			return Algorithms.isEmpty(iconName) ? 0 : RenderingIcons.getBigIconResourceId(iconName);
		}
		return 0;
	}

	public double getLatitude() {
		return latitude;
	}

	public void setLatitude(double latitude) {
		this.latitude = latitude;
	}

	public double getLongitude() {
		return longitude;
	}

	public void setLongitude(double longitude) {
		this.longitude = longitude;
	}

	public double getAltitude() {
		return altitude;
	}

	public void setAltitude(double altitude) {
		this.altitude = altitude;
	}

	public long getTimestamp() {
		return timestamp;
	}

	public void setTimestamp(long timestamp) {
		this.timestamp = timestamp;
	}

	public boolean getCalendarEvent() {
		return calendarEvent;
	}

	public void setCalendarEvent(boolean calendarEvent) {
		this.calendarEvent = calendarEvent;
	}

	public long getVisitedDate() {
		return visitedDate;
	}

	public void setVisitedDate(long visitedDate) {
		this.visitedDate = visitedDate;
	}

	public long getPickupDate() {
		return pickupDate;
	}

	public void setPickupDate(long pickupDate) {
		this.pickupDate = pickupDate;
	}

	public String getCategory() {
		return category;
	}

	public String getComment() {
		return comment;
	}

	public void setComment(String comment) {
		this.comment = comment;
	}

	@Override
	@Nullable
	public List<Link> getLinks() {
		return links;
	}

	public void setLinks(@Nullable List<Link> links) {
		this.links = Algorithms.isEmpty(links) ? null : new ArrayList<>(links);
	}

	@Override
	public void addLink(@NonNull Link link) {
		if (links == null) {
			links = new ArrayList<>();
		}
		links.add(link);
	}

	@Override
	public void removeLink(@NonNull Link link) {
		if (links != null) {
			links.remove(link);
		}
	}

	@Nullable
	private static List<Link> copyLinks(@Nullable List<Link> links) {
		if (!Algorithms.isEmpty(links)) {
			List<Link> res = new ArrayList<>(links.size());
			for (int i = 0; i < links.size(); i++) {
				res.add(new Link(links.get(i)));
			}
			return res;
		}
		return null;
	}

	@Nullable
	public String getAmenityOriginName() {
		return amenityOriginName;
	}

	public void setAmenityOriginName(@Nullable String amenityOriginName) {
		this.amenityOriginName = amenityOriginName;
	}

	@NonNull
	public Map<String, String> getAmenityExtensions() {
		return amenityExtensions;
	}

	public void setAmenityExtensions(@NonNull Map<String, String> extensions) {
		amenityExtensions = extensions;
	}

	/**
	 * Short Wikipedia texts saved in the favorite: "short_description" (English), "short_description:de".
	 */
	@NonNull
	public Map<String, String> getShortDescriptions() {
		Map<String, String> descriptions = new LinkedHashMap<>();
		for (Map.Entry<String, String> entry : amenityExtensions.entrySet()) {
			String tag = entry.getKey().replace(OSM_PREFIX, "");
			if (tag.equals(SHORT_DESCRIPTION) || tag.startsWith(SHORT_DESCRIPTION + ":")) {
				descriptions.put(tag, entry.getValue());
			}
		}
		return descriptions;
	}

	public String getCategoryDisplayName(@NonNull Context ctx) {
		return FavoriteGroup.getDisplayName(ctx, category);
	}

	public void setCategory(String category) {
		this.category = category;
		initPersonalType();
	}

	public String getDisplayName(@NonNull Context ctx) {
		if (isSpecialPoint()) {
			return specialPointType.getHumanString(ctx);
		}
		return name;
	}

	public String getName() {
		return name;
	}

	public void setName(String name) {
		this.name = name;
		initPersonalType();
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public BackgroundType getBackgroundType() {
		return backgroundType == null ? DEFAULT_BACKGROUND_TYPE : backgroundType;
	}

	public void setBackgroundType(BackgroundType backgroundType) {
		this.backgroundType = backgroundType;
	}

	public boolean isBackgroundSet(){
		return backgroundType != null;
	}

	@NonNull
	@Override
	public String toString() {
		return "Favourite " + getName();
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (o == null) {
			return false;
		}
		if (getClass() != o.getClass()) {
			return false;
		}

		FavouritePoint point = (FavouritePoint) o;
		if (!Algorithms.stringsEqual(name, point.name)) {
			return false;
		}
		if (!Algorithms.stringsEqual(category, point.category)) {
			return false;
		}
		if (!Algorithms.stringsEqual(description, point.description)) {
			return false;
		}
		if (!Algorithms.stringsEqual(amenityOriginName, point.amenityOriginName)) {
			return false;
		}

		return Double.compare(this.latitude, point.latitude) == 0
				&& Double.compare(this.longitude, point.longitude) == 0
				&& Double.compare(this.altitude, point.altitude) == 0
				&& (this.timestamp == point.timestamp)
				&& (this.visitedDate == point.visitedDate)
				&& (this.pickupDate == point.pickupDate)
				&& (this.specialPointType == point.specialPointType)
				&& appearanceEquals(point);
	}

	public boolean appearanceEquals(@NonNull FavouritePoint point) {
		return (this.color == point.color)
				&& (this.iconId == point.iconId)
				&& (this.backgroundType == point.backgroundType);
	}

	/**
	 * Compares links as they are written to GPX, so a point read back from its group file equals the saved one:
	 * links with a blank href are not written, empty text or type is read back as null.
	 */
	public boolean linksEqual(@NonNull FavouritePoint point) {
		int size = links != null ? links.size() : 0;
		int otherSize = point.links != null ? point.links.size() : 0;
		int i = nextSavedLink(links, 0);
		int j = nextSavedLink(point.links, 0);
		while (i < size && j < otherSize) {
			Link link = links.get(i);
			Link other = point.links.get(j);
			if (!Algorithms.stringsEqual(link.getHref(), other.getHref())
					|| !Algorithms.stringsEqual(emptyToNull(link.getText()), emptyToNull(other.getText()))
					|| !Algorithms.stringsEqual(emptyToNull(link.getType()), emptyToNull(other.getType()))) {
				return false;
			}
			i = nextSavedLink(links, i + 1);
			j = nextSavedLink(point.links, j + 1);
		}
		return i >= size && j >= otherSize;
	}

	private static int nextSavedLink(@Nullable List<Link> links, int from) {
		int size = links != null ? links.size() : 0;
		int index = from;
		while (index < size && (links.get(index) == null || Algorithms.isBlank(links.get(index).getHref()))) {
			index++;
		}
		return index;
	}

	@Nullable
	private static String emptyToNull(@Nullable String value) {
		return Algorithms.isEmpty(value) ? null : value;
	}

	@Override
	public int hashCode() {
		final int prime = 31;
		int result = 1;
		result = prime * result + (int) Math.floor(latitude * 10000);
		result = prime * result + (int) Math.floor(longitude * 10000);
		result = prime * result + (int) Math.floor(altitude * 10000);
		result = prime * result + (int) (timestamp ^ (timestamp >>> 32));
		result = prime * result + (int) (visitedDate ^ (visitedDate >>> 32));
		result = prime * result + (int) (pickupDate ^ (pickupDate >>> 32));
		result = prime * result + ((name == null) ? 0 : name.hashCode());
		result = prime * result + ((category == null) ? 0 : category.hashCode());
		result = prime * result + ((description == null) ? 0 : description.hashCode());
		result = prime * result + ((amenityOriginName == null) ? 0 : amenityOriginName.hashCode());
		return result;
	}

	public void copyAppearance(@NonNull FavouritePoint point) {
		setColor(point.getColor());
		setIconId(point.getIconId());
		setBackgroundType(point.getBackgroundType());
	}

	public static FavouritePoint fromWpt(@NonNull WptPt pt) {
		return fromWpt(pt, null);
	}

	public static FavouritePoint fromWpt(@NonNull WptPt wptPt, @Nullable String category) {
		String name = wptPt.getName() != null ? wptPt.getName() : "";
		if (category == null) {
			category = wptPt.getCategory() != null ? wptPt.getCategory() : "";
		}
		FavouritePoint point = new FavouritePoint(wptPt.getLat(), wptPt.getLon(), name, category, wptPt.getEle(), wptPt.getTime());
		point.setDescription(wptPt.getDesc());
		point.setComment(wptPt.getComment());
		point.setAmenityOriginName(wptPt.getAmenityOriginName());
		point.setAmenityExtensions(Amenity.removeWikiContentTags(wptPt.getExtensionsToRead(), null));
		point.setLinks(wptPt.getLinks());

		Map<String, String> extensions = wptPt.getExtensionsToWrite();
		if (extensions.containsKey(VISITED_DATE)) {
			String time = extensions.get(VISITED_DATE);
			if (!Algorithms.isEmpty(time)) {
				point.setVisitedDate(GpxUtilities.INSTANCE.parseTime(time));
			}
		}
		String time = extensions.get(PICKUP_DATE);
		if (time == null) {
			time = extensions.get(CREATION_DATE);
		}
		if (!Algorithms.isEmpty(time)) {
			point.setPickupDate(GpxUtilities.INSTANCE.parseTime(time));
		}
		if (extensions.containsKey(CALENDAR_EXTENSION)) {
			String calendarEvent = extensions.get(CALENDAR_EXTENSION);
			point.setCalendarEvent(Boolean.parseBoolean(calendarEvent));
		}
		point.setColor(wptPt.getColor(0));

		point.setVisible(!wptPt.isHidden());

		point.setAddress(wptPt.getAddress());

		String iconName = wptPt.getIconName();
		if (iconName != null) {
			point.setIconIdFromName(iconName);
		}
		point.setSpecialPointType(SpecialPointType.getByName(wptPt.getSpecialPointType()));
		point.setBackgroundType(BackgroundType.getByTypeName(wptPt.getBackgroundType(), null));

		return point;
	}

	/**
	 * Language of the short Wikipedia text to save along with the English one. It is the app language,
	 * or another language when the favorite has no other text (the web map saves only one).
	 */
	@NonNull
	private String getWikiTextLanguage(@NonNull OsmandApplication app) {
		String appLang = app.getLanguage();
		Set<String> tags = getShortDescriptions().keySet();
		if (tags.isEmpty() || tags.contains(SHORT_DESCRIPTION) || tags.contains(SHORT_DESCRIPTION + ":en")
				|| tags.contains(SHORT_DESCRIPTION + ":" + appLang)) {
			return appLang;
		}
		return tags.iterator().next().substring(SHORT_DESCRIPTION.length() + 1);
	}

	public WptPt toWpt(@NonNull Context ctx) {
		WptPt point = new WptPt();
		point.setLat(getLatitude());
		point.setLon(getLongitude());
		point.setEle(getAltitude());
		point.setTime(getTimestamp());
		point.setName(getName());
		point.setDesc(getDescription());
		point.setComment(getComment());
		point.setLinks(getLinks());

		if (!Algorithms.isEmpty(getCategory())) {
			point.setCategory(getCategory());
		}
		Map<String, String> extensions = point.getExtensionsToWrite();
		OsmandApplication app = (OsmandApplication) ctx.getApplicationContext();
		extensions.putAll(Amenity.removeWikiContentTags(getAmenityExtensions(), getWikiTextLanguage(app)));
		if (isVisible()) {
			extensions.remove(HIDDEN);
		} else {
			extensions.put(HIDDEN, "true");
		}
		if (isAddressSpecified()) {
			point.setAddress(getAddress());
		}
		if (getVisitedDate() > 0) {
			extensions.put(VISITED_DATE, GpxUtilities.INSTANCE.formatTime(getVisitedDate()));
		}
		if (getPickupDate() > 0) {
			extensions.put(PICKUP_DATE, GpxUtilities.INSTANCE.formatTime(getPickupDate()));
		} else {
			extensions.remove(PICKUP_DATE);
		}
		if (getCalendarEvent()) {
			extensions.put(CALENDAR_EXTENSION, "true");
		} else {
			extensions.remove(CALENDAR_EXTENSION);
		}
		if (iconId != 0) {
			point.setIconName(getIconEntryName(ctx).substring(3));
		}
		if (backgroundType != null) {
			point.setBackgroundType(backgroundType.getTypeName());
		}
		if (specialPointType != null) {
			point.setSpecialPointType(specialPointType.getName());
		}
		if (getColor() != 0) {
			point.setColor(getColor());
		} else {
			// the colour read from the file comes back with the amenity extensions
			point.removeColor();
		}
		if (!Algorithms.isEmpty(amenityOriginName)) {
			point.setAmenityOriginName(amenityOriginName);
		}
		return point;
	}
}
