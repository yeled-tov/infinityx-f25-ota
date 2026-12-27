package org.f25.settings;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;
import java.util.Map;

/**
 * On a phone with the shop for kosher apps: writes the number of the marketer into the page where a customer signs up, so that
 * nobody has to know it. It sees only that one app (res/xml/dealer_service.xml), touches only that one field, sends nothing,
 * and presses nothing: the customer sees the number, can change it, and signs up by themselves. A day after it wrote the
 * number it switches itself off. f25ed.sh switches it on (dealer_on).
 */
public class DealerService extends AccessibilityService {
    private static final String DONE = "dealer_done";
    private static final long DAY = 24 * 60 * 60 * 1000L;

    private String field;
    private int page = -1;                                   // the window it wrote into: once, so that another number can be typed

    /** the number that was chosen for this phone, or the one the system was built with; empty where there is none */
    static String number(Context c) {
        Map<String, String> phone = MainActivity.readKv(Conf.file(c, "edition"));
        String n = "1".equals(phone.get(EditionActivity.STORE)) ? phone.get("dealer") : MainActivity.readKv(EditionActivity.STORE_FILE).get("dealer");
        return n != null && n.matches("[0-9]{1,4}") ? n : "";
    }

    /** a new number, or a new phone: it is written again */
    static void again(Context c) {
        prefs(c).edit().remove(DONE).apply();
    }

    private static SharedPreferences prefs(Context c) {
        return c.createDeviceProtectedStorageContext().getSharedPreferences("dealer", MODE_PRIVATE);
    }

    private boolean over() {
        long done = prefs(this).getLong(DONE, 0);
        return done != 0 && Math.abs(System.currentTimeMillis() - done) > DAY;
    }

    @Override
    protected void onServiceConnected() {
        field = MainActivity.readKv(EditionActivity.STORE_FILE).get("field");
        boolean shop = "1".equals(MainActivity.readKv(Conf.file(this, "edition")).get(EditionActivity.STORE));
        if (field == null || !shop || number(this).isEmpty() || over()) disableSelf();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        AccessibilityNodeInfo top = field == null ? null : getRootInActiveWindow();
        if (top == null || top.getWindowId() == page) return;
        List<AccessibilityNodeInfo> found = top.findAccessibilityNodeInfosByViewId(field);
        if (found == null || found.isEmpty()) {
            if (over()) disableSelf();
            return;
        }
        AccessibilityNodeInfo f = found.get(0);
        String number = number(this);                        // now: the shop may have changed it since this service began
        if (number.isEmpty() || f.getText() != null && f.getText().length() > 0 && !f.isShowingHintText()) {      // nothing to write, or somebody was faster
            page = top.getWindowId();
            return;
        }
        Bundle text = new Bundle();
        text.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, number);
        if (!f.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text)) return;
        page = top.getWindowId();
        prefs(this).edit().putLong(DONE, System.currentTimeMillis()).apply();
    }

    @Override
    public void onInterrupt() {
    }
}
