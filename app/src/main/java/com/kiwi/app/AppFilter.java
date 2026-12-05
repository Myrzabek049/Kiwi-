package com.kiwi.app;

import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Process;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Decides in which apps the snow is shown. By default it falls only on the home screen
 * (and in Kiwi itself); every other app or game hides it unless the user allowed that app.
 */
public final class AppFilter {
    private AppFilter() {}

    /** Usage access is what lets us see which app is in front. */
    @SuppressWarnings("deprecation")
    public static boolean hasUsageAccess(Context c) {
        AppOpsManager ops = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
        int mode = Build.VERSION.SDK_INT >= 29
                ? ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName())
                : ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.getPackageName());
        return mode == AppOpsManager.MODE_ALLOWED;
    }

    /** Packages of the home-screen apps (launchers). */
    public static Set<String> launchers(Context c) {
        Set<String> out = new HashSet<>();
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        for (ResolveInfo ri : c.getPackageManager().queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)) {
            out.add(ri.activityInfo.packageName);
        }
        return out;
    }

    public static Set<String> allowed(SharedPreferences p) {
        return new HashSet<>(p.getStringSet(Prefs.ALLOWED_APPS, Collections.emptySet()));
    }

    public static void setAllowed(SharedPreferences p, Set<String> apps) {
        p.edit().putStringSet(Prefs.ALLOWED_APPS, new HashSet<>(apps)).apply();
    }

    /** @param pkg the app in front, or null if unknown */
    public static boolean snowAllowedIn(Context c, SharedPreferences p, Set<String> launchers, String pkg) {
        if (!Prefs.bool(p, Prefs.APP_FILTER_ON)) return true;
        if (pkg == null) return true;
        if (pkg.equals(c.getPackageName())) return true;
        if (launchers.contains(pkg)) return true;
        if (pkg.equals("com.android.systemui")) return true;
        return allowed(p).contains(pkg);
    }
}
