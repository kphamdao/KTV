// "Remove something": hides the box under (fx, fy). Returns a CSS selector for it, so it can stay hidden.
(function (fx, fy) {
  var e = document.elementFromPoint(Math.min(innerWidth - 1, Math.floor(fx * innerWidth)), Math.min(innerHeight - 1, Math.floor(fy * innerHeight))), box = null, n;
  if (!e || e === document.body || e === document.documentElement) return '';
  for (n = e; n && n !== document.body && n !== document.documentElement; n = n.parentElement) {
    if (/fixed|sticky/.test(getComputedStyle(n).position)) box = n;       // a floating box: take all of it
  }
  if (!box) {                                                             // otherwise the biggest parent that is still a small part of the page
    box = e;
    for (n = e.parentElement; n && n !== document.body; n = n.parentElement) {
      var r = n.getBoundingClientRect();
      if (r.width * r.height > 0.35 * innerWidth * innerHeight) break;
      box = n;
    }
  }
  // Never the video itself, or a big framed player.
  if (box.matches('video') || (box.querySelector('video') && !/fixed|sticky/.test(getComputedStyle(box).position))) return '';
  var frames = box.matches('iframe') ? [box] : [].slice.call(box.querySelectorAll('iframe'));
  for (n of frames) { var q = n.getBoundingClientRect(); if (q.width * q.height > 0.25 * innerWidth * innerHeight && (n.allowFullscreen || /fullscreen|autoplay/.test(n.allow || ''))) return ''; }
  box.style.setProperty('display', 'none', 'important');
  for (n of [document.documentElement, document.body]) if (/hidden|clip/.test(getComputedStyle(n).overflowY)) n.style.setProperty('overflow', 'auto', 'important');
  var esc = function (s) { return CSS.escape(s); };
  if (box.id && !/\d{4,}/.test(box.id)) return '#' + esc(box.id);
  var names = [].filter.call(box.classList, function (c) { return !/\d{4,}|^fb-/.test(c); }).slice(0, 3);
  var sel = names.length ? box.tagName.toLowerCase() + names.map(function (c) { return '.' + esc(c); }).join('') : '';
  return sel && document.querySelectorAll(sel).length <= 3 ? sel : ' ';    // ' ' = hidden now, but can't be remembered
})
