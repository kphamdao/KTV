// Stand-in for Google's video-ad kit. It answers every ad request with the ordinary
// "there is no ad available right now" reply, so players go straight to the video.
(function () {
  'use strict';
  if (window.google && window.google.ima && window.google.ima.VERSION) return;
  window.google = window.google || {};

  class Events {
    constructor() { this.handlers = new Map(); }
    addEventListener(types, fn, capture, scope) {
      for (const t of Array.isArray(types) ? types : [types]) {
        if (!this.handlers.has(t)) this.handlers.set(t, []);
        this.handlers.get(t).push([fn, scope]);
      }
    }
    removeEventListener(types, fn) {
      for (const t of Array.isArray(types) ? types : [types]) {
        this.handlers.set(t, (this.handlers.get(t) || []).filter(h => h[0] !== fn));
      }
    }
    _send(event) {
      for (const [fn, scope] of this.handlers.get(event.type) || []) {
        try { fn.call(scope || this, event); } catch (e) { console.error(e); }
      }
    }
  }

  const keys = names => Object.freeze(Object.fromEntries(names.map(n => [n, n])));
  const camel = names => Object.freeze(Object.fromEntries(names.map(
      n => [n, n.toLowerCase().replace(/_(.)/g, (m, c) => c.toUpperCase())])));

  class AdError extends Error {
    constructor() { super('The VAST response document is empty.'); }
    getErrorCode() { return 1009; }
    getVastErrorCode() { return 1009; }
    getType() { return 'adLoadError'; }
    getMessage() { return this.message; }
    getInnerError() { return null; }
    toString() { return 'AdError 1009: ' + this.message; }
  }
  AdError.ErrorCode = { VAST_EMPTY_RESPONSE: 1009, UNKNOWN_ERROR: 900, ADS_REQUEST_NETWORK_ERROR: 1012, VIDEO_PLAY_ERROR: 400, VAST_NO_ADS_AFTER_WRAPPER: 303, AUTOPLAY_DISALLOWED: 1205 };
  AdError.Type = { AD_LOAD: 'adLoadError', AD_PLAY: 'adPlayError' };

  class AdErrorEvent {
    constructor(context) { this.type = 'adError'; this.error = new AdError(); this.context = context; }
    getError() { return this.error; }
    getUserRequestContext() { return this.context || {}; }
  }
  AdErrorEvent.Type = { AD_ERROR: 'adError' };

  class AdEvent { constructor(type) { this.type = type; } getAd() { return null; } getAdData() { return {}; } }
  AdEvent.Type = camel(['AD_BREAK_READY', 'AD_BUFFERING', 'AD_CAN_PLAY', 'AD_METADATA', 'AD_PROGRESS', 'ALL_ADS_COMPLETED', 'CLICK', 'COMPLETE', 'CONTENT_PAUSE_REQUESTED', 'CONTENT_RESUME_REQUESTED', 'DURATION_CHANGE', 'EXPANDED_CHANGED', 'FIRST_QUARTILE', 'IMPRESSION', 'INTERACTION', 'LINEAR_CHANGED', 'LOADED', 'LOG', 'MIDPOINT', 'PAUSED', 'RESUMED', 'SKIPPABLE_STATE_CHANGED', 'SKIPPED', 'STARTED', 'THIRD_QUARTILE', 'USER_CLOSE', 'VIDEO_CLICKED', 'VIDEO_ICON_CLICKED', 'VIEWABLE_IMPRESSION', 'VOLUME_CHANGED', 'VOLUME_MUTED']);

  class AdsManagerLoadedEvent { getAdsManager() { return new AdsManager(); } getUserRequestContext() { return {}; } }
  AdsManagerLoadedEvent.Type = { ADS_MANAGER_LOADED: 'adsManagerLoaded' };

  class AdsManager extends Events {
    collapse() {} configureAdsManager() {} destroy() {} discardAdBreak() {} expand() {} focus() {}
    getAdSkippableState() { return false; } getCuePoints() { return []; } getCurrentAd() { return null; }
    getRemainingTime() { return 0; } getVolume() { return 1; } init() {} isCustomClickTrackingUsed() { return false; }
    isCustomPlaybackUsed() { return false; } pause() {} resize() {} resume() {} setVolume() {} skip() {}
    start() { this._send(new AdEvent('contentResumeRequested')); this._send(new AdEvent('allAdsCompleted')); }
    stop() {} updateAdsRenderingSettings() {}
  }

  class ImaSdkSettings {
    constructor() { return anything(this); }
  }
  ImaSdkSettings.VpaidMode = { DISABLED: 0, ENABLED: 1, INSECURE: 2 };
  ImaSdkSettings.CompanionBackfillMode = { ALWAYS: 'always', ON_MASTER_AD: 'on_master_ad' };

  // Accepts any setX() call and answers any getX()/isX() call with a harmless value.
  function anything(target) {
    return new Proxy(target, {
      get(t, k) {
        if (k in t || typeof k === 'symbol') return t[k];
        if (/^(set|add|use|enable|disable|destroy|initialize)/.test(k)) return function () {};
        if (/^is/.test(k)) return () => false;
        if (/^get/.test(k)) return () => '';
        return undefined;
      }
    });
  }

  class AdsLoader extends Events {
    contentComplete() {} destroy() {} getVersion() { return ima.VERSION; }
    getSettings() { return ima.settings; }
    requestAds(request, context) {
      setTimeout(() => this._send(new AdErrorEvent(context)), 0);
    }
  }

  class AdDisplayContainer { initialize() {} destroy() {} }
  class AdsRequest { setAdWillAutoPlay() {} setAdWillPlayMuted() {} setContinuousPlayback() {} }
  class AdsRenderingSettings {}
  class CompanionAdSelectionSettings {}
  CompanionAdSelectionSettings.CreativeType = { ALL: 'All', FLASH: 'Flash', IMAGE: 'Image' };
  CompanionAdSelectionSettings.ResourceType = { ALL: 'All', HTML: 'Html', IFRAME: 'IFrame', STATIC: 'Static' };
  CompanionAdSelectionSettings.SizeCriteria = { IGNORE: 'IgnoreSize', SELECT_EXACT_MATCH: 'SelectExactMatch', SELECT_NEAR_MATCH: 'SelectNearMatch' };

  const ima = {
    VERSION: '3.700.0',
    AdDisplayContainer, AdError, AdErrorEvent, AdEvent, AdsLoader, AdsManager, AdsManagerLoadedEvent,
    AdsRenderingSettings, AdsRequest, CompanionAdSelectionSettings, ImaSdkSettings,
    AdCuePoints: class { getCuePoints() { return []; } },
    AdPodInfo: class { getAdPosition() { return 1; } getTotalAds() { return 0; } getPodIndex() { return 0; } getTimeOffset() { return 0; } getMaxDuration() { return 0; } getIsBumper() { return false; } },
    UniversalAdIdInfo: class { getAdIdRegistry() { return ''; } getAdIdValue() { return ''; } },
    UiElements: { AD_ATTRIBUTION: 'adAttribution', COUNTDOWN: 'countdown' },
    ViewMode: { NORMAL: 'normal', FULLSCREEN: 'fullscreen' },
    OmidAccessMode: { DOMAIN: 'domain', FULL: 'full', LIMITED: 'limited' },
    OmidVerificationVendor: { GOOGLE: 1, 1: 'GOOGLE', OTHER: 0, 0: 'OTHER' },
    dai: { api: { StreamManager: Events, StreamEvent: { Type: keys(['LOADED', 'ERROR', 'AD_BREAK_STARTED', 'AD_BREAK_ENDED', 'STREAM_INITIALIZED']) } } },
    disableCompanionAds() {}
  };
  ima.settings = new ImaSdkSettings();
  window.google.ima = ima;
})();
