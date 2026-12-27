(function () {
  const pages = [];
  const origin = window.location.origin;

  function read(frame) {
    if (pages.length >= 12 || frame.location.origin !== origin) return;
    const root = frame.document.documentElement;
    if (root) pages.push(root.outerHTML);

    for (let i = 0; i < frame.frames.length && pages.length < 12; i++) {
      try {
        read(frame.frames[i]);
      } catch (_) {
        // 浏览器隔离了不同来源的子页面。
      }
    }
  }

  read(window);
  return pages;
})();
