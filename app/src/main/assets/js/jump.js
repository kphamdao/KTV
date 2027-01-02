// SHARED by both apps (Google TV: Scripts.jump; Apple TV: PageScripts). Test a change on both TVs, and keep it
// old-style JavaScript (the Apple TV's old engine is picky). Since 2026-12-03 it is the one copy of arrow jumping
// (it replaced the jumping section of the Apple TV's remote.js, after the two were compared).
//
// A quick press of an arrow jumps to the nearest thing that can be clicked that way (links, buttons, boxes, posters,
// players), as a TV's own menus do. Called in the top frame as (function)(fx, fy, dir): fx, fy are 0..1 of the screen
// (where the pointer is); dir is 'up', 'down', 'left', 'right', or 'forget' (the pointer moved on its own; also call
// it on a new page if the page object survives). Returns JSON: the thing's box as 0..1 of the screen
// {l, t, w, h, text, field}, or {none: true}. Only what's on screen counts: with nothing more that way, the app
// scrolls the page and asks again. What was jumped to, and how (for "Up after Down goes back"), is kept between calls
// in window.__kbJump (not enumerable; a new page starts empty).
(function (fx, fy, dir) {
  var K = '__kbJump', st = window[K];
  if (!st) {
    st = { jumped: null, cameFrom: null };
    try { Object.defineProperty(window, K, { value: st }); } catch (e) { window[K] = st; }
  }
  if (dir === 'forget') { st.jumped = null; st.cameFrom = null; return '{}'; }

  var v = window.visualViewport;
  var vw = v ? v.width : innerWidth, vh = v ? v.height : innerHeight, ox = v ? v.offsetLeft : 0, oy = v ? v.offsetTop : 0;
  var x = Math.min(vw - 1, fx * vw) + ox, y = Math.min(vh - 1, fy * vh) + oy;

  var JUMPABLE = 'a[href],button,input:not([type=hidden]),select,textarea,summary,[role=button],[role=link],[role=tab],' +
    '[role=menuitem],[role=option],[onclick],[tabindex]:not([tabindex="-1"]),[data-href],iframe,video,[contenteditable=""],[contenteditable=true]';
  // Icons and boxes sites make clickable by script alone (FlixTor's search button): named so, or
  // looking clickable (a pointer cursor of their own). And links without an address that open something (FlixTor's
  // "VIP Sign In", the first line of its VIP menu, was passed over).
  var CLICKY = 'a:not([href]),[data-toggle],[data-bs-toggle],[class*="search" i],[id*="search" i],[aria-label*="search" i],[title*="search" i],' +
    '[class*="btn" i],[class*="button" i],[class*="icon" i],[class*="toggle" i],[class*="close" i]';
  function isField(e) {
    return !!e && (e.isContentEditable || e.tagName === 'TEXTAREA' ||
      (e.tagName === 'INPUT' && /^(text|search|email|password|url|tel|number|)$/.test((e.getAttribute('type') || '').toLowerCase())));
  }
  function name(e) {
    return String(e.getAttribute('aria-label') || e.innerText || e.value || e.getAttribute('alt') || e.title || e.placeholder || '')
      .replace(/\s+/g, ' ').trim().slice(0, 40);
  }
  function clicky(e) {
    var own = e.closest('a[href],button,[role=button]');
    if (own && own !== e) return false;                                        // a link's own part
    if (e.tagName === 'A' && !e.hasAttribute('data-toggle') && !e.hasAttribute('data-bs-toggle') &&
        e.parentElement && e.parentElement.closest('[data-href],[onclick],[role=link],[role=option],[role=menuitem]')) return false;   // (a card's)
    var r = e.getBoundingClientRect();
    if (r.width > 0.5 * vw || r.height > 0.5 * vh) return false;              // a whole section
    return getComputedStyle(e).cursor === 'pointer';
  }
  // Something that does a thing itself when clicked (not just a box the keyboard may stop on).
  var DOES = 'a[href],button,input,select,textarea,summary,[role=button],[role=link],[role=tab],[role=menuitem],[role=option],' +
    '[onclick],[data-href],iframe,video,[contenteditable=""],[contenteditable=true]';
  // A box that only holds several of them (a row of choices, a rotating banner) isn't one itself: kisskh's rows of
  // filters were each outlined whole, and their choices couldn't be reached.
  function holds(e, r) {
    if (e.matches(DOES) || getComputedStyle(e).cursor === 'pointer') return false;
    var in_ = e.querySelectorAll(DOES), part = 0, q;
    if (in_.length < 2) return false;
    if (r.width > 0.6 * vw || /^(listbox|tablist|menu|menubar|radiogroup|grid|list|toolbar|tree)$/.test(e.getAttribute('role') || '')) return true;
    for (var i = 0; i < in_.length && i < 40; i++) {
      q = in_[i].getBoundingClientRect();
      part += q.width * q.height;
    }
    return part >= 0.35 * r.width * r.height;                                  // (else: a card with a small button or two of its own)
  }
  // On top where it is, not under a box or another layer? In the middle of the part that shows: at the screen's very
  // edge, a bar that stays put there hid a player half below it (a chat's bar: Down passed the player by).
  // Asked once of each, and only of what comes into question: it is by far the slowest thing here (2 ms each on a TV,
  // 0.1 s a press on a page full of posters when everything on the screen was asked first).
  function onTop(c) {
    if (c.top === undefined) {
      var e = c.e, r = c.r;
      var cx = (Math.max(ox, r.left) + Math.min(ox + vw - 1, r.right)) / 2, cy = (Math.max(oy, r.top) + Math.min(oy + vh - 1, r.bottom)) / 2;
      var hit = document.elementFromPoint(cx, cy);
      c.top = !!hit && (hit === e || e.contains(hit) || hit.contains(e) ||
          (e.tagName === 'VIDEO' && !!e.parentElement && e.parentElement.contains(hit)));      // (a player's own layer over its video)
    }
    return c.top;
  }
  // Somewhere to land on: on top, and not a thing inside another of about the same size, which is the same thing
  // (a picture's link and its box).
  function real(c, all) {
    return onTop(c) && !all.some(function (b) {
      return b !== c && c.r.width * c.r.height > 0.7 * b.r.width * b.r.height && b.e.contains(c.e) && onTop(b);
    });
  }
  // What can be clicked in view. What of it is real (see above) is still to be asked.
  function jumpables() {
    var out = [], list = [].slice.call(document.querySelectorAll(JUMPABLE));
    [].slice.call(document.querySelectorAll(CLICKY), 0, 600).forEach(function (e) { if (list.indexOf(e) < 0 && clicky(e)) list.push(e); });
    list.forEach(function (e) {
      var r = e.getBoundingClientRect();
      if (r.width < 10 || r.height < 10 || r.right <= ox || r.bottom <= oy || r.left >= ox + vw || r.top >= oy + vh) return;
      if (r.width < 14 && r.height < 14) return;                                       // a banner's dots
      if (e.tagName === 'IFRAME' && (r.width < 200 || r.height < 120)) return;        // the little frames are ads
      var c = getComputedStyle(e);
      if (c.visibility === 'hidden' || +c.opacity < 0.1 || c.pointerEvents === 'none') return;
      out.push({ e: e, r: r });
    });
    return out.filter(function (a) { return !holds(a.e, a.r); });
  }
  if (dir === 'all') { var all_ = jumpables(); st.all = all_.filter(function (c) { return real(c, all_); }); return '{}'; }      // everything there is to land on (Google TV's glide.js)
  // A bar that stays put while the page scrolls (a site's header), or null.
  function pinned(e) {
    for (; e && e !== document.body && e !== document.documentElement; e = e.parentElement) {
      var p = getComputedStyle(e).position;
      if (p === 'fixed' || p === 'sticky') return e;
    }
    return null;
  }
  // Is that bar at the edge the page goes on past? One that would stay put but isn't there yet (StreamEast's row of
  // filters, below its header) is as good a place to go as any.
  function atEdge(bar, up) {
    var r = bar.getBoundingClientRect();
    return up ? r.top <= oy + 4 : r.bottom >= oy + vh - 4;
  }
  // Can anything holding e (a box of its own, or the page) still scroll that way?
  function scrollsMore(e, up) {
    for (; e && e !== document.body && e !== document.documentElement; e = e.parentElement) {
      if (/(auto|scroll)/.test(getComputedStyle(e).overflowY) && e.scrollHeight > e.clientHeight + 20 &&      // (not by a few pixels)
          (up ? e.scrollTop > 1 : e.scrollTop + e.clientHeight < e.scrollHeight - 1)) return true;
    }
    var s = document.scrollingElement || document.documentElement;
    return up ? s.scrollTop > 1 : s.scrollTop + innerHeight < s.scrollHeight - 1;
  }
  // The nearest thing starting beyond the top of the screen (or the bottom), within a screen and a half, not in a
  // bar that stays put: where Up or Down goes when the screen's only one that way is such a bar.
  function beyond(up, from, tolY, wide) {
    var found = null, least = Infinity;
    [].slice.call(document.querySelectorAll(JUMPABLE), 0, 3000).forEach(function (e) {
      var r = e.getBoundingClientRect();
      if (r.width < 10 || r.height < 10 || (r.width < 14 && r.height < 14) || r.right <= ox || r.left >= ox + vw) return;
      if (up ? r.top >= oy || r.bottom < oy - 1.5 * vh || r.bottom > from.t + tolY
             : r.bottom <= oy + vh || r.top > oy + 2.5 * vh || r.top < from.b - tolY) return;
      if (e.tagName === 'IFRAME' && (r.width < 200 || r.height < 120)) return;
      var c = getComputedStyle(e);
      if (c.visibility === 'hidden' || +c.opacity < 0.1 || c.pointerEvents === 'none' || pinned(e) || holds(e, r)) return;
      var sc = Math.max(0, up ? from.t - r.bottom : r.top - from.b) + gap(r.left, r.right, from.l, from.r) * (wide ? 0.3 : 3);
      if (sc < least) { least = sc; found = { e: e, r: r }; }
    });
    return found;
  }
  var gap = function (a1, a2, b1, b2) { return a2 < b1 ? b1 - a2 : b2 < a1 ? a1 - b2 : 0; };
  var OPPOSITE = { up: 'down', down: 'up', left: 'right', right: 'left' };
  // A rotating banner's "next slide" arrow is a tall empty strip down its side, reaching up under the
  // site's header (FlixTor's): Up and Down pass it by (Left and Right still reach it). The same for a
  // wide empty strip, sideways.
  function strip(c, vertical) {
    var r = c.r, e = c.e;
    if (vertical ? !(r.height > 0.4 * vh && r.width < 0.25 * vw) : !(r.width > 0.4 * vw && r.height < 0.25 * vh)) return false;
    if (/^(IFRAME|VIDEO|IMG)$/.test(e.tagName) || e.querySelector('img,picture,video,canvas,iframe')) return false;
    var s = getComputedStyle(e);
    if (s.backgroundImage !== 'none' || name(e).length > 12) return false;
    // Laid over the banner, or named as an arrow (Bootstrap's "carousel-control-next", Slick's "slick-next"):
    // not a plain poster without a picture.
    var cls = e.className && e.className.baseVal !== undefined ? e.className.baseVal : e.className;
    return s.position === 'absolute' || s.position === 'fixed' ||
      /prev|next|arrow|control/i.test(String(cls) + ' ' + (e.getAttribute('aria-label') || '') + ' ' + name(e));
  }

  // A menu that opened from what was jumped to (by hovering, or a click), with something to choose that way: that comes
  // before going back the way one came (Up to FlixTor's VIP menu opened it, and Down went back past all of it).
  function opened(list, jr) {
    var home = st.jumped.parentElement;
    if (!home || home === document.body || (dir !== 'down' && dir !== 'up')) return false;
    return list.some(function (c) {
      if (c.e === st.jumped || st.jumped.contains(c.e) || !home.contains(c.e)) return false;
      if (dir === 'down' ? c.r.top < jr.bottom - 6 : c.r.bottom > jr.top + 6) return false;
      for (var e = c.e.parentElement; e && e !== home; e = e.parentElement) {
        if (!/^(absolute|fixed)$/.test(getComputedStyle(e).position)) continue;
        if (/^(menu|listbox)$/.test(e.getAttribute('role') || '') ||
            /menu|dropdown|popup|popover|flyout/i.test(typeof e.className === 'string' ? e.className : '')) return real(c, list);
      }
      return false;
    });
  }

  // The jump itself.
  function core() {
    var from = null, big = false, vertical = dir === 'up' || dir === 'down', onJumped = false, jr = null;
    if (st.jumped && st.jumped.isConnected) {
      jr = st.jumped.getBoundingClientRect();
      onJumped = x >= jr.left - 6 && x <= jr.right + 6 && y >= jr.top - 6 && y <= jr.bottom + 6;
      if (onJumped) {
        from = { l: jr.left, t: jr.top, r: jr.right, b: jr.bottom };
        big = vertical ? jr.width > 0.4 * vw : jr.height > 0.4 * vh;
      }
    }
    // From the pointer itself when it moved away, or when on something big that way (a huge banner): there
    // the pointer kept its column (or row), and what it's on doesn't count, so Up from the banner goes to
    // the header above it.
    var point = !from || big;
    if (point) from = { l: x, t: y, r: x, b: y };
    var fcx = (from.l + from.r) / 2, fcy = (from.t + from.b) / 2, best = null;
    // Mostly past the edge: a little overlap is fine (a poster grown under the focus), a layer under it isn't.
    var tolX = Math.min(24, (from.r - from.l) * 0.3), tolY = Math.min(24, (from.b - from.t) * 0.3);
    var list = jumpables();
    // Back the way it came: Up after Down returns to where it was (the search button above a banner),
    // even if the page scrolled it out of sight meanwhile (it's brought back in).
    var came = st.cameFrom, back = false;
    if (onJumped && came && came.to === st.jumped && came.dir === OPPOSITE[dir] && came.el.isConnected && !opened(list, jr)) {
      var br = came.el.getBoundingClientRect(), bc = getComputedStyle(came.el);
      var ahead = dir === 'up' ? br.bottom <= jr.top + 6 : dir === 'down' ? br.top >= jr.bottom - 6 : dir === 'left' ? br.right <= jr.left + 6 : br.left >= jr.right - 6;
      if (ahead && br.width >= 10 && br.height >= 10 && bc.visibility !== 'hidden' && bc.display !== 'none') { best = { e: came.el, r: br }; back = true; }
    }
    // Things past the edge first; with none, what lies under it that way too (from a player's own button,
    // Up reaches the video under it).
    var look = function (under) {
      var found = [];
      list.forEach(function (c, i) {
        if (c.e === st.jumped || strip(c, vertical)) return;
        var r = c.r, cx = (r.left + r.right) / 2, cy = (r.top + r.bottom) / 2, along, across, layer = false;
        if (point && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) return;   // what the pointer is on
        if (dir === 'down') { if (cy <= fcy + 2 || (under ? r.bottom <= from.b + 1 : r.top < from.b - tolY)) return; along = r.top - from.b; across = gap(r.left, r.right, from.l, from.r); }
        if (dir === 'up') { if (cy >= fcy - 2 || (under ? r.top >= from.t - 1 : r.bottom > from.t + tolY)) return; along = from.t - r.bottom; across = gap(r.left, r.right, from.l, from.r); }
        if (dir === 'right') { if (cx <= fcx + 2 || (under ? r.right <= from.r + 1 : r.left < from.r - tolX)) return; along = r.left - from.r; across = gap(r.top, r.bottom, from.t, from.b); }
        if (dir === 'left') { if (cx >= fcx - 2 || (under ? r.left >= from.l - 1 : r.right > from.l + tolX)) return; along = from.l - r.right; across = gap(r.top, r.bottom, from.t, from.b); }
        // Sideways, a big layer reaching across the row (a banner's arrow beside the header) comes after
        // the things in the row itself (the search button further along).
        if (!vertical && !point) layer = r.top <= from.t && r.bottom >= from.b && r.height > 3 * (from.b - from.t);
        // From something wide, what lies past its edge is beside the pointer, not out of the way (the stream buttons at
        // the left over a player: Up went past them to the site's header).
        var past = big && vertical && (dir === 'down' ? r.top >= jr.bottom - 6 : r.bottom <= jr.top + 6);
        var sc = Math.max(0, along) + across * (past ? 0.3 : 3) + (layer ? 0.3 * vw : 0);    // straight ahead first, then nearest
        // Sideways, its own row first, however far along (Right from the home team went up to the site's name, not to
        // the away team).
        if (!vertical && across > 8) sc += 2 * vw;
        found.push({ c: c, sc: sc, i: i });
      });
      found.sort(function (a, b) { return a.sc - b.sc || a.i - b.i; });       // the nearest that is real; of two as near, the first
      for (var k = 0; k < found.length && !best; k++) if (real(found[k].c, list)) best = found[k].c;
    };
    if (!best) look(false);
    if (!best) look(true);
    if (!best) return JSON.stringify({ none: true });
    // Up or Down onto a bar that stays put (kisskh's header) while the page can still scroll that way: what lies
    // between is out of sight (the player above the episode list). The nearest thing there instead, brought into
    // view below; with none, the app scrolls and asks again. Once at the top, Up reaches the header. Not from inside
    // that bar, nor going back the way it came.
    if (vertical && !back) {
      var start = onJumped ? st.jumped : document.elementFromPoint(x, y), bar = pinned(best.e);
      if (bar && atEdge(bar, dir === 'up') && !(start && bar.contains(start)) && scrollsMore(start, dir === 'up')) {
        best = beyond(dir === 'up', from, tolY, big);
        if (!best) return JSON.stringify({ none: true });
      }
    }
    st.cameFrom = onJumped ? { el: st.jumped, to: best.e, dir: dir } : null;
    st.jumped = best.e;
    var r = best.r;
    if (r.top < oy || r.bottom > oy + vh) {             // partly off screen: bring it in
      try { best.e.scrollIntoView({ block: 'nearest', inline: 'nearest' }); } catch (e) { /* old engine */ }
      r = best.e.getBoundingClientRect();
      // Not under a bar that stays put at the top of the screen (a site's header): just below it.
      var over = document.elementFromPoint(Math.min(ox + vw - 1, Math.max(ox, r.left + r.width / 2)), Math.max(oy, r.top) + 1);
      var head = over && !best.e.contains(over) ? pinned(over) : null, hr = head && head.getBoundingClientRect();
      if (hr && hr.top <= oy + 1 && hr.bottom > r.top && hr.bottom < oy + vh / 3) {
        window.scrollBy(0, r.top - hr.bottom - 8);
        r = best.e.getBoundingClientRect();
      }
    }
    return JSON.stringify({ l: (r.left - ox) / vw, t: (r.top - oy) / vh, w: r.width / vw, h: r.height / vh,
      text: name(best.e), field: isField(best.e) });
  }

  // Left/Right along a row of posters that scrolls sideways by itself (kisskh's, with its own arrow buttons beside the
  // row): a press that would leave the row (onto its arrow button, or nothing) while the row has more that way
  // brings the next poster just into view and lands on it. (Around the jump: its rules are unchanged. The same as the
  // Apple TV's remote.js jumpAlong, reveal, rowAt.)
  function sideways(n) {
    return n.scrollWidth > n.clientWidth + 1 && /auto|scroll/.test(getComputedStyle(n).overflowX);
  }
  // The row under the point, or the one level with it a few boxes up (the point is on the row's arrow button).
  function rowAt() {
    var e = document.elementFromPoint(x, y);
    if (!e || e.tagName === 'IFRAME') return null;
    for (var n = e; n && n !== document.body && n !== document.documentElement; n = n.parentElement) {
      if (sideways(n)) return n;
    }
    for (var up = e, d = 0; up && up !== document.body && d < 3; up = up.parentElement, d++) {
      var all = up.querySelectorAll('*');
      if (all.length > 3000) break;
      for (var i = 0; i < all.length; i++) {
        var r = all[i].getBoundingClientRect();
        if (r.top <= y && r.bottom >= y && sideways(all[i])) return all[i];
      }
    }
    return null;
  }
  function inside(row, box) {
    var r = row.getBoundingClientRect(), cx = ox + (box.l + box.w / 2) * vw, cy = oy + (box.t + box.h / 2) * vh;
    return cx >= r.left && cx <= r.right && cy >= r.top && cy <= r.bottom;
  }
  // The next poster past the row's visible edge that way, scrolled just into view; null at the row's end.
  function reveal(row) {
    var rr = row.getBoundingClientRect(), right = dir === 'right', next = null, nr = null;
    [].forEach.call(row.children, function (c) {
      var r = c.getBoundingClientRect();
      if (r.width < 10 || (right ? r.right <= rr.right + 2 : r.left >= rr.left - 2)) return;
      if (!next || (right ? r.left < nr.left : r.right > nr.right)) { next = c; nr = r; }
    });
    if (!next) return null;
    var was = row.scrollLeft, most = row.scrollWidth - row.clientWidth;
    var to = Math.max(0, Math.min(most, was + (right ? nr.right - rr.right + 12 : nr.left - rr.left - 12)));
    row.scrollLeft = to;
    var target = next.matches(JUMPABLE) ? next : (next.querySelector(JUMPABLE) || next);
    var t = target.getBoundingClientRect(), shift = to - was;
    if (Math.abs(row.scrollLeft - was) < 1 && shift) t = { left: t.left - shift, top: t.top, width: t.width, height: t.height };   // (still gliding)
    st.jumped = target;
    st.cameFrom = null;
    return JSON.stringify({ l: (t.left - ox) / vw, t: (t.top - oy) / vh, w: t.width / vw, h: t.height / vh,
      text: name(target), field: isField(target) });
  }
  var row = dir === 'left' || dir === 'right' ? rowAt() : null;
  var found = core();
  if (!row) return found;
  var got = JSON.parse(found);
  if (got.l !== undefined && inside(row, got)) return found;        // still in the row: as it was
  return reveal(row) || found;
})
