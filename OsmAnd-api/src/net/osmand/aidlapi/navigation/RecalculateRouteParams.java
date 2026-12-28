package net.osmand.aidlapi.navigation;

import android.os.Bundle;
import android.os.Parcel;

import net.osmand.aidlapi.AidlParams;

public class RecalculateRouteParams extends AidlParams {

	private boolean silent;

	/**
	 * @param silent true to skip the voice prompt about the recalculated route
	 */
	public RecalculateRouteParams(boolean silent) {
		this.silent = silent;
	}

	public RecalculateRouteParams(Parcel in) {
		readFromParcel(in);
	}

	public static final Creator<RecalculateRouteParams> CREATOR = new Creator<RecalculateRouteParams>() {
		@Override
		public RecalculateRouteParams createFromParcel(Parcel in) {
			return new RecalculateRouteParams(in);
		}

		@Override
		public RecalculateRouteParams[] newArray(int size) {
			return new RecalculateRouteParams[size];
		}
	};

	public boolean isSilent() {
		return silent;
	}

	@Override
	public void writeToBundle(Bundle bundle) {
		bundle.putBoolean("silent", silent);
	}

	@Override
	protected void readFromBundle(Bundle bundle) {
		silent = bundle.getBoolean("silent");
	}
}
