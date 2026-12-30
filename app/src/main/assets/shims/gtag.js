// Stand-in for Google Analytics / Tag Manager: runs callbacks so links and buttons keep working.
(function () {
  'use strict';
  const done = o => {
    if (!o || typeof o !== 'object') return;
    for (const k of ['eventCallback', 'event_callback', 'hitCallback']) {
      if (typeof o[k] === 'function') setTimeout(o[k], 1);
    }
  };
  const look = args => { for (const a of args) done(a && a.length !== undefined && typeof a !== 'string' ? a[a.length - 1] : a); };
  const layer = window.dataLayer = window.dataLayer || [];
  const push = layer.push;
  layer.push = function (...a) { look(a); return push.apply(layer, a); };
  look(layer);
  const ga = function (...a) { look(a); if (typeof a[0] === 'function') setTimeout(a[0], 1); };
  ga.create = () => tracker; ga.getByName = () => tracker; ga.getAll = () => [tracker]; ga.remove = () => {}; ga.loaded = true;
  const tracker = { get() {}, set() {}, send(...a) { look(a); } };
  window[window.GoogleAnalyticsObject || 'ga'] = ga;
})();
