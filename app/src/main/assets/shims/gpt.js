// Stand-in for Google Publisher Tags: accepts every call, shows nothing.
(function () {
  'use strict';
  const slots = {}, listeners = {};
  const chain = extra => new Proxy(extra || {}, {
    get(t, k, self) {
      if (k in t || typeof k === 'symbol') return t[k];
      if (/^get(Targeting|Slots|TargetingKeys|AttributeKeys|Sizes|CategoryExclusions)/.test(k)) return () => [];
      if (/^(get|is)/.test(k)) return () => (/^is/.test(k) ? false : '');
      return () => self;
    }
  });
  const emit = (name, slot) => (listeners[name] || []).forEach(fn => {
    try { fn({ slot, isEmpty: true, size: null, serviceName: 'publisher_ads' }); } catch (e) {}
  });
  const pubads = chain({
    addEventListener(name, fn) { (listeners[name] = listeners[name] || []).push(fn); return pubads; },
    getSlots: () => Object.values(slots)
  });
  const define = (path, size, id) => {
    const slot = chain({ getSlotElementId: () => id || '', getAdUnitPath: () => path || '' });
    if (id) slots[id] = slot;
    return slot;
  };
  const old = window.googletag || {};
  const queue = old.cmd || [];
  const gt = window.googletag = Object.assign(old, {
    apiReady: true, pubadsReady: true,
    pubads: () => pubads, companionAds: () => chain(), content: () => chain(),
    defineSlot: define, defineOutOfPageSlot: (p, id) => define(p, [], id),
    sizeMapping: () => chain({ build: () => [] }), destroySlots: () => true, enableServices() {},
    openConsole() {}, disablePublisherConsole() {}, setAdIframeTitle() {}, setConfig() {}, getVersion: () => '',
    enums: { OutOfPageFormat: {}, TrafficSource: {} },
    display(id) {
      const slot = slots[id] || slots[id && id.id] || define('', [], String(id));
      setTimeout(() => { emit('slotRequested', slot); emit('slotResponseReceived', slot); emit('slotRenderEnded', slot); }, 0);
    }
  });
  const run = fn => { try { fn.call(gt); } catch (e) {} return 1; };
  gt.cmd = { push: (...fns) => fns.map(run).length };
  (Array.isArray(queue) ? queue : []).forEach(run);
})();
