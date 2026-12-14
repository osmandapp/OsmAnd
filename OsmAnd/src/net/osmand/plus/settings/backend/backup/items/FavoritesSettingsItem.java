package net.osmand.plus.settings.backend.backup.items;

import static net.osmand.IndexConstants.GPX_FILE_EXT;
import static net.osmand.data.FavouritePoint.DEFAULT_BACKGROUND_TYPE;
import static net.osmand.plus.importfiles.tasks.FavoritesImportTask.wptAsFavourites;
import static net.osmand.plus.myplaces.favorites.FavouritesFileHelper.FAV_FILE_PREFIX;
import static net.osmand.plus.myplaces.favorites.FavouritesFileHelper.FAV_GROUP_NAME_SEPARATOR;
import static net.osmand.shared.gpx.GpxUtilities.PointsGroup;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.myplaces.favorites.add.AddFavoriteOptions;
import net.osmand.plus.settings.backend.backup.SettingsContext;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.data.BackgroundType;
import net.osmand.data.FavouritePoint;
import net.osmand.data.SpecialPointType;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.myplaces.favorites.FavoriteDeletionsJournal;
import net.osmand.plus.myplaces.favorites.FavoriteGroup;
import net.osmand.plus.myplaces.favorites.FavouritesFileHelper;
import net.osmand.plus.myplaces.favorites.FavouritesHelper;
import net.osmand.plus.plugins.PluginsHelper;
import net.osmand.plus.plugins.parking.ParkingPositionPlugin;
import net.osmand.plus.settings.backend.backup.SettingsHelper;
import net.osmand.plus.settings.backend.backup.SettingsItemReader;
import net.osmand.plus.settings.backend.backup.SettingsItemType;
import net.osmand.plus.settings.backend.backup.SettingsItemWriter;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.gpx.primitives.Link;
import net.osmand.shared.gpx.primitives.WptPt;
import net.osmand.util.Algorithms;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class FavoritesSettingsItem extends CollectionSettingsItem<FavoriteGroup> {

	private static final int APPROXIMATE_FAVOURITE_SIZE_BYTES = 470;

	private FavouritesHelper favoritesHelper;
	private FavoriteGroup personalGroup;
	private List<String> appliedGroupNames;
	@Nullable
	private Map<String, String> hrefRewrites;

	public FavoritesSettingsItem(@NonNull OsmandApplication app, @NonNull List<FavoriteGroup> items) {
		super(app, null, items);
	}

	public FavoritesSettingsItem(@NonNull OsmandApplication app, @Nullable FavoritesSettingsItem baseItem, @NonNull List<FavoriteGroup> items) {
		super(app, baseItem, items);
	}

	public FavoritesSettingsItem(@NonNull OsmandApplication app, @NonNull JSONObject json) throws JSONException {
		super(app, json);
	}

	@Override
	protected void init() {
		super.init();
		favoritesHelper = app.getFavoritesHelper();
		existingItems = new ArrayList<>(favoritesHelper.getFavoriteGroups());
		appliedGroupNames = new ArrayList<>();
	}

	@NonNull
	@Override
	public SettingsItemType getType() {
		return SettingsItemType.FAVOURITES;
	}

	@Nullable
	public FavoriteGroup getSingleGroup() {
		return !Algorithms.isEmpty(items) && items.size() == 1 ? items.get(0) : null;
	}

	@Override
	public long getLocalModifiedTime() {
		FavoriteGroup singleGroup = getSingleGroup();
		File groupFile = singleGroup != null ? favoritesHelper.getFileHelper().getExternalFile(singleGroup) : null;
		if (groupFile != null && groupFile.exists()) {
			return groupFile.lastModified();
		}
		File favoritesFile = favoritesHelper.getFileHelper().getLegacyExternalFile();
		return favoritesFile.exists() ? favoritesFile.lastModified() : 0;
	}

	@Override
	public void setLocalModifiedTime(long lastModifiedTime) {
		FavoriteGroup singleGroup = getSingleGroup();
		File groupFile = singleGroup != null ? favoritesHelper.getFileHelper().getExternalFile(singleGroup) : null;
		if (groupFile != null && groupFile.exists()) {
			groupFile.setLastModified(lastModifiedTime);
		} else {
			File favoritesFile = favoritesHelper.getFileHelper().getLegacyExternalFile();
			if (favoritesFile.exists()) {
				favoritesFile.setLastModified(lastModifiedTime);
			}
		}
	}

	@NonNull
	@Override
	public String getName() {
		FavoriteGroup singleGroup = getSingleGroup();
		String groupName = singleGroup != null ? singleGroup.getName() : null;
		return !Algorithms.isEmpty(groupName)
				? FAV_FILE_PREFIX + FAV_GROUP_NAME_SEPARATOR + groupName
				: FAV_FILE_PREFIX;
	}

	@NonNull
	@Override
	public String getPublicName(@NonNull Context ctx) {
		FavoriteGroup singleGroup = getSingleGroup();
		String groupName = singleGroup != null ? singleGroup.getName() : null;
		String fileName = getFileName();
		if (!Algorithms.isEmpty(groupName)) {
			return ctx.getString(R.string.ltr_or_rtl_combine_via_space, ctx.getString(R.string.shared_string_favorites), groupName);
		} else if (!Algorithms.isEmpty(fileName)) {
			groupName = FavouritesFileHelper.getGroupName(fileName)
					.replace(FAV_FILE_PREFIX, "").replace(GPX_FILE_EXT, "");
			if (groupName.startsWith(FAV_GROUP_NAME_SEPARATOR)) {
				groupName = groupName.substring(1);
			}
			return ctx.getString(R.string.ltr_or_rtl_combine_via_space, ctx.getString(R.string.shared_string_favorites), groupName);
		} else {
			return ctx.getString(R.string.shared_string_favorites);
		}
	}

	@NonNull
	@Override
	public String getDefaultFileName() {
		return FavouritesFileHelper.getGroupFileName(getName()) + getDefaultFileExtension();
	}

	@NonNull
	public String getDefaultFileExtension() {
		return GPX_FILE_EXT;
	}

	@Override
	public void apply() {
		favoritesHelper.runBulkUpdate(this::applyGroups);
	}

	/** Every group applied must be present once apply() has reloaded the groups from disk. */
	@Override
	public boolean isAppliedLocally() {
		for (String name : appliedGroupNames) {
			if (favoritesHelper.getGroup(name) == null) {
				return false;
			}
		}
		return true;
	}

	private void applyGroups() {
		List<FavoriteGroup> newItems = getNewItems();
		if (personalGroup != null) {
			duplicateItems.add(personalGroup);
		}
		if (!newItems.isEmpty() || !duplicateItems.isEmpty()) {
			appliedItems = new ArrayList<>(newItems);
			List<FavouritePoint> replacedPoints = new ArrayList<>();

			for (FavoriteGroup duplicate : duplicateItems) {
				boolean isPersonal = duplicate.isPersonal();
				boolean replace = shouldReplace || isPersonal;
				if (replace) {
					FavoriteGroup existingGroup = favoritesHelper.getGroup(duplicate.getName());
					if (existingGroup != null) {
						List<FavouritePoint> favouritePoints = new ArrayList<>(existingGroup.getPoints());
						// Not journaled here: the incoming group replaces these points. Only the points it does
						// not bring back are journaled, once the incoming points are in (journalRemovedPoints).
						for (FavouritePoint favouritePoint : favouritePoints) {
							favoritesHelper.deleteFavourite(favouritePoint, false, false);
						}
						replacedPoints.addAll(favouritePoints);
					}
				}
				if (!isPersonal) {
					appliedItems.add(shouldReplace ? duplicate : renameItem(duplicate));
				} else {
					ParkingPositionPlugin plugin = PluginsHelper.getPlugin(ParkingPositionPlugin.class);
					for (FavouritePoint point : duplicate.getPoints()) {
						if (plugin != null && point.getSpecialPointType() == SpecialPointType.PARKING) {
							plugin.updateParkingPoint(point);
						}
					}
				}
			}
			for (FavoriteGroup group : appliedItems) {
				// Empty groups have no points to trigger addFavourite(), but still need a local file.
				FavoriteGroup localGroup = favoritesHelper.getGroup(group.getName());
				if (localGroup == null) {
					localGroup = favoritesHelper.addFavoriteGroup(group.getName(), group.getColor(),
							group.getIconName(), group.getBackgroundType());
				}
				boolean wasVisible = localGroup.isVisible();
				localGroup.copyAppearance(group);
				// addFavoriteGroup() may resolve the name, so collect it from the local group.
				appliedGroupNames.add(localGroup.getName());

				PointsGroup pointsGroup = group.toPointsGroup(app);
				for (FavouritePoint point : group.getPoints()) {
					favoritesHelper.addFavourite(point, pointsGroup, new AddFavoriteOptions());
				}
				if (wasVisible != localGroup.isVisible()) {
					// loadFavorites() below does not sync the map markers of subfolders: this does.
					favoritesHelper.applyFolderVisibility(localGroup.getName());
				}
			}
			journalRemovedPoints(replacedPoints);
			favoritesHelper.sortAll();
			favoritesHelper.saveCurrentPointsIntoFile(false);
			favoritesHelper.loadFavorites();
		}
	}

	private void journalRemovedPoints(@NonNull List<FavouritePoint> replacedPoints) {
		Map<String, Set<String>> keysByGroup = new HashMap<>();
		List<FavouritePoint> removedPoints = new ArrayList<>();
		for (FavouritePoint point : replacedPoints) {
			Set<String> keys = keysByGroup.get(point.getCategory());
			if (keys == null) {
				keys = new HashSet<>();
				FavoriteGroup group = favoritesHelper.getGroup(point.getCategory());
				if (group != null) {
					for (FavouritePoint groupPoint : group.getPoints()) {
						keys.add(groupPoint.getKey());
					}
				}
				keysByGroup.put(point.getCategory(), keys);
			}
			if (!keys.contains(point.getKey())) {
				removedPoints.add(point);
			}
		}
		FavoriteDeletionsJournal.addAll(app, removedPoints, null);
	}

	@Override
	protected void deleteItem(FavoriteGroup item) {
		favoritesHelper.deleteGroup(item, false);
		favoritesHelper.saveCurrentPointsIntoFile(false);
	}

	@Override
	public boolean isDuplicate(@NonNull FavoriteGroup favoriteGroup) {
		String name = favoriteGroup.getName();
		if (favoriteGroup.isPersonal()) {
			personalGroup = favoriteGroup;
			return false;
		}
		for (FavoriteGroup group : existingItems) {
			if (group.getName().equals(name)) {
				return true;
			}
		}
		return false;
	}

	@NonNull
	@Override
	public FavoriteGroup renameItem(@NonNull FavoriteGroup item) {
		int number = 0;
		while (true) {
			number++;
			String name = item.getName() + " (" + number + ")";
			FavoriteGroup renamedItem = new FavoriteGroup(name, item.getPoints(), item.getColor(), item.isVisible(), item.isPinned());
			if (!isDuplicate(renamedItem)) {
				for (FavouritePoint point : renamedItem.getPoints()) {
					point.setCategory(renamedItem.getName());
				}
				return renamedItem;
			}
		}
	}

	@Override
	public long getEstimatedItemSize(@NonNull FavoriteGroup item) {
		return (long) item.getPoints().size() * APPROXIMATE_FAVOURITE_SIZE_BYTES;
	}

	@Nullable
	@Override
	public SettingsItemReader<FavoritesSettingsItem> getReader(@NonNull SettingsContext settingsContext) {
		return new SettingsItemReader<FavoritesSettingsItem>(this) {

			@Override
			public File readFromStream(@NonNull InputStream inputStream, @Nullable File inputFile,
			                           @Nullable String entryName) throws IllegalArgumentException {
				GpxFile gpxFile = SharedUtil.loadGpxFile(inputStream);
				if (gpxFile.getError() != null) {
					warnings.add(app.getString(R.string.settings_item_read_error, String.valueOf(getType())));
					SettingsHelper.LOG.error("Failed read gpx file", SharedUtil.jException(gpxFile.getError()));
				} else {
					Map<String, FavoriteGroup> flatGroups = new LinkedHashMap<>();
					List<FavouritePoint> favourites = wptAsFavourites(app, gpxFile.getPointsList(), "");
					for (FavouritePoint point : favourites) {
						FavoriteGroup group = flatGroups.get(point.getCategory());
						if (group == null) {
							group = createFavoriteGroup(gpxFile, point);
							flatGroups.put(group.getName(), group);
							items.add(group);
						}
						group.getPoints().add(point);
					}
					for (Map.Entry<String, PointsGroup> entry : gpxFile.getPointsGroups().entrySet()) {
						if (!flatGroups.containsKey(entry.getKey())) {
							FavoriteGroup group = FavoriteGroup.fromPointsGroup(entry.getValue());
							flatGroups.put(entry.getKey(), group);
							items.add(group);
						}
					}
				}
				return null;
			}

			@NonNull
			private FavoriteGroup createFavoriteGroup(@NonNull GpxFile gpxFile, @NonNull FavouritePoint point) {
				FavoriteGroup favoriteGroup = new FavoriteGroup(point);

				PointsGroup pointsGroup = gpxFile.getPointsGroups().get(favoriteGroup.getName());
				if (pointsGroup != null) {
					favoriteGroup.setColor(pointsGroup.getColor());
					favoriteGroup.setIconName(pointsGroup.getIconName());
					favoriteGroup.setBackgroundType(BackgroundType.getByTypeName(pointsGroup.getBackgroundType(), DEFAULT_BACKGROUND_TYPE));
					favoriteGroup.setVisible(!pointsGroup.isHidden());
					favoriteGroup.setPinned(Boolean.TRUE.equals(pointsGroup.isPinned()));
				}
				return favoriteGroup;
			}
		};
	}

	public void setHrefRewrites(@Nullable Map<String, String> hrefRewrites) {
		this.hrefRewrites = hrefRewrites;
	}

	@Nullable
	@Override
	public SettingsItemWriter<? extends SettingsItem> getWriter(@NonNull SettingsContext settingsContext) {
		GpxFile gpxFile = favoritesHelper.getFileHelper().asGpxFile(items);
		if (!Algorithms.isEmpty(hrefRewrites)) {
			rewriteMediaLinks(gpxFile, hrefRewrites);
		}
		return getGpxWriter(gpxFile);
	}

	private static void rewriteMediaLinks(@NonNull GpxFile gpxFile, @NonNull Map<String, String> rewrites) {
		for (WptPt wpt : gpxFile.getPointsList()) {
			List<Link> links = wpt.getLinks();
			if (Algorithms.isEmpty(links)) {
				continue;
			}
			List<Link> rewritten = null;
			for (int i = 0; i < links.size(); i++) {
				Link link = links.get(i);
				String href = link != null ? link.getHref() : null;
				String newHref = href != null ? rewrites.get(href.trim()) : null;
				if (newHref != null && !newHref.equals(href)) {
					if (rewritten == null) {
						rewritten = new ArrayList<>(links);
					}
					// Link instances may be shared with the live FavouritePoints - never mutate them
					Link copy = new Link(link);
					copy.setHref(newHref);
					rewritten.set(i, copy);
				}
			}
			if (rewritten != null) {
				wpt.setLinks(rewritten);
			}
		}
	}
}
