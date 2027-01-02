// What is under the pointer? Called as (function)(fx, fy, removeTrap, landed); fx, fy are 0..1 of the screen; landed: an arrow
// brought it onto something there, so it isn't a near miss of something else (looking for one takes 24 looks at the screen).
(function (fx, fy, removeTrap, landed) {
  var v = window.visualViewport;
  var w = v ? v.width : innerWidth, h = v ? v.height : innerHeight;
  // Whole pixels inside the page: at the very edge, 959.5 would round to 960 and find nothing.
  var x = Math.min(w - 1, Math.floor(fx * w)) + (v ? v.offsetLeft : 0), y = Math.min(h - 1, Math.floor(fy * h)) + (v ? v.offsetTop : 0);
  var e = document.elementFromPoint(x, y);
  var out = { kind: 'none', href: '', text: '', trap: false, player: false, canUp: false, canDown: false, frame: false };
  if (!e) return JSON.stringify(out);
  for (var d = 0; e.shadowRoot && d < 8; d++) {
    var inner = e.shadowRoot.elementFromPoint(x, y);
    if (!inner || inner === e) break;
    e = inner;
  }
  var up = function (n) {                        // parent, stepping out of shadow roots
    if (n.parentElement) return n.parentElement;
    var r = n.getRootNode();
    return r instanceof ShadowRoot ? r.host : null;
  };

  var cursor = getComputedStyle(e).cursor, n, link = null, click = cursor === 'pointer', named = null;
  for (n = e; n; n = up(n)) {
    if (n.matches && n.matches('textarea,[contenteditable=""],[contenteditable=true],input:not([type=button]):not([type=submit]):not([type=checkbox]):not([type=radio]):not([type=range]):not([type=image]):not([type=reset]):not([type=file]):not([type=color])')) { out.kind = 'text'; break; }
    if (!link && n.tagName === 'A' && n.href) link = n;
    if (n.matches && n.matches('a[href],button,select,label,summary,input,[role=button],[role=link],[role=tab],[role=menuitem],[onclick],video')) { click = true; named = named || n; }
  }
  // The words on what is clicked (so the app can tell, for example, a "Sign out" button).
  out.text = String(((named || e).innerText || (named || e).value || '')).replace(/\s+/g, ' ').trim().slice(0, 40);
  if (out.kind !== 'text' && click) out.kind = 'click';

  // Just missed a link or button (a thin menu bar, a small icon)? Say where to land instead.
  if (out.kind === 'none' && !landed) {
    var clickable = function (m) {
      return m.matches && (m.matches('a[href],button,select,summary,[role=button],[role=link],[role=tab],[role=menuitem],[onclick]') || getComputedStyle(m).cursor === 'pointer');
    };
    var ox = v ? v.offsetLeft : 0, oy = v ? v.offsetTop : 0, found = null;
    for (var ring = 5; ring <= 15 && !found; ring += 5) {
      for (var a = 0; a < 8 && !found; a++) {
        var px = Math.round(x + ring * Math.cos(a * Math.PI / 4)), py = Math.round(y + ring * Math.sin(a * Math.PI / 4));
        if (px < ox || py < oy || px >= ox + w || py >= oy + h) continue;
        for (var m = document.elementFromPoint(px, py), dd = 0; m && dd < 6 && !found; m = up(m), dd++) {
          if (!clickable(m)) continue;
          // As little a move as possible: the nearest point a little way inside it.
          var r = m.getBoundingClientRect();
          var sx = Math.min(Math.max(x, r.left + 3), r.right - 3), sy = Math.min(Math.max(y, r.top + 3), r.bottom - 3);
          var hit = document.elementFromPoint(sx, sy);
          if (!hit || !m.contains(hit)) { sx = px; sy = py; }
          var to = m.closest ? m.closest('a[href]') : null;   // what the click will then be judged by
          found = { fx: (sx - ox) / w, fy: (sy - oy) / h, href: to ? String(to.href) : '',
                    text: String(m.innerText || m.value || '').replace(/\s+/g, ' ').trim().slice(0, 40) };
        }
      }
    }
    if (found) out.snap = found;
  }
  // (Asked of the screen only when there is a player about: that takes long on a page full of posters.)
  out.player = [].some.call(document.querySelectorAll('video,iframe,embed,object'), function (n) {
    var b = n.getBoundingClientRect();
    return n.offsetWidth > 200 && b.left <= x && b.right >= x && b.top <= y && b.bottom >= y;
  }) && document.elementsFromPoint(x, y).some(function (n) { return /^(VIDEO|IFRAME|EMBED|OBJECT)$/.test(n.tagName) && n.offsetWidth > 200; });
  if (e.tagName === 'IFRAME') { out.frame = true; out.kind = 'click'; }

  // A "trap" is an invisible link stretched over the page that opens an ad on the first click.
  if (link) {
    out.href = String(link.href);
    var r = link.getBoundingClientRect(), s = getComputedStyle(link);
    var big = (r.width * r.height) > 0.35 * innerWidth * innerHeight;
    var blank = !(link.innerText || '').trim() && !link.querySelector('img,video,svg,picture,canvas') && s.backgroundImage === 'none';
    var outside = /^https?:$/.test(link.protocol) && link.hostname !== location.hostname;
    out.trap = outside && big && (blank || +s.opacity < 0.1);
    if (out.trap && removeTrap) link.remove();
  }

  // Can anything under the pointer still scroll?
  for (n = e; n; n = up(n)) {
    var o = getComputedStyle(n).overflowY;
    if ((o === 'auto' || o === 'scroll') && n.scrollHeight > n.clientHeight + 1) {
      if (n.scrollTop > 1) out.canUp = true;
      if (n.scrollTop + n.clientHeight < n.scrollHeight - 1) out.canDown = true;
    }
  }
  var root = document.scrollingElement || document.documentElement;
  if (root.scrollTop > 1) out.canUp = true;
  if (root.scrollTop + innerHeight < root.scrollHeight - 1) out.canDown = true;
  return JSON.stringify(out);
})
