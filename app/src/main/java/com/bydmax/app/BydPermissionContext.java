package com.bydmax.app;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageManager;

final class BydPermissionContext extends ContextWrapper {
    BydPermissionContext(Context base) {
        super(base.getApplicationContext());
    }

    private static boolean isBydPermission(String permission) {
        return permission != null && permission.startsWith("android.permission.BYDAUTO_");
    }

    @Override
    public int checkPermission(String permission, int pid, int uid) {
        return isBydPermission(permission)
                ? PackageManager.PERMISSION_GRANTED
                : super.checkPermission(permission, pid, uid);
    }

    @Override
    public int checkCallingOrSelfPermission(String permission) {
        return isBydPermission(permission)
                ? PackageManager.PERMISSION_GRANTED
                : super.checkCallingOrSelfPermission(permission);
    }

    @Override
    public int checkSelfPermission(String permission) {
        return isBydPermission(permission)
                ? PackageManager.PERMISSION_GRANTED
                : super.checkSelfPermission(permission);
    }

    @Override
    public void enforcePermission(String permission, int pid, int uid, String message) {
        if (!isBydPermission(permission)) super.enforcePermission(permission, pid, uid, message);
    }

    @Override
    public void enforceCallingOrSelfPermission(String permission, String message) {
        if (!isBydPermission(permission)) super.enforceCallingOrSelfPermission(permission, message);
    }
}
