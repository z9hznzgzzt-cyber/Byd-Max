package com.bydmax.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.view.accessibility.AccessibilityEvent;

public final class DockAccessibilityService extends AccessibilityService {
    private static DockAccessibilityService connected;
    private boolean priorityWindow;

    static DockAccessibilityService current() { return connected; }
    boolean priorityWindow() { return priorityWindow; }

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) info = new AccessibilityServiceInfo();
        info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
        info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC;
        info.notificationTimeout = 0;
        setServiceInfo(info);
        connected = this;
        DockOverlayService.connectionChanged();
    }

    static boolean navigate(int action) {
        return connected != null && connected.performGlobalAction(action);
    }

    private void disconnect() {
        if (connected != this) return;
        connected = null;
        DockOverlayService.connectionChanged();
    }

    @Override public boolean onUnbind(android.content.Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || connected != this ||
                event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                || event.getPackageName() == null) return;
        String pkg = event.getPackageName().toString();
        String screen = String.valueOf(event.getClassName());
        if (pkg.equals(getPackageName()) && !screen.equals(MainActivity.class.getName())) return;
        if (pkg.equals("android") || pkg.equals("com.android.systemui")
                || screen.startsWith("android.widget.") || screen.startsWith("android.view.")) return;
        boolean priority = DockVisibility.priority(pkg, screen);
        if (priorityWindow != priority) {
            priorityWindow = priority;
            DockOverlayService.priorityChanged(priority);
        }
    }

    @Override public void onInterrupt() {}
}
