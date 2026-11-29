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
  try {
    const port = browser.runtime.connectNative("app");
    port.onMessage.addListener(() => {});
  } catch (e) {}
})();
