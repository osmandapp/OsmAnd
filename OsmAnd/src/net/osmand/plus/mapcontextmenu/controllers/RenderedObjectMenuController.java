package net.osmand.plus.mapcontextmenu.controllers;

import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.NativeLibrary.RenderedObject;
import net.osmand.data.Amenity;
import net.osmand.data.LatLon;
import net.osmand.data.PointDescription;
import net.osmand.osm.AbstractPoiType;
import net.osmand.osm.MapPoiTypes;
import net.osmand.osm.PoiType;
import net.osmand.plus.R;
import net.osmand.plus.activities.MapActivity;
import net.osmand.plus.mapcontextmenu.MenuController;
import net.osmand.plus.mapcontextmenu.builders.RenderedObjectMenuBuilder;
import net.osmand.plus.mapcontextmenu.other.ShareMenu;
import net.osmand.plus.mapcontextmenu.other.SharePoiParams;
import net.osmand.plus.render.RenderingIcons;
import net.osmand.plus.render.SeamarkIcon;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.util.Algorithms;

import java.util.Collection;
import java.util.Map;

public class RenderedObjectMenuController extends MenuController {

	private static final String POI_PREFIX = "poi";

	private RenderedObject renderedObject;

	private String nameStr = null;
	private String typeStr = null;

	@Nullable
	private final MapPoiTypes mapPoiTypes;
	@Nullable
	private final MapPoiTypes.PoiTranslator poiTranslator;

	public RenderedObjectMenuController(@NonNull MapActivity mapActivity,
	                                    @NonNull PointDescription pointDescription,
	                                    @NonNull RenderedObject renderedObject) {
		super(new RenderedObjectMenuBuilder(mapActivity, renderedObject), pointDescription, mapActivity);
		builder.setShowNearestWiki(true);
		setRenderedObject(renderedObject);
		mapPoiTypes = mapActivity.getApp().getPoiTypes();
		poiTranslator = mapPoiTypes != null ? mapPoiTypes.getPoiTranslator() : null;
	}

	@Override
	protected void setObject(Object object) {
		if (object instanceof RenderedObject) {
			setRenderedObject((RenderedObject) object);
		}
	}

	@Override
	protected Object getObject() {
		return renderedObject;
	}

	private void setRenderedObject(@NonNull RenderedObject renderedObject) {
		nameStr = null;
		typeStr = null;
		this.renderedObject = renderedObject;
		if (builder instanceof RenderedObjectMenuBuilder menuBuilder) {
			menuBuilder.updateRenderedObject(renderedObject);
		}
	}

	@Override
	public boolean displayStreetNameInTitle() {
		return Algorithms.isEmpty(getNameStr());
	}

	@Override
	public boolean displayDistanceDirection() {
		return true;
	}

	@Nullable
	@Override
	public Drawable getRightIcon() {
		return new SeamarkIcon(getApplication()).getDrawable(renderedObject.getTags());
	}

	@Override
	public int getRightIconId() {
		String iconRes = getIconRes();
		if (iconRes != null && RenderingIcons.containsBigIcon(iconRes)) {
			return RenderingIcons.getBigIconResourceId(iconRes);
		} else if (iconRes != null && RenderingIcons.containsSmallIcon(iconRes)) {
			return RenderingIcons.getResId(iconRes);
		} else {
			return R.drawable.ic_action_street_name;
		}
	}

	@NonNull
	@Override
	public String getNameStr() {
		String type = getTypeStr();
		String name = getNameOrOperator(renderedObject, getNameOnlyStr());
		return Algorithms.isEmpty(name) ? type : name;
	}

	@NonNull
	public String getNameOnlyStr() {
		if (Algorithms.isEmpty(nameStr)) {
			nameStr = getNameOnly(renderedObject, getPreferredMapLangLC(), isTransliterateNames());
		}
		return nameStr;
	}

	@NonNull
	public static String getName(@NonNull RenderedObject renderedObject, @NonNull String lang, boolean transliterate) {
		return getNameOrOperator(renderedObject, getNameOnly(renderedObject, lang, transliterate));
	}

	@NonNull
	private static String getNameOrOperator(@NonNull RenderedObject renderedObject, @NonNull String name) {
		return AmenityMenuController.getNameOrOperator(
				name, renderedObject.getTagValue("amenity"), renderedObject.getTagValue(Amenity.OPERATOR));
	}

	@NonNull
	private static String getNameOnly(@NonNull RenderedObject renderedObject, @NonNull String lang, boolean transliterate) {
		String name = renderedObject.getName(lang, transliterate);

		if (!Algorithms.isEmpty(name) && !isStartingWithRTLChar(name)) {
			return name;
		} else if (!renderedObject.getTags().isEmpty()) {
			if (!Algorithms.isEmpty(lang)) {
				name = renderedObject.getTagValue("name:" + lang);
			}
			if (Algorithms.isEmpty(name)) {
				name = renderedObject.getTagValue("name");
			}
		}

		return name != null ? name : "";
	}

	@Nullable
	private String searchObjectTypeByAmenityTags(@NonNull Amenity amenity) {
		if (poiTranslator == null) {
			return null;
		}

		String translation = poiTranslator.getTranslation(amenity.getSubType());

		for (String key : amenity.getAdditionalInfoKeys()) {
			String translationKey = key.replace("osmand_", "").replace(":", "_");
			String value = amenity.getAdditionalInfo(key);
			if (!Algorithms.isEmpty(translation)) {
				break;
			}
			if (Algorithms.isEmpty(translation)) {
				translation = poiTranslator.getTranslation(translationKey + "_" + value);
			}
			if (Algorithms.isEmpty(translation)) {
				translation = poiTranslator.getTranslation(value);
			}
			if (Algorithms.isEmpty(translation)) {
				translation = poiTranslator.getTranslation(translationKey);
			}
		}

		return translation;
	}

	@NonNull
	@Override
	public String getTypeStr() {
		if (!Algorithms.isEmpty(typeStr)) {
			return typeStr; // cached
		}

		if (builder instanceof RenderedObjectMenuBuilder that) {
			typeStr = searchObjectTypeByAmenityTags(that.getAmenity());
		}

		if (Algorithms.isEmpty(typeStr)) {
			typeStr = searchObjectNameByIconRes();
		}

		if (Algorithms.isEmpty(typeStr) && renderedObject != null && mapPoiTypes != null) {
			Amenity amenity = builder != null ? builder.getAmenity() : null;
			Collection<String> additionalInfoKeys = amenity != null ? amenity.getAdditionalInfoKeys() : null;
			typeStr = searchObjectNameByRawTags(mapPoiTypes, renderedObject.getTags(), additionalInfoKeys);
		}

		return typeStr != null ? typeStr : super.getTypeStr();
	}

	@Nullable
	private static String searchObjectNameByRawTags(@NonNull MapPoiTypes poiTypes,
													@NonNull Map<String, String> rawTags,
													@Nullable Collection<String> additionalInfoKeys) {
		for (Map.Entry<String, String> entry : rawTags.entrySet()) {
			String key = entry.getKey();
			String value = entry.getValue();

			if (additionalInfoKeys != null && additionalInfoKeys.contains(key)) {
				continue;
			}

			String translation = null;
			if (!Algorithms.isEmpty(value)) {
				String complexKey = key + "_" + value;
				translation = poiTypes.getPoiTranslation(complexKey, false);
			}

			if (Algorithms.isEmpty(translation)) {
				translation = poiTypes.getPoiTranslation(key, false);
			}

			if (!Algorithms.isEmpty(translation)) {
				return translation;
			}
		}
		return null;
	}

	@NonNull
	@Override
	public String getCommonTypeStr() {
		return getString(R.string.shared_string_location);
	}

	@Override
	public boolean needStreetName() {
		return !renderedObject.isPolygon() && !getPointDescription().isAddress();
	}

	@Override
	public void addPlainMenuItems(String typeStr, PointDescription pointDescription, LatLon latLon) {
		if (mapPoiTypes != null) {
			for (Map.Entry<String, String> entry : renderedObject.getTags().entrySet()) {
				if (entry.getKey().equalsIgnoreCase("maxheight")) {
					AbstractPoiType pt = mapPoiTypes.getAnyPoiAdditionalTypeByKey(entry.getKey());
					if (pt != null) {
						addPlainMenuItem(R.drawable.ic_action_note_dark, null, entry.getValue(), pt.getTranslation(), false, false, null);
					}
				}
			}
		}
	}

	@Override
	public boolean needTypeStr() {
		return !Algorithms.isEmpty(getNameOnlyStr());
	}

	@Override
	public void share(LatLon latLon, String title, String address) {
		String name = getNameOnlyStr();
		String type = getTypeStr();

		Long osmId = null;
		if (builder != null && builder.getAmenity() != null) {
			osmId = builder.getAmenity().getOsmId();
		}
		if (Algorithms.isEmpty(name) && Algorithms.isEmpty(type) && osmId == null) {
			super.share(latLon, title, address);
			return;
		}

		SharePoiParams params = new SharePoiParams(latLon);
		params.addName(name);
		params.addType(type);
		if (Algorithms.isEmpty(name)) {
			params.addOsmId(osmId);
		}

		MapActivity mapActivity = getMapActivity();
		if (mapActivity != null) {
			ShareMenu.show(latLon, title, address, ShareMenu.buildOsmandPoiUri(params), mapActivity);
		}
	}

	private static boolean isStartingWithRTLChar(String s) {
		byte directionality = Character.getDirectionality(s.charAt(0));
		return directionality == Character.DIRECTIONALITY_RIGHT_TO_LEFT
				|| directionality == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
				|| directionality == Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING
				|| directionality == Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE;
	}

	@Nullable
	private String searchObjectNameByIconRes() {
		String content = getActualContentFromIconRes();
		MapActivity mapActivity = getMapActivity();
		if (content != null && mapActivity != null) {
			String[] contentParts = content.split("_");
			for (int i = 0; i < contentParts.length; i++) {
				StringBuilder property = new StringBuilder(POI_PREFIX);
				for (int j = i; j < contentParts.length; j++) {
					property.append("_");
					property.append(contentParts[j]);
				}
				String foundTranslation = AndroidUtils.getStringByProperty(mapActivity, property.toString());
				if (!Algorithms.isEmpty(foundTranslation)) {
					return foundTranslation;
				}
			}
		}
		return null;
	}

	@Nullable
	private String getIconRes() {
		if (mapPoiTypes != null && renderedObject.isPolygon()) {
			Map<String, String> t = renderedObject.getTags();
			for (Map.Entry<String, String> e : t.entrySet()) {
				PoiType pt = mapPoiTypes.getPoiTypeByKey(e.getValue());
				if (pt != null) {
					return pt.getIconKeyName();
				}
			}
		}
		return getActualContentFromIconRes();
	}

	@Nullable
	private String getActualContentFromIconRes() {
		String content = renderedObject.getIconRes();
		if ("osmand_steps".equals(content)) {
			return "highway_steps";
		}
		return content;
	}

	@Override
	public boolean needAsyncAmenityName() {
		return Algorithms.isEmpty(getNameOnlyStr());
	}

}
