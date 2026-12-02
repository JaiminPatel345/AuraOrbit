package dev.jaimin.auraorbit;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.preference.PreferenceManager;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LauncherStateService extends AccessibilityService {
    private static final String TAG = "LauncherStateService";

    private SharedPreferences prefs;
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;
    private volatile boolean permanentSphereEnabled = false;

    private static final Pattern PAGE_PATTERN = Pattern.compile(
            "(?i)(?:page\\s+(\\d+)\\s+of\\s+(\\d+)|home\\s*screen\\s+(\\d+)\\s+of\\s+(\\d+))");

    public static final class LauncherState {
        public static volatile boolean serviceConnected = false;
        public static volatile long updatedNanos = 0;
        public static volatile int page = 0;
        public static volatile int pageCount = 0;
        public static volatile boolean drawerOpen = false;
        public static volatile boolean systemUiVisible = false;
    }

    public static void updateOverlayState(boolean interactive, int size) {}

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        permanentSphereEnabled = prefs.getBoolean(SphereMath.PREF_PERMANENT_SPHERE_ENABLED, false);
        prefListener = (sharedPreferences, key) -> {
            if (SphereMath.PREF_PERMANENT_SPHERE_ENABLED.equals(key)) {
                permanentSphereEnabled = sharedPreferences.getBoolean(SphereMath.PREF_PERMANENT_SPHERE_ENABLED, false);
                if (!permanentSphereEnabled) {
                    LauncherState.drawerOpen = false;
                    LauncherState.systemUiVisible = false;
                }
            }
        };
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        LauncherState.serviceConnected = true;
        LauncherState.updatedNanos = System.nanoTime();
        Log.d(TAG, "LauncherStateService connected successfully");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        if (!permanentSphereEnabled) {
            LauncherState.drawerOpen = false;
            LauncherState.systemUiVisible = false;
            return;
        }

        CharSequence packageNameSeq = event.getPackageName();
        CharSequence classNameSeq = event.getClassName();
        String packageName = packageNameSeq != null ? packageNameSeq.toString() : "";
        String className = classNameSeq != null ? classNameSeq.toString() : "";

        boolean isRecentsOrDrawer = false;
        boolean isExternalApp = false;

        String lowerPkg = packageName.toLowerCase();
        String lowerCls = className.toLowerCase();

        if (lowerCls.contains("recents") || lowerCls.contains("overview")
                || lowerCls.contains("allapps") || lowerCls.contains("appspicker")
                || lowerPkg.contains("systemui") || lowerCls.contains("taskswitcher")) {
            isRecentsOrDrawer = true;
        }

        if (!packageName.isEmpty() && !lowerPkg.contains("launcher") && !lowerPkg.contains("home")
                && !lowerPkg.contains("auraorbit") && !lowerPkg.contains("systemui")) {
            isExternalApp = true;
        }

        LauncherState.systemUiVisible = isExternalApp;
        if (isRecentsOrDrawer) {
            LauncherState.drawerOpen = true;
        }
        LauncherState.updatedNanos = System.nanoTime();

        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null) {
            try {
                boolean foundDrawerInTree = scanNodeTree(root);
                if (foundDrawerInTree) {
                    LauncherState.drawerOpen = true;
                } else if (!isRecentsOrDrawer) {
                    LauncherState.drawerOpen = false;
                }
            } catch (Exception e) {
                // Ignore transient node traversal exceptions
            } finally {
                root.recycle();
            }
        }
    }

    private boolean scanNodeTree(AccessibilityNodeInfo node) {
        if (node == null) return false;
        boolean drawerFound = false;

        String viewId = node.getViewIdResourceName();
        if (viewId != null) {
            String lowerId = viewId.toLowerCase();
            if (lowerId.contains("apps_grid") || lowerId.contains("apps_picker")
                    || lowerId.contains("apps_page_indicator") || lowerId.contains("search_box")
                    || lowerId.contains("apps_content") || lowerId.contains("all_apps")) {
                drawerFound = true;
            }
        }

        CharSequence descSeq = node.getContentDescription();
        if (descSeq != null) {
            String desc = descSeq.toString();
            Matcher m = PAGE_PATTERN.matcher(desc);
            if (m.find()) {
                String pageGroup = m.group(1) != null ? m.group(1) : m.group(3);
                String countGroup = m.group(2) != null ? m.group(2) : m.group(4);
                try {
                    int p = Integer.parseInt(pageGroup);
                    int c = Integer.parseInt(countGroup);
                    if (p >= 1) {
                        LauncherState.page = p;
                        LauncherState.pageCount = c;
                        LauncherState.updatedNanos = System.nanoTime();
                    }
                } catch (NumberFormatException ignored) {}
            }
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                if (scanNodeTree(child)) {
                    drawerFound = true;
                }
                child.recycle();
            }
        }
        return drawerFound;
    }

    @Override
    public void onInterrupt() {
        unregisterPrefListener();
        LauncherState.serviceConnected = false;
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        unregisterPrefListener();
        LauncherState.serviceConnected = false;
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        unregisterPrefListener();
        super.onDestroy();
    }

    private void unregisterPrefListener() {
        if (prefs != null && prefListener != null) {
            prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
            prefListener = null;
        }
    }
}
