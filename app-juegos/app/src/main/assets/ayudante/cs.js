// Ayudante: que el video siga sonando con la pantalla bloqueada o la app en segundo plano.
(function () {
  try {
    const w = window.wrappedJSObject;
    const t = exportFunction(function () { return false; }, window);
    const v = exportFunction(function () { return "visible"; }, window);
    Object.defineProperty(w.Document.prototype, "hidden", { get: t, configurable: true });
    Object.defineProperty(w.Document.prototype, "visibilityState", { get: v, configurable: true });
  } catch (e) { console.log("[Ayudante] no se pudo fijar visibilidad: " + e); }
  const stop = (e) => e.stopImmediatePropagation();
  window.addEventListener("visibilitychange", stop, true);
  document.addEventListener("visibilitychange", stop, true);
  window.addEventListener("webkitvisibilitychange", stop, true);
  // Avisa a la app qué tema/video está sonando (aunque la dirección de la página no cambie).
  try {
    const port = browser.runtime.connectNative("app");
    port.onMessage.addListener(() => {});
    let last = "";
    const report = () => {
      try {
        let id = new URL(location.href).searchParams.get("v");
        const a = document.querySelector("a.ytp-title-link[href*='v=']");
        if (a) id = new URL(a.href, location.href).searchParams.get("v") || id;
        if (id && id !== last) { last = id; console.log("[Ayudante] sonando " + id); port.postMessage({ id: id }); }
      } catch (e) {}
    };
    setInterval(report, 1500);
    document.addEventListener("play", report, true);
  } catch (e) {}
})();
