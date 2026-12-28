package com.shapsplus.kmarket.services;

import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/** the real one watches every app through this. Says which page it was told of, and which one it can read */
public class AccessService extends android.accessibilityservice.AccessibilityService {
    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        AccessibilityNodeInfo top = getRootInActiveWindow();
        android.util.Log.i("standin", "guard: told of " + e.getPackageName() + ", reads " + (top == null ? null : top.getPackageName()));
    }

    @Override
    public void onInterrupt() { }
}
