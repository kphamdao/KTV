package org.chromium.support_lib_boundary;

import android.webkit.WebView;

import java.lang.reflect.InvocationHandler;

/** The part of WebView's public add-on interface that we use (see Engine). Names must not change. */
public interface WebViewProviderFactoryBoundaryInterface {
    InvocationHandler createWebView(WebView webview);

    InvocationHandler getWebkitToCompatConverter();

    String[] getSupportedFeatures();
}
