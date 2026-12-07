package net.osmand.plus.settings.backend.backup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.IProgress;
import net.osmand.plus.settings.backend.backup.items.SettingsItem;
import net.osmand.plus.settings.backend.preferences.SettingsTransferMode;

import java.io.IOException;
import java.io.OutputStream;

public abstract class SettingsItemWriter<T extends SettingsItem> {

	private final T item;
	private SettingsTransferMode transferMode = SettingsTransferMode.SYNC;

	public SettingsItemWriter(T item) {
		this.item = item;
	}

	public T getItem() {
		return item;
	}

	@NonNull
	public SettingsTransferMode getTransferMode() {
		return transferMode;
	}

	public void setTransferMode(@NonNull SettingsTransferMode transferMode) {
		this.transferMode = transferMode;
	}

	public abstract void writeToStream(@NonNull OutputStream outputStream, @Nullable IProgress progress) throws IOException;
}
