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
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "Show on map" of favorites folders. {@link FavoriteGroup#isVisible()} is the user's own choice for a folder and
 * {@link FavouritePoint#isOwnVisible()} for a favorite, which the favorites files keep; hiding or showing a folder sets
 * the own flag of its favorites too. A favorite is shown only when its own flag is set and no parent folder of its
 * folder is hidden ({@link FavouritePoint#isVisible()}). A folder without own favorites keeps its choice in an empty
 * placeholder group.
 */
final class FavoriteFolderVisibility {

	private final OsmandApplication app;
	private final FavouritesHelper helper;

	// Built for one map of groups: the helper replaces the map on every change and never mutates it.
	private volatile FolderGroups folderGroups;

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

	boolean canChange(@NonNull String fullPath) {
		return getFolderGroups().find(fullPath) != null || canCreateGroup(fullPath);
	}

	/**
	 * Sets the own flag of a folder and recalculates the favorites it affects. Showing a folder inside a hidden one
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
		FavoriteGroup hiddenGroup = null;
		if (visible) {
			if (group != null && !group.isVisible()) {
				group.setVisible(true);
				shownGroups.add(group);
			}
			for (String path = FavoriteFolderPath.parentPath(fullPath); !Algorithms.isEmpty(path);
			     path = FavoriteFolderPath.parentPath(path)) {
				FavoriteGroup parent = groups.byPath().get(path);
				if (parent != null && !parent.isVisible()) {
					parent.setVisible(true);
					shownGroups.add(parent);
					shownParent = path;
				}
			}
		} else {
			if (group == null && canCreateGroup(fullPath)) {
				group = helper.ensureFavoriteGroup(fullPath);
			}
			if (group != null && group.isVisible()) {
				group.setVisible(false);
				hiddenGroup = group;
			}
		}
		apply(shownParent != null ? shownParent : fullPath,
				hiddenGroup != null ? Collections.singletonList(hiddenGroup) : shownGroups);
		for (FavoriteGroup shownGroup : shownGroups) {
			if ((removePlaceholders || shownGroup != group) && isPlaceholder(shownGroup)
					&& hasSubfolderGroups(shownGroup.getName())) {
				helper.deleteGroup(shownGroup, false);
			}
		}
		return shownParent;
	}

	/**
	 * Recalculates the favorites of a folder and its subfolders. The default folder has the empty path, which every
	 * path starts with, but it is not a parent of other folders: only its own favorites are recalculated.
	 */
	void apply(@NonNull String rootPath) {
		apply(rootPath, Collections.emptyList());
	}

	private void apply(@NonNull String rootPath, @NonNull List<FavoriteGroup> toggledGroups) {
		String root = normalize(rootPath);
		List<FavoriteGroup> groups = new ArrayList<>();
		for (FavoriteGroup group : helper.getFavoriteGroups()) {
			String path = normalize(group.getName());
			boolean inSubtree = root.isEmpty() ? path.isEmpty() : FavoriteFolderPath.isDescendantOrSelf(path, root);
			if (inSubtree) {
				groups.add(group);
			}
		}
		apply(groups, toggledGroups);
	}

	void apply(@NonNull Collection<FavoriteGroup> groups) {
		apply(groups, Collections.emptyList());
	}

	/**
	 * Recalculates the favorites after an import or a sync changed the own flag of a folder: its favorites take the
	 * flag, as when the folder is hidden or shown from its menu.
	 */
	void applyChangedFlag(@NonNull FavoriteGroup group) {
		apply(group.getName(), Collections.singletonList(group));
	}

	/**
	 * @param toggledGroups folders whose own flag has just changed: their favorites take it as their own flag
	 */
	private void apply(@NonNull Collection<FavoriteGroup> groups, @NonNull List<FavoriteGroup> toggledGroups) {
		Map<String, FavoriteGroup> byPath = getFolderGroups().byPath();
		boolean changed = false;
		for (FavoriteGroup group : groups) {
			if (setPointsVisible(group, toggledGroups.contains(group), hasHiddenParent(byPath, group.getName()))) {
				helper.runSyncWithMarkers(group);
				changed = true;
			}
		}
		if (changed) {
			// The map layer rebuilds its favorites only when this time changes.
			helper.updateLastModifiedTime();
		}
	}

	/**
	 * A favorite added to or moved into a folder takes the folder's own flag and is hidden while a parent folder is.
	 */
	void applyToPoint(@NonNull FavouritePoint point, @NonNull FavoriteGroup group) {
		point.setVisible(group.isVisible());
		point.setHiddenByParentFolder(hasHiddenParent(getFolderGroups().byPath(), group.getName()));
	}

	@Nullable
	FavoriteGroup getGroupByPath(@NonNull String fullPath) {
		return getFolderGroups().byPath().get(normalize(fullPath));
	}

	/**
	 * Hides the favorites under hidden parent folders after loading. Files keep the own flag of each favorite, as older
	 * builds and iOS read it.
	 */
	static void hideUnderHiddenParents(@NonNull Map<String, FavoriteGroup> groups) {
		Map<String, FavoriteGroup> byPath = buildByPath(groups);
		for (FavoriteGroup group : groups.values()) {
			if (hasHiddenParent(byPath, group.getName())) {
				setPointsVisible(group, false, true);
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
		for (String path = FavoriteFolderPath.parentPath(fullPath); !Algorithms.isEmpty(path);
		     path = FavoriteFolderPath.parentPath(path)) {
			FavoriteGroup parent = byPath.get(path);
			if (parent != null && !parent.isVisible()) {
				return true;
			}
		}
		return false;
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

	private static boolean setPointsVisible(@NonNull FavoriteGroup group, boolean takeGroupFlag,
	                                        boolean hiddenByParent) {
		boolean changed = false;
		for (FavouritePoint point : group.getPoints()) {
			boolean wasVisible = point.isVisible();
			if (takeGroupFlag) {
				point.setVisible(group.isVisible());
			}
			point.setHiddenByParentFolder(hiddenByParent);
			changed |= wasVisible != point.isVisible();
		}
		return changed;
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
