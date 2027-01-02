package net.osmand.plus.mapcontextmenu.controllers;

import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.NativeLibrary.RenderedObject;
import net.osmand.data.Amenity;
import net.osmand.data.BaseDetailsObject;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.data.TransportStop;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.mapcontextmenu.builders.PlaceDetailsMenuBuilder;
import net.osmand.plus.mapcontextmenu.other.ShareMenu;
import net.osmand.plus.mapcontextmenu.other.SharePoiParams;
import net.osmand.util.Algorithms;

import java.util.List;

public class PlaceDetailsMenuController extends AmenityMenuController {

	private BaseDetailsObject detailsObject;
	private RenderedObjectMenuController renderedObjectController;

	public PlaceDetailsMenuController(@NonNull MapActivity activity,
									@NonNull PointDescription description,
									@NonNull BaseDetailsObject detailsObject) {
		super(activity, new PlaceDetailsMenuBuilder(activity, detailsObject), description, detailsObject.getSyntheticAmenity());
		this.detailsObject = detailsObject;
		acquireMenuControllers(activity, description);
	}

	protected void acquireMenuControllers(@NonNull MapActivity activity,
										  @NonNull PointDescription description) {
		acquireTransportStopController(activity, description);

		List<RenderedObject> renderedObjects = detailsObject.getRenderedObjects();
		if (!Algorithms.isEmpty(renderedObjects)) {
			renderedObjectController = new RenderedObjectMenuController(activity, description, renderedObjects.get(0));
		}
	}

	@Nullable
	@Override
	public Drawable getRightIcon() {
		Drawable icon = renderedObjectController != null ? renderedObjectController.getRightIcon() : null;
		return icon != null ? icon : super.getRightIcon();
	}

	public int getRightIconId() {
		int iconId = transportStopController != null
				&& !Algorithms.isEmpty(transportStopController.getLocalTransportStopRoutes())
				? transportStopController.getRightIconId() : 0;
		if (iconId == 0) {
			for (Amenity amenity : detailsObject.getAmenities()) {
				iconId = getRightIconId(getApplication(), amenity);
				if (iconId != 0) {
					break;
				}
			}
		}
		if (iconId == 0) {
			iconId = renderedObjectController != null ? renderedObjectController.getRightIconId() : 0;
		}
		return iconId;
	}

	public void share(LatLon latLon, String title, String address) {
		SharePoiParams params = new SharePoiParams(latLon);
		String name;

		if (isWikiType()) {
			name = getWikiName();
			if (Algorithms.isEmpty(name)) {
				params.addWikidataId(amenity.getWikidata());
			}
		} else {
			name = getPoiName();
			if (Algorithms.isEmpty(name)) {
				params.addOsmId(amenity.getOsmId());
			}
		}

		String type = getShareType();
		params.addType(type);
		params.addName(name);

		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			ShareMenu.show(latLon, title, address, ShareMenu.buildOsmandPoiUri(params), mapActivity);
		}
	}

	private String getWikiName() {
		String name = null;
		for (Amenity am : detailsObject.getAmenities()) {
			if (am.getType() != null
					&& !am.getType().isWiki()
					&& !am.isRoutePoint()
					&& !Algorithms.isEmpty(am.getName())) {
				name = am.getName();
				break;
			}
		}
		return name;
	}

	private String getPoiName(){
		String name = null;
		if (renderedObjectController != null && renderedObjectController.getObject() instanceof RenderedObject renderedObject) {
			name = renderedObject.getName();
		}
		if (Algorithms.isEmpty(name)) {
			name = amenity.getName();
		}
		return name;
	}

	@Override
	protected void setObject(Object object) {
		if (object instanceof BaseDetailsObject) {
			detailsObject = (BaseDetailsObject) object;
			super.setObject(detailsObject.getSyntheticAmenity());
		} else {
			super.setObject(object);
		}
	}

	@Override
	protected void acquireTransportStopController(@NonNull MapActivity activity,
												@NonNull PointDescription description) {
		if (detailsObject != null) {
			transportStopController = getTransportStopController(activity, description);
		}
		if (transportStopController != null) {
			transportStopController.processRoutes();
		}
	}

	@Nullable
	private TransportStopController getTransportStopController(@NonNull MapActivity activity,
															   @NonNull PointDescription description) {
		for (Amenity amenity : detailsObject.getAmenities()) {
			TransportStopController controller = acquireTransportStopController(amenity, activity, description);
			if (controller != null) {
				return controller;
			}
		}
		List<TransportStop> stops = detailsObject.getTransportStops();
		if (!Algorithms.isEmpty(stops)) {
			return new TransportStopController(activity, description, stops.get(0));
		}
		return null;
	}
}
