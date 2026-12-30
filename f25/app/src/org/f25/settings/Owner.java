package org.f25.settings;

import android.app.admin.DevicePolicyManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Looper;
import android.os.SystemClock;
import android.os.UserHandle;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * Not a part of the app that runs in it: f25ed.sh starts this as root, from the file of the app (app_process).
 *
 *   release PACKAGE   the filter, or the shop for kosher apps, manages the phone no longer. Only its seller gets here: another
 *                     edition was chosen, behind the code. Android lets only the manager itself give the phone back, so this
 *                     speaks in its name; first it takes back what the manager had set and Android would keep after it.
 *   setup             Android looks again whether the first questions of the phone are over (user_setup_complete)
 *   accounts          Android counts the accounts of the phone again. It does that by itself only when one is added, and takes a while
 *
 * The last line says "released", or what is in the way.
 */
public final class Owner {
    private static DevicePolicyManager dpm;
    private static ComponentName admin;

    private interface Step {
        void run() throws Exception;
    }

    private static void step(String name, Step s) {
        try {
            s.run();
        } catch (Throwable t) {
            // much of this was never set, or is not known to this Android: then there is nothing to take back
            System.out.println(name + ": " + reason(t));
        }
    }

    private static String reason(Throwable t) {
        while (t instanceof InvocationTargetException && t.getCause() != null) t = t.getCause();
        return t.getClass().getSimpleName() + " " + t.getMessage();
    }

    public static void main(String[] a) {
        int code = 1;
        try {
            if (a.length == 2 && "release".equals(a[0])) code = release(a[1]) ? 0 : 1;
            else if (a.length == 1 && "setup".equals(a[0])) {
                again("forceUpdateUserSetupComplete");
                code = 0;
            } else if (a.length == 1 && "accounts".equals(a[0])) {
                again("calculateHasIncompatibleAccounts");
                code = 0;
            }
        } catch (Throwable t) {
            System.out.println(reason(t));
        }
        System.out.flush();
        System.exit(code);
    }

    private static Object policy() throws Exception {
        Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "device_policy");
        return Class.forName("android.app.admin.IDevicePolicyManager$Stub").getMethod("asInterface", Class.forName("android.os.IBinder")).invoke(null, binder);
    }

    private static void again(String what) throws Exception {
        Object p = policy();
        for (Method m : p.getClass().getMethods()) {
            if (!what.equals(m.getName())) continue;
            if (m.getParameterTypes().length == 0) m.invoke(p);
            else m.invoke(p, 0);
            System.out.println(what);
            return;
        }
        System.out.println("this Android has no " + what);
    }

    private static boolean release(String name) throws Exception {
        Looper.prepareMainLooper();
        Class<?> threads = Class.forName("android.app.ActivityThread");
        Context system = (Context) threads.getMethod("getSystemContext").invoke(threads.getMethod("systemMain").invoke(null));
        PackageManager pm = system.getPackageManager();
        Context own = system.createPackageContext(name, 0);
        List<String> apps = new ArrayList<>();
        for (PackageInfo p : pm.getInstalledPackages(PackageManager.MATCH_UNINSTALLED_PACKAGES)) apps.add(p.packageName);
        Class.forName("android.system.Os").getMethod("setuid", int.class).invoke(null, own.getApplicationInfo().uid);

        dpm = own.getSystemService(DevicePolicyManager.class);
        List<ComponentName> admins = admins(name);
        if (dpm.isDeviceOwnerApp(name)) {
            for (ComponentName c : admins) if (owns(c)) admin = c;
            if (admin != null) back(name, apps);
            dpm.clearDeviceOwnerApp(name);
        }
        // (the administrator that owned the phone goes with that, sometimes only a moment later: then it is no longer there to be removed.
        // Another one is told first, and goes when it answered. What counts is that all are gone in the end)
        for (ComponentName c : admins(name)) step("administrator", () -> dpm.removeActiveAdmin(c));
        long end = SystemClock.uptimeMillis() + 20000;
        while (dpm.isDeviceOwnerApp(name) || !admins(name).isEmpty()) {
            if (SystemClock.uptimeMillis() > end) {
                System.out.println(dpm.isDeviceOwnerApp(name) ? "it is still the manager" : "it is still an administrator");
                return false;
            }
            SystemClock.sleep(300);
        }
        System.out.println("released");
        return true;
    }

    private static List<ComponentName> admins(String name) {
        List<ComponentName> r = new ArrayList<>(), all = dpm.getActiveAdmins();
        if (all != null) for (ComponentName c : all) if (c.getPackageName().equals(name)) r.add(c);
        return r;
    }

    /** a manager may have more than one administrator; only the one that owns the phone may ask this */
    private static boolean owns(ComponentName c) {
        try {
            dpm.getUserRestrictions(c);
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    private static void back(String name, List<String> apps) {
        step("restrictions", () -> {
            Bundle b = dpm.getUserRestrictions(admin);
            for (String k : b.keySet()) if (b.getBoolean(k)) step(k, () -> dpm.clearUserRestriction(admin, k));
        });
        step("network", () -> dpm.setAlwaysOnVpnPackage(admin, null, false));
        step("proxy", () -> dpm.setRecommendedGlobalProxy(admin, null));
        step("certificates", Owner::certificates);
        for (String p : apps) {
            step("hidden " + p, () -> { if (dpm.isApplicationHidden(admin, p)) dpm.setApplicationHidden(admin, p, false); });
            step("uninstall " + p, () -> { if (dpm.isUninstallBlocked(admin, p)) dpm.setUninstallBlocked(admin, p, false); });
        }
        step("suspended", () -> dpm.setPackagesSuspended(admin, apps.toArray(new String[0]), false));
        step("protected", () -> dpm.setUserControlDisabledPackages(admin, new ArrayList<>()));
        step("home", () -> dpm.clearPackagePersistentPreferredActivities(admin, name));
        step("status bar", () -> dpm.setStatusBarDisabled(admin, false));
        step("keyguard", () -> dpm.setKeyguardDisabled(admin, false));
        step("lock task", () -> dpm.setLockTaskPackages(admin, new String[0]));
        step("camera", () -> dpm.setCameraDisabled(admin, false));
        step("screenshots", () -> dpm.setScreenCaptureDisabled(admin, false));
        step("sound", () -> dpm.setMasterVolumeMuted(admin, false));
        step("keyboards", () -> dpm.setPermittedInputMethods(admin, null));
        step("accessibility", () -> dpm.setPermittedAccessibilityServices(admin, null));
        step("accounts", () -> {
            String[] types = dpm.getAccountTypesWithManagementDisabled();
            if (types != null) for (String t : types) dpm.setAccountManagementDisabled(admin, t, false);
        });
        step("updates", () -> dpm.setSystemUpdatePolicy(admin, null));
        // the accounts that a phone asks for after a reset, if the manager had chosen them
        step("reset", () -> { if (dpm.getFactoryResetProtectionPolicy(admin) != null) dpm.setFactoryResetProtectionPolicy(admin, null); });
        step("dns", () -> { if (dpm.getGlobalPrivateDnsMode(admin) != DevicePolicyManager.PRIVATE_DNS_MODE_OPPORTUNISTIC) dpm.setGlobalPrivateDnsModeOpportunistic(admin); });
    }

    /** a filter reads secure pages with a certificate of its own. Without the filter nobody may do that, so it goes; what the owner of the phone installed stays */
    private static void certificates() throws Exception {
        List<?> names = (List<?>) DevicePolicyManager.class.getMethod("getOwnerInstalledCaCerts", UserHandle.class).invoke(dpm, android.os.Process.myUserHandle());
        System.out.println("certificates of the manager: " + names.size());
        if (names.isEmpty()) return;
        // DevicePolicyManager wants the certificate itself and looks for its name in a store that only an app has; Android wants the name
        Object p = policy();
        for (Method m : p.getClass().getMethods()) {
            if (!"uninstallCaCerts".equals(m.getName())) continue;
            Class<?>[] t = m.getParameterTypes();
            Object[] with = new Object[t.length];
            for (int i = 0; i < t.length; i++) {
                if (t[i] == ComponentName.class) with[i] = admin;
                else if (t[i] == String.class) with[i] = admin.getPackageName();
                else if (t[i] == String[].class) with[i] = names.toArray(new String[0]);
            }
            m.invoke(p, with);
            List<?> left = (List<?>) DevicePolicyManager.class.getMethod("getOwnerInstalledCaCerts", UserHandle.class).invoke(dpm, android.os.Process.myUserHandle());
            System.out.println("certificates that are left: " + left.size());
            return;
        }
        System.out.println("this Android has no uninstallCaCerts");
    }
}
