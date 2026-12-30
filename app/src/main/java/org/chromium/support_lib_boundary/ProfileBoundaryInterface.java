package org.chromium.support_lib_boundary;

/** The part of WebView's public add-on interface that we use (see Engine). Names must not change. */
public interface ProfileBoundaryInterface {
    void preconnect(String url);

    void warmUpRendererProcess();
}
