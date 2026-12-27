package net.osmand.plus.resources;

import static net.osmand.map.TileSourceManager.MAPILLARY_VECTOR_TILE_EXT;

import android.graphics.BitmapFactory;

import androidx.annotation.NonNull;

import net.osmand.PlatformUtil;
import net.osmand.map.ITileSource;
import net.osmand.map.MapTileDownloader.DownloadRequest;
import net.osmand.util.Algorithms;

import org.apache.commons.logging.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;

public class TileLoadDownloadRequest extends DownloadRequest {

	private static final Log log = PlatformUtil.getLog(TileLoadDownloadRequest.class);
	private static final String NOT_AN_IMAGE = "Tile is not an image";

	public final File dirWithTiles;
	public final ITileSource tileSource;

	public final long timestamp;
	// bytes stored for this tile, a SQLite source keeps no file at fileToSave
	public volatile long savedBytes;

	public TileLoadDownloadRequest(File dirWithTiles, String url, File fileToSave, String tileId,
			ITileSource source, int tileX, int tileY, int zoom, long timestamp) {
		super(url, fileToSave, tileId, tileX, tileY, zoom);
		this.dirWithTiles = dirWithTiles;
		this.tileSource = source;
		this.timestamp = timestamp;
	}

	public TileLoadDownloadRequest(File dirWithTiles, String url, File fileToSave, String tileId,
			ITileSource source, int tileX,
			int tileY, int zoom, long timestamp, String referer, String userAgent) {
		this(dirWithTiles, url, fileToSave, tileId, source, tileX, tileY, zoom, timestamp);
		this.referer = referer;
		this.userAgent = userAgent;
	}

	public void saveTile(InputStream inputStream) throws IOException {
		if (tileSource instanceof SQLiteTileSource) {
			ByteArrayOutputStream stream = null;
			try {
				stream = new ByteArrayOutputStream(inputStream.available());
				Algorithms.streamCopy(inputStream, stream);
				stream.flush();

				byte[] tile = stream.toByteArray();
				if (!isValidTile(tileSource, tile)) {
					throw new IOException(NOT_AN_IMAGE);
				}
				try {
					((SQLiteTileSource) tileSource).insertImage(xTile, yTile, zoom, tile);
					savedBytes = tile.length;
				} catch (IOException e) {
					log.warn("Tile x=" + xTile + " y=" + yTile + " z=" + zoom + " couldn't be read", e);
				}
			} finally {
				Algorithms.closeStream(inputStream);
				Algorithms.closeStream(stream);
			}
		} else {
			try {
				super.saveTile(inputStream);
				if (!isValidTile(tileSource, fileToSave)) {
					throw new IOException(NOT_AN_IMAGE);
				}
				savedBytes = fileToSave.length();
			} catch (IOException e) {
				fileToSave.delete();
				throw e;
			}
		}
	}

	// An empty answer (HTTP 204) means that the source has no tile there, any other raster tile must be an image
	static boolean isValidTile(@NonNull ITileSource tileSource, @NonNull byte[] tile) {
		return tile.length == 0 || !isRasterTile(tileSource) || isImage(tile);
	}

	private static boolean isValidTile(@NonNull ITileSource tileSource, @NonNull File file) {
		return file.length() == 0 || !isRasterTile(tileSource) || isImage(file);
	}

	private static boolean isRasterTile(@NonNull ITileSource tileSource) {
		return !MAPILLARY_VECTOR_TILE_EXT.equals(tileSource.getTileFormat());
	}

	private static boolean isImage(@NonNull byte[] tile) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeByteArray(tile, 0, tile.length, options);
		return options.outWidth > 0 && options.outHeight > 0;
	}

	private static boolean isImage(@NonNull File file) {
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(file.getAbsolutePath(), options);
		return options.outWidth > 0 && options.outHeight > 0;
	}
}
