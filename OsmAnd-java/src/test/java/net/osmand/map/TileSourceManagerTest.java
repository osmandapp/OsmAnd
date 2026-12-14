package net.osmand.map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import net.osmand.map.TileSourceManager.TileSourceTemplate;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

public class TileSourceManagerTest {

	@Rule
	public TemporaryFolder tmp = new TemporaryFolder();

	// A folder without .metainfo gets the extension of the first tile found below it. Layers ask for the template
	// on every update on the main thread, so the tree is walked only again when the folder itself changes.
	@Test
	public void folderWithoutMetaInfoIsWalkedAgainOnlyWhenItChanges() throws IOException {
		File dir = tmp.newFolder("Copied tiles");
		File pngTile = createTile(dir, "12/2400/1300.png.tile");
		long folderTime = dir.lastModified();
		assertEquals(".png", getTileFormat(dir));

		// a tile deep below the folder is replaced: the folder itself stays the same, a new walk would find .jpg
		assertTrue(pngTile.delete());
		createTile(dir, "12/2400/1301.jpg.tile");
		assertTrue(dir.setLastModified(folderTime));
		assertEquals(".png", getTileFormat(dir));

		// the folder changes (e.g. it was replaced by another copy): it is walked again
		assertTrue(dir.setLastModified(folderTime + 10_000));
		assertEquals(".jpg", getTileFormat(dir));
	}

	// without a tile having an extension the whole tree is walked: this result is the one that must be kept
	@Test
	public void folderWithoutTilesIsWalkedAgainOnlyWhenItChanges() throws IOException {
		File dir = tmp.newFolder("Other files");
		createTile(dir, "12/2400/1300.png");
		long folderTime = dir.lastModified();
		assertEquals(".jpg", getTileFormat(dir));

		createTile(dir, "12/2400/1300.png.tile");
		assertTrue(dir.setLastModified(folderTime));
		assertEquals(".jpg", getTileFormat(dir));

		assertTrue(dir.setLastModified(folderTime + 10_000));
		assertEquals(".png", getTileFormat(dir));
	}

	private static String getTileFormat(File dir) {
		TileSourceTemplate template = TileSourceManager.createTileSourceTemplate(dir);
		return template.getTileFormat();
	}

	private static File createTile(File dir, String path) throws IOException {
		File file = new File(dir, path);
		assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
		assertTrue(file.createNewFile());
		return file;
	}
}
