package net.osmand.plus.settings.preferences;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceViewHolder;

import androidx.preference.SwitchPreferenceCompat;

import net.osmand.plus.R;
import net.osmand.plus.helpers.AndroidUiHelper;
import net.osmand.util.Algorithms;

public class SwitchPreferenceEx extends SwitchPreferenceCompat {

	private static final int SHORT_DESCRIPTION_LENGTH = 120;

	private String description;

	public SwitchPreferenceEx(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
		super(context, attrs, defStyleAttr, defStyleRes);
	}

	public SwitchPreferenceEx(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	public SwitchPreferenceEx(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	public SwitchPreferenceEx(Context context) {
		super(context);
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public void setDescription(int titleResId) {
		setDescription(getContext().getString(titleResId));
	}

	public boolean hasLongDescription() {
		return description != null && description.length() > SHORT_DESCRIPTION_LENGTH;
	}

	public void toggle() {
		super.onClick();
	}

	@Override
	public void onBindViewHolder(@NonNull PreferenceViewHolder holder) {
		super.onBindViewHolder(holder);
		boolean longDescription = hasLongDescription();
		TextView summary = (TextView) holder.findViewById(android.R.id.summary);
		if (summary != null && !longDescription && !Algorithms.isEmpty(description)) {
			summary.setText(description);
			summary.setVisibility(View.VISIBLE);
		}
		AndroidUiHelper.setVisibility(longDescription, holder.findViewById(R.id.info_icon));
	}

	@Override
	protected void onClick() {
		if (getFragment() == null && getIntent() == null) {
			getPreferenceManager().showDialog(this);
		}
	}
}