// Hides the given CSS selectors (ad boxes).
(function (id, selectors) {
  var s = document.getElementById(id);
  if (!s) { s = document.createElement('style'); s.id = id; (document.head || document.documentElement).appendChild(s); }
  var have = s.fbHave || (s.fbHave = {});
  var added = selectors.filter(function (x) { if (have[x]) return false; have[x] = 1; return true; });
  // One rule each, so a selector this browser doesn't know can't cancel the others.
  if (added.length) s.textContent += added.map(function (x) { return x + '{display:none!important}'; }).join('\n') + '\n';
})
