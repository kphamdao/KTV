package com.familybrowser.tv;

import android.os.Build;
import android.util.Log;
import android.webkit.WebView;

import org.chromium.support_lib_boundary.ProfileBoundaryInterface;
import org.chromium.support_lib_boundary.WebSettingsBoundaryInterface;
import org.chromium.support_lib_boundary.WebViewProviderBoundaryInterface;
import org.chromium.support_lib_boundary.WebViewProviderFactoryBoundaryInterface;
import org.chromium.support_lib_boundary.WebkitToCompatConverterBoundaryInterface;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * What the TV's web engine can do beyond Android's own calls: a script in every frame before the page's own, pages kept
 * alive for Back, a head start on opening a site.
 *
 * WebView offers these through the interface that Google's own androidx.webkit library uses. Calling it directly keeps
 * the app free of extra libraries. A TV whose WebView is too old for one of them works as before, without it.
 */
final class Engine {
    private static WebViewProviderFactoryBoundaryInterface factory;
    private static Set<String> features;                       // null until asked for

    private Engine() {}

    /** Can the engine do this (a feature's name in androidx.webkit)? */
    private static boolean can(String feature) {
        if (features == null) {
            features = Collections.emptySet();
            if (Build.VERSION.SDK_INT < 28) return false;
            try {
                InvocationHandler h = (InvocationHandler) Class
                        .forName("org.chromium.support_lib_glue.SupportLibReflectionUtil", false, WebView.getWebViewClassLoader())
                        .getDeclaredMethod("createWebViewProviderFactory").invoke(null);
                factory = cast(WebViewProviderFactoryBoundaryInterface.class, h);
                features = new HashSet<>(Arrays.asList(factory.getSupportedFeatures()));
            } catch (Exception | LinkageError e) {
                factory = null;                                // an old WebView: Android's own calls only
            }
        }
        // (A test version of the engine marks what isn't final yet with ":dev".)
        return factory != null && (features.contains(feature) || features.contains(feature + ":dev"));
    }

    /** Runs a script in every frame of every page, before the page's own scripts. False: this WebView can't. */
    static boolean runEverywhere(WebView w, String script) {
        can("");                                               // (asks the engine, the first time)
        if (factory == null) return false;
        try {
            return provider(w).addDocumentStartJavaScript(script, new String[]{"*"}) != null;
        } catch (Exception | LinkageError e) {
            return failed("script in every frame", e);
        }
    }

    /**
     * Back shows the page as it was left, at once, instead of loading it again: the last pages stay alive (asleep) for
     * a while. The engine lets go of them by itself when memory is short.
     */
    static boolean keepPages(WebView w, int pages, long seconds) {
        if (!can("BACK_FORWARD_CACHE")) return false;
        try {
            WebSettingsBoundaryInterface s = cast(WebSettingsBoundaryInterface.class,
                    cast(WebkitToCompatConverterBoundaryInterface.class, factory.getWebkitToCompatConverter()).convertSettings(w.getSettings()));
            s.setBackForwardCacheEnabled(true);
            try {
                Log.d("KBrowser", "kept pages, the engine's own: " + s.getBackForwardCacheSettingsMaxPagesInCache()
                        + " for " + s.getBackForwardCacheSettingsTimeout());
                s.setBackForwardCacheSettingsMaxPagesInCache(pages);
                s.setBackForwardCacheSettingsTimeout(seconds);
            } catch (Exception | LinkageError e) {
                failed("say in how many pages to keep", e);    // the engine's own number, then
            }
            return true;
        } catch (Exception | LinkageError e) {
            return failed("pages kept for Back", e);
        }
    }

    /** Starts the engine's page process now, so the first page doesn't wait for it. */
    static void warmUp(WebView w) {
        if (!can("WARM_UP_RENDERER_PROCESS") || !can("MULTI_PROFILE")) return;
        try {
            profile(w).warmUpRendererProcess();
        } catch (Exception | LinkageError e) {
            failed("warm-up", e);
        }
    }

    /** Connects to a site (its address looked up, the secure line set up), nothing more: no page is asked for. */
    static boolean connect(WebView w, String url) {
        if (!can("PRECONNECT") || !can("MULTI_PROFILE")) return false;
        try {
            profile(w).preconnect(url);
            return true;
        } catch (Exception | LinkageError e) {
            return failed("connecting ahead", e);
        }
    }

    private static boolean failed(String what, Throwable e) {
        Log.i("KBrowser", "web engine: no " + what + " (" + (e instanceof java.lang.reflect.UndeclaredThrowableException
                || e instanceof InvocationTargetException ? e.getCause() : e) + ")");
        return false;
    }

    private static WebViewProviderBoundaryInterface provider(WebView w) {
        return cast(WebViewProviderBoundaryInterface.class, factory.createWebView(w));
    }

    private static ProfileBoundaryInterface profile(WebView w) {
        return cast(ProfileBoundaryInterface.class, provider(w).getProfile());
    }

    private static <T> T cast(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(Engine.class.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
