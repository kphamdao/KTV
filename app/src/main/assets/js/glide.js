// GOOGLE TV ONLY (Browser.jump; the Apple TV moves its page itself, in remote.js). What goes round the shared jump.js so
// that a press of an arrow is one smooth move. jump.js finds the thing and brings it in at once; here the page is put
// back as it was (nothing of that was painted) and the app glides it there, in step with the outline. (The engine's own
// smooth scroll took 0.4 s and starts slowly; it does for boxes that scroll inside a page.) In the same step:
//  - with nothing more in view that way, the page goes on and the next thing is found there (no wait in between);
//  - the thing isn't left at the very edge: some of what comes next shows too, so the next press has somewhere to go;
//  - nor partly under a bar that stays put at the top;
//  - Left and Right don't leave for another row far above or below;
//  - what a click there would do is looked up already (probe.js), so OK can follow at once;
//  - on a page nobody has moved on yet, the first press goes to its first real thing (the first game, the first poster,
//    not whatever is nearest the middle of the screen); in a box that just opened over the page, to its first choice.
// Set up once per page as (this)(jump, probe): gives go(fx, fy, dir, how). fx, fy: where the pointer is (0..1 of the
// screen); dir: jump.js's, or 'land' (the glide is over: is the page there?), or 'back' (the viewer came back to this page: what was
// clicked on it last, or the link to how.href, or what says how.words, if it's in view), or 'player' (the page's main player), 'start' (where to
// begin on this page, if that's in view), 'layer' (after a click: where to begin in what it opened over the page), 'close' (closes
// that), 'lost' (what was jumped to was drawn anew by the page: finds it again), 'here' (what is under fx, fy); how: {again: the page has already gone on for this press,
// fresh: nobody has moved on this page yet, prefer: this site's own place to begin (a selector), far: also look out of view,
// follow: start from what was jumped to last (its answer is still on its way), smooth, edge: 40 dp as a part of the
// width}. Answers jump.js's JSON and: px, py (where the pointer goes), player, probe, toX, toY (where the app glides the
// page to), glide (how long a box inside it glides by itself, ms), paged (it went on), end (it can't go on that way), far
// (only something in another row).
(function (jump, probe) {
  var goals = [], until = 0;                       // where things are gliding to, and until when at the latest

  function put(n, x, y) {
    try { n.scrollTo({ left: x, top: y, behavior: 'instant' }); } catch (e) { n.scrollLeft = x; n.scrollTop = y; }
  }
  // To measure from where things are going, not from the way there. (Whoever calls this puts the page back after.)
  function finish() {
    if (performance.now() < until) goals.forEach(function (g) { if (g.n.isConnected) put(g.n, g.x, g.y); });
    goals = [];
    until = 0;
  }
  // The app has brought the page there: boxes inside it too, now. True once the page itself knows (it can be a moment
  // behind the screen). It isn't put there from here: what it hadn't heard of yet would then be added on top.
  function land(force) {
    var page = document.scrollingElement || document.documentElement, there = true;
    goals = goals.filter(function (g) {
      if (!g.n.isConnected || performance.now() >= until) return false;
      if (g.n !== page) {
        // The rest of a glide that was cut short can still come in on top (a row of posters went on past the one
        // outlined, after two quick presses): there when it reads right twice.
        if (Math.abs(g.y - g.n.scrollTop) < 1.5 && Math.abs(g.x - g.n.scrollLeft) < 1.5) g.right = (g.right || 0) + 1;
        else { put(g.n, g.x, g.y); g.right = 0; }
        if (g.right > 1) return false;
        there = false;
        return true;
      }
      if (Math.abs(g.y - page.scrollTop) < 1.5 && Math.abs(g.x - page.scrollLeft) < 1.5) return false;
      if (force) { put(page, g.x, g.y); return false; }      // (a page only its own scripts can scroll)
      there = false;
      return true;
    });
    return there;
  }
  // How long the engine's own smooth scroll takes (a square root of the way, at most 0.7 s).
  function time(way) {
    return Math.min(720, Math.sqrt(way * (window.devicePixelRatio || 1)) * 1000 / 60) + 30;
  }

  function pinned(e) {
    for (; e && e !== document.body && e !== document.documentElement; e = e.parentElement) if (/fixed|sticky/.test(getComputedStyle(e).position)) return e;
    return null;
  }
  function screen() {
    var v = window.visualViewport;
    return { w: v ? v.width : innerWidth, h: v ? v.height : innerHeight, x: v ? v.offsetLeft : 0, y: v ? v.offsetTop : 0 };
  }
  function things() {
    var s = window.__kbJump, all;
    jump(0.5, 0.5, 'all');
    s = window.__kbJump;
    all = s.all || [];
    s.all = null;
    return all;
  }
  function label(e) {
    return String(e.getAttribute('aria-label') || e.innerText || e.title || '').replace(/\s+/g, ' ').trim();
  }
  // How much of a box shows (0..1), and how big that part is (a part of the screen).
  function shown(q, s) {
    var w = Math.max(0, Math.min(s.x + s.w, q.right) - Math.max(s.x, q.left)), h = Math.max(0, Math.min(s.y + s.h, q.bottom) - Math.max(s.y, q.top));
    return { part: w * h / Math.max(1, q.width * q.height), size: w * h / (s.w * s.h) };
  }
  // Still there for the viewer: in view, and nothing over it.
  function there(e, s) {
    var q = e && e.isConnected && e.getBoundingClientRect(), h;
    if (!q || shown(q, s).part < 0.3) return false;
    h = document.elementFromPoint((Math.max(s.x, q.left) + Math.min(s.x + s.w - 1, q.right)) / 2, (Math.max(s.y, q.top) + Math.min(s.y + s.h - 1, q.bottom)) / 2);
    return !!h && (h === e || e.contains(h) || h.contains(e) || (e.tagName === 'VIDEO' && !!e.parentElement && e.parentElement.contains(h)));
  }
  // Reading order: the highest one, and the leftmost of those beside it.
  function firstOf(list) {
    var best = null;
    list.forEach(function (c) {
      if (!best) { best = c; return; }
      var beside = Math.abs(c.r.top - best.r.top) < 0.5 * Math.min(c.r.height, best.r.height);
      if (beside ? c.r.left < best.r.left : c.r.top < best.r.top) best = c;
    });
    return best && best.e;
  }

  // What is open over the page (a menu, a list of sources, a question), and what can be clicked in it; or null.
  var OPENS = '[role=dialog],[role=alertdialog],[role=menu],[role=listbox],dialog[open]';
  function layer(all, s) {
    var found = [];
    function add(box, e) {
      for (var i = 0; i < found.length; i++) if (found[i].box === box) { found[i].in.push(e); return; }
      found.push({ box: box, in: [e] });
    }
    all.forEach(function (c) {
      var box = null, e, p, q;
      for (e = c.e; e && e !== document.body && e !== document.documentElement; e = e.parentElement) {
        p = getComputedStyle(e).position;
        if (p !== 'fixed' && p !== 'absolute') continue;
        q = e.getBoundingClientRect();
        var bar = q.height < 0.25 * s.h && q.width > 0.6 * s.w && (q.top <= s.y + 4 || q.bottom >= s.y + s.h - 4);   // a header or a footer
        if (bar || shown(q, s).size < 0.03) continue;
        var named = e.matches(OPENS) || e.querySelector(OPENS) || e.closest(OPENS) ||
          /(^|[^a-z])(modal|sheet|dialog|drawer|popup|popover|dropdown|offcanvas|slideover)/i.test(e.id + ' ' + (typeof e.className === 'string' ? e.className : ''));
        var middle = q.left < s.x + 0.5 * s.w && q.right > s.x + 0.5 * s.w && q.top < s.y + 0.6 * s.h && q.bottom > s.y + 0.4 * s.h;
        if (named || (p === 'fixed' && middle && +getComputedStyle(e).zIndex > 0)) box = e;
      }
      if (box) add(box, c);
    });
    var best = null;
    found.forEach(function (f) {
      if (f.box.querySelector('video,iframe')) return;                    // a player's own layers
      if (!best || (+getComputedStyle(f.box).zIndex || 0) >= (+getComputedStyle(best.box).zIndex || 0)) best = f;
    });
    return best;
  }
  function beginIn(l) {
    var typing = document.activeElement;           // (a search box that opened ready to type in)
    if (typing && typing.matches('input,textarea') && l.box.contains(typing)) return typing;
    var now = l.in.filter(function (c) { return c.e.matches('[aria-selected=true],[aria-checked=true],[aria-current]:not([aria-current=false]),.active,.is-active,.selected'); });
    var rest = l.in.filter(function (c) { return !/^(close|dismiss|cancel|[x\u00d7\u2715\u2716])?$/i.test(label(c.e)) || c.e.matches('input,select,textarea'); });
    return firstOf(now.length ? now : rest.length ? rest : l.in);
  }

  // A banner's "previous" and "next" (tall strips down its sides on FlixTor), not things to open.
  function arrow(e) {
    return /^([\u2039\u203a\u00ab\u00bb\u2190\u2192<>]|prev(ious)?|next)( (slide|page))?$/i.test(label(e)) ||
      (!e.querySelector('img,picture') && /(^|[^a-z])(prev|next|arrow)([^a-z]|$)/i.test(typeof e.className === 'string' ? e.className : ''));
  }

  // Where to begin on this page: in what is open over it; else the site's own place; else its player; else the first
  // thing of some size that isn't part of a header or a menu (a poster, a game); else (not by itself) the first thing.
  function begin(how, s) {
    var all = things(), l = layer(all, s), e, i, q;
    if (l) return beginIn(l);
    if (how.prefer) {
      var own = document.querySelectorAll(how.prefer);
      for (i = 0; i < own.length; i++) {
        q = own[i].getBoundingClientRect();
        if (q.width > 10 && q.height > 10) return own[i];
      }
    }
    var frame = all.filter(function (c) { return /^(VIDEO|IFRAME)$/.test(c.e.tagName) && shown(c.r, s).size > 0.25; })[0];
    if (frame) return frame.e;
    var page = all.filter(function (c) {
      return !/^(VIDEO|IFRAME|INPUT|SELECT|TEXTAREA)$/.test(c.e.tagName) && !pinned(c.e) && !arrow(c.e) &&
        !c.e.closest('header,nav,footer,aside,[role=navigation],[role=banner],[role=contentinfo],[role=search],' +
          '[role=status],[role=alert],[aria-live=polite],[aria-live=assertive]');           // (nor a message that goes by itself)
    });
    var big = page.filter(function (c) {           // (an empty one is only holding the place while the page loads)
      return c.r.height >= 40 && c.r.width * c.r.height > 0.02 * s.w * s.h &&
        (label(c.e) || c.e.querySelector('img,picture,svg,canvas') || getComputedStyle(c.e).backgroundImage !== 'none');
    });
    var well = big.filter(function (c) { return shown(c.r, s).part > 0.5; });
    if (well.length) big = well;
    // Wide buttons over the games (PPV's sports: "Tennis") aren't games: a card has a picture, or is taller.
    var cards = big.filter(function (c) { return c.r.height >= 64 || c.e.querySelector('img,picture,canvas'); });
    e = firstOf(cards.length ? cards : big);
    if (e || how.auto) return e;
    return firstOf(page) || firstOf(all.filter(function (c) { return !pinned(c.e); }));
  }
  // By itself, as the page shows: only what is well in view, the page staying where it is.
  // onlyLayer: a click just did something on this page: into what it opened, or back to what had opened the box it closed.
  function start(how, onlyLayer) {
    var s = screen(), l = null, e, q, st = window.__kbJump, was = st && st.jumped;
    if (onlyLayer) {
      l = layer(things(), s);
      if (there(was, s) && (!l || l.box.contains(was))) {                 // nothing new: it stays where it is
        if (!l) st.opener = null;
        return JSON.stringify({ layer: !!l });
      }
      e = l ? beginIn(l) : st && st.opener && st.opener.isConnected ? st.opener : null;
    } else {
      how.auto = true;
      e = begin(how, s);
    }
    if (!e) return '{}';
    q = e.getBoundingClientRect();
    if (shown(q, s).part < 0.6 && shown(q, s).size < 0.3) return '{}';
    jump(0, 0, 'forget');
    st = window.__kbJump;
    st.jumped = e;
    st.opener = l && was && was !== e && !l.box.contains(was) ? was : l ? st.opener : null;
    return JSON.stringify(describe({ layer: !!l }, q, how, q.left - s.x + q.width / 2, q.top - s.y + q.height / 2, s.w, s.h, s.x, s.y));
  }
  // Closes what is open over the page, its own way (its Close button, else the Escape key). '1': there was something.
  function close() {
    var l = layer(things(), screen()), all, i, q, k, st = window.__kbJump;
    if (!l) return '0';
    if (st && st.opener) { st.jumped = st.opener; st.cameFrom = null; }     // the outline goes back to what opened it
    all = l.box.querySelectorAll('[aria-label*="close" i],[data-dismiss],[aria-label*="dismiss" i],button[class*="close" i],[role=button][class*="close" i],a[class*="close" i]');
    for (i = 0; i < all.length; i++) {
      q = all[i].getBoundingClientRect();
      if (q.width > 8 && q.height > 8) { all[i].click(); return '1'; }
    }
    k = { key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true };
    (document.activeElement && l.box.contains(document.activeElement) ? document.activeElement : l.box).dispatchEvent(new KeyboardEvent('keydown', k));
    return '1';
  }
  // Lists that keep themselves up to date draw their rows anew: the outlined one is the one that says the same.
  function lost() {
    var st = window.__kbJump, s = screen(), all, i, q;
    if (!st || !st.jumped || st.jumped.isConnected || !(st.href || st.words)) return '0';
    all = things();
    for (i = 0; i < all.length; i++) {
      if (st.href ? all[i].e.href !== st.href : label(all[i].e).slice(0, 80) !== st.words) continue;
      q = all[i].r;
      if (shown(q, s).part < 0.3) continue;
      st.jumped = all[i].e;
      return '1';
    }
    return '0';
  }

  // What was outlined has gone: what is under the pointer now (px, py: 0..1 of the screen), as that's what OK would click.
  function here(px, py, how) {
    var s = screen(), x = s.x + px * s.w, y = s.y + py * s.h, best = null, h = document.elementFromPoint(x, y);
    if (!h) return '{}';
    things().forEach(function (c) {
      if (x < c.r.left || x > c.r.right || y < c.r.top || y > c.r.bottom || !(c.e === h || c.e.contains(h))) return;
      if (!best || c.r.width * c.r.height < best.r.width * best.r.height) best = c;
    });
    if (!best || shown(best.r, s).part < 0.3) return '{}';
    jump(0, 0, 'forget');
    window.__kbJump.jumped = best.e;
    return JSON.stringify(describe({}, best.r, how, x - s.x, y - s.y, s.w, s.h, s.x, s.y));
  }

  // What the app needs to know about a thing at q: its box, where the pointer goes on it (from px, py), and what a
  // click there does.
  function describe(r, q, how, px, py, vw, vh, ox, oy) {
    var l = Math.max(0, q.left - ox), t = Math.max(0, q.top - oy), rr = Math.min(vw, q.right - ox), b = Math.min(vh, q.bottom - oy);
    var cx = (l + rr) / 2, cy = (t + b) / 2, e = how.edge * vw;
    r.l = (q.left - ox) / vw; r.t = (q.top - oy) / vh; r.w = q.width / vw; r.h = q.height / vh;
    // (Asked of the screen only when there is a player about: that takes long on a page full of posters.)
    r.player = rr > l && b > t && [].some.call(document.querySelectorAll('video,iframe,embed,object'), function (n) {
      var p = n.getBoundingClientRect();
      return n.offsetWidth > 200 && p.left <= cx + ox && p.right >= cx + ox && p.top <= cy + oy && p.bottom >= cy + oy;
    }) && document.elementsFromPoint(cx + ox, cy + oy).some(function (n) {
      return /^(VIDEO|IFRAME|EMBED|OBJECT)$/.test(n.tagName) && n.offsetWidth > 200;
    });
    if (!r.player) {                               // on a wide or tall thing the pointer keeps its column or row
      if (rr - l > 0.4 * vw) cx = Math.max(l + e, Math.min(rr - e, px));
      if (b - t > 0.4 * vh) cy = Math.max(t + e, Math.min(b - e, py));
    }
    r.px = cx / vw;
    r.py = cy / vh;
    var st = window.__kbJump;                      // (to know it again: lost)
    if (st && st.jumped) { st.href = st.jumped.href || ''; r.words = st.words = label(st.jumped).slice(0, 80); }
    try { r.probe = JSON.parse(probe(r.px, r.py, false, true)); } catch (x) { /* looked up again when the pointer rests */ }
    return r;
  }

  // Everything is where it should end up: back to what the viewer sees, and from there smoothly.
  function fromWhereItWas(r, seen, page, vw, vh, ox, oy) {
    var ms = 0;
    seen.forEach(function (s) {
      if (s.only || !s.n.isConnected) return;
      var x = s.n.scrollLeft, y = s.n.scrollTop, way = Math.max(Math.abs(x - s.x), Math.abs(y - s.y));
      if (way < 3 || way > 1.7 * vh) return;       // (too far to follow with the eye: at once)
      put(s.n, s.x, s.y);
      goals.push({ n: s.n, x: x, y: y });
      if (s.n === page) {
        r.toX = (x + ox) / vw;                     // (in screens, like everything here)
        r.toY = (y + oy) / vh;
      } else {
        s.n.scrollTo({ left: x, top: y, behavior: 'smooth' });
        ms = Math.max(ms, time(way));
      }
    });
    until = goals.length ? performance.now() + 1500 : 0;       // (the app says when it's there: 'land')
    r.glide = Math.round(ms);
  }

  // The page's main player: the biggest one in view (not a little advert), all of it brought into view if it fits.
  function player(how) {
    var v = window.visualViewport, vw = v ? v.width : innerWidth, vh = v ? v.height : innerHeight;
    var ox = v ? v.offsetLeft : 0, oy = v ? v.offsetTop : 0, page = document.scrollingElement || document.documentElement;
    var all = document.querySelectorAll('video,iframe,embed,object'), best = null, most = 0.12 * vw * vh, r = {};
    var was = goals;
    for (var i = 0; i < all.length; i++) {
      var q = all[i].getBoundingClientRect();
      if (all[i].offsetWidth <= 200) continue;
      var w = Math.min(ox + vw, q.right) - Math.max(ox, q.left), h = Math.min(oy + vh, q.bottom) - Math.max(oy, q.top);
      if (w > 100 && h > 60 && w * h > most) { most = w * h; best = all[i]; }
    }
    if (!best) { goals = was; return '{}'; }
    var seen = [{ n: page, x: page.scrollLeft, y: page.scrollTop }], b = best.getBoundingClientRect();
    if (b.height <= vh && (b.top < oy || b.bottom > oy + vh)) {
      put(page, page.scrollLeft, page.scrollTop + (b.top < oy ? b.top - oy : Math.min(b.bottom - oy - vh + 6, b.top - oy)));
      b = best.getBoundingClientRect();
    }
    jump(0, 0, 'forget');
    window.__kbJump.jumped = best;                 // the next arrow goes on from it
    describe(r, b, how, 0, 0, vw, vh, ox, oy);
    if (how.smooth) fromWhereItWas(r, seen, page, vw, vh, ox, oy);
    return JSON.stringify(r);
  }

  // Back on this page (kept alive behind the other one, or loaded again and scrolled to where it was).
  function back(how) {
    var v = window.visualViewport, vw = v ? v.width : innerWidth, vh = v ? v.height : innerHeight;
    var ox = v ? v.offsetLeft : 0, oy = v ? v.offsetTop : 0, st = window.__kbJump, e = st && st.jumped;
    function box(n) {                              // in view, and on top there?
      var q = n && n.isConnected && n.getBoundingClientRect();
      if (!q || q.width < 10 || q.height < 10 || q.top < oy - 0.5 * q.height || q.bottom > oy + vh + 0.5 * q.height) return null;
      var x = q.left + q.width / 2, y = Math.min(oy + vh - 1, Math.max(oy, q.top + q.height / 2)), h = document.elementFromPoint(x, y);
      return h && (h === n || n.contains(h) || h.contains(n)) ? q : null;
    }
    var q = box(e);
    if (!q && how.words) {                         // not a link: the one that says the same (kisskh's posters and episodes)
      var same = things().filter(function (c) { return label(c.e).slice(0, 80) === how.words; })[0];
      if (same) {
        jump(0, 0, 'forget');
        window.__kbJump.jumped = e = same.e;
        q = same.r;
      }
    }
    if (!q && how.href) {
      var all = document.links, best = 0;
      for (var i = 0; i < all.length; i++) {       // a poster and its title often link to the same page: the bigger one
        if (all[i].href !== how.href) continue;
        var c = box(all[i]);
        if (c && c.width * c.height > best) { best = c.width * c.height; e = all[i]; q = c; }
      }
      if (q) {
        jump(0, 0, 'forget');
        window.__kbJump.jumped = e;
      }
    }
    // Out of view: the site drew the page again from its top (kisskh). Then back down to it.
    if (!q && how.far && (how.words || how.href)) {
      var list = how.words ? document.querySelectorAll('button,[tabindex],[role=button],[role=link],[onclick]') : document.links, k, b;
      for (k = 0; k < list.length && k < 3000 && !q; k++) {
        if (how.words ? label(list[k]).slice(0, 80) !== how.words : list[k].href !== how.href) continue;
        b = list[k].getBoundingClientRect();
        if (b.width < 10 || b.height < 10) continue;
        try { list[k].scrollIntoView({ block: 'center', inline: 'nearest', behavior: 'instant' }); } catch (x) { continue; }
        q = box(list[k]);
        if (!q) continue;
        jump(0, 0, 'forget');
        window.__kbJump.jumped = list[k];
      }
    }
    return JSON.stringify(q ? describe({}, q, how, q.left - ox + q.width / 2, q.top - oy + q.height / 2, vw, vh, ox, oy) : {});
  }

  return function (fx, fy, dir, how) {
    if (dir === 'land') return land(how.force) ? '1' : '0';
    if (dir === 'back') return back(how);
    if (dir === 'player') return player(how);
    if (dir === 'forget') return jump(fx, fy, dir);
    if (dir === 'start') return start(how, false);
    if (dir === 'layer') return start(how, true);
    if (dir === 'close') return close();
    if (dir === 'lost') return lost();
    if (dir === 'here') return here(fx, fy, how);
    var d = document, root = d.documentElement, body = d.body, page = d.scrollingElement || root;
    var v = window.visualViewport, vw = v ? v.width : innerWidth, vh = v ? v.height : innerHeight;
    var ox = v ? v.offsetLeft : 0, oy = v ? v.offsetTop : 0, vertical = dir === 'up' || dir === 'down', up = dir === 'up';

    // Everything that can scroll here, and where the viewer sees it now (perhaps still gliding).
    var seen = [];
    function note(n) {
      for (var i = 0; i < seen.length; i++) if (seen[i].n === n) return;
      seen.push({ n: n, x: n.scrollLeft, y: n.scrollTop, css: n.style.scrollBehavior });
    }
    function boxes(e, use) {                       // the boxes round e that scroll by themselves, inside out
      for (; e && e !== body && e !== root; e = e.parentElement) {
        if (e.scrollHeight <= e.clientHeight + 1 && e.scrollWidth <= e.clientWidth + 1) continue;
        var c = getComputedStyle(e);
        if (/(auto|scroll)/.test(c.overflowX + ' ' + c.overflowY) && use(e, c)) return e;
      }
      return null;
    }
    function noteAll(e) { boxes(e, function (n) { note(n); return false; }); }
    // (A box with only a few pixels to go isn't one that scrolls: kisskh's box round its episodes has four.)
    function more(n) { var few = n === page ? 1 : 20; return up ? n.scrollTop > few : n.scrollTop + n.clientHeight < n.scrollHeight - few; }
    function mover(e) {                            // what scrolls up or down round e: a box of its own, else the page
      return boxes(e, function (n, c) { return /(auto|scroll)/.test(c.overflowY) && more(n); }) || (more(page) ? page : null);
    }
    function last() { var s = window.__kbJump; return s && s.jumped && s.jumped.isConnected ? s.jumped : null; }
    function covers(r, x, y) { return x >= r.left - 6 && x <= r.right + 6 && y >= r.top - 6 && y <= r.bottom + 6; }

    // The neighbour of e in the same row (x given) or column (y given) that lies on that line, when e doesn't.
    function ahead(e, x, y) {
      var a = e.getBoundingClientRect();
      if (x !== null ? x >= a.left && x <= a.right : y >= a.top && y <= a.bottom) return e;
      var h = d.elementFromPoint(x !== null ? x : a.left + a.width / 2, x !== null ? a.top + a.height / 2 : y);
      var n = h && h.closest('a[href],button,[role=button],[role=link],[onclick],[data-href],[tabindex]:not([tabindex="-1"])');
      if (!n || n === was || n.contains(e) || e.contains(n)) return e;
      var b = n.getBoundingClientRect();
      if (x !== null ? Math.abs(b.top - a.top) > 8 || Math.abs(b.height - a.height) > 0.2 * a.height
                     : Math.abs(b.left - a.left) > 8 || Math.abs(b.width - a.width) > 0.2 * a.width) return e;
      window.__kbJump.jumped = n;
      if (window.__kbJump.cameFrom) window.__kbJump.cameFrom.to = n;       // (so the way back still leads back)
      return n;
    }

    var was = last(), came = window.__kbJump ? window.__kbJump.cameFrom : null, r0;
    goals.forEach(function (g) { if (g.n.isConnected) note(g.n); });
    note(page);
    noteAll(was);
    var first = how.fresh && !how.again ? begin(how, screen()) : null;
    noteAll(first);
    noteAll(d.elementFromPoint(Math.min(vw - 1, fx * vw) + ox, Math.min(vh - 1, fy * vh) + oy));
    if (body) seen.push({ n: body, x: 0, y: 0, css: body.style.scrollBehavior, only: true });
    seen.forEach(function (s) { s.n.style.scrollBehavior = 'auto'; });      // measured where things end up, not on the way
    try {
      finish();
      if (how.follow && was) {                     // two quick presses: from what the first one found
        r0 = was.getBoundingClientRect();
        fx = Math.min(1, Math.max(0, (r0.left + r0.width / 2 - ox) / vw));
        fy = Math.min(1, Math.max(0, (r0.top + r0.height / 2 - oy) / vh));
      }
      var px = Math.min(vw - 1, fx * vw) + ox, py = Math.min(vh - 1, fy * vh) + oy;
      var on = !!was && covers(was.getBoundingClientRect(), px, py);
      var before = seen.map(function (s) { return { n: s.n, x: s.n.scrollLeft, y: s.n.scrollTop }; });
      var pageAt = page.scrollTop, r, gone = 0, m, q;
      if (first && up) {                           // nobody has moved yet: Up goes up from there
        q = first.getBoundingClientRect();
        jump(0, 0, 'forget');
        window.__kbJump.jumped = was = first;
        px = Math.max(ox, Math.min(ox + vw - 1, q.left + q.width / 2));
        py = Math.max(oy, Math.min(oy + vh - 1, q.top + Math.min(q.height, oy + vh - q.top) / 2));
        fx = (px - ox) / vw;
        fy = (py - oy) / vh;
        on = true;
        first = null;
      }
      if (first) {
        jump(0, 0, 'forget');
        window.__kbJump.jumped = first;
        r = { l: 0 };                              // (its box follows below)
        on = false;
      } else {
        // (Where the rows stand that jump.js moves to bring its find into view, in case it isn't taken: a press at the end of a
        // banner pushed the row of posters below it along.)
        var into = Element.prototype.scrollIntoView;
        Element.prototype.scrollIntoView = function (o) {
          boxes(this, function (n) {
            if (!before.some(function (b) { return b.n === n; })) before.push({ n: n, x: n.scrollLeft, y: n.scrollTop });
            return false;
          });
          return into.call(this, o);
        };
        try { r = JSON.parse(jump(fx, fy, dir)); } finally { Element.prototype.scrollIntoView = into; }
      }

      // Nothing more in view that way: the page goes on most of a screen, and the look starts from where the thing the
      // pointer was on went (or from the edge it went past), so nothing that just came in is passed over.
      if (r.none && vertical && !how.again) {
        m = mover(d.elementFromPoint(px, py));
        if (m) {
          note(m);
          var top = m.scrollTop;
          put(m, m.scrollLeft, top + (up ? -0.8 : 0.8) * Math.min(vh, m.clientHeight));
          gone = Math.abs(m.scrollTop - top);
          var ax = fx, ay = fy;
          if (on && was.isConnected) {
            q = was.getBoundingClientRect();
            var t1 = Math.max(oy, q.top), b1 = Math.min(oy + vh, q.bottom);
            if (b1 - t1 > 1) {
              ax = Math.min(1, Math.max(0, (Math.max(ox, q.left) + Math.min(ox + vw, q.right) - 2 * ox) / 2 / vw));
              ay = ((t1 + b1) / 2 - oy) / vh;
            } else {
              ay = up ? (vh - 2) / vh : 1 / vh;
            }
          }
          r = JSON.parse(jump(ax, ay, dir));
          r.paged = true;
        } else {
          r.end = true;
        }
      }

      var to = last();
      // A bar that stays put (the site's header) isn't "down", nor "up" while the page can still go up: jump.js keeps to
      // that, except when the look starts at the screen's edge, under that very bar.
      if (r.l !== undefined && to && vertical && !first && pinned(to) && more(page) && !(on && pinned(was)) && (gone || how.again)) {
        window.__kbJump.jumped = was;
        window.__kbJump.cameFrom = came;
        r = { none: true, paged: gone > 0 };
      }
      if (r.l !== undefined && to) {
        // Straight on: with cards that touch each other, the one beside is as near as the one ahead, and jump.js takes the
        // first of them (Down went a column to the left at every row).
        var b0 = on && was.isConnected ? was.getBoundingClientRect() : null;
        var lineX = b0 && b0.width <= 0.4 * vw ? b0.left + b0.width / 2 : px, lineY = b0 && b0.height <= 0.4 * vh ? b0.top + b0.height / 2 : py;
        if (!first) to = ahead(to, vertical ? lineX : null, vertical ? null : lineY);
        q = to.getBoundingClientRect();
        if (!vertical && !first) {
          // Far above or below what the pointer is on: not "to the right" for anyone. Back as it was.
          var line = py + pageAt - page.scrollTop;
          var from = on && was.isConnected ? was.getBoundingClientRect() : { top: line, bottom: line };
          // Nor just above or below it: Right from a heading went to the site's menu over it.
          // (Beside something tall, a player: what is about level with its middle.)
          var tall = from.bottom - from.top > 0.4 * vh, high = tall ? line : from.top, low = tall ? line : from.bottom;
          if (Math.max(0, q.top - low, high - q.bottom) > (tall ? 0.15 * vh : 8)) {
            before.forEach(function (b) { if (b.n !== body) put(b.n, b.x, b.y); });
            window.__kbJump.jumped = was;
            window.__kbJump.cameFrom = came;
            r = { none: true, far: true };
          }
        } else if (q.height < 0.62 * vh && !pinned(to) && (m = mover(to) || (gone ? page : null))) {
          // A bar that stays put at the top: things go below it. And a quarter of a screen of what comes next shows.
          var bar = pinned(d.elementFromPoint(Math.min(ox + vw - 1, Math.max(ox, q.left + q.width / 2)), oy + 2));
          var hb = bar && !bar.contains(to) ? bar.getBoundingClientRect().bottom : oy, under = hb > oy + vh / 3 ? oy : hb;
          var want = 0.24 * vh, room = up ? q.top - under : oy + vh - q.bottom, by = 0;
          if (room < want) by = Math.min(want - room, up ? oy + vh - 12 - q.bottom : q.top - under - 12);
          else if (gone) by = -Math.min(room - want, gone);          // it went on further than it had to: not so far
          if (Math.abs(by) > 3) {
            note(m);
            var at = m.scrollTop;
            put(m, m.scrollLeft, at + (up ? -by : by));
            by -= Math.abs(m.scrollTop - at);
            if (by > 3 && m !== page && more(page)) put(page, page.scrollLeft, page.scrollTop + (up ? -by : by));    // the page has to help
          }
          q = to.getBoundingClientRect();
          if (q.top < under + 2 && q.bottom > under) {               // still partly under that bar
            put(m, m.scrollLeft, m.scrollTop + q.top - under - 8);
            q = to.getBoundingClientRect();
          }
        }
      }

      // In a row that scrolls sideways, all of it, not cut off at the row's end.
      var row = r.l !== undefined && to ? boxes(to, function (n, c) { return /(auto|scroll)/.test(c.overflowX) && n.scrollWidth > n.clientWidth + 20; }) : null;
      if (row) {
        var rq = row.getBoundingClientRect(), left = Math.max(rq.left, ox), right = Math.min(rq.right, ox + vw);
        var dx = q.width > right - left - 24 ? 0 : q.right > right - 4 ? q.right - right + 12 : q.left < left + 4 ? q.left - left - 12 : 0;
        if (dx) {
          note(row);
          put(row, row.scrollLeft + dx, row.scrollTop);
          q = to.getBoundingClientRect();
        }
      }

      if (r.l !== undefined && to) describe(r, q, how, px - ox, py - oy, vw, vh, ox, oy);

      if (how.smooth) fromWhereItWas(r, seen, page, vw, vh, ox, oy);
      return JSON.stringify(r);
    } finally {
      seen.forEach(function (s) { s.n.style.scrollBehavior = s.css; });
    }
  };
})
