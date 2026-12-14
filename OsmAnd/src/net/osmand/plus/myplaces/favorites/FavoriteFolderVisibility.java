package net.osmand.plus.myplaces.favorites;

import static net.osmand.data.FavouritePoint.DEFAULT_BACKGROUND_TYPE;
import static net.osmand.shared.gpx.GpxUtilities.DEFAULT_ICON_NAME;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.data.FavouritePoint;
import net.osmand.plus.OsmandApplication;
import net.osmand.shared.favorites.FavoriteFolderPath;
import net.osmand.util.Algorithms;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * "Show on map" of favorites folders. {@link FavoriteGroup#isVisible()} is the user's own choice for a folder, and the
 * favorites files keep it. A favorite keeps its own flag in {@link FavouritePoint#isVisible()} too, and it is shown only
 * when that flag is set and no parent folder is hidden ({@link #isShown(FavouritePoint)}).
 * A folder without own favorites keeps its choice in an empty placeholder group.
 */
public final class FavoriteFolderVisibility {

	private final OsmandApplication app;
	private final FavouritesHelper helper;

	// Built for one map of groups: the helper replaces the map on every change and never mutates it.
	private volatile FolderGroups folderGroups;

	@Nullable
	private Set<String> hiddenByParentPaths;

	@Nullable
	private Map<String, FavoriteGroup> refreshedSource;

	FavoriteFolderVisibility(@NonNull OsmandApplication app, @NonNull FavouritesHelper helper) {
		this.app = app;
		this.helper = helper;
	}

	public boolean isVisible(@NonNull String fullPath) {
		FolderGroups groups = getFolderGroups();
		FavoriteGroup group = groups.find(fullPath);
		if (group != null && !group.isVisible()) {
			return false;
		}
		return !hasHiddenParent(groups.byPath(), fullPath);
	}

	public boolean isHiddenByParent(@NonNull String fullPath) {
		return hasHiddenParent(getFolderGroups().byPath(), fullPath);
	}

	public boolean canChange(@NonNull String fullPath) {
		return getFolderGroups().find(fullPath) != null || canCreateGroup(fullPath);
	}

	public boolean isShown(@NonNull FavouritePoint point) {
		return isShown(point, isHiddenByParent(point.getCategory()));
	}

	public boolean isShown(@NonNull FavouritePoint point, boolean hiddenByParent) {
		return point.isVisible() && !hiddenByParent;
	}

	/**
	 * Sets the own flag of a folder and of its favorites. Showing a folder inside a hidden one
	 * shows the hidden parents too; every other folder keeps its own flag.
	 *
	 * @return the topmost parent folder that was shown too, or null
	 */
	@Nullable
	String update(@NonNull String fullPath, boolean visible, boolean removePlaceholders) {
		FolderGroups groups = getFolderGroups();
		FavoriteGroup group = groups.find(fullPath);
		String shownParent = null;
		List<FavoriteGroup> shownGroups = new ArrayList<>();
		List<FavoriteGroup> changedGroups = new ArrayList<>();
		if (visible) {
			if (group != null && !group.isVisible()) {
				group.setVisible(true);
				shownGroups.add(group);
				changedGroups.add(group);
			}
			for (String path = findHiddenParent(groups.byPath(), fullPath); path != null;
			     path = findHiddenParent(groups.byPath(), path)) {
				FavoriteGroup parent = groups.byPath().get(path);
				parent.setVisible(true);
				shownGroups.add(parent);
				changedGroups.add(parent);
				shownParent = path;
			}
		} else {
			if (group == null && canCreateGroup(fullPath)) {
				group = helper.ensureFavoriteGroup(fullPath);
			}
			if (group != null && group.isVisible()) {
				group.setVisible(false);
				changedGroups.add(group);
			}
		}
		for (FavoriteGroup changedGroup : changedGroups) {
			setPointsVisible(changedGroup, changedGroup.isVisible());
			helper.runSyncWithMarkers(changedGroup);
		}
		for (FavoriteGroup shownGroup : shownGroups) {
			if ((removePlaceholders || shownGroup != group) && isPlaceholder(shownGroup)
					&& hasSubfolderGroups(shownGroup.getName())) {
				helper.deleteGroup(shownGroup, false);
			}
		}
		refresh();
		helper.updateLastModifiedTime();
		return shownParent;
	}

	public void setImportedFlag(@NonNull FavoriteGroup group, boolean visible) {
		if (group.isVisible() == visible) {
			return;
		}
		group.setVisible(visible);
		setPointsVisible(group, visible);
		helper.runSyncWithMarkers(group);
		refresh();
		helper.updateLastModifiedTime();
	}

	synchronized void onFolderTreeChanged() {
		if (helper.getFlatGroups() != refreshedSource) {
			refresh();
		}
	}

	synchronized void refresh() {
		refreshedSource = helper.getFlatGroups();
		Set<String> current = new HashSet<>();
		for (FavoriteGroup group : helper.getFavoriteGroups()) {
			if (isHiddenByParent(group.getName())) {
				current.add(normalize(group.getName()));
			}
		}
		Set<String> previous = hiddenByParentPaths;
		hiddenByParentPaths = current;
		if (previous == null || previous.equals(current)) {
			return;
		}
		for (FavoriteGroup group : helper.getFavoriteGroups()) {
			String path = normalize(group.getName());
			if (previous.contains(path) != current.contains(path)) {
				helper.runSyncWithMarkers(group);
			}
		}
		helper.updateLastModifiedTime();
	}

	boolean getOwnFlagForNewFolder(@NonNull String category, @Nullable FavoriteGroup source) {
		String path = normalize(category);
		FavoriteGroup variant = getFolderGroups().byPath().get(path);
		if (variant != null) {
			return variant.isVisible();
		}
		if (!path.isEmpty() && helper.getFavoriteFolder(path) != null) {
			return true;
		}
		return source == null || source.isVisible();
	}

	@NonNull
	static String normalize(@NonNull String fullPath) {
		return FavoriteFolderPath.join(FavoriteFolderPath.split(fullPath));
	}

	@NonNull
	private FolderGroups getFolderGroups() {
		Map<String, FavoriteGroup> source = helper.getFlatGroups();
		FolderGroups groups = folderGroups;
		if (groups == null || groups.source() != source) {
			groups = new FolderGroups(source, buildByPath(source));
			folderGroups = groups;
		}
		return groups;
	}

	@NonNull
	private static Map<String, FavoriteGroup> buildByPath(@NonNull Map<String, FavoriteGroup> groups) {
		Map<String, FavoriteGroup> byPath = new HashMap<>();
		for (Map.Entry<String, FavoriteGroup> entry : groups.entrySet()) {
			String path = normalize(entry.getKey());
			if (path.equals(entry.getKey()) || !byPath.containsKey(path)) {
				byPath.put(path, entry.getValue());
			}
		}
		return byPath;
	}

	private static boolean hasHiddenParent(@NonNull Map<String, FavoriteGroup> byPath, @NonNull String fullPath) {
		return findHiddenParent(byPath, fullPath) != null;
	}

	@Nullable
	private static String findHiddenParent(@NonNull Map<String, FavoriteGroup> byPath, @NonNull String fullPath) {
		for (String path = FavoriteFolderPath.parentPath(fullPath); !Algorithms.isEmpty(path);
		     path = FavoriteFolderPath.parentPath(path)) {
			FavoriteGroup parent = byPath.get(path);
			if (parent != null && !parent.isVisible()) {
				return path;
			}
		}
		return null;
	}

	private boolean hasSubfolderGroups(@NonNull String fullPath) {
		String path = normalize(fullPath);
		for (FavoriteGroup group : helper.getFavoriteGroups()) {
			String groupPath = normalize(group.getName());
			if (!groupPath.equals(path) && FavoriteFolderPath.isDescendantOrSelf(groupPath, path)) {
				return true;
			}
		}
		return false;
	}

	private boolean canCreateGroup(@NonNull String fullPath) {
		return !Algorithms.isEmpty(fullPath) && FavoriteFolderPath.isValidFullPath(fullPath)
				&& fullPath.equals(FavoriteGroup.convertDisplayNameToGroupIdName(app, fullPath));
	}

	// An empty group that only keeps the flag of a folder without own favorites, as hiding the folder created it.
	private static boolean isPlaceholder(@NonNull FavoriteGroup group) {
		return !Algorithms.isEmpty(normalize(group.getName()))
				&& Algorithms.isEmpty(group.getPoints()) && group.getColor() == 0 && !group.isPinned()
				&& DEFAULT_ICON_NAME.equals(group.getIconName())
				&& group.getBackgroundType() == DEFAULT_BACKGROUND_TYPE;
	}

	private static void setPointsVisible(@NonNull FavoriteGroup group, boolean visible) {
		for (FavouritePoint point : group.getPoints()) {
			point.setVisible(visible);
		}
	}

	private record FolderGroups(@NonNull Map<String, FavoriteGroup> source,
	                            @NonNull Map<String, FavoriteGroup> byPath) {

		@Nullable
		FavoriteGroup find(@NonNull String fullPath) {
			FavoriteGroup group = source.get(fullPath);
			return group != null ? group : byPath.get(normalize(fullPath));
		}
	}
}
