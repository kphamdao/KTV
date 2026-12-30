// SHARED-READY (Google TV: Scripts.next). The same rule as the Apple TV's remote.js "nextEpisode"; it could call this
// copy instead, as with jump.js. Keep it old-style JavaScript.
//
// The site's own "next episode" button, clicked: kisskh's #nextEP (its player clicks it at the end only when the
// site's "auto next" setting is on). Returns 'clicked', or 'none' when the page has none: the app then plays the
// page's video to its end, and sites like FlixTor go on to the next episode by themselves.
(function () {
  var b = document.getElementById('nextEP'), all, i;
  all = document.querySelectorAll('[aria-label*="next episode" i],[title*="next episode" i],[mattooltip*="next episode" i],[class*="next-ep" i],[class*="nextep" i]');
  // (not a switch about it: Miruro's "Auto next episode on end." stands before its "Next Episode")
  for (i = 0; !b && i < all.length; i++) if (!/auto/i.test((all[i].title || '') + (all[i].getAttribute('aria-label') || ''))) b = all[i];
  if (!b || b.disabled) return 'none';
  b.click();
  return 'clicked';
})
