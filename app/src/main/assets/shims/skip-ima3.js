// WorldStar's player waits until this plugin exists. Register it with nothing inside.
(function wait(n) {
  if (window.videojs && window.videojs.registerPlugin) {
    if (!(window.videojs.getPlugins() || {}).skipIma3Unskippable) {
      window.videojs.registerPlugin('skipIma3Unskippable', function () {});
    }
  } else if (n < 300) {
    setTimeout(wait, 100, n + 1);
  }
})(0);
