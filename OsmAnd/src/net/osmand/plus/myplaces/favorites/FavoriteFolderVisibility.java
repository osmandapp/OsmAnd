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
 * A folder without own favorites keeps its choice in an empty group, removed again when the folder is shown while it
 * still has subfolders and the default look.
 */
final class FavoriteFolderVisibility {

	private final OsmandApplication app;
	private final FavouritesHelper helper;

	// Built for one map of groups: the helper replaces the map on every change and never mutates it.
	private volatile FolderGroups folderGroups;

	@Nullable
	private Set<String> hiddenByParentPaths;

	@Nullable
	private volatile Map<String, FavoriteGroup> refreshedSource;

	FavoriteFolderVisibility(@NonNull OsmandApplication app, @NonNull FavouritesHelper helper) {
		this.app = app;
		this.helper = helper;
	}

	boolean isVisible(@NonNull String fullPath) {
		FolderGroups groups = getFolderGroups();
		FavoriteGroup group = groups.find(fullPath);
		if (group != null && !group.isVisible()) {
			return false;
		}
		return !hasHiddenParent(groups.byPath(), fullPath);
	}

	boolean isHiddenByParent(@NonNull String fullPath) {
		return hasHiddenParent(getFolderGroups().byPath(), fullPath);
	}

	boolean canChange(@NonNull String fullPath) {
		return getFolderGroups().find(fullPath) != null || canCreateGroup(fullPath);
	}

	boolean isShown(@NonNull FavouritePoint point) {
		return isShown(point, isHiddenByParent(point.getCategory()));
	}

	boolean isShown(@NonNull FavouritePoint point, boolean hiddenByParent) {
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
		List<FavoriteGroup> changedGroups = new ArrayList<>();
		boolean groupChanged = false;
		if (visible) {
			if (group != null && !group.isVisible()) {
				group.setVisible(true);
				changedGroups.add(group);
				groupChanged = true;
			}
			for (String path = findHiddenParent(groups.byPath(), fullPath); path != null;
			     path = findHiddenParent(groups.byPath(), path)) {
				FavoriteGroup parent = groups.byPath().get(path);
				parent.setVisible(true);
				changedGroups.add(parent);
				shownParent = path;
			}
		} else {
			if (group == null && canCreateGroup(fullPath) && hasSubfolderGroups(groups, fullPath)) {
				group = helper.ensureFavoriteGroup(fullPath);
			}
			if (group != null && group.isVisible()) {
				group.setVisible(false);
				changedGroups.add(group);
			}
		}
		for (FavoriteGroup changedGroup : changedGroups) {
			commitGroupVisibility(changedGroup);
			if (removePlaceholders || changedGroup != group) {
				removeShownPlaceholder(groups, changedGroup);
			}
		}
		if (removePlaceholders && shownParent != null && group != null && !groupChanged) {
			removeShownPlaceholder(groups, group);
		}
		return shownParent;
	}

	/**
	 * Sets a group's own visibility and its favorites' visibility. Parent folders are left unchanged (import).
	 * {@link #update(String, boolean, boolean)} also shows hidden parents when a folder is shown.
	 */
	void applyGroupVisibility(@NonNull FavoriteGroup group, boolean visible) {
		if (group.isVisible() == visible && (Algorithms.isEmpty(group.getPoints()) || hasVisiblePoint(group) == visible)) {
			return;
		}
		group.setVisible(visible);
		commitGroupVisibility(group);
	}

	boolean isTreeChangedSinceLastRefresh() {
		return helper.getFlatGroups() != refreshedSource;
	}

	synchronized void refresh(@NonNull Set<FavoriteGroup> syncGroups) {
		FolderGroups groups = getFolderGroups();
		refreshedSource = groups.source();
		Map<String, Boolean> hiddenPaths = new HashMap<>();
		Set<String> current = new HashSet<>();
		Set<String> previous = hiddenByParentPaths;
		for (FavoriteGroup group : helper.getFavoriteGroups()) {
			String path = groups.pathOf(group.getName());
			boolean hiddenByParent = isHiddenPath(groups.byPath(), normalizedParent(path), hiddenPaths);
			if (hiddenByParent) {
				current.add(path);
			}
			if (previous != null && previous.contains(path) != hiddenByParent) {
				syncGroups.add(group);
			}
		}
		hiddenByParentPaths = current;
	}

	boolean getOwnFlagForNewFolder(@NonNull String category, boolean ownFlag,
	                               @NonNull Set<String> extraParentPaths) {
		String path = normalize(category);
		FolderGroups groups = getFolderGroups();
		FavoriteGroup variant = groups.byPath().get(path);
		if (variant != null) {
			return variant.isVisible();
		}
		if (groups.parentPaths().contains(path) || extraParentPaths.contains(path)) {
			return true;
		}
		return ownFlag;
	}

	static void addParentPaths(@NonNull Set<String> paths, @NonNull String fullPath) {
		for (String path = FavoriteFolderPath.parentPath(normalize(fullPath)); !Algorithms.isEmpty(path);
		     path = FavoriteFolderPath.parentPath(path)) {
			if (!paths.add(path)) {
				break;
			}
		}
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
			Map<String, FavoriteGroup> byPath = new HashMap<>();
			Map<String, String> paths = new HashMap<>();
			Set<String> parentPaths = new HashSet<>();
			for (Map.Entry<String, FavoriteGroup> entry : source.entrySet()) {
				String name = entry.getKey();
				String path = normalize(name);
				paths.put(name, path);
				if (path.equals(name) || !byPath.containsKey(path)) {
					byPath.put(path, entry.getValue());
				}
				addParentPaths(parentPaths, path);
			}
			groups = new FolderGroups(source, byPath, paths, parentPaths);
			folderGroups = groups;
		}
		return groups;
	}

	/**
	 * Whether the folder at a normalized path or one of its parents is hidden. Answers are kept in
	 * {@code hiddenPaths}, so one pass over the folder tree checks every path once.
	 */
	private static boolean isHiddenPath(@NonNull Map<String, FavoriteGroup> byPath, @NonNull String path,
	                                    @NonNull Map<String, Boolean> hiddenPaths) {
		List<String> visited = new ArrayList<>();
		boolean hidden = false;
		for (String current = path; !Algorithms.isEmpty(current); current = normalizedParent(current)) {
			Boolean known = hiddenPaths.get(current);
			if (known != null) {
				hidden = known;
				break;
			}
			visited.add(current);
			FavoriteGroup group = byPath.get(current);
			if (group != null && !group.isVisible()) {
				hidden = true;
				break;
			}
		}
		for (String visitedPath : visited) {
			hiddenPaths.put(visitedPath, hidden);
		}
		return hidden;
	}

	/** The parent of a normalized path: it has no empty segments, so the last delimiter splits it. */
	@NonNull
	private static String normalizedParent(@NonNull String path) {
		int index = path.lastIndexOf(FavoriteFolderPath.DELIMITER);
		return index > 0 ? path.substring(0, index) : "";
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

	// An empty group that only keeps the flag of a folder without own favorites, as hiding the folder created it.
	private static boolean isPlaceholder(@NonNull FavoriteGroup group) {
		return !Algorithms.isEmpty(normalize(group.getName()))
				&& Algorithms.isEmpty(group.getPoints()) && group.getColor() == 0 && !group.isPinned()
				&& DEFAULT_ICON_NAME.equals(group.getIconName())
				&& group.getBackgroundType() == DEFAULT_BACKGROUND_TYPE;
	}

	private boolean hasSubfolderGroups(@NonNull FolderGroups groups, @NonNull String fullPath) {
		return groups.parentPaths().contains(normalize(fullPath));
	}

	private void commitGroupVisibility(@NonNull FavoriteGroup group) {
		setPointsVisible(group, group.isVisible());
		helper.deferSyncWithMarkers(group);
	}

	private void removeShownPlaceholder(@NonNull FolderGroups groups, @NonNull FavoriteGroup group) {
		if (group.isVisible() && isPlaceholder(group) && hasSubfolderGroups(groups, group.getName())) {
			helper.deleteGroup(group, false);
		}
	}

	private boolean canCreateGroup(@NonNull String fullPath) {
		return !Algorithms.isEmpty(fullPath) && FavoriteFolderPath.isValidFullPath(fullPath)
				&& fullPath.equals(FavoriteGroup.convertDisplayNameToGroupIdName(app, fullPath));
	}

	private static boolean hasVisiblePoint(@NonNull FavoriteGroup group) {
		for (FavouritePoint point : group.getPoints()) {
			if (point.isVisible()) {
				return true;
			}
		}
		return false;
	}

	private static void setPointsVisible(@NonNull FavoriteGroup group, boolean visible) {
		for (FavouritePoint point : group.getPoints()) {
			point.setVisible(visible);
		}
	}

	private record FolderGroups(@NonNull Map<String, FavoriteGroup> source,
	                            @NonNull Map<String, FavoriteGroup> byPath,
	                            @NonNull Map<String, String> paths,
	                            @NonNull Set<String> parentPaths) {

		@NonNull
		String pathOf(@NonNull String name) {
			String path = paths.get(name);
			return path != null ? path : normalize(name);
		}

		@Nullable
		FavoriteGroup find(@NonNull String fullPath) {
			FavoriteGroup group = source.get(fullPath);
			return group != null ? group : byPath.get(normalize(fullPath));
		}
	}
}
