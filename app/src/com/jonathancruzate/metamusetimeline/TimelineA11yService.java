package com.jonathancruzate.metamusetimeline;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * TimelineA11yService — the export driver.
 *
 * Timeline data cannot be read by any app (it lives in Google
 * Play services' private storage, no API exists), so the export
 * is driven through the phone's own UI exactly as a person would:
 * open Timeline, tap Export Timeline data, Continue, Save in the
 * system file picker, then confirm the file landed in the granted
 * folder.
 *
 * Fail-closed discipline: the driver taps ONLY nodes whose text
 * or content-description matches the current step's candidate
 * list. Any step that cannot find its node within its deadline
 * aborts with a typed error naming the step and a sample of the
 * visible UI labels (labels only, never values or coordinates),
 * so a Google UI change surfaces as a diagnosable failure, never
 * as a blind tap somewhere unknown.
 */
public class TimelineA11yService extends AccessibilityService {

    public interface Callback {
        void onResult(boolean ok, String out, String error);
    }

    private static volatile TimelineA11yService instance;
    private static volatile boolean running = false;

    @Override
    protected void onServiceConnected() {
        instance = this;
        TimelineLog.log(this, "A11Y", "service connected");
    }

    @Override
    public void onDestroy() {
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override
    public void onInterrupt() {}

    static boolean isConnected() {
        return instance != null;
    }

    /** Start one export run. Returns false if one is already in flight. */
    static boolean requestExport(Callback cb) {
        TimelineA11yService svc = instance;
        if (svc == null) {
            cb.onResult(false, "", "accessibility_not_connected: enable the Muse "
                    + "Timeline export driver in Settings > Accessibility first");
            return true;
        }
        synchronized (TimelineA11yService.class) {
            if (running) return false;
            running = true;
        }
        new Thread(() -> {
            try {
                svc.runExport(cb);
            } catch (Exception e) {
                cb.onResult(false, "", "automation_error: "
                        + e.getClass().getSimpleName() + ": " + e.getMessage());
            } finally {
                synchronized (TimelineA11yService.class) {
                    running = false;
                }
            }
        }, "timeline-export").start();
        return true;
    }

    // ---------- automation ----------

    private void runExport(Callback cb) {
        long exportStart = System.currentTimeMillis();
        FileProbe.Found before = FileProbe.findLatest(this);
        long beforeModified = before == null ? 0 : before.lastModified;
        String beforeName = before == null ? null : before.name;

        if (!launchTimeline()) {
            cb.onResult(false, "", "launch_failed: no Timeline entry point opened; "
                    + "visible: " + sampleVisible());
            return;
        }
        TimelineLog.log(this, "A11Y", "timeline launched");

        // Step 1: reach "Export Timeline data", tapping at most one
        // intermediate per poll and each intermediate only once.
        Set<String> tappedIntermediates = new LinkedHashSet<>();
        String[] intermediates = {
                "More options", "Location and privacy settings",
                "Location & privacy settings", "Location services",
                "Timeline", "Settings"};
        if (!stepFindAndTap("find_export",
                new String[]{"Export Timeline data"}, intermediates,
                tappedIntermediates, 60_000)) {
            cb.onResult(false, "", "node_not_found:find_export; visible: "
                    + sampleVisible());
            return;
        }
        TimelineLog.log(this, "A11Y", "tapped Export Timeline data");

        // Step 2: the confirm sheet (Continue / Export), unless the
        // file picker is already showing.
        long deadline = SystemClock.uptimeMillis() + 25_000;
        boolean confirmed = false;
        while (SystemClock.uptimeMillis() < deadline) {
            if (findNode(new String[]{"Save"}, true) != null
                    && inFilePicker()) {
                confirmed = true;
                break;
            }
            AccessibilityNodeInfo n = findNode(new String[]{"Continue", "Export"},
                    false);
            if (n != null) {
                clickNode(n);
                confirmed = true;
                break;
            }
            sleep(500);
        }
        if (!confirmed) {
            cb.onResult(false, "", "node_not_found:confirm; visible: "
                    + sampleVisible());
            return;
        }

        // Step 3: the system file picker — tap Save.
        if (!stepFindAndTap("saf_save", new String[]{"Save"}, null, null, 30_000)) {
            cb.onResult(false, "", "node_not_found:saf_save; visible: "
                    + sampleVisible());
            return;
        }
        TimelineLog.log(this, "A11Y", "tapped Save in file picker");

        // Step 4: the file must land in the granted folder, with a
        // stable size across two polls.
        deadline = SystemClock.uptimeMillis() + 150_000;
        long lastSize = -1;
        while (SystemClock.uptimeMillis() < deadline) {
            FileProbe.Found f = FileProbe.findLatest(this);
            if (f != null && f.size > 0
                    && (f.lastModified > beforeModified
                        || !f.name.equals(beforeName)
                        || f.lastModified >= exportStart - 5_000)) {
                if (f.size == lastSize) {
                    TimelineStore.put(this, TimelineStore.K_LAST_EXPORT_AT,
                            System.currentTimeMillis());
                    TimelineStore.put(this, TimelineStore.K_LAST_FILE, f.name);
                    TimelineStore.put(this, TimelineStore.K_LAST_SIZE, f.size);
                    TimelineStore.recordStatus(this, "exported");
                    cb.onResult(true, "exported " + f.name + " (" + f.size
                            + " bytes)", null);
                    return;
                }
                lastSize = f.size;
            }
            sleep(3_000);
        }
        cb.onResult(false, "", "export_timeout: no new Timeline file appeared in "
                + "the granted folder within 150s (is the granted folder the one "
                + "the export was saved to?)");
    }

    private boolean launchTimeline() {
        List<Intent> tries = new ArrayList<>();
        Intent view = new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/timeline"));
        view.setPackage("com.google.android.apps.maps");
        view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        tries.add(view);

        Intent gmsAction = new Intent("com.google.android.gms.location.settings.LOCATION_HISTORY");
        gmsAction.setPackage("com.google.android.gms");
        gmsAction.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        tries.add(gmsAction);

        Intent gmsClass = new Intent();
        gmsClass.setComponent(new ComponentName("com.google.android.gms",
                "com.google.android.gms.location.settings.LocationHistorySettingsActivity"));
        gmsClass.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        tries.add(gmsClass);

        Intent settings = new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
        settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        tries.add(settings);

        for (Intent i : tries) {
            try {
                startActivity(i);
            } catch (Exception e) {
                TimelineLog.log(this, "A11Y", "launch try failed: "
                        + e.getClass().getSimpleName());
                continue;
            }
            // Give the target a moment; success = any window content.
            long end = SystemClock.uptimeMillis() + 4_000;
            while (SystemClock.uptimeMillis() < end) {
                if (getRootInActiveWindow() != null) return true;
                sleep(400);
            }
        }
        return false;
    }

    private boolean inFilePicker() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        CharSequence pkg = root.getPackageName();
        return pkg != null && pkg.toString().contains("documentsui");
    }

    /**
     * Poll until a target node appears and tap it. Between polls,
     * tap each intermediate at most once when it appears.
     */
    private boolean stepFindAndTap(String step, String[] targets,
                                   String[] intermediates,
                                   Set<String> tappedIntermediates, long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        while (SystemClock.uptimeMillis() < deadline) {
            AccessibilityNodeInfo n = findNode(targets, false);
            if (n != null) {
                clickNode(n);
                sleep(800);
                return true;
            }
            if (intermediates != null && tappedIntermediates != null) {
                for (String cand : intermediates) {
                    if (tappedIntermediates.contains(cand)) continue;
                    AccessibilityNodeInfo m = findNode(new String[]{cand}, false);
                    if (m != null) {
                        tappedIntermediates.add(cand);
                        TimelineLog.log(this, "A11Y", step + ": intermediate tap '"
                                + cand + "'");
                        clickNode(m);
                        sleep(1_500);
                        break;
                    }
                }
            }
            sleep(500);
        }
        return false;
    }

    /** Find a node whose text or content-description contains any
     *  candidate (case-insensitive). exact=true requires equality
     *  on the trimmed label. */
    private AccessibilityNodeInfo findNode(String[] candidates, boolean exact) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return null;
        List<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty()) {
            AccessibilityNodeInfo node = stack.remove(stack.size() - 1);
            String text = label(node);
            if (text != null) {
                for (String cand : candidates) {
                    boolean hit = exact
                            ? text.trim().equalsIgnoreCase(cand)
                            : text.toLowerCase(java.util.Locale.US)
                                  .contains(cand.toLowerCase(java.util.Locale.US));
                    if (hit) return node;
                }
            }
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.add(child);
            }
        }
        return null;
    }

    private String label(AccessibilityNodeInfo node) {
        CharSequence t = node.getText();
        if (t != null && t.length() > 0) return t.toString();
        CharSequence d = node.getContentDescription();
        if (d != null && d.length() > 0) return d.toString();
        return null;
    }

    private void clickNode(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo cur = node;
        for (int depth = 0; depth < 6 && cur != null; depth++) {
            if (cur.isClickable()) {
                cur.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                return;
            }
            cur = cur.getParent();
        }
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    /** A short sample of visible labels, for typed-error diagnosis.
     *  Labels only: menu items and button text, never typed values. */
    private String sampleVisible() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "(no window)";
        Set<String> labels = new LinkedHashSet<>();
        List<AccessibilityNodeInfo> stack = new ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty() && labels.size() < 18) {
            AccessibilityNodeInfo node = stack.remove(stack.size() - 1);
            String l = label(node);
            if (l != null && l.trim().length() > 0 && l.trim().length() <= 48) {
                labels.add(l.trim());
            }
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) stack.add(child);
            }
        }
        return String.join(" | ", labels);
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {}
    }
}
