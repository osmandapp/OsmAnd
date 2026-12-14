package net.osmand.plus.plugins.accessibility;

import android.app.Activity;
import android.os.Build;
import android.os.Bundle;
import android.util.SparseArray;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.accessibility.AccessibilityEvent;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.ListAdapter;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.AccessibilityDelegateCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.viewpager.widget.ViewPager.OnPageChangeListener;

import net.osmand.plus.OsmandApplication;

public class AccessibilityAssistant extends AccessibilityDelegateCompat implements OnPageChangeListener {

    private final Activity hostActivity;
    private final OsmandApplication app;

    private volatile boolean discourageUiUpdates;
    private volatile boolean eventsLocked;
    private volatile View focusedView;

    private final SparseArray<View> monitoredPages;
    private View visiblePage;
    private int visiblePageId;

    public AccessibilityAssistant(Activity activity) {
        hostActivity = activity;
        app = (OsmandApplication)(activity.getApplication());
        discourageUiUpdates = false;
        eventsLocked = false;
        focusedView = null;
        monitoredPages = new SparseArray<>();
        visiblePage = null;
        visiblePageId = 0;
    }

    public boolean isUiUpdateDiscouraged() {
        return discourageUiUpdates && app.accessibilityEnabled();
    }

    public View getFocusedView() {
        return focusedView;
    }

    public void lockEvents() {
        eventsLocked = true;
    }

    public void unlockEvents() {
        if (!hostActivity.getWindow().getDecorView().post(() -> eventsLocked = false))
            eventsLocked = false;
    }

    public void forgetFocus() {
        focusedView = null;
    }

    public void registerPage(View page, int id) {
        monitoredPages.put(id, page);
        if (id == visiblePageId)
            visiblePage = page;
        ViewCompat.setAccessibilityDelegate(page, this);
    }


    @Override
    public boolean onRequestSendAccessibilityEvent(ViewGroup host, View child, AccessibilityEvent event) {
        return ((monitoredPages.indexOfValue(host) < 0) || (host == visiblePage)) && super.onRequestSendAccessibilityEvent(host, child, event);
    }

    @Override
    public void sendAccessibilityEvent(View host, int eventType) {
        boolean passed = !eventsLocked;
        if (passed)
            super.sendAccessibilityEvent(host, eventType);
        notifyEvent(host, eventType, passed);
    }

    @Override
    public void sendAccessibilityEventUnchecked(View host, AccessibilityEvent event) {
        boolean passed = !eventsLocked;
        int eventType = event.getEventType();
        if (passed)
            super.sendAccessibilityEventUnchecked(host, event);
        notifyEvent(host, eventType, passed);
    }


    // AbsListView gives its items the click action that screen readers use to activate
    // them, but only through its own delegate, which it installs only on items without
    // one. List items that get this delegate instead would lose that action, so it is
    // provided here.
    @Override
    public void onInitializeAccessibilityNodeInfo(@NonNull View host, @NonNull AccessibilityNodeInfoCompat info) {
        super.onInitializeAccessibilityNodeInfo(host, info);
        AbsListView listView = getParentListView(host);
        if (listView != null && isListItemActionable(listView, host) && isListItemClickable(host)) {
            info.addAction(AccessibilityActionCompat.ACTION_CLICK);
            info.setClickable(true);
        }
    }

    @Override
    public boolean performAccessibilityAction(@NonNull View host, int action, @Nullable Bundle args) {
        if (super.performAccessibilityAction(host, action, args)) {
            return true;
        }
        AbsListView listView = getParentListView(host);
        if (action == AccessibilityNodeInfoCompat.ACTION_CLICK && listView != null
                && isListItemActionable(listView, host)) {
            int position = listView.getPositionForView(host);
            return listView.performItemClick(host, position, listView.getItemIdAtPosition(position));
        }
        return false;
    }

    @Nullable
    private static AbsListView getParentListView(@NonNull View host) {
        ViewParent parent = host.getParent();
        return parent instanceof AbsListView ? (AbsListView) parent : null;
    }

    private static boolean isListItemActionable(@NonNull AbsListView listView, @NonNull View item) {
        int position = listView.getPositionForView(item);
        ListAdapter adapter = listView.getAdapter();
        return listView.isEnabled() && adapter != null && position != AdapterView.INVALID_POSITION
                && position < adapter.getCount() && adapter.isEnabled(position);
    }

    // Same rule as AbsListView: an item holding its own focusable controls is not clickable as a whole.
    private static boolean isListItemClickable(@NonNull View item) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ? !item.hasExplicitFocusable() : !item.hasFocusable();
    }

    @Override
    public void onPageScrolled(int position, float positionOffset, int positionOffsetPixels) {
    }

    @Override
    public void onPageSelected(int position) {
        visiblePageId = position;
        visiblePage = monitoredPages.get(position);
    }

    @Override
    public void onPageScrollStateChanged(int state) {
    }


    private void processFocusChange(View view, boolean isFocused, boolean eventPassed) {
        if (view.isClickable() && (view instanceof ImageView || view instanceof Button)) {
            discourageUiUpdates = isFocused;
        } else {
            focusedView = isFocused ? view : null;
        }
    }

    private void notifyEvent(View view, int eventType, boolean passed) {
	    switch (eventType) {
		    case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED:
			    processFocusChange(view, true, passed);
			    break;
		    case AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED:
			    processFocusChange(view, false, passed);
			    break;
		    default:
			    break;
	    }
    }

}
