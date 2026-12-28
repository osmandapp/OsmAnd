package net.osmand.plus.views.controls;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.ViewParent;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import net.osmand.plus.utils.AndroidUtils;

/**
 * A draggable thumb of a fixed size on the end edge of a long vertical list. It appears while the list
 * scrolls and hides soon after. The fast scroller of RecyclerView is not used: its thumb shrinks with
 * the list and is less than a pixel high on a list of thousands of rows.
 */
public class FastScrollThumb extends RecyclerView.ItemDecoration implements RecyclerView.OnItemTouchListener {

	private static final int MIN_SCREENS = 4;
	private static final long HIDE_DELAY_MS = 1500;

	private final RecyclerView recyclerView;
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF thumbRect = new RectF();
	private final Runnable hideRunnable = this::hide;
	private final int thumbWidth;
	private final int thumbHeight;
	private final int margin;
	private final int touchWidth;

	private boolean visible;
	private boolean dragging;
	private float dragOffset;

	public FastScrollThumb(@NonNull RecyclerView recyclerView, @ColorInt int color) {
		this.recyclerView = recyclerView;
		this.thumbWidth = AndroidUtils.dpToPx(recyclerView.getContext(), 6);
		this.thumbHeight = AndroidUtils.dpToPx(recyclerView.getContext(), 48);
		this.margin = AndroidUtils.dpToPx(recyclerView.getContext(), 4);
		this.touchWidth = AndroidUtils.dpToPx(recyclerView.getContext(), 32);
		paint.setColor(color);
		recyclerView.addItemDecoration(this);
		recyclerView.addOnItemTouchListener(this);
		recyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
				if (dy != 0 && isNeeded()) {
					show();
				}
			}
		});
	}

	public boolean isAttachedTo(@NonNull RecyclerView recyclerView) {
		return this.recyclerView == recyclerView;
	}

	private boolean isNeeded() {
		return recyclerView.computeVerticalScrollRange() > recyclerView.getHeight() * MIN_SCREENS;
	}

	private void show() {
		visible = true;
		recyclerView.removeCallbacks(hideRunnable);
		if (!dragging) {
			recyclerView.postDelayed(hideRunnable, HIDE_DELAY_MS);
		}
		recyclerView.invalidate();
	}

	private void hide() {
		if (!dragging) {
			visible = false;
			recyclerView.invalidate();
		}
	}

	private int getTrackLength() {
		return recyclerView.getHeight() - thumbHeight - 2 * margin;
	}

	private void updateThumbRect() {
		int scrollable = recyclerView.computeVerticalScrollRange() - recyclerView.computeVerticalScrollExtent();
		float fraction = scrollable > 0 ? (float) recyclerView.computeVerticalScrollOffset() / scrollable : 0;
		float top = margin + getTrackLength() * Math.max(0, Math.min(1, fraction));
		boolean rtl = recyclerView.getLayoutDirection() == RecyclerView.LAYOUT_DIRECTION_RTL;
		float left = rtl ? margin : recyclerView.getWidth() - margin - thumbWidth;
		thumbRect.set(left, top, left + thumbWidth, top + thumbHeight);
	}

	private boolean isOnThumb(float x, float y) {
		boolean rtl = recyclerView.getLayoutDirection() == RecyclerView.LAYOUT_DIRECTION_RTL;
		boolean onEdge = rtl ? x <= touchWidth : x >= recyclerView.getWidth() - touchWidth;
		return onEdge && y >= thumbRect.top - margin && y <= thumbRect.bottom + margin;
	}

	@Override
	public void onDrawOver(@NonNull Canvas canvas, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
		if (visible && isNeeded()) {
			updateThumbRect();
			canvas.drawRoundRect(thumbRect, thumbWidth / 2f, thumbWidth / 2f, paint);
		}
	}

	@Override
	public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
		if (e.getActionMasked() == MotionEvent.ACTION_DOWN && visible && isNeeded()) {
			updateThumbRect();
			if (isOnThumb(e.getX(), e.getY())) {
				dragging = true;
				dragOffset = e.getY() - thumbRect.top;
				recyclerView.removeCallbacks(hideRunnable);
				ViewParent parent = rv.getParent();
				if (parent != null) {
					parent.requestDisallowInterceptTouchEvent(true);
				}
				return true;
			}
		}
		return false;
	}

	@Override
	public void onTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
		switch (e.getActionMasked()) {
			case MotionEvent.ACTION_MOVE:
				scrollTo(e.getY() - dragOffset);
				break;
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL:
				dragging = false;
				show();
				break;
		}
	}

	private void scrollTo(float thumbTop) {
		RecyclerView.Adapter<?> adapter = recyclerView.getAdapter();
		if (adapter != null && recyclerView.getLayoutManager() instanceof LinearLayoutManager manager) {
			int track = getTrackLength();
			float fraction = track > 0 ? Math.max(0, Math.min(1, (thumbTop - margin) / track)) : 0;
			// the rows have the same height, so the share of the track is the share of the rows
			int count = adapter.getItemCount();
			int visibleRows = Math.max(1, manager.findLastVisibleItemPosition() - manager.findFirstVisibleItemPosition());
			int position = Math.round(fraction * Math.max(0, count - visibleRows));
			manager.scrollToPositionWithOffset(position, 0);
			recyclerView.invalidate();
		}
	}

	@Override
	public void onRequestDisallowInterceptTouchEvent(boolean disallowIntercept) {
	}
}
