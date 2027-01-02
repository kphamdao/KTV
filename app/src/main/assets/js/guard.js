// The guard. Runs in every frame of every page, before the page's own scripts.
// It stops pop-ups, lets clicks through invisible layers, removes fake boxes,
// and lets the app control videos inside frames. TOKEN is replaced by the app.
(function () {
  'use strict';
  var T = 'TOKEN';
  if (window[T]) return;
  var isTop = window === window.top, off = false, me = Math.random().toString(36).slice(2);
  var found = { popups: 0, shields: 0, boxes: 0, again: false, fakePage: false };
  var lastTap = -1e9, lastTarget = null, lastX = 0, lastY = 0, killed = [], swallowUntil = 0;
  var clock = function () { return performance.now(); };
  var send = function (w, m) { m.t = T; try { w.postMessage(m, '*'); } catch (e) { /* frame gone */ } };
  var note = function (what, n) {
    if (isTop) { if (what === 'again' || what === 'fakePage') found[what] = true; else found[what] += n || 1; }
    else send(window.top, { r: what, n: n || 1 });
  };
  var site = function (host) {
    var p = host.split('.'), n = p.length;
    return n > 2 && p[n - 1].length === 2 && /^(co|com|org|net|gov|ac|edu)$/.test(p[n - 2]) ? p.slice(-3).join('.') : p.slice(-2).join('.');
  };
  var foreign = function (url) {
    try { var u = new URL(url, location.href); return /^https?:$/.test(u.protocol) && site(u.hostname) !== site(location.hostname); } catch (e) { return false; }
  };

  // ---------------------------------------------------------------- looking original
  // Bot checks (Cloudflare's, on StreamEast) read built-in functions' source the strict way and turn away browsers
  // where some were replaced. So what this guard replaces reads like the original: "[native code]", with the
  // original name and length. (The Apple TV's remote.js did this for the guard until now; it leaves alone what
  // already looks original.)
  var realToString = Function.prototype.toString, disguised = new WeakMap();
  function looksNative(f, name, length) {
    try {
      disguised.set(f, 'function ' + name + '() {\n    [native code]\n}');
      if (f.name !== name) Object.defineProperty(f, 'name', { value: name, configurable: true });
      if (length !== undefined && f.length !== length) Object.defineProperty(f, 'length', { value: length, configurable: true });
    } catch (e) { /* frozen */ }
    return f;
  }
  var toString = function toString() {
    if (disguised.has(this)) return disguised.get(this);
    return realToString.call(this);
  };
  looksNative(toString, 'toString', 0);
  try { Object.defineProperty(Function.prototype, 'toString', { value: toString, writable: true, configurable: true }); } catch (e) { /* locked */ }

  // ---------------------------------------------------------------- notification requests
  // The TV's web view has no notifications at all, and pages written for phones then stop with
  // an error halfway through starting up. They get a polite, permanent "no" instead.
  if (!window.Notification) {
    var no = function () { throw new TypeError('Notifications are not available'); };
    no.permission = 'denied';
    no.maxActions = 0;
    no.requestPermission = function (answer) {
      if (typeof answer === 'function') setTimeout(function () { answer('denied'); }, 0);
      return Promise.resolve('denied');
    };
    looksNative(no, 'Notification', 1);
    looksNative(no.requestPermission, 'requestPermission', 0);
    try { Object.defineProperty(window, 'Notification', { value: no, writable: true, configurable: true }); } catch (e) { /* the page locked it */ }
  }

  // ---------------------------------------------------------------- pop-ups
  // Scripts get a make-believe window, so they believe their ad opened and move on.
  function decoy() {
    var nothing = function () {}, closed = false;
    var place = new Proxy({ href: 'about:blank', replace: nothing, assign: nothing, reload: nothing, toString: function () { return 'about:blank'; } }, { set: function () { return true; } });
    var page = { write: nothing, writeln: nothing, open: nothing, close: nothing, body: {}, head: {}, documentElement: {}, createElement: function () { return {}; }, addEventListener: nothing, readyState: 'complete' };
    return new Proxy({}, {
      get: function (t, k) {
        if (k === 'closed') return closed;
        if (k === 'location') return place;
        if (k === 'document') return page;
        if (k === 'opener' || k === Symbol.toPrimitive) return null;
        if (k === 'close') return function () { closed = true; };
        if (k === 'innerWidth' || k === 'outerWidth') return innerWidth;
        if (k === 'innerHeight' || k === 'outerHeight') return innerHeight;
        if (/^(focus|blur|postMessage|addEventListener|removeEventListener|moveTo|moveBy|resizeTo|resizeBy|stop|print|scroll)/.test(String(k))) return nothing;
        return undefined;
      },
      set: function () { return true; }
    });
  }
  function popup() {
    note('popups');
    // The click that caused it: if it hit a floating box (a fake play button, a banner's fake X), remove that box.
    if (clock() - lastTap < 1500 && lastTarget) {
      var b = floating(lastTarget);
      if (b) { b.style.setProperty('display', 'none', 'important'); note('boxes'); lastTarget = null; unlock(); }
    }
  }
  function replace(object, name, make) {
    var real = object[name];
    if (typeof real !== 'function') return;
    var fake = looksNative(make(real), name, real.length);
    try { Object.defineProperty(object, name, { value: fake, writable: true, configurable: true }); } catch (e) { /* locked */ }
  }
  replace(window, 'open', function (real) {
    return function () { if (off) return real.apply(this, arguments); popup(); return decoy(); };
  });
  var newWindow = function (e) { return e.target && !/^_(self|top|parent)$/i.test(e.target); };
  var adLink = function (e) { return !off && e instanceof HTMLAnchorElement && newWindow(e) && foreign(e.href); };
  replace(HTMLElement.prototype, 'click', function (real) {
    return function () { if (adLink(this)) { popup(); return; } return real.apply(this, arguments); };
  });
  replace(EventTarget.prototype, 'dispatchEvent', function (real) {
    return function (ev) { if (ev && ev.type === 'click' && adLink(this)) { popup(); return true; } return real.apply(this, arguments); };
  });
  replace(HTMLFormElement.prototype, 'submit', function (real) {
    return function () { if (!off && newWindow(this) && foreign(this.action)) { popup(); return; } return real.apply(this, arguments); };
  });

  // ---------------------------------------------------------------- invisible layers over the player
  var area = function (r) { return Math.max(0, r.width) * Math.max(0, r.height); };
  var overlap = function (a, b) {
    var w = Math.min(a.right, b.right) - Math.max(a.left, b.left), h = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
    return w > 0 && h > 0 ? w * h : 0;
  };
  function opacity(e) {
    var o = 1;
    for (; e && e !== document.documentElement; e = e.parentElement) o *= +getComputedStyle(e).opacity;
    return o;
  }
  function drawn(e) {                                  // does this element show anything at all?
    var s = getComputedStyle(e), m = /rgba?\(([^)]+)\)/.exec(s.backgroundColor), a = m ? m[1].split(/[ ,\/]+/).filter(Boolean) : [];
    if (s.backgroundImage !== 'none' || (a.length > 3 ? +a[3] > 0.04 : a.length === 3)) return true;
    if ((e.innerText || '').trim() || /^(IMG|SVG|CANVAS|VIDEO|IFRAME|INPUT|BUTTON|OBJECT|EMBED)$/i.test(e.tagName)) return true;
    for (var k of ['::before', '::after']) { var c = getComputedStyle(e, k).content; if (c && !/^(none|normal|""|'')$/.test(c)) return true; }
    for (var i of e.querySelectorAll('img,svg,canvas,video,iframe,button,input,select,textarea,[role=button]')) {
      var r = i.getBoundingClientRect();
      if (r.width > 8 && r.height > 8) return true;
    }
    return false;
  }
  function shield(e, media) {
    if (!e || e === document.body || e === document.documentElement || e.id === T + 'c') return false;
    if (/^(VIDEO|IFRAME|EMBED|OBJECT|INPUT|TEXTAREA|SELECT|BUTTON)$/.test(e.tagName) || (media && e.contains(media))) return false;
    var r = e.getBoundingClientRect(), screen = { left: 0, top: 0, right: innerWidth, bottom: innerHeight, width: innerWidth, height: innerHeight };
    var base = media ? media.getBoundingClientRect() : screen;
    if (overlap(r, base) < 0.5 * Math.min(area(base), area(screen))) return false;
    var s = getComputedStyle(e), link = e.closest('a[href]');
    if (opacity(e) < 0.1) return e.querySelectorAll('button,input,svg,[role=button],[role=slider]').length < 2;   // not a player's fading buttons
    if (drawn(e)) return false;
    return !!(link && foreign(link.href)) || (+s.zIndex || 0) >= 1000
        || (s.position === 'fixed' && overlap(r, screen) > 0.8 * area(screen));
  }
  function floating(e) {
    var box = null;
    for (; e && e !== document.body && e !== document.documentElement; e = e.parentElement) {
      var s = getComputedStyle(e);
      if (/fixed|absolute|sticky/.test(s.position) && (+s.zIndex || 0) >= 5 && !e.querySelector('video') && !/^(VIDEO|IFRAME)$/.test(e.tagName)
          && ![].some.call(e.querySelectorAll('iframe'), function (f) { return area(f.getBoundingClientRect()) > 0.15 * innerWidth * innerHeight; })) box = e;
    }
    return box;
  }
  function unlock() {                                   // pages freeze scrolling while a box is open
    for (var e of [document.documentElement, document.body]) {
      if (e && /hidden|clip/.test(getComputedStyle(e).overflowY)) e.style.setProperty('overflow', 'auto', 'important');
    }
  }
  function press(ev) {
    if (off || !ev.isTrusted) return;
    var x = ev.clientX, y = ev.clientY, n = 0, list, media;
    lastTap = clock(); lastX = x; lastY = y; killed = []; found.again = false;
    for (var layer = 0; layer < 12; layer++) {
      list = document.elementsFromPoint(x, y);
      media = list.filter(function (e) { return /^(VIDEO|IFRAME|EMBED|OBJECT)$/.test(e.tagName); })[0] || null;
      var e = list[0];
      // Look at the element and its parents: the link around an empty box counts too.
      for (var d = 0; e && d < 3 && !shield(e, media); d++) e = e.parentElement && !(media && e.parentElement.contains(media)) ? e.parentElement : null;
      if (!e || !shield(e, media)) break;
      e.style.setProperty('pointer-events', 'none', 'important');
      for (var c of e.querySelectorAll('*')) c.style.setProperty('pointer-events', 'none', 'important');
      killed.push(e); n++;
    }
    lastTarget = list && list[0];
    if (n) {
      note('shields', n);
      swallowUntil = clock() + 900;
      ev.stopImmediatePropagation();
      goal = lastTarget;
      setTimeout(function () {                          // did the click reach what was underneath?
        if (!reached && document.activeElement !== media) { note('again'); }
      }, 320);
      reached = false;
    }
  }
  var reached = true, goal = null;                      // did the click get to what was underneath?
  function after(ev) {
    if (!ev.isTrusted || clock() > swallowUntil) return;
    if (killed.some(function (k) { return k === ev.target || k.contains(ev.target); })) ev.stopImmediatePropagation();
    else if (ev.type === 'click' && goal && (goal === ev.target || goal.contains(ev.target))) reached = true;
  }
  // ---------------------------------------------------------------- the app's own tap
  // While the app taps for full screen, every part of that tap is the guard's alone. Pages
  // can't see it, so an ad can't use it up first (then the browser would refuse full screen).
  // These listeners come before anything of the page, so they run first.
  var claim = null, claimUntil = 0, sheet = null;
  function claimed(ev) {
    if (!ev.isTrusted || clock() > claimUntil) return;
    ev.stopImmediatePropagation();
    if (ev.cancelable) ev.preventDefault();
    if (claim && /^(touchend|pointerup|mouseup|click)$/.test(ev.type)) {
      var t = claim; claim = null;
      claimUntil = clock() + 600;                       // the rest of this tap is swallowed too
      goFull(t);
    }
  }
  ['pointerdown', 'pointerup', 'touchstart', 'touchend', 'mousedown', 'mouseup', 'click', 'auxclick', 'contextmenu'].forEach(function (k) {
    window.addEventListener(k, claimed, { capture: true, passive: false });
  });
  window.addEventListener('pointerdown', press, true);
  ['touchstart', 'touchend', 'pointerup', 'mousedown', 'mouseup', 'click'].forEach(function (k) { window.addEventListener(k, after, true); });

  // ---------------------------------------------------------------- "Click Allow", fake updates, fake warnings
  var ALLOW = /\b(click|press|tap|hit|choose|select)\s+(on\s+)?(the\s+)?["'“”«]?\s*allow\b|\ballow\b[^.]{0,30}\b(notifications?|to (continue|watch|verify|play|access|confirm))/i;
  var UPDATE = /\b(player|flash|codec|browser|video|software)\b[^.]{0,30}\b(update|upgrade)\b[^.]{0,20}\b(required|needed|available|now)|\b(update|install|download)\b[^.]{0,30}\b(required )?to (watch|play|continue|view)|out ?of ?date|outdated (player|browser)/i;
  var SCARE = /\b(virus|malware|trojan|spyware)(es|s)?\b[^.]{0,40}\b(found|detected|infected)|\byour (device|tv|phone|computer|system)\b[^.]{0,30}\b(infected|hacked|at risk|damaged)|\byou('ve| have) (won|been selected)/i;
  var CAPTCHA = 'iframe[src*="recaptcha"],iframe[src*="hcaptcha"],iframe[src*="challenges.cloudflare"],script[src*="challenges.cloudflare"],script[src*="/recaptcha/"],script[src*="hcaptcha"],.cf-turnstile';
  var fake = function (text) { return text.length < 900 && !/cookie/i.test(text) && (ALLOW.test(text) || UPDATE.test(text) || SCARE.test(text)); };
  function sweep() {
    if (off || !document.body) return;
    var spots = [[.5, .5], [.5, .25], [.5, .75], [.25, .5], [.75, .5], [.5, .08], [.5, .94]];
    for (var p of spots) {
      var e = document.elementFromPoint(innerWidth * p[0], innerHeight * p[1]), b = e && floating(e);
      if (b && area(b.getBoundingClientRect()) > 0.03 * innerWidth * innerHeight && fake((b.innerText || '').trim()) && !b.querySelector(CAPTCHA)) {
        b.style.setProperty('display', 'none', 'important');
        note('boxes');
        unlock();
      }
    }
    if (isTop && !document.querySelector(CAPTCHA + ',video')) {
      var t = (document.body.innerText || '').trim();
      if (t.length > 8 && t.length < 500 && ALLOW.test(t) && !/cookie/i.test(t) && /robot|human|verify|continue|watch|18/i.test(t)) note('fakePage');
    }
  }
  function sweeps() { [300, 1500, 4000, 9000].forEach(function (d) { setTimeout(sweep, d); }); }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', sweeps); else sweeps();
  window.addEventListener('click', function () { setTimeout(sweep, 500); }, true);

  // ---------------------------------------------------------------- ad layers
  // An ad script on StreamEast lays a sheet over the whole page, or a box in a corner: a fake "I'm not a robot" check,
  // a fake code to type, an "Are you over 18?" adult ad, now and then one playing a video of its own ("Finds Under
  // $5"). Its words change every visit and its addresses are on no list; how it's built doesn't: a frame whose page
  // the script wrote itself (no address of its own), shut in (sandbox) or with that kind of wording, inside a layer
  // fixed on top of everything (z-index 100000 or more, put straight into the page). Such layers are taken away, and
  // again if they come back. Never a frame with an address of its own (a player, a real bot check), nor an open one
  // (no sandbox) with a video or a player's frame in it. Found on the Apple TV (its KTV 1.9.6 and 1.9.7,
  // remote.js) and ported here; the same rule, so one change reaches both. The app also sweeps (clearAds) just
  // before a video goes full screen.
  var BAIT = /robot|human|captcha|verif|over 18|18\+|adults? only|your age|security of (your |the )?connection|(click|press|tap)\s+\W?allow/i;
  function hasPlayer(e) { return !!(e && e.querySelector('video,embed,object,iframe[src^="http"],frame[src^="http"]')); }
  function adLayer(f) {
    var src = (f.getAttribute('src') || '').trim();
    if (src && !/^(about|javascript):/i.test(src)) return null;
    var r = f.getBoundingClientRect();
    if (r.width < 100 || r.height < 80) return null;           // not shown
    var layer = null;
    for (var e = f, d = 0; e && e !== document.body && e !== document.documentElement && d < 6; e = e.parentElement, d++) {
      var st = getComputedStyle(e);
      if (st.position === 'fixed' && (+st.zIndex || 0) >= 100000) layer = e;
    }
    if (!layer || (layer !== f && hasPlayer(layer))) return null;
    if (f.hasAttribute('sandbox')) return layer;
    var inside = null;
    try { inside = f.contentDocument && f.contentDocument.body; } catch (er) { /* closed to us */ }
    if (!inside || hasPlayer(inside)) return null;
    return BAIT.test(inside.innerText || '') ? layer : null;
  }
  function clearAdLayers() {
    if (off || document.fullscreenElement || document.webkitFullscreenElement) return 0;
    var frames = document.querySelectorAll('iframe'), n = 0;
    for (var i = 0; i < frames.length; i++) {
      var layer = adLayer(frames[i]);
      if (!layer) continue;
      layer.style.setProperty('display', 'none', 'important');
      frames[i].remove();                                       // its scripts stop too
      n++;
    }
    if (!n) return 0;
    note('boxes', n);
    unlock();
    return n;
  }
  function sweepLayers() { try { return clearAdLayers(); } catch (er) { return 0; /* never in the page's way */ } }
  [1000, 3000, 6000, 10000, 20000, 40000].forEach(function (t) { setTimeout(sweepLayers, t); });
  // And soon after something is put straight into the page or its body (where these layers go). This script can
  // start before the page has any elements at all: then it starts watching once it has.
  var layerCheck = 0, watched = null, watcher = window.MutationObserver && new MutationObserver(function () {
    if (document.body && watched !== document.body) { watched = document.body; watcher.observe(watched, { childList: true }); }
    if (layerCheck) return;
    layerCheck = setTimeout(function () { layerCheck = 0; sweepLayers(); setTimeout(sweepLayers, 1200); }, 250);
  });
  function watchLayers() {
    if (!watcher || !document.documentElement) return false;
    try {
      watcher.observe(document.documentElement, { childList: true });
      if (document.body) { watched = document.body; watcher.observe(watched, { childList: true }); }
    } catch (er) { /* fine: the timed checks still run */ }
    return true;
  }
  if (!watchLayers()) document.addEventListener('DOMContentLoaded', watchLayers);

  // ---------------------------------------------------------------- cards that only some devices can open
  // Some sites make a whole card clickable with a data-href and open it by script, but only on
  // certain devices or with a mouse. If a real click on such a card does nothing, open its address.
  // Anything of its own inside the card (a link, a button, a trailer or favourite icon) is left alone.
  var leaving = false;
  window.addEventListener('beforeunload', function () { leaving = true; }, true);
  window.addEventListener('pagehide', function () { leaving = true; }, true);
  var ownThing = function (n) {
    if (n.matches('a[href],button,input,select,textarea,label,summary,[onclick],[role=button],[role=link],[data-toggle],[data-target],.tooltipstered') || n.hasAttribute('title')) return true;
    for (var i = 0; i < n.attributes.length; i++) {
      var a = n.attributes[i].name;
      if (a.indexOf('data-') === 0 && !/^data-(src|srcset|original|lazy|bg|background|index|id|v-)/.test(a)) return true;
    }
    var p = n.parentElement;                            // a pointer cursor of its own (not just inherited)
    return !!p && getComputedStyle(n).cursor === 'pointer' && getComputedStyle(p).cursor !== 'pointer';
  };
  window.addEventListener('click', function (ev) {
    if (!ev.isTrusted || ev.button) return;
    var card = null;
    for (var n = ev.target, d = 0; n && n.nodeType === 1 && d < 12; n = n.parentElement, d++) {
      if (n.hasAttribute('data-href')) { card = n; break; }
      if (ownThing(n)) return;
    }
    if (!card || card.matches('a[href],button')) return;
    var u;
    try { u = new URL(card.getAttribute('data-href'), location.href); } catch (e) { return; }
    if (!/^https?:$/.test(u.protocol) || u.hostname !== location.hostname || u.href === location.href) return;
    var at = location.href;
    setTimeout(function () { if (!leaving && location.href === at) location.href = u.href; }, 700);
  }, true);

  // ---------------------------------------------------------------- video control inside frames
  function bestVideo() {
    var best = null, score = 0;
    document.querySelectorAll('video').forEach(function (v) {
      var k = area(v.getBoundingClientRect()) * (v.paused ? 1 : 10) * (v.muted ? 1 : 3);
      if (k > score && v.offsetWidth > 120) { score = k; best = v; }
    });
    return best;
  }
  // Nothing in it yet: the player fetches the video only when its own play button is pressed (BuffStreams'). Told to play,
  // such a video says it isn't paused, and stays black.
  function empty(v) {
    return !v.currentSrc && !v.getAttribute('src') && !v.srcObject && !v.querySelector('source[src]');
  }
  function state(v) {
    return { found: true, playing: !v.paused && !v.ended && !empty(v), time: v.currentTime, length: isFinite(v.duration) ? v.duration : 0, live: v.duration === Infinity,
      muted: v.muted || v.volume === 0, rate: v.playbackRate, size: area(v.getBoundingClientRect()), src: /^https?:/.test(v.currentSrc) ? v.currentSrc : '' };
  }
  // Google TV's "start": the player's own way first (Miruro's kept its cover picture over the playing video otherwise):
  // the player element's play(), or its play button in the middle; the video itself if that did nothing.
  function begin(v) {
    var own = v.closest && v.closest('media-player,media-controller,mux-player,vm-player'), r = v.getBoundingClientRect(), e, b, p;
    try {
      if (own && typeof own.play === 'function') p = own.play();
      else {
        e = document.elementFromPoint(r.left + r.width / 2, r.top + r.height / 2);
        b = e && e !== v && e.closest('button,[role=button],[class*="play" i]');
        if (b && b.getBoundingClientRect().width < r.width / 2 && /play/i.test(b.className + ' ' + b.getAttribute('aria-label') + ' ' + b.title)) b.click();
        else if (!empty(v)) p = v.play();
        // Its picture with the play sign on it, over all of the video: pressed, but never a link.
        else if (e && e !== v && !e.closest('a[href]')) e.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window }));
      }
      if (p && p.catch) p.catch(function () {});
    } catch (x) { /* the video itself, below */ }
    setTimeout(function () { if (v.isConnected && v.paused && !v.ended && !empty(v)) { var q = v.play(); if (q && q.catch) q.catch(function () {}); } }, 1500);
  }
  function video(cmd, n) {
    var v = bestVideo(), p;
    if (!v) return null;
    if (cmd === 'toggle') { if (v.paused) p = v.play(); else v.pause(); }
    if (cmd === 'play' || cmd === 'start') p = v.play();
    if (cmd === 'begin' && (v.paused || empty(v))) begin(v);
    if (cmd === 'pause') v.pause();
    if (cmd === 'sound') { v.muted = false; if (v.volume < 0.3) v.volume = 1; }
    if (cmd === 'seek' && isFinite(v.duration)) v.currentTime = Math.max(0, Math.min(v.duration - 0.5, v.currentTime + n));
    if (cmd === 'full') catcher(v);
    if (cmd === 'rate' && n > 0) v.playbackRate = n / 100;
    if (cmd === 'live' && v.seekable && v.seekable.length) { v.currentTime = Math.max(0, v.seekable.end(v.seekable.length - 1) - 3); p = v.play(); }
    if (p && p.catch) p.catch(function () {});
    return state(v);
  }
  // Full screen needs a real tap, so the app taps this invisible sheet of ours once. That tap
  // belongs to the guard alone (see "the app's own tap" above): no script of the page sees it.
  function catcher(target) {
    var old = document.getElementById(T + 'c');       // never leave an old sheet over the page
    if (old) old.remove();
    var c = document.createElement('div');
    c.id = T + 'c';
    c.style.cssText = 'position:fixed!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;z-index:2147483647!important;background:transparent!important;pointer-events:auto!important';
    (document.fullscreenElement || document.documentElement).appendChild(c);
    claim = target; claimUntil = clock() + 3000;       // the app's tap can be slow on a busy TV
    sheet = c;
    setTimeout(function () { c.remove(); if (sheet === c) { sheet = null; claim = null; } }, 3000);
  }
  function goFull(target) {
    if (sheet) { sheet.remove(); sheet = null; }
    if (target.tagName === 'VIDEO') {                   // the app's own buttons replace the browser's ones
      var st = document.getElementById(T + 's') || document.createElement('style');
      st.id = T + 's';
      st.textContent = 'video:fullscreen::-webkit-media-controls{display:none!important}video:-webkit-full-screen::-webkit-media-controls{display:none!important}';
      (document.head || document.documentElement).appendChild(st);
    }
    var f = target.requestFullscreen || target.webkitRequestFullscreen, p = f && f.call(target);
    if (p && p.catch) p.catch(function () {});
  }

  var answers = {}, chosen = null;
  window.addEventListener('message', function (ev) {
    var d = ev.data;
    if (!d || d.t !== T) return;
    ev.stopImmediatePropagation();
    if (d.r && isTop) note(d.r, d.n);
    if (d.s && isTop) { answers[d.id] = d.s; d.s.frame = d.id; }
    if (d.hello && isTop && off) send(ev.source, { off: true });
    if (isTop) return;
    if (d.off !== undefined) off = d.off;
    if (d.cmd && (!d.to || d.to === me)) { var s = video(d.cmd, d.n); if (s) send(window.top, { s: s, id: me }); }
    for (var i = 0; i < window.frames.length; i++) send(window.frames[i], d);
  }, true);
  if (!isTop) { send(window.top, { hello: 1 }); return; }

  // ---------------------------------------------------------------- what the app calls (top frame only)
  var all = function (m) { for (var i = 0; i < window.frames.length; i++) send(window.frames[i], m); };
  Object.defineProperty(window, T, { value: Object.freeze({
    take: function () { var f = found; found = { popups: 0, shields: 0, boxes: 0, again: false, fakePage: false }; return JSON.stringify(f); },
    off: function (value) { off = value; all({ off: value }); },
    hijack: function () { popup(); },
    clearAds: function () { return String(sweepLayers()); },     // before full screen: how many ad layers went
    full: function (e) { catcher(e); },
    ask: function (cmd, n) { if (cmd === 'state') { answers = {}; all({ cmd: cmd, n: n }); } else if (chosen) all({ cmd: cmd, n: n, to: chosen }); },
    answer: function () {
      var best = null;
      for (var k in answers) if (!best || answers[k].size * (answers[k].playing ? 5 : 1) > best.size * (best.playing ? 5 : 1)) best = answers[k];
      if (best) chosen = best.frame;
      return JSON.stringify(best || { found: false });
    }
  }) });
})();
