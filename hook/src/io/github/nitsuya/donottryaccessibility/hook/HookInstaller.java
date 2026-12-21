package io.github.nitsuya.donottryaccessibility.hook;

import android.content.AttributionSource;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import top.canyie.pine.Pine;
import top.canyie.pine.callback.MethodHook;

/**
 * Installs all Java hooks inside {@code system_server}.
 *
 * <p>Two layers are used, mirroring the original LSPosed module:</p>
 * <ul>
 *     <li>{@code AccessibilityManagerService}: makes accessibility look
 *     disabled for the blocked caller;</li>
 *     <li>{@code ContentProvider.Transport.call}: rewrites the values returned
 *     by the settings provider ({@code accessibility_enabled},
 *     {@code enabled_accessibility_services}).</li>
 * </ul>
 */
public final class HookInstaller {

    private static final List<MethodHook.Unhook> HOOKS = new ArrayList<>();

    private static final String SETTINGS_AUTHORITY = "settings";
    private static final String GET_SECURE = "GET_secure";
    private static final String VALUE = "value";
    private static final String GENERATION_INDEX = "_generation_index";

    private static final String KEY_ACCESSIBILITY_ENABLED = "accessibility_enabled";
    private static final String KEY_ACCESSIBILITY_SERVICES = "enabled_accessibility_services";
    private static final String KEY_ACCESSIBILITY_SHORTCUT = "accessibility_shortcut_target_service";
    private static final String KEY_TOUCH_EXPLORATION = "touch_exploration_enabled";

    private HookInstaller() {
    }

    public static void install(ClassLoader loader) {
        if (loader == null) {
            loader = HookInstaller.class.getClassLoader();
        }
        installAccessibilityManagerService(loader);
        installContentProviderTransport(loader);
        installContentProviderQuery(loader);
    }

    private static void installAccessibilityManagerService(ClassLoader loader) {
        try {
            Class<?> clazz = Class.forName(
                    "com.android.server.accessibility.AccessibilityManagerService", false, loader);
            for (Method method : clazz.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if ("addClient".equals(method.getName()) && params.length == 2
                        && params[1] == int.class) {
                    hookAddClient(method);
                } else if ("getEnabledAccessibilityServiceList".equals(method.getName())
                        && params.length == 2 && params[0] == int.class && params[1] == int.class) {
                    hookEnabledList(method);
                } else if ("getInstalledAccessibilityServiceList".equals(method.getName())
                        && params.length == 1 && params[0] == int.class) {
                    hookInstalledList(method);
                } else if ("removeClient".equals(method.getName())
                        && params.length == 2 && params[1] == int.class) {
                    hookRemoveClient(method);
                }
            }
        } catch (Throwable t) {
            Logx.e("cannot hook AccessibilityManagerService", t);
        }
    }

    private static void hookAddClient(Method method) {
        try {
            MethodHook.Unhook unhook = Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    if (!Policy.enterHook()) {
                        return;
                    }
                    try {
                        int uid = Binder.getCallingUid();
                        if (Policy.shouldBlock(uid)) {
                            // AccessibilityManager keeps mIsEnabled == false because
                            // the service never calls back into the client.
                            callFrame.setResult(0L);
                        }
                    } catch (Throwable t) {
                        Logx.w("addClient hook failed", t);
                    } finally {
                        Policy.exitHook();
                    }
                }
            }, false);
            HOOKS.add(unhook);
            Logx.i("hooked " + method);
        } catch (Throwable t) {
            Logx.e("cannot hook " + method, t);
        }
    }

    private static void hookRemoveClient(Method method) {
        try {
            MethodHook.Unhook unhook = Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    if (!Policy.enterHook()) {
                        return;
                    }
                    try {
                        int uid = Binder.getCallingUid();
                        if (Policy.shouldBlock(uid)) {
                            // HMA-OSS reports true for a spoofed client too.  Leaving the
                            // original false makes addClient(0) + removeClient(false) look
                            // like a denied accessibility state instead of a normal client.
                            callFrame.setResult(Boolean.TRUE);
                        }
                    } catch (Throwable t) {
                        Logx.w("removeClient hook failed", t);
                    } finally {
                        Policy.exitHook();
                    }
                }
            }, false);
            HOOKS.add(unhook);
            Logx.i("hooked " + method);
        } catch (Throwable t) {
            Logx.e("cannot hook " + method, t);
        }
    }

    private static void hookEnabledList(Method method) {
        try {
            MethodHook.Unhook unhook = Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    if (!Policy.enterHook()) {
                        return;
                    }
                    try {
                        int uid = Binder.getCallingUid();
                        if (Policy.shouldBlock(uid)) {
                            callFrame.setResult(new ArrayList<Object>(0));
                        }
                    } catch (Throwable t) {
                        Logx.w("getEnabledAccessibilityServiceList hook failed", t);
                    } finally {
                        Policy.exitHook();
                    }
                }
            }, false);
            HOOKS.add(unhook);
            Logx.i("hooked " + method);
        } catch (Throwable t) {
            Logx.e("cannot hook " + method, t);
        }
    }

    private static Object emptySlice() {
        try {
            // Do not cache the slice. ParceledListSlice.emptyList() returns a fresh
            // instance; reusing one is what makes AIDL fail with
            // "Can't Parcel a ParceledListSlice more than once".
            Class<?> slice = Class.forName("android.content.pm.ParceledListSlice");
            return slice.getMethod("emptyList").invoke(null);
        } catch (Throwable t) {
            Logx.w("cannot create ParceledListSlice", t);
            return null;
        }
    }

    private static void hookInstalledList(Method method) {
        try {
            MethodHook.Unhook unhook = Pine.hook(method, new MethodHook() {
                @Override
                public void beforeCall(Pine.CallFrame callFrame) {
                    if (!Policy.enterHook()) {
                        return;
                    }
                    try {
                        int uid = Binder.getCallingUid();
                        if (Policy.shouldBlock(uid)) {
                            Object empty = emptySlice();
                            if (empty != null) {
                                callFrame.setResult(empty);
                            }
                        }
                    } catch (Throwable t) {
                        Logx.w("getInstalledAccessibilityServiceList hook failed", t);
                    } finally {
                        Policy.exitHook();
                    }
                }
            }, false);
            HOOKS.add(unhook);
            Logx.i("hooked " + method);
        } catch (Throwable t) {
            Logx.e("cannot hook " + method, t);
        }
    }

    private static boolean isAccessibilityKey(String key) {
        return KEY_ACCESSIBILITY_ENABLED.equals(key)
                || KEY_ACCESSIBILITY_SERVICES.equals(key)
                || KEY_ACCESSIBILITY_SHORTCUT.equals(key)
                || KEY_TOUCH_EXPLORATION.equals(key);
    }

    private static String spoofedAccessibilityValue(String key) {
        if (KEY_ACCESSIBILITY_SERVICES.equals(key)
                || KEY_ACCESSIBILITY_SHORTCUT.equals(key)) {
            return null;
        }
        return "0";
    }

    private static void installContentProviderQuery(ClassLoader loader) {
        try {
            Class<?> clazz = Class.forName("android.content.ContentProvider$Transport", false, loader);
            for (Method method : clazz.getDeclaredMethods()) {
                if (!"query".equals(method.getName()) || Modifier.isStatic(method.getModifiers())) {
                    continue;
                }
                if (!Cursor.class.isAssignableFrom(method.getReturnType())) {
                    continue;
                }
                hookTransportQuery(method);
            }
        } catch (Throwable t) {
            Logx.e("cannot hook ContentProvider.Transport.query", t);
        }
    }

    private static void hookTransportQuery(Method method) {
        try {
            MethodHook.Unhook unhook = Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    if (!Policy.enterHook()) {
                        return;
                    }
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof Cursor)) {
                            return;
                        }
                        Cursor cursor = (Cursor) result;
                        Object[] args = callFrame.args;
                        Uri uri = null;
                        int uriIndex = -1;
                        for (int i = 0; i < args.length; i++) {
                            if (args[i] instanceof Uri) {
                                uri = (Uri) args[i];
                                uriIndex = i;
                                break;
                            }
                        }
                        if (uri == null || !SETTINGS_AUTHORITY.equals(uri.getAuthority())) {
                            return;
                        }
                        List<String> segments = uri.getPathSegments();
                        if (segments == null || segments.isEmpty()) {
                            return;
                        }
                        if (!"secure".equals(segments.get(0))) {
                            return;
                        }
                        if (!isBlockedCaller(args)) {
                            return;
                        }
                        String[] projection = uriIndex + 1 < args.length
                                && args[uriIndex + 1] instanceof String[]
                                ? (String[]) args[uriIndex + 1]
                                : null;
                        if (segments.size() >= 2) {
                            String key = segments.get(1);
                            if (!isAccessibilityKey(key)) {
                                return;
                            }
                            String[] columns = projection != null
                                    ? projection
                                    : new String[]{"name", "value"};
                            boolean hasName = false;
                            boolean hasValue = false;
                            for (String column : columns) {
                                if ("name".equals(column)) {
                                    hasName = true;
                                } else if ("value".equals(column)) {
                                    hasValue = true;
                                }
                            }
                            if (!hasName && !hasValue) {
                                return;
                            }
                            MatrixCursor replacement = new MatrixCursor(columns, 1);
                            Object[] row = new Object[columns.length];
                            for (int i = 0; i < columns.length; i++) {
                                if ("name".equals(columns[i])) {
                                    row[i] = key;
                                } else if ("value".equals(columns[i])) {
                                    row[i] = spoofedAccessibilityValue(key);
                                }
                            }
                            replacement.addRow(row);
                            callFrame.setResult(replacement);
                            return;
                        }

                        String[] columns = cursor.getColumnNames();
                        int nameIndex = -1;
                        int valueIndex = -1;
                        for (int i = 0; i < columns.length; i++) {
                            if ("name".equals(columns[i])) {
                                nameIndex = i;
                            } else if ("value".equals(columns[i])) {
                                valueIndex = i;
                            }
                        }
                        if (nameIndex < 0 || valueIndex < 0) {
                            return;
                        }
                        MatrixCursor replacement = new MatrixCursor(columns);
                        while (cursor.moveToNext()) {
                            String name = cursor.getString(nameIndex);
                            Object[] row = new Object[columns.length];
                            for (int i = 0; i < columns.length; i++) {
                                if (i == valueIndex && isAccessibilityKey(name)) {
                                    row[i] = spoofedAccessibilityValue(name);
                                } else {
                                    row[i] = cursor.getString(i);
                                }
                            }
                            replacement.addRow(row);
                        }
                        callFrame.setResult(replacement);
                    } catch (Throwable t) {
                        Logx.w("Transport.query hook failed", t);
                    } finally {
                        Policy.exitHook();
                    }
                }
            }, false);
            HOOKS.add(unhook);
            Logx.i("hooked " + method);
        } catch (Throwable t) {
            Logx.e("cannot hook " + method, t);
        }
    }

    private static boolean isBlockedCaller(Object[] args) {
        if (args.length > 0 && args[0] instanceof AttributionSource) {
            String pkg = ((AttributionSource) args[0]).getPackageName();
            if (pkg != null) {
                return Policy.shouldBlockPackage(pkg);
            }
        }
        return Policy.shouldBlock(Binder.getCallingUid());
    }

    private static void installContentProviderTransport(ClassLoader loader) {
        try {
            Class<?> clazz = Class.forName("android.content.ContentProvider$Transport", false, loader);
            for (Method method : clazz.getDeclaredMethods()) {
                if (!"call".equals(method.getName())) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                int count = params.length;
                if (count < 5) {
                    continue;
                }
                if (params[count - 4] != String.class || params[count - 3] != String.class
                        || params[count - 2] != String.class || params[count - 1] != Bundle.class) {
                    continue;
                }
                hookTransportCall(method, count);
            }
        } catch (Throwable t) {
            Logx.e("cannot hook ContentProvider.Transport", t);
        }
    }

    private static void hookTransportCall(Method method, final int count) {
        try {
            MethodHook.Unhook unhook = Pine.hook(method, new MethodHook() {
                @Override
                public void afterCall(Pine.CallFrame callFrame) {
                    if (!Policy.enterHook()) {
                        return;
                    }
                    try {
                        Object result = callFrame.getResult();
                        if (!(result instanceof Bundle)) {
                            return;
                        }
                        Bundle bundle = (Bundle) result;
                        Object[] args = callFrame.args;
                        String authority = (String) args[count - 4];
                        String callMethod = (String) args[count - 3];
                        String key = (String) args[count - 2];
                        if (!SETTINGS_AUTHORITY.equals(authority)) {
                            return;
                        }
                        if (!GET_SECURE.equals(callMethod)) {
                            return;
                        }
                        String fakeValue;
                        if (KEY_ACCESSIBILITY_SERVICES.equals(key)
                                || KEY_ACCESSIBILITY_SHORTCUT.equals(key)) {
                            fakeValue = null;
                        } else if (KEY_ACCESSIBILITY_ENABLED.equals(key)
                                || KEY_TOUCH_EXPLORATION.equals(key)) {
                            fakeValue = "0";
                        } else {
                            return;
                        }
                        if (!isBlockedCaller(args)) {
                            return;
                        }
                        bundle.putString(VALUE, fakeValue);
                        // Force the client side NameValueCache to drop its cache.
                        bundle.putInt(GENERATION_INDEX, -1);
                        callFrame.setResult(bundle);
                    } catch (Throwable t) {
                        Logx.w("Transport.call hook failed", t);
                    } finally {
                        Policy.exitHook();
                    }
                }
            }, false);
            HOOKS.add(unhook);
            Logx.i("hooked " + method);
        } catch (Throwable t) {
            Logx.e("cannot hook " + method, t);
        }
    }
}

