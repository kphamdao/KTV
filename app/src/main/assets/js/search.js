// SHARED-READY (Google TV: Scripts.search). The same rule as the Apple TV's remote.js "findSearch"; it could call
// this copy instead, as with jump.js. Keep it old-style JavaScript.
//
// The site's own search: its search box on screen, else a search button or icon that opens one (FlixTor's sits at
// the top right; kisskh's is known only by Angular Material's tooltip and its words), the nearest the top first.
// Returns {kind: 'box' or 'button', l, t, w, h} (0..1 of the screen), or {none: true}.
(function () {
  var v = window.visualViewport;
  var vw = v ? v.width : innerWidth, vh = v ? v.height : innerHeight, ox = v ? v.offsetLeft : 0, oy = v ? v.offsetTop : 0;
  function isField(e) {
    return !!e && (e.isContentEditable || e.tagName === 'TEXTAREA' ||
      (e.tagName === 'INPUT' && /^(text|search|email|password|url|tel|number|)$/.test((e.getAttribute('type') || '').toLowerCase())));
  }
  var boxes = [].slice.call(document.querySelectorAll('input[type=search],[role=searchbox],input[name=q],input[name=query],input[name=search],input[name=s],input[name=keyword],input[placeholder*="search" i],input[aria-label*="search" i]'));
  var buttons = [].slice.call(document.querySelectorAll('[class*="search" i],[id*="search" i],[aria-label*="search" i],[title*="search" i],a[href*="search" i],' +
    '[mattooltip*="search" i],[data-tooltip*="search" i],[data-original-title*="search" i]'));
  // A button that just says so ("Search", or Material's "search" icon and "Search": kisskh's).
  [].slice.call(document.querySelectorAll('button,a,[role=button]'), 0, 400).forEach(function (e) {
    if (buttons.indexOf(e) < 0 && /^(search\s*)+$/i.test((e.innerText || '').trim())) buttons.push(e);
  });
  var shown = function (e) {
    var r = e.getBoundingClientRect(), c = getComputedStyle(e);
    if (r.width < 8 || r.height < 8 || r.bottom <= oy || r.top >= oy + vh || r.right <= ox || r.left >= ox + vw) return false;
    return c.visibility !== 'hidden' && +c.opacity > 0.1 && c.display !== 'none';
  };
  var top = function (a, b) { return a.getBoundingClientRect().top - b.getBoundingClientRect().top; };
  var box = boxes.filter(function (e) { return isField(e) && shown(e); }).sort(top)[0];
  var button = box ? null : buttons.filter(function (e) {
    if (!shown(e) || isField(e) || e.tagName === 'FORM') return false;
    var r = e.getBoundingClientRect();
    return r.width < 0.4 * vw && r.height < 0.3 * vh;
  }).sort(top)[0];
  var e = box || button;
  if (!e) return JSON.stringify({ none: true });
  var r = e.getBoundingClientRect();
  return JSON.stringify({ kind: box ? 'box' : 'button', l: (r.left - ox) / vw, t: (r.top - oy) / vh, w: r.width / vw, h: r.height / vh });
})
