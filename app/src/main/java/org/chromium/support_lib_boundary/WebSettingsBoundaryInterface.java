package org.chromium.support_lib_boundary;

/** The part of WebView's public add-on interface that we use (see Engine). Names must not change. */
public interface WebSettingsBoundaryInterface {
    void setBackForwardCacheEnabled(boolean enabled);

    void setBackForwardCacheSettingsMaxPagesInCache(int pages);

    int getBackForwardCacheSettingsMaxPagesInCache();

    void setBackForwardCacheSettingsTimeout(long seconds);

    long getBackForwardCacheSettingsTimeout();
}
