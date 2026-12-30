// Scrolls the innermost thing under (fx, fy) that can still move sideways, or else the page.
(function (fx, fy, fd) {
  var v = window.visualViewport;
  var w = v ? v.width : innerWidth, h = v ? v.height : innerHeight;
  // Whole pixels inside the page: at the very edge, 959.5 would round to 960 and find nothing.
  var e = document.elementFromPoint(Math.min(w - 1, Math.floor(fx * w)) + (v ? v.offsetLeft : 0), Math.min(h - 1, Math.floor(fy * h)) + (v ? v.offsetTop : 0));
  var d = { left: fd * w, behavior: 'instant' };
  for (; e; e = e.parentElement) {
    var o = getComputedStyle(e).overflowX;
    if ((o === 'auto' || o === 'scroll') && e.scrollWidth > e.clientWidth) {
      var before = e.scrollLeft;
      e.scrollBy(d);
      if (e.scrollLeft !== before) return;
    }
  }
  window.scrollBy(d);
})
