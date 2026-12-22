package net.osmand.plus.auto.screens;

import static android.text.Spanned.SPAN_INCLUSIVE_INCLUSIVE;

import android.text.SpannableString;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.car.app.CarContext;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.CarLocation;
import androidx.car.app.model.DistanceSpan;
import androidx.car.app.model.ItemList;
import androidx.car.app.model.Metadata;
import androidx.car.app.model.Place;
import androidx.car.app.model.Row;
import androidx.car.app.model.Template;
import androidx.car.app.navigation.model.PlaceListNavigationTemplate;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.LifecycleOwner;

import net.osmand.data.FavouritePoint;
import net.osmand.data.LatLon;
import net.osmand.data.QuadRect;
import net.osmand.plus.R;
import net.osmand.plus.auto.NavigationSession;
import net.osmand.plus.auto.TripUtils;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.utils.AndroidUtils;
import net.osmand.plus.views.PointImageUtils;
import net.osmand.plus.views.layers.FavouritesLayer;
import net.osmand.plus.views.layers.base.OsmandMapLayer;
import net.osmand.search.core.ObjectType;
import net.osmand.search.core.SearchResult;
import net.osmand.util.Algorithms;
import net.osmand.util.MapUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Screen for showing a list of favorite places.
 */
public final class FavoritesScreen extends BaseAndroidAutoScreen {
	private static final String TAG = "NavigationDemo";

	@NonNull
	private final Action settingsAction;

	@Nullable
	private FavoriteGroup selectedGroup;

	public FavoritesScreen(
			@NonNull CarContext carContext,
			@NonNull Action settingsAction,
			@Nullable FavoriteGroup group) {
		super(carContext);
		this.settingsAction = settingsAction;
		selectedGroup = group;
		getLifecycle().addObserver(this);
	}

	@Override
	protected boolean shouldRestoreMapState() {
		return true;
	}

	@Override
	public void onDestroy(@NonNull LifecycleOwner owner) {
		super.onDestroy(owner);
		getFavouritesLayer().setCustomMapObjects(null);
		getFavouritesLayer().customObjectsDelegate = null;
	}

	@Override
	public void onCreate(@NonNull LifecycleOwner owner) {
		super.onCreate(owner);
		getFavouritesLayer().customObjectsDelegate = new OsmandMapLayer.CustomMapObjects<>();
	}

	private FavouritesLayer getFavouritesLayer() {
		return getApp().getOsmandMap().getMapLayers().getFavouritesLayer();
	}

	@NonNull
	@Override
	public Template getTemplate() {
		PlaceListNavigationTemplate.Builder templateBuilder = new PlaceListNavigationTemplate.Builder();
		if (getPageLoading()) {
			templateBuilder.setLoading(true);
		} else {
			ItemList.Builder listBuilder = new ItemList.Builder();
			setupFavorites(listBuilder);
			templateBuilder.setItemList(listBuilder.build());
		}
		return templateBuilder
				.setTitle(getApp().getString(R.string.shared_string_favorites))
				.setActionStrip(new ActionStrip.Builder().addAction(createSearchAction()).build())
				.setHeaderAction(Action.BACK)
				.build();
	}

	@Override
	protected int getConstraintLimitType() {
		return ConstraintManager.CONTENT_LIMIT_TYPE_PLACE_LIST;
	}

	private void setupFavorites(ItemList.Builder listBuilder) {
		LatLon location = getApp().getMapViewTrackingUtilities().getDefaultLocation();
		List<FavouritePoint> favoritesPoints = getFavorites();
		List<FavouritePoint> limitedFavoritesPoints = getPages().getPage(favoritesPoints, getContentLimit(), 0);
		getApp().getOsmandMap().getMapLayers().getFavouritesLayer().setCustomMapObjects(limitedFavoritesPoints);
		QuadRect mapRect = new QuadRect();
		for (FavouritePoint point : limitedFavoritesPoints) {
			double longitude = point.getLongitude();
			double latitude = point.getLatitude();
			Algorithms.extendRectToContainPoint(mapRect, longitude, latitude);
			String title = point.getDisplayName(getApp());
			int color = getApp().getFavoritesHelper().getColorWithCategory(point, ContextCompat.getColor(getApp(), R.color.color_favorite));
			CarIcon icon = new CarIcon.Builder(IconCompat.createWithBitmap(
					AndroidUtils.drawableToBitmap(PointImageUtils.getFromPoint(getApp(), color, false, point)))).build();
			String description = point.getSpecialPointType() != null ? point.getDescription() : point.getCategory();
			double dist = MapUtils.getDistance(point.getLatitude(), point.getLongitude(),
					location.getLatitude(), location.getLongitude());
			SpannableString address = new SpannableString(Algorithms.isEmpty(description) ? " " : "  • " + description);
			DistanceSpan distanceSpan = DistanceSpan.create(TripUtils.getDistance(getApp(), dist));
			address.setSpan(distanceSpan, 0, 1, SPAN_INCLUSIVE_INCLUSIVE);
			listBuilder.addItem(new Row.Builder()
					.setTitle(title)
					.setImage(icon)
					.addText(address)
					.setOnClickListener(() -> onClickFavorite(point))
					.setMetadata(new Metadata.Builder().setPlace(new Place.Builder(
							CarLocation.create(point.getLatitude(), point.getLongitude())).build()).build())
					.build());
		}
		if (getPages().getHasNext()) {
			listBuilder.addItem(createNextPageRow());
		}
	}

	private void onClickFavorite(@NonNull FavouritePoint point) {
		SearchResult result = new SearchResult();
		result.location = new LatLon(point.getLatitude(), point.getLongitude());
		result.objectType = ObjectType.FAVORITE;
		result.object = point;
		result.localeName = point.getAddress();
		openRoutePreview(settingsAction, result);
	}

	@NonNull
	private List<FavouritePoint> getFavorites() {
		ArrayList<FavouritePoint> filteredFavorites = new ArrayList<>();
		if (selectedGroup == null) {
			filteredFavorites.addAll(getApp().getFavoritesHelper().getFavouritePoints());
		} else {
			filteredFavorites.addAll(selectedGroup.getPoints());
		}
		Collections.sort(filteredFavorites, (left, right) -> Long.compare(right.getTimestamp(), left.getTimestamp()));
		return filteredFavorites;
	}

	private void onRouteSelected(@NonNull SearchResult sr) {
		getApp().getOsmandMap().getMapActions().startNavigation();
		NavigationSession session = getApp().getCarNavigationSession();
		if (session != null && session.hasStarted()) {
			session.startNavigationScreen();
		}
	}

}
