package org.chromium.support_lib_boundary;

import java.lang.reflect.InvocationHandler;

/** The part of WebView's public add-on interface that we use (see FrameGuard). Names must not change. */
public interface WebViewProviderBoundaryInterface {
    InvocationHandler addDocumentStartJavaScript(String script, String[] allowedOriginRules);
}
