package net.osmand.plus.settings.backend.backup.items;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.IProgress;
import net.osmand.plus.OsmandApplication;
import net.osmand.plus.R;
import net.osmand.plus.backup.BackupUtils;
import net.osmand.plus.settings.backend.backup.SettingsContext;
import net.osmand.plus.settings.backend.backup.SettingsHelper;
import net.osmand.plus.settings.backend.backup.SettingsItemReader;
import net.osmand.plus.settings.backend.backup.SettingsItemType;
import net.osmand.plus.settings.backend.backup.SettingsItemWriter;
import net.osmand.plus.shared.SharedUtil;
import net.osmand.shared.gpx.GpxFile;
import net.osmand.shared.util.KUnicode;
import net.osmand.util.Algorithms;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.*;
import java.util.ArrayList;
import java.util.List;

public abstract class SettingsItem {

	protected OsmandApplication app;

	protected String pluginId;
	protected String fileName;
	protected long lastModifiedTime;
	private boolean fromJson;

	protected boolean shouldReplace;

	protected List<String> warnings;

	public SettingsItem(@NonNull OsmandApplication app) {
		this.app = app;
		init();
	}

	public SettingsItem(@NonNull OsmandApplication app, @Nullable SettingsItem baseItem) {
		this.app = app;
		if (baseItem != null) {
			this.pluginId = baseItem.pluginId;
			this.fileName = baseItem.fileName;
		}
		init();
	}

	public SettingsItem(@NonNull OsmandApplication app, @NonNull JSONObject json) throws JSONException {
		this.app = app;
		this.fromJson = true;
		init();
		readFromJson(json);
	}

	protected void init() {
		warnings = new ArrayList<>();
	}

	public List<String> getWarnings() {
		return warnings;
	}

	@NonNull
	public abstract SettingsItemType getType();

	@NonNull
	public abstract String getName();

	@NonNull
	public abstract String getPublicName(@NonNull Context ctx);

	@NonNull
	public String getDefaultFileName() {
		return getName() + getDefaultFileExtension();
	}

	@NonNull
	public String getDefaultFileExtension() {
		return ".json";
	}

	public String getPluginId() {
		return pluginId;
	}

	@Nullable
	public String getFileName() {
		return fileName;
	}

	public long getLastModifiedTime() {
		if (fromJson) {
			return lastModifiedTime;
		} else if (lastModifiedTime == 0) {
			lastModifiedTime = getLocalModifiedTime();
		}
		return lastModifiedTime;
	}

	public void setLastModifiedTime(long lastModified) {
		this.lastModifiedTime = lastModified;
	}

	public abstract long getLocalModifiedTime();

	public abstract void setLocalModifiedTime(long lastModifiedTime);

	public abstract long getEstimatedSize();

	public long getInfoModifiedTime() {
		return 0;
	}

	public boolean applyFileName(@NonNull String fileName) {
		// Case: this.fileName could be a folder so all remote files will be collected for it ?
		// + Subfolder check correct
		// - Where is type prefix ? filename same for different types
		fileName = KUnicode.INSTANCE.normalizeNFC(BackupUtils.removeLeadingSlash(fileName));
		String name = BackupUtils.removeLeadingSlash(getFileName());
		if (name == null) {
			return false;
		}
		name = KUnicode.INSTANCE.normalizeNFC(name);
		return name.endsWith(fileName)
				|| (fileName.length() > name.length() && fileName.startsWith(name)
				&& fileName.charAt(name.length()) == File.separatorChar);
	}

	public boolean shouldReadOnCollecting() {
		return false;
	}

	public boolean isShouldReplace() {
		return shouldReplace;
	}

	public void setShouldReplace(boolean shouldReplace) {
		this.shouldReplace = shouldReplace;
	}

	@Nullable
	public static SettingsItemType parseItemType(@NonNull JSONObject json) throws IllegalArgumentException, JSONException {
		String typeName = json.has("type") ? json.getString("type") : null;
		return typeName == null ? null : SettingsItemType.fromName(typeName);
	}

	public boolean exists() {
		return false;
	}

	public void apply() {
		// non implemented
	}

	/**
	 * Whether apply() produced the local state this item represents. Backup import must not record
	 * a download as complete when it did not: the item has no local file, and the next sync would
	 * read that as a local deletion and remove it from the Cloud.
	 */
	public boolean isAppliedLocally() {
		return true;
	}

	public void delete() {
		// non implemented
	}

	public void applyAdditionalParams(@Nullable SettingsItemReader<? extends SettingsItem> reader) {
		// non implemented
	}

	void readFromJson(@NonNull JSONObject json) throws JSONException {
		pluginId = json.has("pluginId") ? json.getString("pluginId") : null;
		if (json.has("name")) {
			fileName = json.getString("name") + getDefaultFileExtension();
		}
		if (json.has("file")) {
			fileName = json.getString("file");
		}
		readItemsFromJson(json);
	}

	void writeToJson(@NonNull JSONObject json) throws JSONException {
		json.put("type", getType().name());
		String pluginId = getPluginId();
		if (!Algorithms.isEmpty(pluginId)) {
			json.put("pluginId", pluginId);
		}
		String fileName = getFileNameForJson();
		if (fileName != null) {
			json.put("file", fileName);
		}
	}

	@Nullable
	protected String getFileNameForJson() {
		String fileName = getFileName();
		return Algorithms.isEmpty(fileName) ? getDefaultFileName() : fileName;
	}

	public String toJson() throws JSONException {
		JSONObject json = new JSONObject();
		writeToJson(json);
		return json.toString();
	}

	public JSONObject toJsonObj() throws JSONException {
		JSONObject json = new JSONObject();
		writeToJson(json);
		return json;
	}

	void readItemsFromJson(@NonNull JSONObject json) throws IllegalArgumentException {
		// override
	}

	@NonNull
	JSONObject writeItemsToJson(@NonNull JSONObject json) {
		// override
		return json;
	}

	@Nullable
	public abstract SettingsItemReader<? extends SettingsItem> getReader(@NonNull SettingsContext settingsContext);

	@Nullable
	public abstract SettingsItemWriter<? extends SettingsItem> getWriter(@NonNull SettingsContext settingsContext);

	@NonNull
	protected SettingsItemReader<? extends SettingsItem> getJsonReader(boolean allowEmptyJson) {
		return new SettingsItemReader<>(this) {
			@Override
			public File readFromStream(@NonNull InputStream inputStream, @Nullable File inputFile,
					@Nullable String entryName) throws IOException, IllegalArgumentException {
				StringBuilder buf = new StringBuilder();
				try {
					BufferedReader in = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));
					String str;
					while ((str = in.readLine()) != null) {
						buf.append(str);
					}
				} catch (IOException e) {
					throw new IOException("Cannot read json body", e);
				}
				String json = buf.toString();
				if (json.isEmpty()) {
					if (allowEmptyJson) {
						return null;
					} else {
						throw new IllegalArgumentException("Json body is empty");
					}
				}
				try {
					readItemsFromJson(new JSONObject(json));
				} catch (JSONException e) {
					throw new IllegalArgumentException("Json parsing error", e);
				}
				return null;
			}
		};
	}

	@NonNull
	protected SettingsItemWriter<? extends SettingsItem> getJsonWriter() {
		return new SettingsItemWriter<>(this) {
			@Override
			public void writeToStream(@NonNull OutputStream outputStream, @Nullable IProgress progress) throws IOException {
				JSONObject json = writeItemsToJson(new JSONObject());
				try {
					SettingsHelper.writeJson(json, outputStream, progress);
				} catch (JSONException e) {
					warnings.add(app.getString(R.string.settings_item_write_error, String.valueOf(getType())));
					SettingsHelper.LOG.error("Failed to write json to stream", e);
				}
			}
		};
	}

	@NonNull
	protected SettingsItemWriter<? extends SettingsItem> getGpxWriter(@NonNull GpxFile gpxFile) {
		return new SettingsItemWriter<SettingsItem>(this) {
			@Override
			public void writeToStream(@NonNull OutputStream outputStream, @Nullable IProgress progress) throws IOException {
				Exception error = SharedUtil.writeGpx(outputStream, gpxFile, SharedUtil.kIProgress(progress));
				if (error != null) {
					warnings.add(app.getString(R.string.settings_item_write_error, String.valueOf(getType())));
					SettingsHelper.LOG.error("Failed write to gpx file", error);
				}
			}
		};
	}

	@Override
	public int hashCode() {
		return (getType().name() + getName()).hashCode();
	}

	@Override
	public boolean equals(Object other) {
		if (other == this) {
			return true;
		}
		if (!(other instanceof SettingsItem)) {
			return false;
		}

		SettingsItem item = (SettingsItem) other;
		return item.getType() == getType()
				&& item.getName().equals(getName())
				&& Algorithms.stringsEqual(item.getFileName(), getFileName());
	}

	@NonNull
	@Override
	public String toString() {
		return "SettingsItem { " + getType().name() + ", " + getName() + ", " + getFileName() + " }";
	}
}
