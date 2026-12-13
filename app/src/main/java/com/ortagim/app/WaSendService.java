package com.ortagim.app;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.List;

/**
 * Sadece WhatsApp'ın "Gönder" tuşuna, sen "gönder" dediğinde basar.
 * Ayarı yalnızca WhatsApp ve WhatsApp Business ekranlarını görür; başka hiçbir uygulamaya bakmaz.
 */
public class WaSendService extends AccessibilityService {
    private static WaSendService inst;

    @Override protected void onServiceConnected() { inst = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) { }
    @Override public void onInterrupt() { }
    @Override public void onDestroy() { inst = null; super.onDestroy(); }

    public static boolean enabled() { return inst != null; }

    public static boolean clickSend() {
        WaSendService s = inst;
        if (s == null) return false;
        try {
            AccessibilityNodeInfo root = s.getRootInActiveWindow();
            if (root == null) return false;
            CharSequence pkg = root.getPackageName();
            if (pkg == null || !pkg.toString().startsWith("com.whatsapp")) return false;
            for (String id : new String[]{pkg + ":id/send", "com.whatsapp:id/send", "com.whatsapp.w4b:id/send"}) {
                List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByViewId(id);
                if (l != null && !l.isEmpty() && l.get(0).performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }
}
