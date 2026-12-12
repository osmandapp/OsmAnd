package net.osmand.plus.measurementtool.command;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import net.osmand.plus.measurementtool.MeasurementToolLayer;
import net.osmand.plus.measurementtool.command.MeasurementModeCommand.MeasurementCommandType;

import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;

public class MeasurementCommandManager {

	private final Deque<MeasurementModeCommand> undoCommands = new LinkedList<>();
	private final Deque<MeasurementModeCommand> redoCommands = new LinkedList<>();

	private int changesCounter;
	@Nullable
	private Runnable changeListener;

	public boolean hasChanges() {
		return changesCounter != 0;
	}

	public void resetChangesCounter() {
		changesCounter = 0;
	}

	public boolean canUndo() {
		return undoCommands.size() > 0;
	}

	public boolean canRedo() {
		return redoCommands.size() > 0;
	}

	public void clearCommands() {
		resetChangesCounter();
		undoCommands.clear();
		redoCommands.clear();
	}

	public void setChangeListener(@Nullable Runnable changeListener) {
		this.changeListener = changeListener;
	}

	public boolean execute(MeasurementModeCommand command) {
		if (command.execute()) {
			undoCommands.push(command);
			redoCommands.clear();
			changesCounter++;
			notifyChanged();
			return true;
		}
		return false;
	}

	public boolean update(MeasurementModeCommand command) {
		MeasurementModeCommand prevCommand = undoCommands.peek();
		boolean updated = prevCommand != null && prevCommand.update(command);
		if (updated) {
			notifyChanged();
		}
		return updated;
	}

	@Nullable
	public MeasurementCommandType undo() {
		if (canUndo()) {
			MeasurementModeCommand command = undoCommands.pop();
			redoCommands.push(command);
			command.undo();
			changesCounter--;
			notifyChanged();
			return command.getType();
		}
		return null;
	}

	@Nullable
	public MeasurementCommandType redo() {
		if (canRedo()) {
			MeasurementModeCommand command = redoCommands.pop();
			undoCommands.push(command);
			command.redo();
			changesCounter++;
			notifyChanged();
			return command.getType();
		}
		return null;
	}

	private void notifyChanged() {
		if (changeListener != null) {
			changeListener.run();
		}
	}

	public void setMeasurementLayer(MeasurementToolLayer layer) {
		for (MeasurementModeCommand command : undoCommands) {
			command.setMeasurementLayer(layer);
		}
		for (MeasurementModeCommand command : redoCommands) {
			command.setMeasurementLayer(layer);
		}
	}

	public MeasurementModeCommand getLastCommand() {
		return undoCommands.getFirst();
	}

	@NonNull
	public List<MeasurementModeCommand> getAppliedCommands() {
		return new ArrayList<>(undoCommands);
	}
}
