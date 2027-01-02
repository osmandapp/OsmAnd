package net.osmand.plus.download.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public class RegionCardLayout extends LinearLayout {

	private final int touchSlop;
	private final int[] location = new int[2];
	private final int[] mapLocation = new int[2];

	private View mapView;
	private MotionEvent downEvent;
	private boolean dragging;

	public RegionCardLayout(@NonNull Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
	}

	public void setMapView(@Nullable View mapView) {
		this.mapView = mapView;
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		if (mapView == null) {
			return super.dispatchTouchEvent(event);
		}
		MotionEvent mapEvent = toMapEvent(event);
		int action = event.getActionMasked();
		if (action == MotionEvent.ACTION_DOWN) {
			dragging = false;
			clearDownEvent();
			downEvent = MotionEvent.obtain(mapEvent);
		} else if (!dragging && action == MotionEvent.ACTION_MOVE && isDragged(mapEvent)) {
			dragging = true;
			MotionEvent cancelEvent = MotionEvent.obtain(event);
			cancelEvent.setAction(MotionEvent.ACTION_CANCEL);
			super.dispatchTouchEvent(cancelEvent);
			cancelEvent.recycle();
			mapView.dispatchTouchEvent(downEvent);
		}
		boolean handled = dragging ? mapView.dispatchTouchEvent(mapEvent) : super.dispatchTouchEvent(event);
		mapEvent.recycle();
		if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
			dragging = false;
			clearDownEvent();
		}
		return handled || downEvent != null;
	}

	@NonNull
	private MotionEvent toMapEvent(@NonNull MotionEvent event) {
		getLocationInWindow(location);
		mapView.getLocationInWindow(mapLocation);
		MotionEvent mapEvent = MotionEvent.obtain(event);
		mapEvent.offsetLocation(location[0] - mapLocation[0], location[1] - mapLocation[1]);
		return mapEvent;
	}

	private boolean isDragged(@NonNull MotionEvent mapEvent) {
		return downEvent != null && Math.hypot(mapEvent.getX() - downEvent.getX(),
				mapEvent.getY() - downEvent.getY()) > touchSlop;
	}

	private void clearDownEvent() {
		if (downEvent != null) {
			downEvent.recycle();
			downEvent = null;
		}
	}
}
