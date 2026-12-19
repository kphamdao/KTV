// Stand-in for Amazon's ad auction: no bids.
(function () {
  const old = window.apstag && window.apstag._Q || [];
  window.apstag = {
    init() {}, setDisplayBids() {}, targetingKeys: () => [], renderImp() {}, dpa() {}, rpa() {}, upa() {},
    fetchBids(config, callback) { if (typeof callback === 'function') setTimeout(callback, 1, []); }
  };
  for (const [kind, args] of old) if (kind === 'f') window.apstag.fetchBids.apply(null, args);
})();
