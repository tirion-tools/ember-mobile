package com.tirion.ember;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * Zero-dependency UnifiedPush client (spec v2): discovers installed distributors (e.g. ntfy,
 * NextPush, Sunup) and sends REGISTER/UNREGISTER broadcasts for instant content-free doorbell pushes.
 */
public final class UnifiedPushHelper {
    public static final String ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER";
    public static final String ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER";
    public static final String EXTRA_TOKEN = "token";
    public static final String EXTRA_APPLICATION = "application";
    public static final String EXTRA_FEATURES = "features";

    private UnifiedPushHelper() {}

    public static List<String> findDistributors(Context ctx) {
        List<String> pkgs = new ArrayList<>();
        PackageManager pm = ctx.getPackageManager();
        Intent query = new Intent(ACTION_REGISTER);
        List<ResolveInfo> list = pm.queryBroadcastReceivers(query, 0);
        if (list != null) {
            for (ResolveInfo ri : list) {
                if (ri.activityInfo != null && ri.activityInfo.packageName != null) {
                    String pkg = ri.activityInfo.packageName;
                    if (!pkgs.contains(pkg)) pkgs.add(pkg);
                }
            }
        }
        return pkgs;
    }

    public static boolean register(Context ctx, String distributorPkg, String subId) {
        if (distributorPkg == null || distributorPkg.isEmpty()) return false;
        Intent intent = new Intent(ACTION_REGISTER);
        intent.setPackage(distributorPkg);
        intent.putExtra(EXTRA_TOKEN, subId);
        intent.putExtra(EXTRA_APPLICATION, ctx.getPackageName());
        ctx.sendBroadcast(intent);
        return true;
    }

    public static void unregister(Context ctx, String distributorPkg, String subId) {
        if (distributorPkg == null || distributorPkg.isEmpty()) return;
        Intent intent = new Intent(ACTION_UNREGISTER);
        intent.setPackage(distributorPkg);
        intent.putExtra(EXTRA_TOKEN, subId);
        ctx.sendBroadcast(intent);
    }
}
