package net.osmand.plus.mapcontextmenu.editors;

import static net.osmand.shared.gpx.GpxUtilities.AMENITY_PREFIX;
import static net.osmand.shared.gpx.GpxUtilities.OSM_URL_EXTENSION;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import net.osmand.NativeLibrary.RenderedObject;
import net.osmand.binary.ObfConstants;
import net.osmand.data.Amenity;
import net.osmand.data.BackgroundType;
import net.osmand.data.BaseDetailsObject;
import net.osmand.data.FavouritePoint;
import net.osmand.data.LatLon;
import net.osmand.data.MapObject;
import net.osmand.osm.MapPoiTypes;
import net.osmand.osm.PoiCategory;
import net.osmand.osm.PoiType;
import net.osmand.osm.edit.Entity;
import net.osmand.osm.edit.Entity.EntityType;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.osmedit.OsmEditingPlugin;
import net.osmand.plus.plugins.osmedit.data.OpenstreetmapPoint;
import net.osmand.plus.render.RenderingIcons;
import net.osmand.search.AmenitySearcher;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;

import java.util.Map;

public class FavoritePointEditor extends PointEditor {

	public static final String TAG = FavoritePointEditor.class.getSimpleName();

	private FavouritePoint favorite;

	public FavoritePointEditor(@NonNull MapActivity mapActivity) {
		super(mapActivity);
	}

	public FavoritePointEditor(@NonNull OsmandApplication app) {
		super(app);
	}

	@Override
	public boolean isProcessingTemplate() {
		return false;
	}

	@Nullable
	@Override
	public String getPreselectedIconName() {
		return isNew && favorite != null ? RenderingIcons.getBigIconName(favorite.getIconId()) : null;
	}

	@Override
	public String getFragmentTag() {
		return TAG;
	}

	public FavouritePoint getFavorite() {
		return favorite;
	}

	public void add(LatLon latLon, String title, String address, Object object) {
		MapActivity mapActivity = getMapActivity();
		if (latLon == null || mapActivity == null) {
			return;
		}

		isNew = true;
		String lastCategory = app.getSettings().LAST_FAV_CATEGORY_ENTERED.get();
		if (!Algorithms.isEmpty(lastCategory) && !app.getFavoritesHelper().groupExists(lastCategory)) {
			lastCategory = "";
		}
		double altitude = Double.NaN;
		if (object instanceof WptPt) {
			altitude = ((WptPt) object).getEle();
		}
		favorite = new FavouritePoint(latLon.getLatitude(), latLon.getLongitude(), title, lastCategory, altitude, 0);
		favorite.setDescription("");
		favorite.setAddress(address.isEmpty() ? title : address);

		Amenity amenity = null;
		if (object instanceof Amenity) {
			amenity = (Amenity) object;
		} else if (object instanceof BaseDetailsObject detailsObject) {
			amenity = detailsObject.getSyntheticAmenity();
		} else if (object instanceof OpenstreetmapPoint point) {
			Entity entity = point.getEntity();
			AmenitySearcher searcher = app.getResourceManager().getAmenitySearcher();
			AmenitySearcher.Settings settings = app.getResourceManager().getDefaultAmenitySearchSettings();

			Amenity requestAmenity = new Amenity();
			requestAmenity.setLocation(latLon);
			requestAmenity.setId(ObfConstants.createMapObjectIdFromCleanOsmId(entity.getId(), EntityType.valueOf(entity)));

			AmenitySearcher.Request request = new AmenitySearcher.Request(requestAmenity);
			amenity = searcher.searchDetailedAmenity(request, settings);
		}
		if (amenity != null) {
			setAmenity(amenity);
		} else if (object instanceof RenderedObject renderedObject) {
			setMapObject(renderedObject);
		}
		FavoritePointEditorFragment.showInstance(mapActivity);
	}

	private void setAmenity(@NonNull Amenity amenity) {
		favorite.setAmenityOriginName(amenity.toStringEn());
		favorite.setIconId(RenderingIcons.getPreselectedIconId(app, amenity));
		favorite.setAmenityExtensions(amenity.getAmenityExtensions(app.getPoiTypes(), true, true, app.getLanguage()));
		setOsmUrl(amenity);
	}

	private void setMapObject(@NonNull RenderedObject renderedObject) {
		favorite.setAmenityOriginName(renderedObject.toStringEn());
		if (renderedObject.getIconRes() != null) {
			favorite.setIconId(RenderingIcons.getResId(renderedObject.getIconRes()));
		}
		setOsmUrl(renderedObject);
	}

	private void setOsmUrl(@NonNull MapObject object) {
		if (PluginsHelper.isEnabled(OsmEditingPlugin.class)) {
			String url = ObfConstants.getOsmUrlForId(object);
			if (!Algorithms.isEmpty(url)) {
				favorite.getAmenityExtensions().put(OSM_URL_EXTENSION, url);
			}
		}
	}

	/**
	 * The icon of the POI a saved favorite was created from, found by the POI type stored with it.
	 */
	@Nullable
	public String getPoiIconName(@NonNull FavouritePoint favorite) {
		Map<String, String> extensions = favorite.getAmenityExtensions();
		String subtype = extensions.get(AMENITY_PREFIX + Amenity.SUBTYPE);
		String[] subtypes = subtype != null ? subtype.split(";") : new String[0];
		if (subtypes.length == 0 || Algorithms.isEmpty(subtypes[0])) {
			return null;
		}
		String firstSubtype = subtypes[0];
		String type = extensions.get(AMENITY_PREFIX + Amenity.TYPE);
		MapPoiTypes poiTypes = app.getPoiTypes();
		PoiCategory category = Algorithms.isEmpty(type) ? null : poiTypes.getPoiCategoryByName(type);
		PoiType poiType = category != null ? category.getPoiTypeByKeyName(firstSubtype) : null;
		if (poiType == null) {
			poiType = poiTypes.getPoiTypeByKey(firstSubtype);
		}
		String iconName = poiType != null ? RenderingIcons.getIconNameForPoiType(poiType) : null;
		return iconName != null && RenderingIcons.getBigIconResourceId(iconName) != 0 ? iconName : null;
	}

	public void add(LatLon latLon, String title, String categoryName, int categoryColor,
	                String iconName, String backgroundType, boolean autoFill) {
		MapActivity mapActivity = getMapActivity();
		if (latLon == null || mapActivity == null) {
			return;
		}
		isNew = true;
		if (categoryName != null && !categoryName.isEmpty()) {
			FavoriteGroup category = mapActivity.getApp().getFavoritesHelper()
					.getGroup(categoryName);
			if (category == null) {
				mapActivity.getApp().getFavoritesHelper().addFavoriteGroup(categoryName, categoryColor);
			}
		} else {
			categoryName = "";
		}

		favorite = new FavouritePoint(latLon.getLatitude(), latLon.getLongitude(), title, categoryName);
		favorite.setDescription("");
		favorite.setAddress("");
		if (!Algorithms.isEmpty(iconName)) {
			favorite.setIconIdFromName(iconName);
		}
		favorite.setBackgroundType(BackgroundType.getByTypeName(backgroundType, null));
		FavoritePointEditorFragment.showInstance(mapActivity, autoFill);
	}

	public void edit(FavouritePoint favorite) {
		MapActivity mapActivity = getMapActivity();
		if (favorite == null || mapActivity == null) {
			return;
		}
		isNew = false;
		this.favorite = favorite;
		FavoritePointEditorFragment.showInstance(mapActivity);
	}

	public void edit(@Nullable FavouritePoint favorite, @NonNull FragmentActivity activity, @NonNull Fragment targetFragment) {
		if (favorite == null) {
			return;
		}
		isNew = false;
		this.favorite = favorite;
		FavoritePointEditorFragment.showInstance(this, activity, targetFragment, false);
	}
}
