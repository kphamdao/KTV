package com.familybrowser.tv;

import android.os.Build;
import android.webkit.WebView;

import org.chromium.support_lib_boundary.WebViewProviderBoundaryInterface;
import org.chromium.support_lib_boundary.WebViewProviderFactoryBoundaryInterface;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;

/**
 * Runs a script in every frame of every page, before the page's own scripts.
 *
 * Android has no direct call for this, but WebView offers it through the interface that
 * Google's own androidx.webkit library uses. Calling it directly keeps the app free of
 * extra libraries. If a TV's WebView doesn't offer it, everything else still works.
 */
final class FrameGuard {
    private FrameGuard() {}

    static boolean install(WebView webView, String script) {
        if (Build.VERSION.SDK_INT < 28) return false;
        try {
            ClassLoader loader = WebView.getWebViewClassLoader();
            InvocationHandler factory = (InvocationHandler) Class
                    .forName("org.chromium.support_lib_glue.SupportLibReflectionUtil", false, loader)
                    .getDeclaredMethod("createWebViewProviderFactory").invoke(null);
            InvocationHandler provider = cast(WebViewProviderFactoryBoundaryInterface.class, factory).createWebView(webView);
            return cast(WebViewProviderBoundaryInterface.class, provider)
                    .addDocumentStartJavaScript(script, new String[]{"*"}) != null;
        } catch (Exception | LinkageError e) {
            return false;
        }
    }

    private static <T> T cast(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(FrameGuard.class.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
