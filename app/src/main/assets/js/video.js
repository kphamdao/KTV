// Finds the main video and controls it. Called as (function)(command, number). Returns JSON:
// {found, playing, time, length, muted, area, wide, page, filled, frame, src, empty, x, y}
(function (command, number) {
  var FILL = 'fb-fill', CHAIN = 'fb-chain', MAIN = 'fb-main', STYLE = 'fb-style';

  function all(root, out) {                       // includes open shadow roots and same-site frames
    root.querySelectorAll('video').forEach(function (v) { out.push(v); });
    root.querySelectorAll('*').forEach(function (e) { if (e.shadowRoot) all(e.shadowRoot, out); });
    root.querySelectorAll('iframe').forEach(function (f) {
      try { if (f.contentDocument) all(f.contentDocument, out); } catch (x) { /* other site */ }
    });
    return out;
  }
  function frameOf(v) { var w = v.ownerDocument.defaultView; return w && w !== window ? w.frameElement : null; }
  function box(e) {                               // visible part on the screen
    var r = e.getBoundingClientRect(), f = e.ownerDocument !== document ? frameOf(e) : null, dx = 0, dy = 0;
    if (f) { var fr = f.getBoundingClientRect(); dx = fr.left; dy = fr.top; }
    var l = Math.max(0, r.left + dx), t = Math.max(0, r.top + dy);
    var w = Math.min(innerWidth, r.right + dx) - l, h = Math.min(innerHeight, r.bottom + dy) - t;
    return w > 0 && h > 0 ? w * h : 0;
  }
  function size(e) { var r = e.getBoundingClientRect(); return r.width * r.height; }

  var best = null, score = -1;
  all(document, []).forEach(function (v) {
    var s = size(v);
    if (s < 10000) return;
    var playing = !v.paused && !v.ended && v.readyState > 2;
    var k = s + (playing ? 1e7 : 0) + (playing && !v.muted ? 1e7 : 0) + (box(v) > 0 ? 1e6 : 0);
    if (k > score) { score = k; best = v; }
  });

  // How much of it can be seen if you scroll to it: boxes that cut it off count, the screen edge doesn't.
  function shown(e) {
    var r = e.getBoundingClientRect(), l = r.left, t = r.top, rt = r.right, b = r.bottom;
    for (var p = e.parentElement; p && p !== document.body && p !== document.documentElement; p = p.parentElement) {
      var cs = getComputedStyle(p);
      if (cs.overflowX === 'visible' && cs.overflowY === 'visible') continue;
      var q = p.getBoundingClientRect();
      l = Math.max(l, q.left); t = Math.max(t, q.top); rt = Math.min(rt, q.right); b = Math.min(b, q.bottom);
    }
    return rt > l && b > t ? { w: rt - l, h: b - t } : { w: 0, h: 0 };
  }
  var bigOne;
  function bigFrame() {                          // the embedded player, if the page has one
    if (bigOne !== undefined) return bigOne;
    var f = null, s = 0.2 * innerWidth * innerHeight;
    document.querySelectorAll('iframe').forEach(function (i) {
      if (box(i) <= 0 || getComputedStyle(i).visibility === 'hidden') return;
      var v = shown(i);
      // Players allow full screen; chat and ad boxes at most ask to play sounds.
      var k = v.w * v.h * (i.allowFullscreen || /fullscreen/.test(i.allow || '') ? 2 : /autoplay/.test(i.allow || '') ? 1.2 : 1);
      if (k > s) { s = k; f = i; }
    });
    return (bigOne = f);
  }
  // A big framed player beats a small or silent clip on the page itself.
  var main = bigFrame();
  if (best && main && size(main) > 1.5 * size(best) && (best.paused || best.muted)) best = null;

  // The player around the video: the largest parent that is about the same size (so its buttons come along).
  function player(v) {
    var p = v, r = v.getBoundingClientRect();
    for (var n = v.parentElement; n && n !== document.body; n = n.parentElement) {
      var q = n.getBoundingClientRect();
      if (q.width > r.width * 1.12 || q.height > r.height * 1.25 || q.width < r.width * 0.8) break;
      p = n;
    }
    return p;
  }
  function clear() {
    document.querySelectorAll('.' + FILL + ',.' + CHAIN + ',.' + MAIN).forEach(function (e) { e.classList.remove(FILL, CHAIN, MAIN); });
    var s = document.getElementById(STYLE);
    if (s) { var y = +s.dataset.y || 0; s.remove(); window.scrollTo({ left: 0, top: y, behavior: 'instant' }); }
  }
  function fill() {
    var f = best ? frameOf(best) : bigFrame();
    var target = f || (best && player(best));
    if (!target) return;
    clear();
    var s = document.createElement('style');
    s.id = STYLE;
    s.dataset.y = window.scrollY;
    s.textContent =
      'html,body{overflow:hidden!important}' +
      '.' + CHAIN + '{transform:none!important;filter:none!important;backdrop-filter:none!important;perspective:none!important;' +
      'contain:none!important;will-change:auto!important;clip-path:none!important;mask:none!important;overflow:visible!important;opacity:1!important;' +
      'z-index:2147483646!important;container-type:normal!important;content-visibility:visible!important;animation:none!important}' +
      '.' + FILL + '{position:fixed!important;top:0!important;left:0!important;right:auto!important;bottom:auto!important;width:100vw!important;height:100vh!important;min-width:0!important;' +
      'min-height:0!important;max-width:none!important;max-height:none!important;margin:0!important;padding:0!important;border:0!important;' +
      'border-radius:0!important;transform:none!important;z-index:2147483647!important;background:#000!important;aspect-ratio:auto!important}' +
      'video.' + MAIN + '{position:fixed!important;left:0!important;top:0!important;right:auto!important;bottom:auto!important;' +
      'width:100vw!important;height:100vh!important;min-width:0!important;min-height:0!important;max-width:none!important;max-height:none!important;' +
      'margin:0!important;transform:none!important;object-fit:contain!important;aspect-ratio:auto!important}';
    (document.head || document.documentElement).appendChild(s);
    target.classList.add(FILL);
    for (var n = target.parentElement; n && n !== document.documentElement; n = n.parentElement) n.classList.add(CHAIN);
    // The video itself covers the screen; nothing between it and the player may hold it back.
    if (best && !f) {
      best.classList.add(MAIN);
      for (n = best.parentElement; n && n !== target && target.contains(n); n = n.parentElement) n.classList.add(CHAIN);
    }
  }

  if (command === 'toggle' && best) { if (best.paused) { var p = best.play(); if (p && p.catch) p.catch(function () {}); } else best.pause(); }
  if (command === 'play' && best && best.paused) { var q = best.play(); if (q && q.catch) q.catch(function () {}); }
  if (command === 'start' && best && best.paused) {
    if (best.readyState > 1) { var st = best.play(); if (st && st.catch) st.catch(function () {}); }
    else {                                        // the site loads the video only after its own play button
      var room = player(best).parentElement || document, hit = null;
      room.querySelectorAll('button,[role=button],.vjs-big-play-button,[class*=play],[aria-label*=lay]').forEach(function (b) {
        var r = b.getBoundingClientRect(), t = (b.className + ' ' + (b.getAttribute('aria-label') || '') + ' ' + (b.title || '')).toLowerCase();
        if (!hit && r.width > 20 && r.height > 20 && /\bplay\b|big-play|play-?button|playbtn|play_/.test(t) && !/display|playlist|replay|autoplay/.test(t)) hit = b;
      });
      if (hit) hit.click(); else { var sv = best.play(); if (sv && sv.catch) sv.catch(function () {}); }
    }
  }
  if (command === 'pause' && best) best.pause();
  if (command === 'rate' && best && number > 0) best.playbackRate = number / 100;
  // A live game paused a while: on to what's happening now (the end of what can be played), playing.
  if (command === 'live' && best && best.seekable && best.seekable.length) {
    best.currentTime = Math.max(0, best.seekable.end(best.seekable.length - 1) - 3);
    var lv = best.play(); if (lv && lv.catch) lv.catch(function () {});
  }
  if (command === 'seek' && best && isFinite(best.duration)) best.currentTime = Math.max(0, Math.min(best.duration - 0.5, best.currentTime + number));
  if (command === 'sound' && best) { best.muted = false; if (best.volume < 0.3) best.volume = 1; if (best.paused) { var u = best.play(); if (u && u.catch) u.catch(function () {}); } }
  if (command === 'full' || command === 'fullframe') {   // real full screen: the app taps the middle of it next
    var goal = command === 'full' ? best : main;
    if (goal && number && window[number]) window[number].full(goal);
  }
  if (command === 'fill') fill();
  if (command === 'unfill') clear();

  // Is this page about one video (rather than a list, or an article with a clip)?
  function videoPage() {
    if (/\/(watch|videos?|clips?|v|embed|shorts|player|streams?)\/[^\/]{4,}/i.test(location.pathname) || /[?&]v=[\w-]{6,}/.test(location.search)) return true;
    // A page built around one big embedded player (common on sites that show games and live TV).
    var f = bigFrame(), v = f && shown(f);
    if (f && (f.allowFullscreen || /fullscreen/.test(f.allow || '')) && v.w > 0.6 * innerWidth && v.h > 0.35 * innerHeight) return true;
    var t = document.querySelector('meta[property="og:type"]');
    return !!(t && /video/i.test(t.content)) && !!document.querySelector('meta[property^="og:video"],meta[name="twitter:player"]');
  }

  return JSON.stringify({
    found: !!best,
    playing: !!best && !best.paused && !best.ended,
    time: best ? best.currentTime : 0,
    length: best && isFinite(best.duration) ? best.duration : 0,
    live: !!best && best.duration === Infinity,
    muted: !!best && (best.muted || best.volume === 0),
    rate: best ? best.playbackRate : 1,
    area: best ? box(best) / (innerWidth * innerHeight) : 0,
    wide: best ? best.getBoundingClientRect().width / innerWidth : 0,
    page: videoPage(),
    filled: !!document.getElementById(STYLE),
    src: best && /^https?:/.test(best.currentSrc) ? best.currentSrc : '',
    // A player with nothing in it yet (kisskh's on a show's page, before an episode is picked): no address at all.
    empty: !!best && !best.currentSrc && !best.getAttribute('src') && !best.srcObject && !best.querySelector('source[src]'),
    x: main && !best ? (main.getBoundingClientRect().left + main.getBoundingClientRect().width / 2) / innerWidth : 0.5,
    y: main && !best ? Math.min(0.95, Math.max(0.05, (main.getBoundingClientRect().top + main.getBoundingClientRect().height / 2) / innerHeight)) : 0.5,
    frame: !best && !!bigFrame() && (bigFrame().allowFullscreen || /fullscreen/.test(bigFrame().allow || '')) && bigFrame().getBoundingClientRect().width > 0.45 * innerWidth
  });
})
