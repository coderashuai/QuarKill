package dev.quark.kill;

import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.MotionEvent;
import android.app.Activity;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import java.util.WeakHashMap;
import android.widget.TextView;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** UI filters and diagnostics for Quark 10.22.0.1195. */
public final class QuarkLiteHook implements IXposedHookLoadPackage {
    private static final String TARGET = "com.quark.browser";
    private static final AtomicInteger LOGS = new AtomicInteger();
    private static final AtomicInteger DNS_BLOCKS = new AtomicInteger();
    private static final AtomicInteger WEB_BLOCKS = new AtomicInteger();
    private static final AtomicInteger ERRORS = new AtomicInteger();
    private static final AtomicInteger SCAN_EVENTS = new AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicBoolean INSTALLED =
        new java.util.concurrent.atomic.AtomicBoolean();
    private static final Object CONFIG_LOCK = new Object();
    // The hooked Application is process-scoped.
    private static volatile android.app.Application configContext;
    private static volatile java.util.Map<String, Boolean> flags = java.util.Collections.emptyMap();
    private static volatile long flagsReadAt;
    private static final long CONFIG_REFRESH_MS = 5000L;

    private static boolean flag(String key) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (flagsReadAt == 0 || now - flagsReadAt >= CONFIG_REFRESH_MS) {
            synchronized (CONFIG_LOCK) {
                if (flagsReadAt == 0 || now - flagsReadAt >= CONFIG_REFRESH_MS)
                    refreshFlags();
            }
        }
        java.util.Map<String, Boolean> snapshot = flags;
        return Boolean.TRUE.equals(snapshot.get("enabled")) && Boolean.TRUE.equals(snapshot.get(key));
    }

    // Publish all switches together. A failed IPC leaves the module inactive until the next read.
    private static void refreshFlags() {
        android.content.Context context = configContext;
        if (context == null) return;
        java.util.Map<String, Boolean> next = new java.util.HashMap<>();
        try (android.database.Cursor cursor = context.getContentResolver().query(
                LiteConfigProvider.FLAGS_URI, ConfigFlags.KEYS, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() &&
                    cursor.getColumnCount() == ConfigFlags.KEYS.length) {
                for (int i = 0; i < ConfigFlags.KEYS.length; i++)
                    next.put(ConfigFlags.KEYS[i], cursor.getInt(i) != 0);
            }
        } catch (Throwable t) {
            next.clear();
            if (ERRORS.getAndIncrement() < 3)
                XposedBridge.log("QuarkKill configuration read failed: " + t.getClass().getSimpleName());
        }
        flags = next;
        flagsReadAt = android.os.SystemClock.elapsedRealtime();
    }

    private static void log(String message) {
        boolean error = message.contains("failed") || message.contains("error") ||
            message.contains("unavailable");
        if ((error || flag("diagnostic")) && LOGS.incrementAndGet() <= 80)
            XposedBridge.log("QuarkKill " + message);
    }

    // Checked registration confines each replacement to an exact DEX descriptor.
    private static void hookExact(Class<?> owner, String name, Class<?> result,
            XC_MethodHook callback, Class<?>... arguments) {
        try {
            Method method = null;
            for (Method candidate : owner.getDeclaredMethods()) {
                if (name.equals(candidate.getName()) && candidate.getReturnType() == result &&
                    java.util.Arrays.equals(arguments, candidate.getParameterTypes())) {
                    method = candidate;
                    break;
                }
            }
            if (method == null) throw new NoSuchMethodException(name);
            XposedBridge.hookMethod(method, callback);
        } catch (Throwable t) {
            log(owner.getName() + "#" + name + " unavailable " + t.getClass().getSimpleName());
        }
    }

    private static final class HiddenView {
        final int visibility;
        final java.util.Set<String> owners = new java.util.HashSet<>();
        HiddenView(int visibility) { this.visibility = visibility; }
    }
    private static final WeakHashMap<View, HiddenView> HIDDEN_VIEWS = new WeakHashMap<>();

    // Track only visibility changes made by this module so disabling a switch can undo them.
    private static void hideView(View view, String key) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            view.post(() -> hideView(view, key));
            return;
        }
        if (!flag(key)) return;
        HiddenView state = HIDDEN_VIEWS.get(view);
        if (state == null) {
            if (view.getVisibility() == View.GONE) return;
            state = new HiddenView(view.getVisibility());
            HIDDEN_VIEWS.put(view, state);
        }
        state.owners.add(key);
        if (view.getVisibility() != View.GONE) view.setVisibility(View.GONE);
    }

    private static void releaseView(View view, String key) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            view.post(() -> releaseView(view, key));
            return;
        }
        HiddenView state = HIDDEN_VIEWS.get(view);
        if (state == null || !state.owners.remove(key) || !state.owners.isEmpty()) return;
        HIDDEN_VIEWS.remove(view);
        if (view.getVisibility() == View.GONE) view.setVisibility(state.visibility);
    }

    private static void restoreViews() {
        java.util.Iterator<java.util.Map.Entry<View, HiddenView>> iterator =
            HIDDEN_VIEWS.entrySet().iterator();
        java.util.List<Runnable> restores = new ArrayList<>();
        while (iterator.hasNext()) {
            java.util.Map.Entry<View, HiddenView> entry = iterator.next();
            HiddenView state = entry.getValue();
            state.owners.removeIf(key -> !flag(key));
            if (!state.owners.isEmpty()) continue;
            View view = entry.getKey();
            iterator.remove();
            if (view != null && view.getVisibility() == View.GONE)
                restores.add(() -> view.setVisibility(state.visibility));
        }
        for (Runnable restore : restores) {
            try { restore.run(); }
            catch (Throwable t) { log("view restore failed " + t.getClass().getSimpleName()); }
        }
    }

    @Override public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if (!TARGET.equals(lp.packageName) || !TARGET.equals(lp.processName)) return;
        if (!INSTALLED.compareAndSet(false, true)) return;
        installConfigObserver();
        hookToolbar(lp.classLoader);
        try {
            Class<?> novel = XposedHelpers.findClass(
                "com.ucpro.feature.webwindow.NovelToolbarItemView", lp.classLoader);
            XposedBridge.hookAllConstructors(novel, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && flag("novel") && param.thisObject instanceof View) {
                        hideView((View) param.thisObject, "novel");
                    }
                }
            });
        } catch (Throwable t) {
            log("novel toolbar hook unavailable " + t);
        }
        hookSummerProgress(lp.classLoader);
        hookCloudPlaybackHint(lp.classLoader);
        hookHomeModules(lp.classLoader);
        hookProfileCards(lp.classLoader);
        hookLockedUiPreferences(lp.classLoader);
        hookAutomaticUpdatePrompt(lp.classLoader);
        hookHome(lp.classLoader);
        hookSettingsEntry(lp.classLoader);
        hookSearchBar(lp.classLoader);
        hookNetwork();
        hookMainMenuRows(lp.classLoader);
        hookUrlDiagnostics(lp.classLoader);
    }

    private static void installConfigObserver() {
        hookExact(android.app.Application.class, "attach", void.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || configContext != null) return;
                android.app.Application context = (android.app.Application) param.thisObject;
                if (!TARGET.equals(context.getPackageName())) return;
                configContext = context;
                Handler main = new Handler(Looper.getMainLooper());
                try {
                    context.getContentResolver().registerContentObserver(LiteConfigProvider.FLAGS_URI,
                        false, new android.database.ContentObserver(null) {
                            @Override public void onChange(boolean selfChange) {
                                // Invalidate before scheduling view work on the main thread.
                                synchronized (CONFIG_LOCK) { flagsReadAt = 0L; }
                                main.post(() -> {
                                    flag("enabled");
                                    restoreViews();
                                });
                            }
                        });
                } catch (Throwable t) { log("configuration observer unavailable " + t); }
            }
        }, android.content.Context.class);
    }

    private static void hookUrlDiagnostics(ClassLoader loader) {
        try {
            String prefix = "com.ucpro.feature.urlsecurity.";
            Class<?> manager = XposedHelpers.findClass(prefix + "UrlScanManager", loader);
            Class<?> info = XposedHelpers.findClass(prefix + "model.UrlScanInfo", loader);
            Class<?> callback = XposedHelpers.findClass(prefix + "a", loader);
            java.lang.reflect.Field result = info.getField("result");
            java.lang.reflect.Field subResult = info.getField("subResult");
            java.lang.reflect.Field display = info.getField("displayType");
            if (result.getType() != int.class || subResult.getType() != int.class ||
                    display.getType() != int.class) throw new NoSuchFieldException("scan result codes");
            hookExact(manager, "z", void.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) throws IllegalAccessException {
                    if (!flag("url_security_diagnostics") || SCAN_EVENTS.incrementAndGet() > 40) return;
                    Object scan = p.args[1];
                    // Record only numeric decision codes, never the URL, host or redirect.
                    if (p.hasThrowable() || scan == null) {
                        XposedBridge.log("QuarkKill URL scan: " +
                            (p.hasThrowable() ? "callback failed" : "no result object"));
                    } else {
                        XposedBridge.log("QuarkKill URL scan: result=" + result.getInt(scan) +
                            " subResult=" + subResult.getInt(scan) + " displayType=" + display.getInt(scan));
                    }
                }
            }, String.class, info, callback, boolean.class, boolean.class);
        } catch (Throwable t) { log("URL diagnostics unavailable " + t); }
    }

    private static void hookToolbar(ClassLoader cl) {
        try {
            Class<?> toolbar = XposedHelpers.findClass("com.ucpro.feature.webwindow.HomeToolbar", cl);
            hookExact(toolbar, "d", void.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    boolean novel = flag("novel"), cloud = flag("cloud");
                    if ((!novel && !cloud) || !(param.args[0] instanceof List<?>)) return;
                    List<?> items = (List<?>) param.args[0];
                    List<Object> visible = new ArrayList<>(items.size());
                    for (Object item : items) {
                        String key = itemKey(item);
                        if (novel && ("choice".equals(key) || "novel".equals(key) ||
                                "bookstore".equals(key))) continue;
                        if (cloud && "clouddrive".equals(key)) continue;
                        visible.add(item);
                    }
                    if (visible.size() != items.size()) param.args[0] = visible;
                }
            }, List.class, boolean.class);
        } catch (Throwable t) { log("toolbar class unavailable " + t); }
    }

    private static void hookSummerProgress(ClassLoader loader) {
        try {
            Class<?> progress = XposedHelpers.findClass(
                "com.uc.application.novel.readerbusiness.opera.readtask.summer.ui.SummerVacationReadProgressView",
                loader);
            XposedBridge.hookAllConstructors(progress, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && flag("summer_task")) {
                        hideView((View) param.thisObject, "summer_task");
                    }
                }
            });
            hookExact(progress, "onAttachedToWindow", void.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (!param.hasThrowable() && flag("summer_task")) {
                        hideView((View) param.thisObject, "summer_task");
                    }
                }
            });
        } catch (Throwable t) { log("summer progress hook unavailable " + t); }
    }

    private static void hookCloudPlaybackHint(ClassLoader loader) {
        try {
            String video = "com.ucpro.feature.video.";
            Class<?> center = XposedHelpers.findClass(
                video + "player.manipulator.centermanipulator.PlayerCenterView", loader);
            Class<?> entry = XposedHelpers.findClass(video + "cloudcms.entry.CloudEntryData", loader);
            java.lang.reflect.Field action = center.getDeclaredField("C");
            java.lang.reflect.Field weak = center.getDeclaredField("D");
            if (!View.class.isAssignableFrom(action.getType()) ||
                !View.class.isAssignableFrom(weak.getType())) throw new NoSuchFieldException("cloud prompt views");
            action.setAccessible(true);
            weak.setAccessible(true);
            // Both methods are display-only variants selected by the buffering presenter.
            hookCloudHintView(center, "C", action, entry);
            hookCloudHintView(center, "B", weak, String.class);
            XC_MethodHook releaseSharedBanner = new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) throws IllegalAccessException {
                    View view = (View) action.get(param.thisObject);
                    if (view != null) releaseView(view, "cloud_play_hint");
                }
            };
            // The same view also hosts permission prompts and AV experiment messages.
            hookExact(center, "A", void.class, releaseSharedBanner, boolean.class);
            hookExact(center, "G", void.class, releaseSharedBanner, boolean.class);
            hookExact(center, "s", void.class, releaseSharedBanner, boolean.class);
        } catch (Throwable t) { log("cloud playback hint hook unavailable " + t); }
    }

    private static void hookCloudHintView(Class<?> center, String method,
            java.lang.reflect.Field viewField, Class<?> argument) {
        hookExact(center, method, void.class, new XC_MethodHook() {
            @Override protected void afterHookedMethod(MethodHookParam param) throws IllegalAccessException {
                if (param.hasThrowable() || !flag("cloud_play_hint")) return;
                View view = (View) viewField.get(param.thisObject);
                if (view != null) hideView(view, "cloud_play_hint");
            }
        }, argument);
    }

    private static void hookHomeModules(ClassLoader loader) {
        java.util.Set<String> hiddenTitles = new java.util.HashSet<>(java.util.Arrays.asList(
            "生成创作", "高效办公", "学习教育", "个性解读", "边界生活", "夸克日报"));
        try {
            Class<?> adapter = XposedHelpers.findClass(
                "com.ucpro.feature.navigation.view.LauncherGridAdapter", loader);
            Class<?> widget = XposedHelpers.findClass(
                "com.ucpro.feature.navigation.view.WidgetInfo", loader);
            Method displayTitle = widget.getMethod("getDisplayTitle");
            Method title = widget.getMethod("getTitle");
            java.util.Set<String> bookTitles = new java.util.HashSet<>(java.util.Arrays.asList(
                "书城", "小说", "书旗", "阅读"));
            hookExact(adapter, "f", List.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    boolean modules = flag("home_modules"), books = flag("novel");
                    if ((!modules && !books) || param.hasThrowable() ||
                            !(param.getResult() instanceof List<?>)) return;
                    List<?> source = (List<?>) param.getResult();
                    List<Object> visible = new ArrayList<>(source.size());
                    for (Object item : source) {
                        try {
                            if (widget.isInstance(item)) {
                                Object display = displayTitle.invoke(item);
                                Object name = title.invoke(item);
                                if (modules && (hiddenTitles.contains(display) || hiddenTitles.contains(name))) continue;
                                if (books && (bookTitles.contains(display) || bookTitles.contains(name))) continue;
                            }
                        } catch (ReflectiveOperationException e) {
                            log("navigation title lookup failed " + e.getClass().getSimpleName());
                        }
                        visible.add(item);
                    }
                    if (visible.size() != source.size()) param.setResult(visible);
                }
            }, List.class);
        } catch (Throwable t) { log("home module filter unavailable " + t); }
    }

    private static String profileFlag(Object cmsKey) {
        if (!(cmsKey instanceof String)) return null;
        switch ((String) cmsKey) {
            case "cms_user_center_bussiness_banner_config": return "profile_ads";
            case "cms_user_center_welfare_config": return "profile_welfare";
            case "cms_user_center_welfare_farm_new_config": return "profile_welfare_farm";
            case "cms_quark_user_center_novel_card_enable": return "profile_novel";
            default: return null;
        }
    }

    private static void hookProfileCards(ClassLoader loader) {
        try {
            Class<?> cms = XposedHelpers.findClass("com.uc.sdk.cms.d", loader);
            XC_MethodHook hideCards = new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    String key = profileFlag(param.args[0]);
                    if (param.hasThrowable() || key == null || !flag(key)) return;
                    if (!"profile_novel".equals(key)) {
                        param.setResult("");
                    } else if ("true".equalsIgnoreCase(String.valueOf(param.getResult()))) {
                        param.setResult("false");
                    } else if ("1".equals(param.getResult())) {
                        param.setResult("0");
                    }
                }
            };
            hookExact(cms, "getDataConfigJson", String.class, hideCards, String.class);
            hookExact(cms, "getOriginCMSDataJson", String.class, hideCards, String.class);
            hookExact(cms, "getParamConfig", String.class, hideCards, String.class, String.class);
        } catch (Throwable t) { log("profile card filter unavailable " + t); }
    }

    private static boolean lockedPreference(Object preference) {
        if (!(preference instanceof String)) return false;
        switch ((String) preference) {
            case "setting_ai_task_setting": return flag("lock_ai_tasks");
            case "setting_screenshot_tools_setting": return flag("lock_screenshot_tools");
            case "setting_recent_navi_setting": return flag("lock_recent_navigation");
            default: return false;
        }
    }

    private static void hookLockedUiPreferences(ClassLoader loader) {
        try {
            Class<?> preferences = XposedHelpers.findClass("mv3.a", loader);
            hookExact(preferences, "a", boolean.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (lockedPreference(param.args[0])) param.setResult(false);
                }
            }, String.class, boolean.class);
            hookExact(preferences, "g", void.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (lockedPreference(param.args[0])) param.setResult(null);
                }
            }, String.class, boolean.class);
        } catch (Throwable t) { log("settings lock hooks unavailable " + t); }
    }

    private static void hookAutomaticUpdatePrompt(ClassLoader loader) {
        try {
            Class<?> controller = XposedHelpers.findClass(
                "com.ucpro.feature.upgrade.UpgradeController", loader);
            Class<?> result = XposedHelpers.findClass("al3.c", loader);
            hookExact(controller, "lambda$onCreate$0", void.class,
                new XC_MethodHook() {
                    @Override protected void beforeHookedMethod(MethodHookParam param) {
                        if (flag("update")) param.setResult(null);
                    }
                }, int.class, result);
        } catch (Throwable t) { log("automatic upgrade prompt hook unavailable " + t); }
    }

    private static String itemKey(Object item) {
        if (item == null) return "";
        try {
            Method m = item.getClass().getDeclaredMethod("f");
            if (m.getParameterTypes().length != 0 || m.getReturnType() != String.class) return "";
            m.setAccessible(true);
            Object value = m.invoke(item);
            return value == null ? "" : ((String) value).toLowerCase(Locale.ROOT);
        } catch (Throwable t) { return ""; }
    }

    private static void hookHome(ClassLoader cl) {
        try {
            Class<?> home = XposedHelpers.findClass("com.ucpro.feature.homepage.HomePage", cl);
            hideHomeGetter(home, "getAiAgentTaskFloatPanel", "ai");
            hideHomeGetter(home, "getChatGuideV2BubbleView", "ai");
            // DualModeWidget is the mode switch button. Only hide the indicator.
            hideHomeGetter(home, "getDualModeIndicator", "dots");
            hookExact(home, "getNavigationView", View.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (flag("cloud") && param.getResult() instanceof View) {
                        View nav = (View) param.getResult();
                        nav.post(() -> installBottomNavigation(nav));
                    }
                }
            });
            hookExact(home, "dispatchTouchEvent", boolean.class, new XC_MethodHook() {
                final WeakHashMap<View, float[]> starts = new WeakHashMap<>();

                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    View view = (View) param.thisObject;
                    MotionEvent event = (MotionEvent) param.args[0];
                    int action = event.getActionMasked();
                    if (!flag("swipe") || event.getPointerCount() != 1) {
                        starts.remove(view);
                        return;
                    }
                    if (action == MotionEvent.ACTION_DOWN) {
                        starts.put(view, new float[]{event.getX(), event.getY(), 0f});
                        return;
                    }
                    float[] start = starts.get(view);
                    if (start == null) return;
                    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)
                        starts.remove(view);
                    if (start[2] != 0f) {
                        param.setResult(true);
                    } else if (action == MotionEvent.ACTION_MOVE) {
                        float dx = event.getX() - start[0], dy = event.getY() - start[1];
                        int slop = android.view.ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
                        if (dx < -slop && Math.abs(dx) > 1.15f * Math.abs(dy)) {
                            start[2] = 1f;
                            MotionEvent cancel = MotionEvent.obtain(event);
                            cancel.setAction(MotionEvent.ACTION_CANCEL);
                            param.setObjectExtra("quarkkill.touch_cancel", cancel);
                            param.args[0] = cancel;
                        }
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object cancel = param.getObjectExtra("quarkkill.touch_cancel");
                    if (cancel instanceof MotionEvent) {
                        ((MotionEvent) cancel).recycle();
                        if (!param.hasThrowable()) param.setResult(true);
                    }
                }
            }, MotionEvent.class);
        } catch (Throwable t) { log("homepage class unavailable " + t); }
    }

    private static void hideHomeGetter(Class<?> home, String name, String key) {
        for (Method method : home.getDeclaredMethods()) {
            if (!name.equals(method.getName()) || method.getParameterCount() != 0 ||
                method.isBridge() || !View.class.isAssignableFrom(method.getReturnType())) continue;
            hookExact(home, name, method.getReturnType(), new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param) {
                    if (flag(key) && param.getResult() instanceof View)
                        hideView((View) param.getResult(), key);
                }
            });
            return;
        }
        log(home.getName() + "#" + name + " unavailable");
    }

    private static final WeakHashMap<View, Boolean> BOTTOM_NAV_OBSERVERS = new WeakHashMap<>();

    private static void installBottomNavigation(View nav) {
        if (nav == null || !flag("cloud")) return;
        scanBottomNavigation(nav, 0);
        if (BOTTOM_NAV_OBSERVERS.containsKey(nav)) return;
        BOTTOM_NAV_OBSERVERS.put(nav, Boolean.TRUE);
        nav.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,oright,ob) -> scanBottomNavigation(v,0));
    }

    private static void scanBottomNavigation(View v, int depth) {
        if (v == null || depth > 18 || v instanceof WebView || !flag("cloud")) return;
        String label = "";
        CharSequence cd = v.getContentDescription();
        if (cd != null) label = cd.toString().trim();
        if (label.isEmpty() && v instanceof TextView) {
            CharSequence text = ((TextView)v).getText();
            if (text != null) label = text.toString().trim();
        }
        if ("网盘".equals(label) || "夸克网盘".equals(label) ||
            "云盘".equals(label) || "clouddrive".equalsIgnoreCase(label)) {
            if (flag("cloud")) {
                View target = bottomNavItem(v);
                hideView(target, "cloud");
            }
        }

        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup)v;
            for (int i=0;i<g.getChildCount();i++) scanBottomNavigation(g.getChildAt(i),depth+1);
        }
    }

    private static View bottomNavItem(View v) {
        View current = v;
        for (int i=0;i<3;i++) {
            if (!(current.getParent() instanceof View)) break;
            View parent = (View)current.getParent();
            if (parent.isClickable() || parent.isLongClickable()) return parent;
            if (parent instanceof ViewGroup && ((ViewGroup)parent).getChildCount()>3) break;
            current = parent;
        }
        return current;
    }

    private static void hookSearchBar(ClassLoader loader) {
        try {
            String homepage = "com.ucpro.feature.homepage.";
            Class<?> home = XposedHelpers.findClass(homepage + "HomePage", loader);
            Class<?> searchBar = XposedHelpers.findClass(homepage + "widget.AbsHomeSearchBar", loader);
            Method getSearchBar = home.getDeclaredMethod("getSearchBar");
            Method plus = searchBar.getDeclaredMethod("getAiPickSpeaker");
            Method voice = searchBar.getDeclaredMethod("getMVoiceContainer");
            Method camera = searchBar.getDeclaredMethod("getMCameraContainer");
            Method nav = home.getDeclaredMethod("getNavigationView");
            for (Method getter : new Method[]{getSearchBar, plus, voice, camera, nav}) {
                if (!View.class.isAssignableFrom(getter.getReturnType()))
                    throw new NoSuchMethodException(getter.getName());
                getter.setAccessible(true);
            }
            // Resolve each control by its own accessor. In 1195 getPickImageView
            // returns the search picker (the plus tile), rather than the camera.
            hookExact(home, "onLayout", void.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam param)
                        throws ReflectiveOperationException {
                    if (param.hasThrowable() || !flag("enabled")) return;
                    boolean hidePlus = flag("plus"), hideVoice = flag("voice"), hideCamera = flag("camera");
                    if (hidePlus || hideVoice || hideCamera) {
                        Object bar = getSearchBar.invoke(param.thisObject);
                        if (searchBar.isInstance(bar)) {
                            if (hidePlus) hideSearchControl(plus, bar, "plus");
                            if (hideVoice) hideSearchControl(voice, bar, "voice");
                            if (hideCamera) hideSearchControl(camera, bar, "camera");
                        }
                    }
                    if (flag("cloud")) {
                        View navigation = (View) nav.invoke(param.thisObject);
                        if (navigation != null) installBottomNavigation(navigation);
                    }
                }
            }, boolean.class, int.class, int.class, int.class, int.class);
        } catch (Throwable t) { log("search-box filter unavailable " + t); }
    }

    private static void hideSearchControl(Method getter, Object searchBar, String key) {
        try {
            Object view = getter.invoke(searchBar);
            if (view instanceof View) hideView((View) view, key);
        } catch (Throwable t) { log("search-box " + key + " failed " + t.getClass().getSimpleName()); }
    }

    // Inject a single shortcut into Quark's native settings list, not the home page.
    private static final java.util.WeakHashMap<Activity, Boolean> SETTINGS_WATCHERS =
        new java.util.WeakHashMap<>();
    private static final int SETTINGS_ENTRY_ID = 0x5a711e;
    private static void hookSettingsEntry(ClassLoader cl) {
        try {
            Class<?> main = XposedHelpers.findClass("com.ucpro.MainActivity", cl);
            // MainActivity inherits onResume from Activity in 1195.
            hookExact(Activity.class, "onResume", void.class, new XC_MethodHook() {
                @Override protected void afterHookedMethod(MethodHookParam p) {
                    if (p.hasThrowable() || !main.isInstance(p.thisObject) || !flag("enabled")) return;
                    Activity activity = (Activity) p.thisObject;
                    View decor = activity.getWindow().getDecorView();
                    if (SETTINGS_WATCHERS.containsKey(activity)) return;
                    SETTINGS_WATCHERS.put(activity, true);
                    final long[] lastScan = {0L};
                    ViewTreeObserver.OnGlobalLayoutListener listener = () -> {
                        long now = android.os.SystemClock.uptimeMillis();
                        if (now - lastScan[0] < 500L) return;
                        lastScan[0] = now;
                        if (!activity.isFinishing() && !activity.isDestroyed())
                            insertSettingsShortcut(activity, decor);
                    };
                    decor.getViewTreeObserver().addOnGlobalLayoutListener(listener);
                    decor.post(() -> insertSettingsShortcut(activity, decor));
                }
            });
        } catch (Throwable t) { log("settings entry hook failed " + t); }
    }

    private static View findExactLabel(View node, String target, int depth) {
        if (node == null || depth > 30 || node instanceof WebView) return null;
        if (node instanceof TextView && target.contentEquals(((TextView) node).getText()))
            return node;
        if (node instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) node;
            for (int i = 0; i < group.getChildCount(); i++) {
                View found = findExactLabel(group.getChildAt(i), target, depth + 1);
                if (found != null) return found;
            }
        }
        return null;
    }

    private static int settingsDp(Activity activity, float dp) {
        return (int) (dp * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static void insertSettingsShortcut(Activity activity, View decor) {
        if (!flag("enabled")) {
            View entry = decor.findViewById(SETTINGS_ENTRY_ID);
            if (entry != null && entry.getParent() instanceof ViewGroup)
                ((ViewGroup) entry.getParent()).removeView(entry);
            return;
        }
        try {
            // Both labels are required to avoid injecting into unrelated screens.
            View account = findExactLabel(decor, "账号与安全", 0);
            View browsing = findExactLabel(decor, "搜索与浏览", 0);
            if (account == null || browsing == null || !account.isShown() || !browsing.isShown())
                return;
            ViewGroup parent = (ViewGroup) account.getParent();
            // Climb to the direct settings-list item owned by a vertical LinearLayout.
            while (parent != null && !(parent instanceof android.widget.LinearLayout
                    && ((android.widget.LinearLayout) parent).getOrientation()
                       == android.widget.LinearLayout.VERTICAL
                    && parent.indexOfChild(account) >= 0)) {
                if (!(parent.getParent() instanceof ViewGroup)) break;
                account = parent;
                parent = (ViewGroup) parent.getParent();
            }
            if (!(parent instanceof android.widget.LinearLayout)) return;
            android.widget.LinearLayout list = (android.widget.LinearLayout) parent;
            int position = list.indexOfChild(account);
            if (position < 0 || list.findViewById(SETTINGS_ENTRY_ID) != null) return;
            // Only inject if the settings labels belong to the same section.
            View check = browsing;
            boolean sameSection = false;
            while (check != null) {
                if (check == list) { sameSection = true; break; }
                if (!(check.getParent() instanceof View)) break;
                check = (View) check.getParent();
            }
            if (!sameSection) return;
            android.widget.TextView entry = new android.widget.TextView(activity);
            entry.setId(SETTINGS_ENTRY_ID);
            entry.setText("Quark Kill 精简设置   ›");
            entry.setTextSize(16f);
            entry.setTextColor(0xff252b36);
            entry.setGravity(android.view.Gravity.CENTER_VERTICAL);
            entry.setPadding(settingsDp(activity, 20), 0, settingsDp(activity, 20), 0);
            entry.setBackgroundResource(android.R.drawable.list_selector_background);
            entry.setOnClickListener(v -> {
                try {
                    if (!flag("enabled")) return;
                    android.content.Intent intent = new android.content.Intent();
                    intent.setClassName("dev.quark.kill.panel", "dev.quark.kill.SettingsActivity");
                    activity.startActivity(intent);
                } catch (Throwable t) { log("settings entry launch failed " + t); }
            });
            list.addView(entry, position, new android.widget.LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, settingsDp(activity, 56)));
        } catch (Throwable t) { log("settings entry insertion failed " + t); }
    }

    private static boolean blockedHost(String host) {
        if (host == null) return false;
        String h = host.toLowerCase(Locale.ROOT);
        if (h.endsWith(".")) h = h.substring(0, h.length() - 1);
        return "doubleclick.net".equals(h) || h.endsWith(".doubleclick.net") ||
               "googlesyndication.com".equals(h) || h.endsWith(".googlesyndication.com") ||
               "googleadservices.com".equals(h) || h.endsWith(".googleadservices.com") ||
               "adnxs.com".equals(h) || h.endsWith(".adnxs.com") ||
               "taboola.com".equals(h) || h.endsWith(".taboola.com") ||
               "outbrain.com".equals(h) || h.endsWith(".outbrain.com") ||
               "track.uc.cn".equals(h) ||
               "sense-arrival.sm.cn".equals(h);
    }

    private static void hookNetwork() {
        // Native browser resolvers and clients may use different request paths.
        XC_MethodHook dns = new XC_MethodHook() {
            @Override protected void beforeHookedMethod(MethodHookParam p) {
                String host = (String) p.args[0];
                if (!flag("ad_dns") || !blockedHost(host)) return;
                if (DNS_BLOCKS.incrementAndGet() <= 10) log("blocked known ad DNS host");
                p.setThrowable(new UnknownHostException(host));
            }
        };
        // getByName delegates to the same resolver on Android. Hook the public paths
        // separately to cover both calls, with one hook per exact method.
        hookExact(InetAddress.class, "getAllByName", InetAddress[].class, dns, String.class);
        hookExact(InetAddress.class, "getByName", InetAddress.class, dns, String.class);
        hookExact(WebViewClient.class, "shouldInterceptRequest", WebResourceResponse.class,
            new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam p) {
                    if (!flag("web_ads") || !(p.args[1] instanceof WebResourceRequest)) return;
                    WebResourceRequest request = (WebResourceRequest) p.args[1];
                    android.net.Uri uri = request.getUrl();
                    if (request.isForMainFrame() || uri == null ||
                        (!"https".equalsIgnoreCase(uri.getScheme()) &&
                         !"http".equalsIgnoreCase(uri.getScheme())) || !blockedHost(uri.getHost())) return;
                    if (WEB_BLOCKS.incrementAndGet() <= 10) log("blocked known ad WebView subresource");
                    p.setResult(new WebResourceResponse("text/plain", "UTF-8",
                        new ByteArrayInputStream(new byte[0])));
                }
            }, WebView.class, WebResourceRequest.class);
    }

    private static void hookMainMenuRows(ClassLoader loader) {
        try {
            Class<?> panel = XposedHelpers.findClass(
                "com.ucpro.feature.mainmenu.MenuContentPanel", loader);
            Class<?> item = XposedHelpers.findClass("com.ucpro.feature.mainmenu.e", loader);
            Class<?> row = java.lang.reflect.Array.newInstance(item, 0).getClass();
            Method itemId = item.getMethod("k");
            hookExact(panel, "d", ViewGroup.class, new XC_MethodHook() {
                @Override protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.args[0] instanceof Object[]) || !flag("novel")) return;
                    Object[] items = (Object[]) param.args[0];
                    Object[] filtered = items.clone();
                    int kept = 0;
                    try {
                        for (Object entry : items) {
                            // Both 1195 menu variants use action 0x34 for the novel shortcut.
                            if (entry != null && ((Integer) itemId.invoke(entry)) == 0x34) continue;
                            filtered[kept++] = entry;
                        }
                    } catch (ReflectiveOperationException e) {
                        log("quick-menu action lookup failed " + e.getClass().getSimpleName());
                        return;
                    }
                    if (kept != items.length) {
                        param.args[0] = java.util.Arrays.copyOf(filtered, kept);
                        param.setObjectExtra("quarkkill.menu.kept", kept);
                        log("removed novel action before binding");
                    }
                }

                @Override protected void afterHookedMethod(MethodHookParam param) {
                    Object kept = param.getObjectExtra("quarkkill.menu.kept");
                    Object result = param.getResult();
                    if (!flag("novel") || !(kept instanceof Integer) || (Integer) kept <= 0 ||
                        !(result instanceof ViewGroup)) return;
                    try {
                        XposedHelpers.callMethod(result, "setMaxItemCount", kept);
                    } catch (Throwable t) { log("menu row spacing failed " + t); }
                }
            }, row);
        } catch (Throwable t) { log("main menu row filter unavailable " + t); }
    }

}
