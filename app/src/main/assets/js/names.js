// Lists the class names and ids used on the page, so the app can look up which ones are ad boxes.
(function () {
  var out = {}, n = 0;
  var els = document.querySelectorAll('[class],[id]');
  for (var i = 0; i < els.length && n < 6000; i++) {
    var e = els[i];
    if (e.id && typeof e.id === 'string' && !out['#' + e.id]) { out['#' + e.id] = 1; n++; }
    for (var j = 0; j < e.classList.length; j++) {
      var c = '.' + e.classList[j];
      if (!out[c]) { out[c] = 1; n++; }
    }
  }
  return JSON.stringify(Object.keys(out));
})
