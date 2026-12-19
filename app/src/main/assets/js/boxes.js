// Closes up the room kept for ads that never came (because they were blocked).
// Sites keep that room so the page doesn't jump when the ad arrives: on a TV it can be
// half the screen of black. Only boxes that are named like ad boxes, hold nothing you can
// see, and still take up room are closed, together with wrappers that hold nothing else.
(function () {
  var AD = /(^|[^a-z])(ads?|adv|advert|advertisement|adslot|adunit|adbox|dfp|gpt|banner|sponsor|sponsored|taboola|outbrain|teads)([^a-z]|$)|(^|[_-])slot([_-]|$)|ad[_-]?(slot|unit|box|wrap|wrapper|container|holder|space|zone|place)/i;
  var KEEP = /video|player|vjs|jw|media|comment|nav|menu|header|footer-nav|content|article|story|search|cookie|consent/i;
  var tall = innerHeight * 0.9, closed = 0;

  function name(e) { return (e.id || '') + ' ' + (typeof e.className === 'string' ? e.className : ''); }

  // Nothing to see: no words, no playable or typeable things, no real pictures or frames.
  function bare(e) {
    if ((e.innerText || '').trim()) return false;
    if (e.querySelector('video,canvas,input,select,textarea,object,embed')) return false;
    var things = e.querySelectorAll('img,iframe,svg,picture');
    for (var i = 0; i < things.length; i++) {
      var t = things[i], r = t.getBoundingClientRect();
      if (r.width < 4 || r.height < 4) continue;
      if (t.tagName === 'IMG' && t.complete && t.naturalWidth <= 1) continue;   // a blocked picture
      return false;
    }
    return true;
  }

  var all = document.querySelectorAll('[id],[class]');
  for (var i = 0; i < all.length; i++) {
    var e = all[i], n = name(e);
    if (e.hasAttribute('data-fb-closed') || !AD.test(n) || KEEP.test(n) || !bare(e)) continue;
    // Climb to the outermost wrapper that holds nothing but this empty box.
    var top = e;
    for (var up = 0, p = e.parentElement; up < 4 && p && p !== document.body && p !== document.documentElement; up++, p = p.parentElement) {
      if (KEEP.test(name(p)) || p.getBoundingClientRect().height > tall || !bare(p)) break;
      top = p;
    }
    if (top.getBoundingClientRect().height < 20) continue;   // takes no room: leave it
    top.style.setProperty('display', 'none', 'important');
    top.setAttribute('data-fb-closed', '');
    closed++;
  }
  return closed;
})
