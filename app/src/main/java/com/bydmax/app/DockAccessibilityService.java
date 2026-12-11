package com.bydmax.app;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

public final class DockAccessibilityService extends AccessibilityService {
    private static DockAccessibilityService connected;

    @Override
    protected void onServiceConnected() {
        connected = this;
    }

    static boolean navigate(int action) {
        return connected != null && connected.performGlobalAction(action);
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        if (connected == this) connected = null;
        return super.onUnbind(intent);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() {}
}
