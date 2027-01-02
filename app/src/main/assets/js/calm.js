// GOOGLE TV ONLY. Decoration that never stops moving (a blinking "live" dot, falling snow, fireworks over the page) makes a TV
// draw the page anew 60 times a second: a dot of 16 pixels kept one of its four processor cores busy, fireworks more than
// one, and the arrows answered late. So what has no end and isn't a sign that something loads is stopped once it has been
// going for a moment; the thing itself stays, as it looks without moving. Run once per page (later ones do nothing).
(function () {
  var K = '__kbCalm';
  if (window[K]) return;
  try { Object.defineProperty(window, K, { value: true }); } catch (e) { window[K] = true; }
  var WAITING = /spin|load|buffer|progress|skelet|shimmer|wait|player|(^|[^a-z])(jw|vjs|plyr|art|video)([^a-z]|$)/i;

  function named(e) {
    var c = e.className;
    return (e.id || '') + ' ' + (typeof c === 'string' ? c : c && c.baseVal || '') + ' ' + (e.getAttribute('role') || '');
  }
  // Something that turns while the viewer waits, or a part of a player.
  function waiting(name, e) {
    if (WAITING.test(name)) return true;
    for (var n = e, d = 0; n && n !== document.body && d < 4; n = n.parentElement, d++) {
      if (WAITING.test(named(n)) || n.getAttribute('aria-busy') === 'true') return true;
    }
    return false;
  }
  function look() {
    if (document.hidden) return;
    (document.getAnimations ? document.getAnimations() : []).forEach(function (a) {
      if (!a.animationName || a.playState !== 'running' || !(a.currentTime > 2500)) return;      // (CSS animations only)
      var f = a.effect, t = f && f.getTiming && f.getTiming();
      if (!t || t.iterations !== Infinity || !f.target || waiting(a.animationName, f.target)) return;
      try { a.cancel(); } catch (e) { /* gone meanwhile */ }
    });
    // A drawing laid over (or under) the whole page that nothing can be clicked on. Not on a page with a video: some players
    // draw their subtitles that way.
    if (document.querySelector('video')) return;
    [].forEach.call(document.querySelectorAll('canvas'), function (c) {
      var s = getComputedStyle(c), r = c.getBoundingClientRect();
      if (s.position === 'fixed' && s.pointerEvents === 'none' && r.width * r.height > 0.6 * innerWidth * innerHeight) {
        c.style.setProperty('display', 'none', 'important');
      }
    });
  }
  setTimeout(look, 3000);
  setInterval(look, 5000);
})()
